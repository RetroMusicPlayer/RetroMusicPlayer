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
 * DJ IA (fase 0, Plan C determinista): features de audio calculadas LOCALMENTE por canción.
 *
 * Se guardan para no recalcular BPM/energía/tonalidad en cada reproducción. [source] distingue
 * si el valor viene de tags ID3/Vorbis ("tags"), de DSP local ("dsp") o de IA descargable ("ai").
 * Ningún campo obliga a descargar un modelo: si faltan, el motor determinista usa heurísticas.
 */
@Entity(
    tableName = "dj_audio_features",
    indices = [
        Index(value = ["song_id"], unique = true),
        Index(value = ["energy"]),
        Index(value = ["bpm"])
    ]
)
data class DjAudioFeaturesEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "song_id")
    val songId: Long,
    /** Beats por minuto; -1 si no se pudo estimar. */
    val bpm: Int = -1,
    /** Tonalidad estimada (ej. "C", "Am"); vacío si no se estimó. */
    val key: String = "",
    /** Loudness integrada en LUFS o ReplayGain; NaN se persistente como -999. */
    val loudness: Float = -999f,
    /** Energía normalizada 0..1 para mixes por bloques. */
    val energy: Float = 0f,
    /** Mood determinista derivado de tags/letra (happy, sad, calm, energetic...). */
    val mood: String = "",
    /** Género canónico (de tags o IA). */
    val genre: String = "",
    /** "tags" | "dsp" | "ai" — permite saber si hace falta reanalizar. */
    val source: String = "tags",
    @ColumnInfo(name = "analyzed_at")
    val analyzedAt: Long = System.currentTimeMillis()
)
