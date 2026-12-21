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

    @Query("SELECT MIN(started_at) FROM play_events")
    suspend fun firstEventAt(): Long?

    @Query("DELETE FROM play_events")
    suspend fun clearAll()
}
