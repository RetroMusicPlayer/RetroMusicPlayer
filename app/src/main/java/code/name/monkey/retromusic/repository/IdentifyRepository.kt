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
import code.name.monkey.retromusic.network.AcoustidService
import code.name.monkey.retromusic.network.HttpRateLimiter
import code.name.monkey.retromusic.network.MusicBrainzService
import code.name.monkey.retromusic.service.identify.FingerprintService
import code.name.monkey.retromusic.util.IdentifyKeyProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Resultado de identificar un archivo. Nunca expone credenciales ni la huella cruda. */
data class IdentifyResult(
    val ok: Boolean,
    val track: IdentifiedTrack? = null,
    val error: String? = null,
    val fromCache: Boolean = false
)

data class IdentifiedTrack(
    val acoustId: String?,
    val mbid: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val genre: String?,
    val year: Int?,
    val score: Float,
    val durationSeconds: Int
)

/**
 * C1 — Orquesta: huella Chromaprint local → AcoustID → (opcional) MusicBrainz.
 *
 * Decisiones de diseño:
 * - La huella se genera en el dispositivo; SOLO se envía la huella a AcoustID (nunca el audio).
 * - Credenciales inyectadas por [IdentifyKeyProvider]; jamás se loguean ni se tuestean en el APK.
 * - Si falla la librería nativa, se devuelve un error accionable (no crashea) para activar
 *   el Plan B/C documentado en `docs/PLAN_BC_FUNCIONES_DIFICILES.md`.
 * - Caché en memoria por ruta+lastModified. La caché persistente (Room) entra con el núcleo DJ IA.
 */
class IdentifyRepository(
    private val acoustid: AcoustidService,
    private val musicBrainz: MusicBrainzService,
    private val keys: IdentifyKeyProvider
) {
    private val cache = LruCache<String, IdentifyResult>(32)

    suspend fun identify(file: File): IdentifyResult = withContext(Dispatchers.IO) {
        val cacheKey = "${file.absolutePath}:${file.lastModified()}"
        cache.get(cacheKey)?.let { return@withContext it.copy(fromCache = true) }

        if (!keys.hasAppKey()) {
            val r = IdentifyResult(
                ok = false,
                error = "Falta la key de AcoustID. Configurala en Preferencias → DJ IA."
            )
            cache.put(cacheKey, r)
            return@withContext r
        }

        val fingerprint = FingerprintService.generateFingerprint(file)
            ?: return@withContext IdentifyResult(
                ok = false,
                error = "No se pudo generar la huella (librería nativa no disponible o archivo ilegible)."
            )
        val (duration, fp) = fingerprint

        val response = try {
            // I4: AcoustID recomienda no superar ~3 req/s. El limitador encadena las
            // llamadas y absorbe 429/503 con backoff; si se agotan los intentos devuelve null.
            HttpRateLimiter.withRetryOnRateLimit {
                HttpRateLimiter.acquire(
                    HttpRateLimiter.ACOUSTID,
                    HttpRateLimiter.ACOUSTID_INTERVAL_MS
                )
                acoustid.lookupPost(
                    client = keys.appKey,
                    fingerprint = fp,
                    duration = duration,
                    user = keys.userKey.ifBlank { null },
                    appKey = keys.appKey,
                    userKey = keys.userKey.ifBlank { null }
                )
            } ?: return@withContext IdentifyResult(
                ok = false,
                error = "AcoustID está limitando pedidos; probá de nuevo en unos segundos."
            )
        } catch (e: Exception) {
            // No logueamos la excepción: podría incluir la URL con la huella.
            return@withContext IdentifyResult(
                ok = false,
                error = "AcoustID no respondió (${e.javaClass.simpleName})."
            )
        }

        if (!response.status.equals("ok", ignoreCase = true)) {
            return@withContext IdentifyResult(
                ok = false,
                error = "AcoustID: ${response.error?.message ?: "error ${response.error?.code ?: "desconocido"}"}"
            )
        }

        val bestResult = response.results?.maxByOrNull { it.score ?: 0.0 }
        val bestRecording = bestResult?.recordings?.maxByOrNull { it.sources ?: 0 }
        if (bestRecording?.id.isNullOrBlank()) {
            return@withContext IdentifyResult(ok = false, error = "Sin coincidencias en AcoustID.")
        }

        val mbid = bestRecording!!.id!!
        val enriched = try {
            // I4: MusicBrainz exige ~1 req/s; comparte cupo con MetadataRepository.
            HttpRateLimiter.withRetryOnRateLimit {
                HttpRateLimiter.acquire(
                    HttpRateLimiter.MUSICBRAINZ,
                    HttpRateLimiter.MUSICBRAINZ_INTERVAL_MS
                )
                musicBrainz.getRecording(mbid)
            }
        } catch (e: Exception) {
            null // El enriquecimiento es best-effort; AcoustID ya nos dio título/artista/álbum.
        }

        val genre = enriched?.genres
            ?.filter { !it.name.isNullOrBlank() }
            ?.maxByOrNull { it.count ?: 0 }
            ?.name
        val year = enriched?.firstReleaseDate?.take(4)?.toIntOrNull()

        val track = IdentifiedTrack(
            acoustId = bestResult?.id,
            mbid = mbid,
            title = enriched?.title?.takeIf { it.isNotBlank() } ?: bestRecording.title,
            artist = enriched?.artistCredit?.firstOrNull()?.let {
                it.name ?: it.artist?.name
            }?.takeIf { it.isNotBlank() }
                ?: bestRecording.artists?.firstOrNull()?.name,
            album = bestRecording.releaseGroups?.firstOrNull()?.title
                ?: enriched?.releases?.firstOrNull()?.title,
            genre = genre,
            year = year,
            score = ((bestResult?.score ?: 0.0) * 100).toFloat(),
            durationSeconds = duration
        )
        val result = IdentifyResult(ok = true, track = track)
        cache.put(cacheKey, result)
        result
    }

    fun clearCache() = cache.evictAll()
}
