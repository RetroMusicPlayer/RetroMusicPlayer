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
package code.name.monkey.retromusic.repository

import code.name.monkey.retromusic.model.Song

/**
 * C4 — Modelo de un candidato duplicado: una canción de la biblioteca con su huella
 * decodificada y su similitud respecto al representante de su grupo.
 */
data class DuplicateSongInfo(
    val song: Song,
    /** Huella base64 tal como la devuelve fpcalc (para no recalcular en futuros escaneos). */
    val fingerprintBase64: String,
    val durationSeconds: Int,
    /** Similitud al representante del grupo (1.0 = idéntica al representante). */
    val similarityToRepresentative: Float = 1.0f
)

/**
 * C4 — Grupo de canciones que suenan igual (mismo tema) aunque no sean idénticas bit a bit.
 *
 * [representative] es la canción elegida como referencia (la primera del grupo).
 * [members] son el resto de canciones del grupo.
 * [score] es la similitud promedio de los miembros respecto al representante (0.0 a 1.0).
 * [threshold] es el umbral de Hamming que se usó para formar el grupo.
 */
data class DuplicateGroup(
    val id: String,
    val representative: DuplicateSongInfo,
    val members: List<DuplicateSongInfo>,
    val score: Float,
    val threshold: Float
) {
    /** Todas las canciones del grupo (representante + miembros), en orden. */
    val allSongs: List<DuplicateSongInfo>
        get() = listOf(representative) + members

    /** Cantidad total de canciones en el grupo. */
    val size: Int
        get() = allSongs.size
}

/**
 * C4 — Resultado de un escaneo de deduplicación.
 */
data class DuplicateScanResult(
    val groups: List<DuplicateGroup>,
    /** Total de canciones de la biblioteca que se recorrieron. */
    val totalSongsScanned: Int,
    /** Canciones para las que se pudo obtener una huella válida. */
    val totalSongsWithFingerprint: Int,
    /** Grupos que contienen al menos 2 canciones (duplicados reales). */
    val groupsWithDuplicates: Int,
    val durationMs: Long,
    /** true si el escaneo fue cancelado antes de terminar. */
    val cancelled: Boolean
)

/**
 * C4 — Entrada de caché persistida de una huella, para no recalcular en cada escaneo.
 * Se guarda en `filesDir/duplicate_fingerprints.json` (escritura atómica tmp+rename).
 */
data class CachedFingerprint(
    val path: String,
    val lastModified: Long,
    val durationSeconds: Int,
    val fingerprintBase64: String
)

/**
 * C4 — Snapshot persistido del último escaneo, para mostrar resultados sin re-escanear.
 * Se guarda en `filesDir/duplicate_scan_state.json` (escritura atómica tmp+rename).
 */
data class DuplicateGroupSnapshot(
    val id: String,
    val representativeSongId: Long,
    val memberSongIds: List<Long>,
    val score: Float,
    val threshold: Float
)

data class DuplicateSongSnapshot(
    val songId: Long,
    val title: String,
    val artistName: String,
    val albumName: String,
    val path: String,
    val durationMs: Long,
    val similarityToRepresentative: Float
)

data class DuplicateScanState(
    val version: Int = 1,
    val scannedAt: Long = 0L,
    val threshold: Float = 0.0f,
    val totalSongsScanned: Int = 0,
    val totalSongsWithFingerprint: Int = 0,
    val cancelled: Boolean = false,
    val groups: List<DuplicateGroupSnapshot> = emptyList()
)
