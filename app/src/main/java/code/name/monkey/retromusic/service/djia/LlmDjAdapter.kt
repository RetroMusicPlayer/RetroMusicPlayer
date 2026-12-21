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

import android.app.ActivityManager
import android.content.Context
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import dev.ffmpegkit.llama.LlamaModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Resultado normalizado del análisis: `source` es "llm" o "determinista". */
data class LlmInsight(
    val mood: String,
    val theme: String,
    val title: String,
    val source: String
)

/**
 * Adaptador del DJ IA con LLM local (Planes A y B).
 *
 * Plan A: GGUF de 1.5B cargado LAZY con llama.cpp/JNI (AAR precompilado).
 * Plan B: GGUF de 0.5B con prompts ultracortos si escasea RAM o falla el Plan A.
 * Plan C: [DjIaEngine], determinista, si no hay pack o todo lo anterior falla.
 *
 * [init] NO carga nada: solo guarda el contexto de aplicación. El modelo se
 * carga en [analyze] y se libera en [release]/[onBackground]. Nunca se lanza
 * una excepción hacia la UI: cualquier fallo degrada al Plan C.
 */
class LlmDjAdapter {

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var model: LlamaModel? = null
    @Volatile
    private var loadedPath: String? = null

    /** Mutex de carga/liberación: evita dos llama_init concurrentes. */
    private val modelMutex = Mutex()

    /** Solo guarda el contexto: la carga es perezosa y bajo demanda. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Analiza letra + título. Se puede llamar desde cualquier coroutine.
     * Devuelve siempre un [LlmInsight]; `source` indica qué plan responds.
     */
    suspend fun analyze(letras: String, titulo: String): LlmInsight = withContext(Dispatchers.Default) {
        try {
            val ctx = appContext
                ?: return@withContext deterministic(letras, titulo) // init() no llamado

            val manager = LlmPackManager(ctx)
            val ram = freeRamBytes(ctx)
            val pack = when {
                ram >= MIN_RAM_PRIMARY_BYTES -> manager.installedPack()
                // Plan B solo si el usuario descargó el 0.5B: con 8 GB físicos,
                // por debajo de 1,2 GB libres no arriesgamos el sistema.
                ram >= MIN_RAM_PLAN_B_BYTES -> manager.installedFallbackPack()
                else -> null
            } ?: return@withContext deterministic(letras, titulo)

            var loaded = loadOrReuse(pack)
            if (loaded == null && pack.name != LlmPackConfig.FALLBACK_FILE &&
                ram >= MIN_RAM_PLAN_B_BYTES
            ) {
                // Fallo de inicialización nativa del Plan A/Vulkan-less: Plan B.
                manager.installedFallbackPack()?.let { small -> loaded = loadOrReuse(small) }
            }
            val active = loaded
                ?: return@withContext deterministic(letras, titulo)

            val result = Llama.complete(
                model = active,
                prompt = buildPrompt(letras, titulo),
                systemPrompt = SYSTEM_PROMPT,
                maxTokens = MAX_TOKENS
            )
            parseInsight(result.text) ?: deterministic(letras, titulo)
        } catch (native: UnsatisfiedLinkError) {
            // Dispositivo sin arm64 o AAR sin .so: bajar memoria y Plan C.
            release()
            deterministic(letras, titulo)
        } catch (oom: OutOfMemoryError) {
            release()
            deterministic(letras, titulo)
        } catch (e: Exception) {
            // JSON inválido, modelo corrupto, etc.: nunca propagar al caller.
            deterministic(letras, titulo)
        }
    }

    /** Libera la memoria nativa del modelo. Idempotente y no bloqueante. */
    fun release() {
        if (!modelMutex.tryLock()) return // hay una carga en curso; se liberará luego
        try {
            model?.let { loaded ->
                try {
                    Llama.releaseModel(loaded)
                } catch (native: UnsatisfiedLinkError) {
                    // Si el JNI ya no está, al menos soltamos la referencia Java.
                } catch (e: Exception) {
                    // Liberar nunca debe tirar la app.
                }
            }
        } finally {
            model = null
            loadedPath = null
            modelMutex.unlock()
        }
    }

    /** Al pasar a segundo plano, descargamos el modelo de memoria. */
    fun onBackground() = release()

    /** Para diagnóstico de la UI (no dispara carga). */
    fun isModelLoaded(): Boolean = model != null

