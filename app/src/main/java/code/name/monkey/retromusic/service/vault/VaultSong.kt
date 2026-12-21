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

import android.net.Uri
import code.name.monkey.retromusic.extensions.uri
import code.name.monkey.retromusic.model.Song
import java.io.File

/**
 * Canción "fantasma" del baúl privado: existe sólo en memoria (y en la cola de reproducción),
 * nunca en MediaStore. [blobPath] apunta al archivo privado en `filesDir/vault/`.
 *
 * Identidad:
 * - [id] es sintético: [VAULT_ID_BASE] + [vaultItemId]. Los ids de MediaStore y los de Room son
 *   positivos y chicos; el offset garantiza que un id sintético jamás colisione con una canción
 *   real (ni al bump de play counts, ni en historial, ni al deshacer shuffle).
 * - [data] (heredado de [Song]) guarda [blobPath], así la persistencia de cola
 *   (MusicPlaybackQueueStore) la sobrevive sin cambios de esquema.
 *
 * Privacidad (PROJECT_RULES Regla 8): [isVaultId] se decide por TIPO/rango de id (procedencia
 * de la cola), nunca leyendo el path. El flag `in_vault` de play_events lo pone
 * [code.name.monkey.retromusic.service.VaultPlaybackOrigin].
 */
class VaultSong(
    val vaultItemId: Long,
    id: Long,
    title: String,
    val blobPath: String,
    duration: Long,
    dateModified: Long,
    albumName: String,
    artistName: String,
) : Song(
    id = id,
    title = title,
    trackNumber = 0,
    year = 0,
    duration = duration,
    data = blobPath,
    dateModified = dateModified,
    albumId = 0,
    albumName = albumName,
    artistId = 0,
    artistName = artistName,
    composer = "",
    albumArtist = ""
) {

    companion object {

        /** Base de los ids sintéticos del baúl. Ningún id real (MediaStore/Room) llega acá. */
        const val VAULT_ID_BASE = 1_000_000_000_000L

        /** Id sintético estable para un ítem del baúl. */
        fun syntheticIdFor(vaultItemId: Long): Long = VAULT_ID_BASE + vaultItemId

        /** Ítem del baúl al que pertenece un id sintético. */
        fun vaultItemIdFor(songId: Long): Long = songId - VAULT_ID_BASE

        /** True si el id pertenece al rango sintético del baúl (procedencia, no path). */
        fun isVaultId(songId: Long): Boolean = songId >= VAULT_ID_BASE
    }
}

/**
 * Uri de reproducción de una canción: para [VaultSong] es el archivo privado (`file://`,
 * resuelto por el proceso actual, invisible para otras apps); para el resto, la uri de
 * MediaStore de siempre.
 *
 * Ojo: Media3/ExoPlayer y MediaPlayer aceptan `file://`; un path pelado (sin scheme) NO
 * sirve para `MediaItem.fromUri`, por eso siempre devolvemos un [Uri].
 */
fun Song.playbackUri(): Uri =
    if (this is VaultSong) Uri.fromFile(File(blobPath)) else uri