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
package code.name.monkey.retromusic.repository

import android.util.LruCache
import code.name.monkey.retromusic.network.CoverArtService
import code.name.monkey.retromusic.network.HttpRateLimiter
import code.name.monkey.retromusic.network.LrclibService
import code.name.monkey.retromusic.network.LrclibTrack
import code.name.monkey.retromusic.network.MbRecording
import code.name.monkey.retromusic.network.MbSearchRecord
import code.name.monkey.retromusic.network.MusicBrainzSearchService
import code.name.monkey.retromusic.network.MusicBrainzService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Metadatos online de una pista. `null` en un campo significa «no disponible», nunca «falló». */
data class TrackMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val year: Int?,
    val genre: String?,
    val mbid: String?,
    val coverUrl: String?,
    val lyrics: String?,
    val syncedLyrics: String?,
    val wordSynced: Boolean,
    val source: String
)

/**
 * A4/B3/A5 — Orquesta búsqueda textual (MusicBrainz), letras (LRCLIB) y portadas
 * (CAA → Deezer → iTunes) para el reproductor local.
 *
 * Reglas:
 * - Todo se ejecuta en [Dispatchers.IO] y nunca lanza excepciones hacia la UI: error = null.
 * - I4 activo: cada llamada externa pasa por [HttpRateLimiter], que espera el intervalo
 *   mínimo por servicio (MusicBrainz ~1 req/s, LRCLIB ~45/min) y reintenta con backoff
 *   exponencial + jitter cuando la API pide tolerancia (429/503/502/408), respetando
 *   `Retry-After`. Si tras los intentos sigue mal, devolvemos null y la UI degrada.
 * - Caché en memoria LRU de 32 entradas: la caché persistente (Room) entra con el núcleo DJ IA.
 * - Las claves se normalizan (lowercase + trim, sin acentos) para no duplicar por mayúsculas.
 */
