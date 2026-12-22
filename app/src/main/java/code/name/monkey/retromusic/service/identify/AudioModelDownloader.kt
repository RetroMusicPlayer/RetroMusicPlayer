/*
 * Copyright (c) 2026 RetroMusicPlayer contributors.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.service.identify

import android.content.Context
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * C2 — Descarga y valida el modelo de clasificación de audio (YAMNet) que consume
 * [AudioTagService]. Sin este archivo la función de IA queda inservible: el servicio
 * degrada con "IA de audio no disponible".
 *
 * El modelo NUNCA se quema en el APK (~4,1 MB): se descarga a `filesDir/yamnet.tflite`,
 * el nombre exacto que [AudioTagService.MODEL_FILE_NAMES] espera. OkHttp ya está en el
 * proyecto (lo usan `LlmPackManager` y la capa de red), así que no se agrega dependencia.
 *
 * Validación en tres capas antes de publicar el archivo:
 *  1. `Content-Length` y tamaño final == tamaño oficial esperado.
 *  2. SHA-256 == hash oficial (publicado en el repo de samples de MediaPipe y re-verificado
 *     localmente contra el archivo del bucket de Google el 21-12-2026).
 *  3. Cabecera mágica del flatbuffer TFLite (`TFL3` en el offset 4) al consultar [installed].
 *
 * Formato: YAMNet NO tiene variante `.task` (verificado 404 en el bucket de MediaPipe).
 * El formato correcto es `.tflite` (flatbuffer TFLite), que es lo que distribuye Google en
 * el sample oficial de audio classifier para Android y lo que acepta
 * `BaseOptions.setModelAssetBuffer` de tasks-audio 1.5.0.
 *
 * Seguridad: no se loguean URLs ni mensajes de excepción (una URL futura podría traer
 * firmas). Sólo se informa el tipo de fallo y el código HTTP. Misma disciplina que
 * `LlmPackManager`.
 */
