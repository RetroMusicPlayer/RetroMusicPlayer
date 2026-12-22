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
package code.name.monkey.retromusic.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO for [PlayEventEntity].
 *
 * Every query that returns user-visible data requires the caller to pass [includeVault].
 * The public statistics view is the default (false); the private view (true) is only
 * reachable after the explicit three-tap gesture.
 */
@Dao
interface PlayEventDao {

    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    @Query(
        """
        SELECT * FROM play_events
        WHERE started_at >= :from AND started_at < :to
          AND (in_vault = 0 OR :includeVault = 1)
        ORDER BY started_at DESC
        """
    )
    suspend fun getEvents(from: Long, to: Long, includeVault: Boolean): List<PlayEventEntity>

    @Query(
        """
        SELECT * FROM play_events
        WHERE started_at >= :from AND started_at < :to
          AND (in_vault = 0 OR :includeVault = 1)
        ORDER BY started_at DESC
        """
    )
    fun observeEvents(from: Long, to: Long, includeVault: Boolean): Flow<List<PlayEventEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM play_events
        WHERE started_at >= :from AND started_at < :to
          AND (in_vault = 0 OR :includeVault = 1)
        """
    )
    suspend fun countEvents(from: Long, to: Long, includeVault: Boolean): Int

    /**
     * D2 — Agregado bruto por género para la tarjeta «Top géneros».
     *
     * Agrupa en SQLite (barato) y devuelve una fila por género tal cual quedó
     * grabado (solo recortado). El merge entre variantes que difieren sólo por
     * mayúsculas/espacios lo hace [code.name.monkey.retromusic.repository.StatsRepository],
     * que conoce el nombre de display final. Respeta `includeVault` igual que el
     * resto de consultas: en modo público las filas del baúl no salen de la DB.
     *
     * No toca el esquema: sólo lee `play_events` (columnas ya existentes).
     */
    @Query(
        """
        SELECT TRIM(genre) AS genre, COUNT(*) AS plays, SUM(ms_played) AS msPlayed
        FROM play_events
        WHERE started_at >= :from AND started_at < :to
          AND (in_vault = 0 OR :includeVault = 1)
          AND genre IS NOT NULL AND TRIM(genre) != ''
        GROUP BY TRIM(genre)
        ORDER BY plays DESC, genre ASC
        """
    )
    suspend fun genreAggregate(
        from: Long,
        to: Long,
        includeVault: Boolean
    ): List<GenreAggRow>

    @Query("SELECT MIN(started_at) FROM play_events")
    suspend fun firstEventAt(): Long?

    @Query("DELETE FROM play_events")
    suspend fun clearAll()
}

/**
 * Proyección Room de [PlayEventDao.genreAggregate]: una fila por género.
 *
 * No es una entidad: es el resultado del agregado (géneros distintos del período,
 * con sus reproducciones y minutos). Vive acá porque es parte del contrato del DAO.
 */
data class GenreAggRow(
    val genre: String,
    val plays: Int,
    val msPlayed: Long
)
