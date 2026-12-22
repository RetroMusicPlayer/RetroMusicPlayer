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

/**
 * Catálogo del Pack DJ-LLM (Plan A / Plan B).
 *
 * IMPORTANTE: el APK NO incluye pesos. El usuario descarga un GGUF a
 * `context.filesDir/models/` desde Preferencias / DJ IA. Todas las URLs,
 * tamaños y hashes de abajo se verificaron el 21-12-2026 con `curl`:
 *  - `resolve/main/...` responde 302 -> 206 (Stable).
 *  - El tamaño coincide con `X-Linked-Size` y el sha256 con `X-Linked-ETag`,
 *    que a su vez coincide con el campo `lfs.oid` del árbol de HuggingFace:
 *    https://huggingface.co/api/models/<repo>/tree/main?recursive=true (HTTP 200).
 *  - El oficial de Gemma 3 1B está gated (HTTP 401); se usa el espejo público
 *    de bartowski (HTTP 200), sin tokens ni credenciales.
 *
 * Las URLs de checksum son documentales: la app valida SIEMPRE el sha256
 * contra la constante local, no contra una descarga adicional (offline-first).
 */
object LlmPackConfig {

    private const val HF = "https://huggingface.co"

    /** Subdirectorio dentro de `filesDir` donde se guardan los GGUF. */
    const val MODEL_DIR = "models"

    /** Plan A: Qwen2.5-1.5B-Instruct GGUF Q4_K_M (~1,04 GiB). */
    const val PRIMARY_FILE = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
    const val PRIMARY_URL =
        "$HF/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/$PRIMARY_FILE"
    const val PRIMARY_SIZE = 1_117_320_736L
    const val PRIMARY_SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
    const val PRIMARY_CHECKSUM_URL =
        "$HF/api/models/Qwen/Qwen2.5-1.5B-Instruct-GGUF/tree/main?recursive=true"

    /** Alternativa al Plan A: Gemma 3 1B-it GGUF Q4_K_M (~769 MiB). */
    const val GEMMA_FILE = "google_gemma-3-1b-it-Q4_K_M.gguf"
    const val GEMMA_URL =
        "$HF/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/$GEMMA_FILE"
    const val GEMMA_SIZE = 806_058_496L
    // X-Linked-ETag del resolve verificado (sha256 del LFS). El repo oficial está gated.
    const val GEMMA_SHA256 = "12bf0fff8815d5f73a3c9b586bd8fee8e7b248c935de70dec367679873d0f29d"
    const val GEMMA_CHECKSUM_URL = GEMMA_URL

    /** Plan B: Qwen2.5-0.5B-Instruct GGUF Q4_K_M (~468 MiB), prompts ultracortos. */
    const val FALLBACK_FILE = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
    const val FALLBACK_URL =
        "$HF/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/$FALLBACK_FILE"
    const val FALLBACK_SIZE = 491_400_032L
    const val FALLBACK_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
    const val FALLBACK_CHECKSUM_URL =
        "$HF/api/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF/tree/main?recursive=true"

    /** Orden de preferencia al buscar un pack ya instalado. */
    val PACK_FILES: List<String> = listOf(PRIMARY_FILE, GEMMA_FILE, FALLBACK_FILE)
}