class AudioModelDownloader(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val downloadGuard = AtomicBoolean(false)

    /** true mientras hay una descarga en curso (para desactivar el botón en la UI). */
    val isDownloading: Boolean get() = downloadGuard.get()

    /**
     * Descarga el modelo con progreso 0..1 y validación estricta. Es idempotente: si ya hay
     * un modelo válido instalado, devuelve éxito inmediato sin tocar la red.
     *
     * @param onProgress progreso normalizado; se llama desde `Dispatchers.IO`, nunca desde
     *                   el hilo principal directamente. Un fallo del callback no aborta
     *                   la descarga.
     * @return [Result.success] con el archivo final, o [Result.failure] con un mensaje
     *         estable para mostrar en la UI (nunca incluye la URL).
     */
    suspend fun download(onProgress: (Float) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            // Ya instalado y plausible: no gastamos datos móviles ni tiempo.
            installed()?.let { existing ->
                safeProgress(onProgress, 1f)
                return@withContext Result.success(existing)
            }

            if (!downloadGuard.compareAndSet(false, true)) {
                return@withContext Result.failure(
                    IllegalStateException("Descarga ya en curso")
                )
            }

            val target = File(context.filesDir, MODEL_FILE_NAME)
            val part = File(context.filesDir, "$MODEL_FILE_NAME.part")

            try {
                // 0 = StatFs no disponible: se continua (no bloqueamos por un chequeo best-effort).
                val free = availableBytes()
                if (free in 1L until MIN_FREE_BYTES) {
                    return@withContext Result.failure(
                        IllegalStateException("Espacio insuficiente para el modelo (~4 MB)")
                    )
                }

                // Petición anónima: el bucket público de Google no requiere credenciales.
                val request = Request.Builder().url(MODEL_URL).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        // Sólo el código: NO logueamos la URL (disciplina anti-firmas).
                        Log.w(TAG, "Descarga del modelo de audio rechazada: HTTP ${response.code}")
                        return@withContext Result.failure(
                            IllegalStateException("Descarga fallida: HTTP ${response.code}")
                        )
                    }
                    val body = response.body
                        ?: return@withContext Result.failure(
                            IllegalStateException("Respuesta sin cuerpo")
                        )

                    val declared = body.contentLength()
                    if (declared > 0 && declared != EXPECTED_SIZE) {
                        Log.w(TAG, "Descarga del modelo: tamaño declarado distinto del esperado")
                        return@withContext Result.failure(
                            IllegalStateException("Tamaño del modelo inválido")
                        )
                    }

                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(BUFFER_BYTES)
                    var total = 0L

                    FileOutputStream(part).use { out ->
                        body.byteStream().use { input ->
                            while (true) {
                                // Cancelación cooperativa: si la UI cancela, limpiamos el .part.
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                out.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                total += read
                                if (declared > 0) {
                                    safeProgress(
                                        onProgress,
                                        (total.toFloat() / declared).coerceIn(0f, 1f)
                                    )
                                }
                            }
                        }
                        out.flush()
                    }

                    if (total != EXPECTED_SIZE) {
                        Log.w(TAG, "Descarga del modelo: tamaño recibido distinto del esperado")
                        return@withContext Result.failure(
                            IllegalStateException("Modelo incompleto")
                        )
                    }
                    val actualSha = digest.digest()
                        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (!actualSha.equals(EXPECTED_SHA256, ignoreCase = true)) {
                        Log.w(TAG, "Descarga del modelo: checksum no coincide")
                        return@withContext Result.failure(
                            IllegalStateException("Checksum del modelo inválido")
                        )
                    }

                    // Publicación atómica en el sentido de "sólo si es válido": el .part
                    // nunca se renombra si falló tamaño o SHA-256.
                    if (!part.renameTo(target)) {
                        return@withContext Result.failure(
                            IllegalStateException("No se pudo instalar el modelo")
                        )
                    }
                }

                safeProgress(onProgress, 1f)
                Result.success(target)
            } catch (cancelled: CancellationException) {
                part.delete()
                throw cancelled
            } catch (e: Exception) {
                part.delete()
                Log.w(TAG, "Descarga del modelo fallida: ${e.javaClass.simpleName}")
                Result.failure(e)
            } finally {
                downloadGuard.set(false)
            }
        }

    /**
     * Devuelve el primer modelo aceptado por [AudioTagService] que exista con cabecera
     * plausible, o null. La validación es barata (tamaño + cabecera mágica); el SHA-256
     * completo sólo se verifica durante la descarga.
     */
    fun installed(): File? = AudioTagService.MODEL_FILE_NAMES
        .asSequence()
        .map { File(context.filesDir, it) }
        .firstOrNull { file ->
            file.exists() && file.length() > 0L && hasValidHeader(file)
        }

    /** true si hay un modelo válido instalado (AudioTagService podrá clasificar). */
    fun isAvailable(): Boolean = installed() != null

    /**
     * Borra el modelo instalado y su `.part` residual. No borra nada si hay una descarga
     * en curso. Devuelve true si borró al menos un archivo.
     */
    fun delete(): Boolean {
        if (downloadGuard.get()) return false // evitar borrar mientras se está escribiendo
        var deleted = false
        for (name in AudioTagService.MODEL_FILE_NAMES) {
            for (candidate in listOf(
                File(context.filesDir, name),
                File(context.filesDir, "$name.part")
            )) {
                if (candidate.exists()) deleted = candidate.delete() || deleted
            }
        }
        return deleted
    }

    /** Bytes libres reales del almacenamiento interno (StatFs); 0 si no se pudo consultar. */
    fun availableBytes(): Long = try {
        StatFs(context.filesDir.path).availableBytes
    } catch (e: Exception) {
        0L
    }

    /**
     * Chequeo barato de cabecera: evita tratar como modelo un archivo corrupto o un `.part`
     * renombrado a mano. El flatbuffer TFLite trae un offset de 4 bytes y luego el
     * identificador ASCII "TFL3". Para otros nombres (`.task`) sólo se exige no vacío.
     */
    private fun hasValidHeader(file: File): Boolean {
        if (!file.name.endsWith(".tflite")) return true
        if (file.length() <= MAGIC_OFFSET + MAGIC.length) return false
        return try {
            val header = ByteArray(MAGIC_OFFSET + MAGIC.length)
            FileInputStream(file).use { input ->
                if (input.read(header) != header.size) return false
            }
            String(header, MAGIC_OFFSET, MAGIC.length, Charsets.US_ASCII) == MAGIC
        } catch (e: Exception) {
            false
        }
    }

    /** El progreso es UI: un fallo del callback no debe arruinar la descarga. */
    private fun safeProgress(onProgress: (Float) -> Unit, value: Float) {
        try {
            onProgress(value)
        } catch (e: Exception) {
            Log.w(TAG, "Callback de progreso fallido: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "AudioModelDownloader"

        /**
         * URL versionada del modelo oficial (bucket público de Google, sin credenciales ni
         * firmas). Verificada con curl el 21-12-2026: HTTP 200, Content-Length 4.126.810 y
         * SHA-256 idéntico al hash oficial del sample de MediaPipe.
         *
         * Alternativas verificadas el mismo día que sirven EL MISMO archivo (mismo SHA-256):
         *  - `.../audio_classifier/yamnet/float32/latest/yamnet.tflite` (alias "latest").
         *  - URL de HuggingFace del sample oficial:
         *    `https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet/resolve/main/yamnet.tflite`
         *    (redirige 302 a una CDN firmada; por eso se prefiere el bucket de Google).
         *
         * Se usa la ruta versionada `/1/` porque el hash está fijado: si Google publica una
         * versión 2, hay que subir a mano las DOS constantes (URL y SHA-256) tras verificarla.
         */
        private const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/1/yamnet.tflite"

        /**
         * Nombre EXACTO que busca [AudioTagService.MODEL_FILE_NAMES] en `filesDir`. Debe
         * permanecer incluido en esa lista.
         */
        const val MODEL_FILE_NAME = "yamnet.tflite"

        /** Tamaño exacto verificado (Content-Length del bucket + descarga local 21-12-2026). */
        const val EXPECTED_SIZE = 4_126_810L

        /**
         * SHA-256 OFICIAL del modelo, tomado de `download_model.gradle.kts` del repo oficial
         * `google-ai-edge/mediapipe-samples` (examples/audio_classifier/android/app/), que es
         * la fuente que usa Google para verificar este mismo archivo. Re-verificado localmente
         * contra el archivo descargado del bucket de Google el 21-12-2026: coincide.
         */
        private const val EXPECTED_SHA256 =
            "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"

        private const val BUFFER_BYTES = 64 * 1024

        /** Margen mínimo de espacio libre antes de descargar (el modelo son ~4,1 MB). */
        private const val MIN_FREE_BYTES = 16L * 1024 * 1024

        // Timeouts exigidos para la descarga: 15 s de conexión, 60 s de lectura/escritura.
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 60L
        private const val WRITE_TIMEOUT_SECONDS = 60L

        // Flatbuffer TFLite: bytes 0..4 = offset a la root table; bytes 4..8 = "TFL3".
        private const val MAGIC_OFFSET = 4
        private const val MAGIC = "TFL3"
    }
}