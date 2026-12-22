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
package code.name.monkey.retromusic.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * I4 — Limitador de velocidad y reintentos para las APIs de metadatos.
 *
 * Sin esto, editar una carpeta grande nos banshea: MusicBrainz pide ~1 req/s y
 * LRCLIB unos 45 req/min, y ambos devuelven 429/503 (a veces con `Retry-After`)
 * cuando los superás. Acá se centraliza la cortesía para que ningún llamador
 * tenga que recordarla.
 *
 * Dos piezas:
 *  - [acquire]: espera el intervalo mínimo entre llamadas de una misma clave
 *    (serializada con un mutex por clave, así sirve a varias corutinas).
 *  - [withRetryOnRateLimit]: reintenta con backoff exponencial y jitter cuando
 *    la API pide tolerancia, respetando `Retry-After` si viene.
 *
 * No loguea URLs ni respuestas: pueden traer datos del usuario.
 */
object HttpRateLimiter {

    /** Claves de los servicios externos, con su intervalo mínimo entre llamadas. */
    const val MUSICBRAINZ = "musicbrainz"
    const val LRCLIB = "lrclib"
    const val COVER_ART = "coverart"
    const val ACOUSTID = "acoustid"

    /** MusicBrainz: 1 req/s es su guía oficial. */
    const val MUSICBRAINZ_INTERVAL_MS = 1100L

    /** LRCLIB: ~45 req/min ≈ 1333 ms; usamos un margen. */
    const val LRCLIB_INTERVAL_MS = 1500L

    /** Cover Art Archive / Deezer / iTunes: más tolerantes, pero no los inundamos. */
    const val COVER_ART_INTERVAL_MS = 700L

    /** AcoustID: recomienda ≤3 req/s; 400 ms entre llamadas deja margen. */
    const val ACOUSTID_INTERVAL_MS = 500L

    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val lastCallAt = ConcurrentHashMap<String, Long>()

    /**
     * Espera lo necesario para que entre dos llamadas de [key] pasen al menos
     * [minIntervalMs]. La primera llamada no espera.
     */
    suspend fun acquire(key: String, minIntervalMs: Long) {
        val mutex = mutexes.getOrPut(key) { Mutex() }
        mutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - (lastCallAt[key] ?: 0L)
            val waitMs = minIntervalMs - elapsed
            if (waitMs > 0) delay(waitMs)
            lastCallAt[key] = System.currentTimeMillis()
        }
    }

    /**
     * Ejecuta [block] reintentando solo cuando el rechazo fue por saturación.
     *
     * Devuelve `null` si se agotaron los intentos o el error no es de rate limit:
     * así el llamador degrada sin tener que distinguir casos (nunca lanza).
     */
    suspend fun <T> withRetryOnRateLimit(
        maxAttempts: Int = 3,
        baseDelayMs: Long = 1500L,
        block: suspend () -> T
    ): T? {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: HttpException) {
                attempt++
                if (!isRateLimited(e.code()) || attempt >= maxAttempts) return null
                val retryAfterMs = retryAfterMillis(e)
                val backoff = if (retryAfterMs > 0) {
                    retryAfterMs
                } else {
                    // Backoff exponencial: 1.5s, 3s, 6s…
                    baseDelayMs * (1L shl (attempt - 1))
                }
                // Jitter para que varios llamadores no reintenten en el mismo milisegundo.
                delay(backoff + Random.nextLong(0L, 400L))
            }
        }
    }

    /** Códigos que indican "esperá un poco", no "tu pedido está mal". */
    private fun isRateLimited(code: Int): Boolean =
        code == 429 || code == 503 || code == 502 || code == 408

    /**
     * Lee `Retry-After` en segundos. Si viene como fecha HTTP o no viene, devuelve 0
     * y que se aplique el backoff exponencial.
     */
    private fun retryAfterMillis(e: HttpException): Long = try {
        e.response()
            ?.headers()
            ?.get("Retry-After")
            ?.trim()
            ?.toLongOrNull()
            ?.let { it * 1000L }
            ?: 0L
    } catch (e: Exception) {
        0L
    }
}