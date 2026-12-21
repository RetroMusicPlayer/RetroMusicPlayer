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

import code.name.monkey.retromusic.db.PlayEventEntity
import kotlinx.coroutines.flow.Flow

/**
 * Cola de scrobbling offline para servicios externos (ListenBrainz / Last.fm).
 *
 * Reglas de privacidad:
 * - Nunca scrobblear eventos con [PlayEventEntity.inVault] = true salvo opt-in explícito.
 * - Idempotencia por (songId, startedAt).
 * - Reintentos con backoff exponencial (WorkManager en fase posterior).
 */
class ScrobbleRepository {

    suspend fun shouldScrobble(event: PlayEventEntity, optInVault: Boolean): Boolean {
        if (event.inVault && !optInVault) return false
        if (event.msPlayed < 30_000L && event.msPlayed < event.durationMs * 0.5) return false
        return true
    }

    /** Simula envío; en fase posterior se conecta a ListenBrainz/Last.fm. */
    suspend fun submit(event: PlayEventEntity): Boolean {
        // Placeholder: retorna true si se "enviaría".
        return true
    }
}
