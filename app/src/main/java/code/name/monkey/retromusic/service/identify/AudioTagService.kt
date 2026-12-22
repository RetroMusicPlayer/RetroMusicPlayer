/*
 * Copyright (c) 2020 Hemanth Savarla.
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
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.core.RunningMode
import com.google.mediapipe.tasks.components.containers.AudioData
import com.google.mediapipe.tasks.core.BaseOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale

/**
 * C2 — Clasificación de audio 100% local con YAMNet a través de MediaPipe Tasks Audio.
 *
 * No hay red: el modelo se lee del archivo descargado en `filesDir` por
 * [AudioModelDownloader]. El clasificador se construye **bajo demanda** en [classify] y se
 * reutiliza hasta [release]; [init] sólo guarda el [Context] de aplicación.
 *
 * Riesgo conocido: si el binario de MediaPipe no carga (`UnsatisfiedLinkError`) o el modelo
 * todavía no se descargó, se devuelve un [AudioTagResult] con `available = false` y un mensaje,
 * en vez de tumbar la app. Igual criterio que `FingerprintService`.
 *
 * Nota de API: MediaPipe no expone un `TensorAudio` como la antigua TFLite Task Library; el
 * equivalente vigente es `com.google.mediapipe.tasks.components.containers.AudioData`.
 */
object AudioTagService {

    data class AudioLabel(
        val name: String,
        val score: Float,
        val category: String
    )

    data class AudioTagResult(
        val labels: List<AudioLabel>,
        val error: String?,
        val available: Boolean
    )

    /** YAMNet trabaja a 16 kHz mono; el decoder puede entregar otra tasa y se remuestrea. */
    private const val SAMPLE_RATE = 16_000

    /** Tope de audio analizado por canción: 45 s = 720.000 floats (~2,9 MB). */
    private const val MAX_SECONDS = 45

    /** Mismo umbral mínimo que se aplica después de agrupar por ventana. */
    private const val MIN_SCORE = 0.15f

    private const val MAX_RESULTS_PER_WINDOW = 20

    private const val TIMEOUT_US = 10_000L

    /**
     * Nombres canónicos del modelo esperados en `context.filesDir`. Se descargan en runtime
     * (nunca se empaquetan en el APK); el que descarga [AudioModelDownloader] es
     * `yamnet.tflite`, el formato oficial de YAMNet. La lista es `internal` para que el
     * downloader y el servicio compartan una sola fuente de verdad.
     */
    internal val MODEL_FILE_NAMES = listOf("yamnet.task", "yamnet.tflite")

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var classifier: AudioClassifier? = null

    private val lock = Any()

