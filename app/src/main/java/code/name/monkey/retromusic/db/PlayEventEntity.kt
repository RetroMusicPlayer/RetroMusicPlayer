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

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One row per meaningful playback (see research/wrapped-scrobbler.md).
 *
 * Snapshot fields (title/artist/album/genre) are stored at playback time so historical
 * statistics stay stable even if the user later edits the file tags.
 *
 * [inVault] must always be propagated from the playback origin. It is NEVER inferred
 * from the file path or from the vault storage state at query time.
 */
@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["started_at"]),
        Index(value = ["song_id"]),
        Index(value = ["in_vault", "started_at"])
    ]
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "song_id")
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String = "",
    @ColumnInfo(name = "started_at")
    val startedAt: Long,
    @ColumnInfo(name = "ended_at")
    val endedAt: Long = 0L,
    @ColumnInfo(name = "ms_played")
    val msPlayed: Long = 0L,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val skipped: Boolean = false,
    @ColumnInfo(name = "in_vault")
    val inVault: Boolean = false,
    val source: String = SOURCE_QUEUE
) {
    companion object {
        const val SOURCE_QUEUE = "queue"
        const val SOURCE_ALBUM = "album"
        const val SOURCE_PLAYLIST = "playlist"
        const val SOURCE_VAULT = "vault"
        const val SOURCE_SEARCH = "search"
    }
}
