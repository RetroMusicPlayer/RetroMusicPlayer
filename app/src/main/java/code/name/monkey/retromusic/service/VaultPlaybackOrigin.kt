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

import code.name.monkey.retromusic.db.PlayEventRecorder
import code.name.monkey.retromusic.db.PlayEventEntity

/**
 * Origen de reproducción cuando suena una pista del baúl privado.
 *
 * Se inyecta en [MusicService] en lugar de [DefaultPlaybackOrigin] mientras el usuario
 * esté escuchando el baúl. [isCurrentInVault] = true y source = "vault".
 *
 * PlaybackOrigin es una interfaz con valores por defecto; esta clase la sobrescribe completa.
 */
class VaultPlaybackOrigin : PlaybackOrigin {

    override val currentSource: String
        get() = PlayEventRecorder.SOURCE_VAULT

    override val isCurrentInVault: Boolean
        get() = true
}