    /** Guarda el contexto de aplicación. NO carga el modelo: eso pasa en [classify]. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Cierra el clasificador y libera los recursos nativos. */
    fun release() {
        // En API < 28 el clasificador nunca se creó; ni siquiera invocamos close().
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            synchronized(lock) { classifier = null }
            return
        }
        synchronized(lock) {
            classifier?.close()
            classifier = null
        }
    }

    /**
     * Clasifica un archivo local. Se ejecuta en `Dispatchers.Default` para no bloquear el hilo
     * que llama (decodificación + inferencia son costosas).
     *
     * @param onProgress callback opcional con mensajes de etapa, para actualizar la UI.
     */
    suspend fun classify(
        file: File,
        onProgress: ((String) -> Unit)? = null
    ): AudioTagResult = withContext(Dispatchers.Default) {
        // MediaPipe Tasks declara minSdk 28. Salimos ANTES de tocar cualquier clase de
        // MediaPipe: en Android 7/8 el AAR no es usable y daría NoClassDefFoundError.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return@withContext AudioTagResult(
                labels = emptyList(),
                error = "IA de audio no disponible en Android < 9 (API 28)",
                available = false
            )
        }

        val ctx = appContext
        if (ctx == null) {
            return@withContext failed("AudioTagService.init(context) no fue llamado")
        }
        if (!file.exists() || !file.canRead()) {
            return@withContext failed("No se puede leer el archivo: ${file.name}")
        }

        val engine = try {
            onProgress?.invoke("Preparando clasificador de audio…")
            getClassifier(ctx)
        } catch (e: UnsatisfiedLinkError) {
            return@withContext failed("MediaPipe no disponible en este dispositivo (${e.message ?: "UnsatisfiedLinkError"})")
        } catch (e: Exception) {
            return@withContext failed("No se pudo cargar el modelo de audio: ${e.message ?: e.javaClass.simpleName}")
        }

        val samples = try {
            onProgress?.invoke("Decodificando audio (máx. ${MAX_SECONDS} s)…")
            decodePcm16kMono(file, onProgress)
        } catch (e: Exception) {
            return@withContext failed("No se pudo decodificar el audio: ${e.message ?: e.javaClass.simpleName}")
        }

        if (samples.isEmpty()) {
            return@withContext failed("El archivo no contiene muestras de audio útiles")
        }

        try {
            onProgress?.invoke("Clasificando audio…")
            val format = AudioData.AudioDataFormat.builder()
                .setSampleRate(SAMPLE_RATE.toFloat())
                .build()
            val audioData = AudioData.create(format, samples.size)
            audioData.load(samples)

            val result = engine.classify(audioData)

            // Agrupamos por categoría y por nombre normalizado. Se conserva el score máximo
            // visto en cualquier ventana de ~975 ms para no penalizar las apariciones cortas.
            val grouped = LinkedHashMap<String, MutableMap<String, Float>>()
            for (classificationResult in result.classificationResults()) {
                for (classification in classificationResult.classifications()) {
                    for (category in classification.categories()) {
                        val rawName = category.categoryName()
                        val score = category.score()
                        if (score < MIN_SCORE) continue
                        if (!YamnetLabelMap.isUseful(rawName)) continue
                        val categoryKey = YamnetLabelMap.categorize(rawName) ?: continue
                        val labelName = YamnetLabelMap.normalize(rawName)
                        val bucket = grouped.getOrPut(categoryKey) { LinkedHashMap() }
                        bucket.merge(labelName, score) { old, value -> maxOf(old, value) }
                    }
                }
            }

            val labels = grouped.flatMap { (categoryKey, bucket) ->
                bucket.entries
                    .sortedByDescending { it.value }
                    .take(3)
                    .map { AudioLabel(it.key, it.value, categoryKey) }
            }.sortedByDescending { it.score }

            onProgress?.invoke("Listo")
            AudioTagResult(labels = labels, error = null, available = true)
        } catch (e: UnsatisfiedLinkError) {
            failed("MediaPipe falló durante la inferencia (${e.message ?: "UnsatisfiedLinkError"})")
        } catch (e: Exception) {
            failed("Error al clasificar: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun failed(message: String): AudioTagResult =
        AudioTagResult(labels = emptyList(), error = message, available = false)

    /** Doble chequeo con lock: una sola instancia nativa compartida. */
    private fun getClassifier(ctx: Context): AudioClassifier {
        classifier?.let { return it }
        return synchronized(lock) {
            classifier?.let { return@synchronized it }
            val created = buildClassifier(ctx)
            classifier = created
            created
        }
    }

    private fun buildClassifier(ctx: Context): AudioClassifier {
        val baseBuilder = BaseOptions.builder()
        var modelReady = false

        for (name in MODEL_FILE_NAMES) {
            val downloaded = File(ctx.filesDir, name)
            if (downloaded.exists() && downloaded.length() > 0L) {
                // Buffer directo: MediaPipe requiere un ByteBuffer nativo y así no dependemos
                // de un FileDescriptor que puede cerrarse antes de terminar la inferencia.
                val bytes = downloaded.readBytes()
                val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes)
                buffer.flip()
                baseBuilder.setModelAssetBuffer(buffer)
                modelReady = true
                break
            }
        }

        if (!modelReady) {
            // No hay asset empaquetado (el modelo son ~4 MB y se descarga a runtime con
            // AudioModelDownloader). Mensaje estable para que la UI distinga "falta
            // descargar el modelo" de "MediaPipe no carga"; classify() lo degrada a error.
            throw IOException("El modelo de IA de audio no se ha descargado todavía")
        }

        val options = AudioClassifier.AudioClassifierOptions.builder()
            .setBaseOptions(baseBuilder.build())
            .setRunningMode(RunningMode.AUDIO_CLIPS)
            .setMaxResults(MAX_RESULTS_PER_WINDOW)
            .setScoreThreshold(MIN_SCORE)
            .build()
        return AudioClassifier.createFromOptions(ctx, options)
    }

    /**
     * Decodifica con MediaExtractor + MediaCodec (API nativa de Android, sin dependencias extra)
     * y devuelve PCM float mono a [SAMPLE_RATE], limitado a [MAX_SECONDS].
     *
     * Se mezclan los canales por promedio y se remuestrea por interpolación lineal. Formatos
     * soportados: PCM16 (por defecto en Android) y PCM float; otros caen en excepción controlada.
     */
    private fun decodePcm16kMono(file: File, onProgress: ((String) -> Unit)?): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)

            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IOException("El archivo no tiene pista de audio")

            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Formato de audio desconocido")
            extractor.selectTrack(trackIndex)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var outputFormat = inputFormat
            var sourceRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, SAMPLE_RATE)
            var channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1)
            if (sourceRate <= 0) sourceRate = SAMPLE_RATE
            if (channels <= 0) channels = 1

            // Tope superior para no cargar RAM con tasas de salida inesperadamente altas.
            val safeRate = minOf(sourceRate, 48_000)
            val raw = FloatArray(safeRate * MAX_SECONDS)
            var rawWritten = 0
            var inputDone = false
            var outputDone = false
            var lastReportedSecond = -1
            val info = MediaCodec.BufferInfo()

            while (!outputDone && rawWritten < raw.size) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIndex) ?: break
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex, 0, size, extractor.sampleTime, extractor.sampleFlags
                            )
                            extractor.advance()
                        }
                    }
                }

                when (val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = codec.outputFormat
                        val newRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, sourceRate)
                        val newChannels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        if (newRate > 0) sourceRate = newRate
                        if (newChannels > 0) channels = newChannels
                    }

                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED,
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> {
                        if (outIndex >= 0) {
                            val outBuffer = codec.getOutputBuffer(outIndex)
                            if (outBuffer != null && info.size > 0 && rawWritten < raw.size) {
                                outBuffer.position(info.offset)
                                outBuffer.limit(info.offset + info.size)
                                rawWritten += appendMono(
                                    outBuffer, outputFormat, channels, raw, rawWritten
                                )
                                val second = rawWritten / maxOf(sourceRate, 1) / 10 * 10
                                if (second != lastReportedSecond) {
                                    lastReportedSecond = second
                                    onProgress?.invoke("Decodificando ${second} s…")
                                }
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            return resampleLinear(raw, rawWritten, sourceRate, SAMPLE_RATE)
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
                // El decoder ya puede estar detenido si falló el configure/start.
            }
            codec?.release()
            extractor.release()
        }
    }

    /** Mezcla los canales a mono y escribe hasta `maxSamples`; devuelve cuántas muestras wrote. */
    private fun appendMono(
        buffer: ByteBuffer,
        format: MediaFormat,
        channels: Int,
        out: FloatArray,
        offset: Int
    ): Int {
        val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val free = out.size - offset
        if (free <= 0) return 0

        return when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floats = buffer.asFloatBuffer()
                val frames = minOf(floats.remaining() / channels, free)
                var written = 0
                while (written < frames) {
                    var sum = 0f
                    var channel = 0
                    while (channel < channels) {
                        sum += floats.get(written * channels + channel)
                        channel++
                    }
                    out[offset + written] = sum / channels
                    written++
                }
                written
            }

            AudioFormat.ENCODING_PCM_16BIT -> {
                val shorts = buffer.asShortBuffer()
                val frames = minOf(shorts.remaining() / channels, free)
                var written = 0
                while (written < frames) {
                    var sum = 0f
                    var channel = 0
                    while (channel < channels) {
                        sum += shorts.get(written * channels + channel) / 32768f
                        channel++
                    }
                    out[offset + written] = sum / channels
                    written++
                }
                written
            }

            else -> throw IOException("Codificación PCM no soportada: $encoding")
        }
    }

    /** Remuestreo lineal simple; suficiente para 16 kHz mono y sin dependencias extra. */
    private fun resampleLinear(
        source: FloatArray,
        sourceLength: Int,
        sourceRate: Int,
        targetRate: Int
    ): FloatArray {
        if (sourceLength <= 0) return FloatArray(0)
        if (sourceRate == targetRate) return source.copyOf(sourceLength)

        val ratio = sourceRate.toDouble() / targetRate.toDouble()
        val length = minOf((sourceLength / ratio).toInt(), SAMPLE_RATE * MAX_SECONDS)
        val result = FloatArray(length)
        var i = 0
        while (i < length) {
            val position = i * ratio
            val index = position.toInt()
            val next = minOf(index + 1, sourceLength - 1)
            val fraction = (position - index).toFloat()
            result[i] = source[index] * (1f - fraction) + source[next] * fraction
            i++
        }
        return result
    }
}
