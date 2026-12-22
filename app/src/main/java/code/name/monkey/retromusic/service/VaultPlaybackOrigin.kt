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

/**
 * Origen de reproducción cuando suena una pista del baúl privado.
 *
 * Cableado (F3): [MusicService.openCurrent] es el único punto por donde pasa toda pista nueva
 * y asigna `PlayEventRecorder.currentOrigin` pista a pista:
 * - [code.name.monkey.retromusic.service.vault.VaultSong] en la cola → esta instancia
 *   (`isCurrentInVault = true`, source = "vault").
 * - cualquier otra canción → [DefaultPlaybackOrigin] (source = "queue", in_vault = false).
 *
 * Así una cola mixta baúl + biblioteca marca `in_vault` correctamente en cada evento, y el
 * flag siempre se propaga desde este origen (procedencia del ítem de cola), nunca desde el
 * path del archivo. PlaybackOrigin es una interfaz con valores por defecto; esta clase la
 * sobrescribe completa.
 */
class VaultPlaybackOrigin : PlaybackOrigin {

    override val currentSource: String
        get() = PlayEventRecorder.SOURCE_VAULT

    override val isCurrentInVault: Boolean
        get() = true
}
