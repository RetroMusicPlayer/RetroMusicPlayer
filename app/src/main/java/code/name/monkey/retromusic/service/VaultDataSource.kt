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

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * DataSource para archivos del baúl privado.
 *
 * Fase 1: delega en FileDataSource sobre el blob privado (archivo dentro de filesDir/vault).
 * Fase 2: descifrar al vuelo con AES-GCM chunks / AES-CTR+HMAC para permitir seek.
 *
 * Nunca expone el path real del original ni metadata verdadera; los metadatos se manejan
 * desde MusicService con valores genéricos.
 */
class VaultDataSource(private val context: Context) : DataSource {

    override fun openDataSpec(dataSpec: DataSpec): DataSpec {
        // El URI es file://<blobPath>. Se abre directamente.
        return dataSpec
    }

    override fun open(dataSpec: DataSpec): FileDataSource {
        val uri = dataSpec.uri ?: throw IllegalArgumentException("URI nulo")
        val file = File(uri.path ?: throw IllegalArgumentException("path nulo"))
        return FileDataSource(file)
    }

    override fun close() {
        // Nada que cerrar a nivel de fábrica.
    }

    companion object {
        fun createFor(context: Context): VaultDataSource = VaultDataSource(context)
    }
}