class MetadataRepository(
    private val mb: MusicBrainzService,
    private val lrclib: LrclibService,
    private val covers: CoverArtService,
    // Parámetro opcional para poder inyectar un mock en tests; por defecto crea su propio cliente.
    private val mbSearch: MusicBrainzSearchService = MusicBrainzSearchService()
) {
    private val metadataCache = LruCache<String, TrackMetadata>(32)
    private val lyricsCache = LruCache<String, String>(32)
    // La letra y su flag van en cachés separadas para respetar el contrato LruCache<String, String>.
    private val wordSyncCache = LruCache<String, Boolean>(32)

    /**
     * B3 — Busca una pista por título/artista en MusicBrainz y la enriquece por MBID.
     * No consulta letras: esas se piden con [fetchLyrics] para no duplicar tráfico.
     */
    suspend fun searchByText(
        title: String,
        artist: String,
        durationSeconds: Int? = null
    ): TrackMetadata? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val key = cacheKey(title, artist, null, durationSeconds)
        metadataCache.get(key)?.let { return@withContext it }

        try {
            // limit=5 (el default del servicio es 1) para poder elegir por scoring.
            // I4: cada llamada pasa por el limitador (MusicBrainz pide ~1 req/s).
            val response = HttpRateLimiter.withRetryOnRateLimit {
                HttpRateLimiter.acquire(
                    HttpRateLimiter.MUSICBRAINZ,
                    HttpRateLimiter.MUSICBRAINZ_INTERVAL_MS
                )
                mbSearch.searchRecordings(buildMbQuery(title, artist), limit = 5)
            } ?: return@withContext null
            val candidates = response.results.orEmpty()
            val best = candidates.maxByOrNull { scoreMb(it, title, artist, durationSeconds) }
                ?: return@withContext null
            if (best.id.isNullOrBlank()) return@withContext null
            if (scoreMb(best, title, artist, durationSeconds) <= 0.5) return@withContext null

            // Enriquecimiento best-effort: si falla (o nos bannean), nos quedamos con
            // lo que dio la búsqueda. El 429 ya lo absorbe el limitador devolviendo null.
            val enriched: MbRecording? = try {
                HttpRateLimiter.withRetryOnRateLimit {
                    HttpRateLimiter.acquire(
                        HttpRateLimiter.MUSICBRAINZ,
                        HttpRateLimiter.MUSICBRAINZ_INTERVAL_MS
                    )
                    mb.getRecording(best.id!!)
                }
            } catch (e: Exception) {
                null
            }

            val artistName = enriched?.artistCredit?.firstOrNull()?.let {
                it.name ?: it.artist?.name
            }?.takeIf { it.isNotBlank() }
                ?: best.artistCredit?.firstOrNull()?.let { it.name ?: it.artist?.name }
                ?: artist.takeIf { it.isNotBlank() }

            val release = enriched?.releases?.firstOrNull()
            val genre = enriched?.genres
                ?.filter { !it.name.isNullOrBlank() }
                ?.maxByOrNull { it.count ?: 0 }
                ?.name
            val year = enriched?.firstReleaseDate?.take(4)?.toIntOrNull()
                ?: release?.date?.take(4)?.toIntOrNull()

            val coverUrl = try {
                HttpRateLimiter.withRetryOnRateLimit {
                    HttpRateLimiter.acquire(
                        HttpRateLimiter.COVER_ART,
                        HttpRateLimiter.COVER_ART_INTERVAL_MS
                    )
                    covers.fetchBestCover(
                        mbid = best.id,
                        title = enriched?.title?.takeIf { it.isNotBlank() } ?: best.title ?: title,
                        artist = artistName
                    )
                }
            } catch (e: Exception) {
                null
            }

            val metadata = TrackMetadata(
                title = enriched?.title?.takeIf { it.isNotBlank() } ?: best.title ?: title,
                artist = artistName,
                album = release?.title?.takeIf { it.isNotBlank() }
                    ?: best.releases?.firstOrNull()?.title,
                year = year,
                genre = genre,
                mbid = best.id,
                coverUrl = coverUrl,
                lyrics = null,
                syncedLyrics = null,
                wordSynced = false,
                source = "MusicBrainz"
            )
            metadataCache.put(key, metadata)
            metadata
        } catch (e: HttpException) {
            // Otros errores HTTP: el limitador ya intentó los rate-limit; acá sólo degradamos.
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * A4 — Obtiene letra de LRCLIB. Devuelve `Pair(letra, wordSynced)`.
     * Prefiere la sincronizada (LRC); si no hay, usa la plana. Instrumentales → `[Instrumental]`.
     */
    suspend fun fetchLyrics(
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int?
    ): Pair<String, Boolean>? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val key = cacheKey(title, artist, album, durationSeconds)
        lyricsCache.get(key)?.let { text ->
            return@withContext text to (wordSyncCache.get(key) == true)
        }

        try {
            // LRCLIB valida duration en 1..3600; fuera de rango devuelve 400.
            val lrclibDuration = durationSeconds?.takeIf { it in 1..3600 }
            var track: LrclibTrack? = if (artist.isBlank()) {
                null // `/api/get` exige artist_name; se intenta sólo la búsqueda por título.
            } else {
                // I4: el 429/503 lo reintenta el limitador; el 404 (no existe) cae al search.
                try {
                    HttpRateLimiter.withRetryOnRateLimit {
                        HttpRateLimiter.acquire(
                            HttpRateLimiter.LRCLIB,
                            HttpRateLimiter.LRCLIB_INTERVAL_MS
                        )
                        lrclib.get(
                            artistName = artist,
                            trackName = title,
                            albumName = album?.takeIf { it.isNotBlank() },
                            duration = lrclibDuration
                        )
                    }
                } catch (e: Exception) {
                    null
                }
            }

            if (track == null) {
                val results = try {
                    HttpRateLimiter.withRetryOnRateLimit {
                        HttpRateLimiter.acquire(
                            HttpRateLimiter.LRCLIB,
                            HttpRateLimiter.LRCLIB_INTERVAL_MS
                        )
                        lrclib.search("$title $artist".trim())
                    } ?: emptyList()
                } catch (e: Exception) {
                    emptyList()
                }
                track = results.maxByOrNull { scoreLrclib(it, title, artist, lrclibDuration) }
            }

            val found = track ?: return@withContext null
            // `hasWordSync` es la señal oficial; el YAML se usa sólo como fallback.
            val wordSynced = found.hasWordSync || isWordSynced(found.lyricsfile)
            val lyrics = if (found.instrumental) {
                "[Instrumental]"
            } else {
                found.syncedLyrics?.takeIf { it.isNotBlank() }
                    ?: found.plainLyrics?.takeIf { it.isNotBlank() }
                    ?: return@withContext null
            }

            lyricsCache.put(key, lyrics)
            wordSyncCache.put(key, wordSynced)
            lyrics to wordSynced
        } catch (e: HttpException) {
            // Otros errores HTTP: se documenta arriba; el limitador ya cubre los rate-limit.
            null
        } catch (e: Exception) {
            null
        }
    }

    /** Libera las tres cachés (útil al cambiar de biblioteca o cerrar sesión). */
    fun clearCache() {
        metadataCache.evictAll()
        lyricsCache.evictAll()
        wordSyncCache.evictAll()
    }

    private fun cacheKey(title: String, artist: String, album: String?, duration: Int?): String =
        normalize("$title|$artist|$album|${duration ?: ""}")

    /** Normaliza para comparar: lowercase + trim + sin acentos (tildes no cambian la identidad). */
    private fun normalize(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
    }

    /** Consulta Lucene segura: escapa comillas y barras para no romper el query de MusicBrainz. */
    private fun buildMbQuery(title: String, artist: String): String {
        fun escape(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return buildString {
            append("recording:\"").append(escape(title.trim())).append('"')
            if (artist.isNotBlank()) {
                append(" AND artist:\"").append(escape(artist.trim())).append('"')
            }
        }
    }

    /** Scoring: título exacto > título parcial, artista exacto > artista parcial, duración cercana. */
    private fun scoreMb(record: MbSearchRecord, title: String, artist: String, duration: Int?): Double {
        val wantedTitle = normalize(title)
        val gotTitle = normalize(record.title)
        val wantedArtist = normalize(artist)
        val gotArtist = normalize(record.artistCredit?.firstOrNull()?.let { it.name ?: it.artist?.name })
        var score = when {
            wantedTitle.isNotBlank() && gotTitle == wantedTitle -> 3.0
            wantedTitle.isNotBlank() && (gotTitle.contains(wantedTitle) || wantedTitle.contains(gotTitle)) -> 1.5
            else -> 0.0
        }
        score += when {
            wantedArtist.isNotBlank() && gotArtist == wantedArtist -> 2.0
            wantedArtist.isNotBlank() && (gotArtist.contains(wantedArtist) || wantedArtist.contains(gotArtist)) -> 1.0
            else -> 0.0
        }
        // score de MB viene en 0..100; lo mapeamos a 0..2 para que no domine el resultado.
        score += (record.score ?: 0) / 50.0
        if (duration != null && record.length != null && record.length > 0) {
            val diff = abs(record.length / 1000 - duration)
            score += when {
                diff <= 2 -> 2.0
                diff <= 10 -> 0.5
                else -> -1.0
            }
        }
        return score
    }

    private fun scoreLrclib(track: LrclibTrack, title: String, artist: String, duration: Int?): Double {
        val wantedTitle = normalize(title)
        val gotTitle = normalize(track.trackName ?: track.name)
        val wantedArtist = normalize(artist)
        val gotArtist = normalize(track.artistName)
        var score = when {
            wantedTitle.isNotBlank() && gotTitle == wantedTitle -> 3.0
            wantedTitle.isNotBlank() && (gotTitle.contains(wantedTitle) || wantedTitle.contains(gotTitle)) -> 1.5
            else -> 0.0
        }
        score += when {
            wantedArtist.isNotBlank() && gotArtist == wantedArtist -> 2.0
            wantedArtist.isNotBlank() && (gotArtist.contains(wantedArtist) || wantedArtist.contains(gotArtist)) -> 1.0
            else -> 0.0
        }
        if (duration != null && track.duration != null) {
            val diff = abs(track.duration - duration)
            score += when {
                diff <= 2.0 -> 1.0
                diff <= 10.0 -> 0.3
                else -> -0.5
            }
        }
        return score
    }

    /**
     * Heurística sobre el YAML de `lyricsfile`: la clave `words:` o una secuencia con
     * pares `t:`/`w:` indica timing palabra por palabra (no sólo líneas LRC).
     */
    private fun isWordSynced(yaml: String?): Boolean {
        if (yaml.isNullOrBlank()) return false
        val lower = yaml.lowercase(Locale.ROOT)
        return lower.contains("word") || lower.contains("syllable") ||
            (lower.contains("w:") && lower.contains("t:"))
    }
}
