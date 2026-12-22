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
package code.name.monkey.retromusic.service.vault

import android.media.MediaMetadataRetriever
import code.name.monkey.retromusic.db.VaultItemEntity
import code.name.monkey.retromusic.model.Song
import java.io.File

/**
 * Convierte ítems del baúl ([VaultItemEntity]) en [VaultSong] para la cola, y reconstruye
 * [VaultSong] a partir de filas de cola persistidas (restauración tras matar el proceso).
 *
 * Regla dura del proyecto: la procedencia "es del baúl" sale del TIPO [VaultSong] / del rango
 * de id sintético ([VaultSong.isVaultId]), jamás de un chequeo de path.
 */
object VaultSongMapper {

    /**
     * Crea la canción fantasma de un ítem del baúl.
     *
     * Si [VaultItemEntity.durationMs] no está seteado (-1), se sondea el archivo con
     * [MediaMetadataRetriever] (best effort; si falla queda -1 y el player reporta la duración
     * real al preparar). El título usa el override personalizado o el nombre de archivo.
     */
    fun fromEntity(entity: VaultItemEntity): VaultSong {
        val duration = if (entity.durationMs > 0) {
            entity.durationMs
        } else {
            probeDuration(entity.blobPath)
        }
        val title = entity.customTitle?.takeIf { it.isNotBlank() }
            ?: fallbackTitle(entity.blobPath)
        return VaultSong(
            vaultItemId = entity.id,
            id = VaultSong.syntheticIdFor(entity.id),
            title = title,
            blobPath = entity.blobPath,
            duration = duration,
            dateModified = entity.addedAt,
            albumName = entity.customAlbum ?: "",
            artistName = entity.customArtist ?: ""
        )
    }

    /** Mapea una lista de ítems preservando el orden recibido. */
    fun fromEntities(entities: List<VaultItemEntity>): List<VaultSong> =
        entities.map { fromEntity(it) }

    /**
     * Restaura una cola persistida (filas de MusicPlaybackQueueStore, que vuelven como [Song]
     * planas) a canciones del baúl cuando su id está en el rango sintético.
     *
     * Se descarta toda canción del baúl cuyo blob ya no existe en disco (ítem borrado entre
     * sesiones): así no quedan referencias colgando tras un reinicio. La detección es por
     * RANGO DE ID (procedencia), no por path.
     */
    fun restoreQueue(songs: List<Song>): List<Song> {
        if (songs.isEmpty()) return songs
        val out = ArrayList<Song>(songs.size)
        for (song in songs) {
            if (!VaultSong.isVaultId(song.id)) {
                out.add(song)
                continue
            }
            val blobPath = song.data
            if (blobPath.isEmpty() || !File(blobPath).exists()) {
                continue // ítem borrado del baúl: fuera de la cola restaurada
            }
            out.add(
                VaultSong(
                    vaultItemId = VaultSong.vaultItemIdFor(song.id),
                    id = song.id,
                    title = song.title,
                    blobPath = blobPath,
                    duration = song.duration,
                    dateModified = song.dateModified,
                    albumName = song.albumName,
                    artistName = song.artistName
                )
            )
        }
        return out
    }

    /** Duración en ms leyendo el header del archivo; -1 si no se puede determinar. */
    private fun probeDuration(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: -1L
        } catch (e: Exception) {
            -1L
        } finally {
            try {
                retriever.release()
            } catch (ignored: Exception) {
            }
        }
    }

    private fun fallbackTitle(blobPath: String): String {
        val name = File(blobPath).nameWithoutExtension
        return name.ifBlank { "Audio" }
    }
}