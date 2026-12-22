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
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource

/**
 * Fábrica de DataSource para los blobs del baúl privado (filesDir/vault).
 *
 * Fase 1: delega en [FileDataSource] sobre el archivo privado (los blobs viven en
 * `filesDir/vault/`, inaccesibles para otras apps).
 * Fase 2: aquí se descifrará al vuelo (AES-GCM por chunks / AES-CTR+HMAC con seek).
 */
class VaultDataSource(private val context: Context) : DataSource.Factory {

    private val delegate = FileDataSource.Factory()

    override fun createDataSource(): DataSource = delegate.createDataSource()

    companion object {
        fun createFor(context: Context): VaultDataSource = VaultDataSource(context)
    }
}
