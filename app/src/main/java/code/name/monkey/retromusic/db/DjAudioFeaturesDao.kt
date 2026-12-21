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
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** DJ IA (fase 0): acceso a features locales por canción. */
@Dao
interface DjAudioFeaturesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(feature: DjAudioFeaturesEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(features: List<DjAudioFeaturesEntity>)

    @Query("SELECT * FROM dj_audio_features WHERE song_id = :songId LIMIT 1")
    suspend fun getForSong(songId: Long): DjAudioFeaturesEntity?

    @Query("SELECT * FROM dj_audio_features ORDER BY energy DESC")
    fun observeAllByEnergy(): Flow<List<DjAudioFeaturesEntity>>

    @Query("SELECT * FROM dj_audio_features WHERE energy BETWEEN :minEnergy AND :maxEnergy ORDER BY energy DESC")
    suspend fun byEnergyRange(minEnergy: Float, maxEnergy: Float): List<DjAudioFeaturesEntity>

    @Query("SELECT * FROM dj_audio_features WHERE mood = :mood")
    suspend fun byMood(mood: String): List<DjAudioFeaturesEntity>

    @Query("SELECT COUNT(*) FROM dj_audio_features")
    suspend fun count(): Int

    @Query("DELETE FROM dj_audio_features")
    suspend fun clear()
}
