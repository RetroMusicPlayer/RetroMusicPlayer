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
package code.name.monkey.retromusic.service

import code.name.monkey.retromusic.db.PlayEventDao
import code.name.monkey.retromusic.db.PlayEventEntity
import code.name.monkey.retromusic.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Registra eventos de reproducción en `play_events` para estadísticas offline tipo Wrapped.
 *
 * Un evento se abre al iniciar una pista y se cierra al pausar, cambiar de pista o terminar.
 * Si se abre una pista nueva mientras otra está abierta, la anterior se cierra como `skipped`
 * (cambio antes de completar).
 *
 * [inVault] y [source] provienen de [PlaybackOrigin]; este recorder nunca los infiere del path.
 */
class PlayEventRecorder(
    private val dao: PlayEventDao,
    private val origin: PlaybackOrigin
) {
    /** Origen de reproducción actual (mutable para cambiar entre cola normal y baúl). */
    var currentOrigin: PlaybackOrigin = origin

    /** Último evento abierto (pista sonando ahora) o null si no hay reproducción activa. */
    @Volatile
    private var current: PlayEventEntity? = null

    /** Marca de apertura del evento actual (epoch ms). */
    @Volatile
    private var openedAt: Long = 0L

    /** Abre (o abre tras cerrar la anterior) el evento de una pista. Llama al iniciar cada pista. */
    suspend fun trackStarted(song: Song) {
        val startedAt = System.currentTimeMillis()
        val source = currentOrigin.currentSource
        val inVault = currentOrigin.isCurrentInVault

        // Si hay una pista previa abierta (cambio de pista), ciérrala como skipped.
        val previous = current
        current = null
        openedAt = 0L
        if (previous != null) {
            val skipped = true
            val finished = previous.copy(
                endedAt = startedAt,
                msPlayed = 0L, // no se conoce el progreso real del cambio; se marca skipped
                completed = false,
                skipped = skipped,
                source = source
            )
            dao.insert(finished)
        }

        current = PlayEventEntity(
            songId = song.id,
            title = song.title,
            artist = song.artistName,
            album = song.albumName,
            genre = "",
            startedAt = startedAt,
            source = source,
            inVault = inVault
        )
        openedAt = startedAt
    }

    /** Cierra el evento actual por pausa. Llama cuando la reproducción se detiene voluntariamente. */
    suspend fun trackPaused(msPlayed: Long) {
        val event = current ?: return
        val endedAt = System.currentTimeMillis()
        val finished = event.copy(
            endedAt = endedAt,
            msPlayed = msPlayed.coerceAtLeast(0),
            completed = false,
            skipped = false
        )
        dao.insert(finished)
        current = null
        openedAt = 0L
    }

    /** Cierra el evento actual como completado (fin natural de pista). */
    suspend fun trackCompleted(msPlayed: Long) {
        val event = current ?: return
        val endedAt = System.currentTimeMillis()
        val duration = event.durationMs.coerceAtLeast(msPlayed)
        val completed = msPlayed >= duration * 0.9 || msPlayed >= 30_000L
        val finished = event.copy(
            endedAt = endedAt,
            msPlayed = msPlayed.coerceAtLeast(0),
            durationMs = duration,
            completed = completed,
            skipped = false
        )
        dao.insert(finished)
        current = null
        openedAt = 0L
    }

    /** Devuelve true si hay un evento abierto (pista sonando ahora). */
    fun hasCurrent(): Boolean = current != null

    companion object {
        const val SOURCE_QUEUE = PlayEventEntity.SOURCE_QUEUE
        const val SOURCE_VAULT = PlayEventEntity.SOURCE_VAULT
    }
}
