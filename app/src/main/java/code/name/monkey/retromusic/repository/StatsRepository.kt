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

import code.name.monkey.retromusic.db.GenreAggRow
import code.name.monkey.retromusic.db.PlayEventDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Repositorio de estadísticas offline tipo Wrapped.
 *
 * Toda consulta acepta [includeVault] y filtra `play_events` en consecuencia:
 * - Vista pública por defecto: `includeVault = false` (solo eventos fuera del baúl).
 * - Vista privada (tres toques): `includeVault = true` (incluye eventos del baúl).
 *
 * Los métodos devuelven `Flow` para observar cambios en tiempo real, y versiones `suspend`
 * para cálculos puntuales.
 */
class StatsRepository(private val playEventDao: PlayEventDao) {

    companion object {
        const val MIN_PLAYED_MS = 30_000L
        const val COMPLETED_RATIO = 0.9f
    }

    // ── conteos totales ──────────────────────────────────────────────────────

    suspend fun countEvents(fromMs: Long, toMs: Long, includeVault: Boolean): Long =
        playEventDao.countEvents(fromMs, toMs, includeVault).toLong()

    // ── minutos totales reproducidos ─────────────────────────────────────────

    suspend fun totalMinutes(fromMs: Long, toMs: Long, includeVault: Boolean): Long {
        val rows = playEventDao.getEvents(fromMs, toMs, includeVault)
        return rows.sumOf { it.msPlayed } / (60_000L)
    }

    // ── canciones distintas ─────────────────────────────────────────────────

    suspend fun distinctSongs(fromMs: Long, toMs: Long, includeVault: Boolean): Int =
        playEventDao.getEvents(fromMs, toMs, includeVault)
            .groupBy { it.songId }
            .size

    // ── artistas distintos ──────────────────────────────────────────────────

    suspend fun distinctArtists(fromMs: Long, toMs: Long, includeVault: Boolean): Int =
        playEventDao.getEvents(fromMs, toMs, includeVault)
            .groupBy { it.artist }
            .size

    // ── top géneros (D2) ────────────────────────────────────────────────────

    /**
     * Top géneros del período, ordenados por reproducciones descendente.
     *
     * El agregado bruto lo hace SQLite con [code.name.monkey.retromusic.db.PlayEventDao.genreAggregate]
     * (barato, una fila por género). Acá se unifican variantes que difieren solo por
     * mayúsculas/espacios (p. ej. "Rock" y "rock") y se respetan `includeVault`:
     * en modo público nunca aparecen géneros del baúl.
     */
    suspend fun topGenres(
        fromMs: Long,
        toMs: Long,
        limit: Int,
        includeVault: Boolean
    ): List<TopGenreRow> {
        val rows = playEventDao.genreAggregate(fromMs, toMs, includeVault)
        // Fusionar variantes que difieren solo por mayúsculas y espacios laterales.
        val merged = rows.groupBy { normalizeGenre(it.genre) }
            .map { (genre, aggRows) ->
                TopGenreRow(
                    genre = genre,
                    plays = aggRows.sumOf { it.plays },
                    minutes = aggRows.sumOf { it.msPlayed } / 60_000L
                )
            }
            .sortedWith(compareByDescending<TopGenreRow> { it.plays }.thenBy { it.genre })
            .take(limit)
        return merged
    }

    /** Normaliza un nombre de género para la UI (minúsculas, espacios recortados). */
    private fun normalizeGenre(genre: String): String =
        genre.trim().lowercase()

    // ── observables ─────────────────────────────────────────────────────────

    fun observeEvents(fromMs: Long, toMs: Long, includeVault: Boolean): Flow<List<PlayEventRow>> =
        playEventDao.observeEvents(fromMs, toMs, includeVault)
            .map { events ->
                events.map { PlayEventRow.from(it) }
            }

    // ── top por campo ───────────────────────────────────────────────────────

    /** Top canciones por reproducciones (y minutos) en el rango. */
    suspend fun topSongs(
        fromMs: Long,
        toMs: Long,
        limit: Int,
        includeVault: Boolean
    ): List<TopSongRow> {
        val bySong = playEventDao.getEvents(fromMs, toMs, includeVault)
            .groupBy { it.songId }
            .map { (songId, events) ->
                val e = events.first()
                TopSongRow(
                    songId = songId,
                    title = e.title,
                    artist = e.artist,
                    album = e.album,
                    plays = events.size,
                    minutes = events.sumOf { it.msPlayed } / 60_000L
                )
            }
            .sortedByDescending { it.plays }
            .take(limit)
        return bySong
    }

