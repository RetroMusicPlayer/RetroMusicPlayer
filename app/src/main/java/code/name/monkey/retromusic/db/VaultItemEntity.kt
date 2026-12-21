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
 * One row per track held in the private vault.
 *
 * The audio bytes live in an app-private blob file ([blobPath]); [uri] keeps a reference to
 * the original location only for diagnostics and "restore to library", and may be null when
 * the vault entry was created from a file that is no longer reachable.
 *
 * [sha256] is the content identity of the blob and is unique: the same file can never be
 * stored twice. Custom metadata overrides ([customTitle], [customArtist], [customAlbum]) are
 * only ever used by the private view; the public library keeps reading the original tags.
 */
@Entity(
    tableName = "vault_items",
    indices = [
        Index(value = ["sha256"], unique = true),
        Index(value = ["added_at"])
    ]
)
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "sha256")
    val sha256: String,
    @ColumnInfo(name = "blob_path")
    val blobPath: String,
    @ColumnInfo(name = "uri")
    val uri: String? = null,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
    @ColumnInfo(name = "original_deleted")
    val originalDeleted: Boolean = false,
    @ColumnInfo(name = "custom_title")
    val customTitle: String? = null,
    @ColumnInfo(name = "custom_artist")
    val customArtist: String? = null,
    @ColumnInfo(name = "custom_album")
    val customAlbum: String? = null,
    @ColumnInfo(name = "mime_type")
    val mimeType: String? = null
)
