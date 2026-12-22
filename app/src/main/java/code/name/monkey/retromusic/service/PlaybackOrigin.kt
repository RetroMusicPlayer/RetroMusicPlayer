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
 * Origen de la reproducción actual y si pertenece al baúl privado.
 *
 * El flag [isCurrentInVault] debe propagarse desde la cola/origen de reproducción.
 * NUNCA debe deducirse del path del archivo ni consultarse al almacenamiento del baúl en
 * tiempo de reproducción (evita fugas de privacidad y acoplamiento).
 *
 * La implementación por defecto devuelve [PlayEventRecorder.SOURCE_QUEUE] y `false`.
 * Cuando se implemente el baúl (fase posterior), se sobrescribe esta interfaz para
 * devolver `true` mientras suena una pista del baúl y el source adecuado (`vault`,
 * `playlist`, `album`, etc.).
 */
interface PlaybackOrigin {

    val currentSource: String
        get() = PlayEventRecorder.SOURCE_QUEUE

    val isCurrentInVault: Boolean
        get() = false
}

/** Implementación por defecto: ninguna pista es del baúl y el origen es la cola. */
object DefaultPlaybackOrigin : PlaybackOrigin
