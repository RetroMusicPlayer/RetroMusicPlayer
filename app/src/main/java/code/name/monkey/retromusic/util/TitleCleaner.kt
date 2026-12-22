/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 */
package code.name.monkey.retromusic.util

/**
 * A1 — Limpieza de sufijos basura en títulos ("Official Video", "320K", "HD", etc.).
 *
 * Reglas conservadoras para no mutilar títulos legítimos:
 *  - entre paréntesis/corchetes se quita cualquiera de los marcadores conocidos;
 *  - con separador (`-`, `–`, `—`, `|`) se quita el marcador final;
 *  - sin separador sólo se quitan indicadores técnicos inequívocos (HD, HQ, 4K, 320K, kbps).
 * Si la limpieza dejaría el título vacío, se devuelve el original.
 */
object TitleCleaner {

    /** Marcadores basura habituales (case-insensitive). */
    private const val TAG =
        "(?:official\\s+(?:music\\s+)?video|official\\s+lyric\\s+video|official\\s+audio" +
            "|lyric\\s+video|music\\s+video|visualizer|videoclip\\s+oficial|video\\s+oficial" +
            "|audio\\s+oficial|letra\\s+oficial|lyrics|letra|audio|hd|hq|4k|8k" +
            "|\\d{2,3}\\s?kbps|\\d{3}\\s?k)"

    /** Sin separador sólo lo técnico inequívoco (evita recortar "Mi Audio", "La Letra", etc.). */
    private const val SAFE_TAG = "(?:hd|hq|4k|8k|\\d{2,3}\\s?kbps|\\d{3}\\s?k)"

    private val BRACKETED = Regex("\\s*[\\(\\[\\{]\\s*$TAG\\s*[\\)\\]\\}]\\s*$", RegexOption.IGNORE_CASE)
    private val DASHED = Regex("\\s*[-–—|]\\s*$TAG\\s*$", RegexOption.IGNORE_CASE)
    private val TRAILING = Regex("\\s+$SAFE_TAG\\s*$", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")

    fun clean(title: String): String {
        val original = title.trim()
        if (original.isEmpty()) return original

        var current = original
        while (true) {
            val next = TRAILING.replace(
                DASHED.replace(BRACKETED.replace(current, ""), ""),
                ""
            ).trim()
            if (next == current) break
            current = next
            if (current.isEmpty()) return original
        }

        val collapsed = SPACES.replace(current, " ")
            .trim()
            .trim('-', '–', '—', '|')
            .trim()
        return collapsed.ifEmpty { original }
    }
}