    /** Qué pack está instalado, para mostrarlo en Preferencias sin cargar el modelo. */
    fun installedName(context: Context): String? =
        LlmPackManager(context).installedPack()?.name

    /** Carga bajo demanda; reutiliza el modelo si es el mismo archivo. */
    private suspend fun loadOrReuse(pack: File): LlamaModel? = modelMutex.withLock {
        val current = model
        // El criterio de reutilización es la propia referencia + ruta: no depende de
        // ningún getter del AAR que no esté documentado en la API pública.
        if (current != null && loadedPath == pack.path) {
            return@withLock current
        }
        current?.let { old ->
            try {
                Llama.releaseModel(old)
            } catch (e: Throwable) {
                // Error al liberar: seguimos cargando el nuevo pack.
            }
        }
        model = null
        loadedPath = null
        try {
            // API verificada contra el README oficial (llama.cpp b9878):
            // LlamaConfig(contextSize, threads) con named args y defaults del resto.
            // El build gratuito es CPU/NEON (sin Vulkan), determinista en arm64.
            // contextSize acotado a 1024: clasificar mood no necesita KV cache grande,
            // y cada token de contexto es RAM que este equipo no tiene de sobra.
            val config = LlamaConfig(contextSize = 1024, threads = 4)
            val fresh = Llama.loadModel(modelPath = pack.path, config = config)
            model = fresh
            loadedPath = pack.path
            fresh
        } catch (native: UnsatisfiedLinkError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /** RAM disponible real: `availMem` excluye swap (el swap no es RAM de cómputo). */
    private fun freeRamBytes(context: Context): Long = try {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (manager == null) {
            0L
        } else {
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            if (info.lowMemory) 0L else info.availMem
        }
    } catch (e: Exception) {
        0L
    }

    /** Prompt ultracorto con salida JSON estricta; se recorta para no saturar el KV cache. */
    private fun buildPrompt(letras: String, titulo: String): String {
        val cleanLyrics = letras.replace(Regex("""\[\d{1,3}:\d{2}(?:\.\d+)?\]"""), " ")
            .take(MAX_LYRICS_CHARS)
        return "Título: ${titulo.take(MAX_TITLE_CHARS)}\nLetra: $cleanLyrics\nJSON:"
    }

    /** Extrae el primer objeto JSON, aunque el modelo añada texto o code fences. */
    private fun parseInsight(raw: String): LlmInsight? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val json = JSONObject(raw.substring(start, end + 1))
            LlmInsight(
                mood = json.optString("mood").trim().take(40).ifBlank { "unknown" },
                theme = json.optString("theme").trim().take(60).ifBlank { "sin tema" },
                title = json.optString("title").trim().take(80).ifBlank { "Mix IA" },
                source = "llm"
            )
        } catch (e: Exception) {
            null
        }
    }

    /** Plan C: delega en el motor determinista existente (no modificado). */
    private fun deterministic(letras: String, titulo: String): LlmInsight {
        val base = DjIaEngine.analyzeLyrics(letras)
        val mood = base.mood.name.lowercase()
        val theme = base.keywords.take(3).joinToString(", ").ifBlank { "sin tema" }
        val label = DjIaEngine.detectVersion(titulo).label
        val cleanTitle = titulo.trim().take(MAX_TITLE_CHARS)
        val title = if (cleanTitle.isEmpty()) "Mix del día · $label" else "$cleanTitle · $label"
        return LlmInsight(mood, theme, title, "determinista")
    }

    private companion object {
        const val SYSTEM_PROMPT =
            "Eres un clasificador musical. Respondé SOLO JSON válido, sin explicaciones: " +
                "{\"mood\":\"feliz|triste|calmo|energico|intenso|romantico\"," +
                "\"theme\":\"2 palabras\",\"title\":\"hasta 5 palabras\"}."
        const val MAX_TOKENS = 96
        const val MAX_LYRICS_CHARS = 1200
        const val MAX_TITLE_CHARS = 120

        // 8 GB físicos: el swap NO cuenta. Umbrales conservadores para no
        // dejar al sistema sin memoria durante llama_init + KV cache.
        const val MIN_RAM_PRIMARY_BYTES = 2500L * 1024L * 1024L
        const val MIN_RAM_PLAN_B_BYTES = 1200L * 1024L * 1024L
    }
}
