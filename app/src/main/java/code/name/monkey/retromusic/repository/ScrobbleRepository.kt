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
 * Reglas de scrobbling para servicios externos (ListenBrainz / Last.fm).
 *
 * Reglas de privacidad:
 * - Nunca scrobblear eventos con [PlayEventEntity.inVault] = true salvo opt-in explícito.
 * - Idempotencia por (songId, startedAt).
 * - Reintentos con backoff exponencial.
 *
 * La implementación real del envío y la cola offline vive en [ScrobbleDispatcher] (E2/E3/E4):
 * este repositorio aporta ÚNICAMENTE el filtro [shouldScrobble], que es la fuente de verdad
 * de "qué evento califica" (baúl incluido). El envío real usa
 * [code.name.monkey.retromusic.network.ListenBrainzService] y
 * [code.name.monkey.retromusic.network.LastFmScrobbleService].
 */
class ScrobbleRepository {

    /**
     * Devuelve true si el evento califica para scrobblearse.
     *
     * Regla del repo (más laxa que la guía oficial de Last.fm —">30 s Y (≥50% o ≥4 min)"—,
     * más cercana a la de ListenBrainz —"mitad de la pista o 4 min, lo primero"—): excluye
     * eventos muy cortos (< 30 s y < 50% de la duración) y el baúl sin opt-in. Los servicios
     * toleran la laxitud: filtran metadata, no duración de reproducción.
     */
    suspend fun shouldScrobble(event: PlayEventEntity, optInVault: Boolean): Boolean {
        if (event.inVault && !optInVault) return false
        if (event.msPlayed < 30_000L && event.msPlayed < event.durationMs * 0.5) return false
        return true
    }

    /**
     * @deprecated Placeholder previo a E2/E3. El envío real lo orquesta [ScrobbleDispatcher]
     * (cola offline + ListenBrainz + Last.fm). Se mantiene para no romper llamados antiguos;
     * delega siempre a true sin efecto secundario.
     */
    @Deprecated("Usar ScrobbleDispatcher.onTrackFinished/ingestPendingEvents (E2/E3/E4).")
    suspend fun submit(event: PlayEventEntity): Boolean {
        // Placeholder: retorna true si se "enviaría".
        return true
    }
}
