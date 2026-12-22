/*
 * Copyright (c) 2026 RetroMusicPlayer contributors.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic.service.djia

import android.content.Context
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gestor del Pack DJ-LLM: descarga el GGUF a `filesDir/models/`, valida tamaño
 * y SHA-256 antes de publicarlo, y permite borrarlo para liberar espacio.
 *
 * El modelo NUNCA se quema en el APK. OkHttp ya está en el proyecto (lo usa
 * Retrofit/Glide), así que no se agrega otra dependencia de red.
 *
 * Seguridad: no se loguean URLs ni mensajes de excepción (podrían contener
 * tokens en una query). Solo se informa el tipo de fallo y el código HTTP.
 */
class LlmPackManager(private val context: Context) {

    private val client = OkHttpClient()
    private val downloadGuard = AtomicBoolean(false)

    /** true mientras hay una descarga en curso (para desactivar botones en la UI). */
    val isDownloading: Boolean get() = downloadGuard.get()

    /**
     * Descarga un pack con progreso 0..1 y validación estricta.
     *
     * @param url URL pública del GGUF (sin credenciales en la query).
     * @param onProgress progreso normalizado; se llama desde Dispatchers.IO,
     *                   nunca desde el hilo principal directamente.
     * @param expectedSize tamaño exacto esperado en bytes (0 = no validar).
     * @param expectedSha256 SHA-256 esperado en hex (vacío = no validar).
     * @param targetName nombre del archivo destino dentro de `filesDir/models/`.
     */
    suspend fun downloadPack(
        url: String,
        onProgress: (Float) -> Unit,
        expectedSize: Long = LlmPackConfig.PRIMARY_SIZE,
        expectedSha256: String = LlmPackConfig.PRIMARY_SHA256,
        targetName: String = LlmPackConfig.PRIMARY_FILE
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!downloadGuard.compareAndSet(false, true)) {
            return@withContext Result.failure(IllegalStateException("Descarga ya en curso"))
        }

        val dir = File(context.filesDir, LlmPackConfig.MODEL_DIR)
        val target = File(dir, targetName)
        val part = File(dir, "$targetName.part")

        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return@withContext Result.failure(IllegalStateException("No se pudo crear models/"))
            }
            if (target.exists() && !target.delete()) {
                return@withContext Result.failure(IllegalStateException("No se pudo reemplazar el pack"))
            }
            if (part.exists() && !part.delete()) {
                return@withContext Result.failure(IllegalStateException("No se pudo limpiar el .part"))
            }

            // request sin headers ni tokens: el host público permite descarga anónima.
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    // Solo el código: NO logueamos la URL ni el cuerpo (podría traer firmas).
                    Log.w(TAG, "Descarga DJ-LLM rechazada: HTTP ${response.code}")
                    return@withContext Result.failure(
                        IllegalStateException("Descarga fallida: HTTP ${response.code}")
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Respuesta sin cuerpo"))

                val declared = body.contentLength()
                if (declared > 0 && expectedSize > 0 && declared != expectedSize) {
                    Log.w(TAG, "Descarga DJ-LLM: tamaño declarado distinto del esperado")
                    return@withContext Result.failure(IllegalStateException("Tamaño del pack inválido"))
                }

                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(BUFFER_BYTES)
                var total = 0L

                FileOutputStream(part).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            total += read
                            if (declared > 0) {
                                safeProgress(onProgress, (total.toFloat() / declared).coerceIn(0f, 1f))
                            }
                        }
                    }
                    out.flush()
                }

                if (expectedSize > 0 && total != expectedSize) {
                    Log.w(TAG, "Descarga DJ-LLM: tamaño recibido distinto del esperado")
                    return@withContext Result.failure(IllegalStateException("Pack incompleto"))
                }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (expectedSha256.isNotBlank() &&
                    !actualSha.equals(expectedSha256, ignoreCase = true)
                ) {
                    Log.w(TAG, "Descarga DJ-LLM: checksum no coincide")
                    return@withContext Result.failure(IllegalStateException("Checksum del pack inválido"))
                }

                // Publicación atómica en el sentido de "solo si es válido":
                // el .part nunca se renombra si falló tamaño/hash/cancelación.
                if (!part.renameTo(target)) {
                    return@withContext Result.failure(IllegalStateException("No se pudo instalar el pack"))
                }
            }

            safeProgress(onProgress, 1f)
            Result.success(target)
        } catch (cancelled: CancellationException) {
            part.delete()
            throw cancelled
        } catch (error: UnsatisfiedLinkError) {
            // Defensa extra: ninguna dependencia de red es nativa, pero no queremos
            // que una librería transitiva tumble la descarga.
            part.delete()
            Log.w(TAG, "Descarga DJ-LLM: librería nativa no disponible")
            Result.failure(error)
        } catch (e: Exception) {
            part.delete()
            Log.w(TAG, "Descarga DJ-LLM fallida: ${e.javaClass.simpleName}")
            Result.failure(e)
        } finally {
            downloadGuard.set(false)
        }
    }

    /** Devuelve el primer GGUF instalado y con cabecera válida, o null. */
    fun installedPack(): File? = LlmPackConfig.PACK_FILES
        .map { File(File(context.filesDir, LlmPackConfig.MODEL_DIR), it) }
        .firstOrNull { isPlausibleGguf(it) }

    /** Pack pequeño del Plan B (0.5B), si el usuario lo instaló. */
    fun installedFallbackPack(): File? {
        val file = File(File(context.filesDir, LlmPackConfig.MODEL_DIR), LlmPackConfig.FALLBACK_FILE)
        return file.takeIf { isPlausibleGguf(it) }
    }

    /** Borra todos los packs y sus temporales; devuelve true si borró algo. */
    fun deletePack(): Boolean {
        if (downloadGuard.get()) return false // evitar borrar mientras se está escribiendo
        val dir = File(context.filesDir, LlmPackConfig.MODEL_DIR)
        var deleted = false
        for (name in LlmPackConfig.PACK_FILES) {
            for (candidate in listOf(File(dir, name), File(dir, "$name.part"))) {
                if (candidate.exists()) deleted = candidate.delete() || deleted
            }
        }
        return deleted
    }

    /** Bytes libres reales en el almacenamiento interno (StatFs). */
    fun availableBytes(): Long = try {
        StatFs(context.filesDir.path).availableBytes
    } catch (e: Exception) {
        0L
    }

    /** Comprobación barata de cabecera: evita cargar un .part renombrado a mano. */
    private fun isPlausibleGguf(file: File): Boolean {
        if (!file.exists() || file.length() <= MAGIC_BYTES) return false
        return try {
            val magic = ByteArray(MAGIC_BYTES)
            FileInputStream(file).use { input ->
                if (input.read(magic) != MAGIC_BYTES) return false
            }
            String(magic, Charsets.US_ASCII) == "GGUF"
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

    private companion object {
        const val TAG = "LlmPackManager"
        const val BUFFER_BYTES = 64 * 1024
        const val MAGIC_BYTES = 4
    }
}