    /** Top artistas por reproducciones en el rango. */
    suspend fun topArtists(
        fromMs: Long,
        toMs: Long,
        limit: Int,
        includeVault: Boolean
    ): List<TopArtistRow> {
        val byArtist = playEventDao.getEvents(fromMs, toMs, includeVault)
            .groupBy { it.artist }
            .map { (artist, events) ->
                TopArtistRow(
                    artist = artist,
                    plays = events.size,
                    minutes = events.sumOf { it.msPlayed } / 60_000L
                )
            }
            .sortedByDescending { it.plays }
            .take(limit)
        return byArtist
    }

    /** Top álbumes por reproducciones en el rango. */
    suspend fun topAlbums(
        fromMs: Long,
        toMs: Long,
        limit: Int,
        includeVault: Boolean
    ): List<TopAlbumRow> {
        val byAlbum = playEventDao.getEvents(fromMs, toMs, includeVault)
            .groupBy { it.album }
            .map { (album, events) ->
                val e = events.first()
                TopAlbumRow(
                    album = album,
                    artist = e.artist,
                    plays = events.size,
                    minutes = events.sumOf { it.msPlayed } / 60_000L
                )
            }
            .sortedByDescending { it.plays }
            .take(limit)
        return byAlbum
    }

    /**
     * Eventos crudos del rango, ya mapeados a [PlayEventRow].
     *
     * Lo usa el export CSV/JSON (D5): la UI observa con [observeEvents] y el export
     * pide una foto fija. Respeta `includeVault`, así que en modo público nunca
     * devuelve reproducciones del baúl.
     */
    suspend fun getEvents(
        fromMs: Long,
        toMs: Long,
        includeVault: Boolean
    ): List<PlayEventRow> =
        playEventDao.getEvents(fromMs, toMs, includeVault).map { PlayEventRow.from(it) }

    /** Rate de skip: fracción de eventos marcados como skipped. */
    suspend fun skipRate(fromMs: Long, toMs: Long, includeVault: Boolean): Float {
        val events = playEventDao.getEvents(fromMs, toMs, includeVault)
        return if (events.isEmpty()) 0f else events.count { it.skipped }.toFloat() / events.size
    }

    /** Días distintos con al menos un evento (para racha, cálculo simple). */
    suspend fun activeDays(fromMs: Long, toMs: Long, includeVault: Boolean): Int {
        val events = playEventDao.getEvents(fromMs, toMs, includeVault)
        return events
            .map { it.startedAt / 86_400_000L }
            .distinct()
            .size
    }
}

/** Fila ligera de evento de reproducción (para la UI, no expone la entidad Room). */
data class PlayEventRow(
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    /** Género tal cual se registró al reproducir; vacío si el tag no traía género. */
    val genre: String = "",
    val startedAt: Long,
    val msPlayed: Long,
    val completed: Boolean,
    val skipped: Boolean,
    val inVault: Boolean,
    val source: String
) {
    companion object {
        fun from(e: code.name.monkey.retromusic.db.PlayEventEntity): PlayEventRow =
            PlayEventRow(
                songId = e.songId,
                title = e.title,
                artist = e.artist,
                album = e.album,
                genre = e.genre,
                startedAt = e.startedAt,
                msPlayed = e.msPlayed,
                completed = e.completed,
                skipped = e.skipped,
                inVault = e.inVault,
                source = e.source
            )
    }
}

/** Top canción agregada. */
data class TopSongRow(
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val plays: Int,
    val minutes: Long
)

/** Top artista agregado. */
data class TopArtistRow(
    val artist: String,
    val plays: Int,
    val minutes: Long
)

/** Top álbum agregado. */
data class TopAlbumRow(
    val album: String,
    val artist: String,
    val plays: Int,
    val minutes: Long
)

/** Top género agregado (D2). */
data class TopGenreRow(
    val genre: String,
    val plays: Int,
    val minutes: Long
)
