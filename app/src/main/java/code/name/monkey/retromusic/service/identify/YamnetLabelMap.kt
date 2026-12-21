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
package code.name.monkey.retromusic.service.identify

import java.util.Locale

/**
 * C2 — Mapa curado de las 521 clases AudioSet que usa YAMNet.
 *
 * Las claves son nombres **reales** del `yamnet_label_list.txt` oficial (en minúsculas, se
 * normaliza al buscar). Las ~80 clases útiles para un DJ se agrupan en cuatro dominios:
 * `genre`, `mood`, `instrument` y `scene`. El resto de las 521 queda fuera
 * ([isUseful] = false) para no llenar la UI con ruido acústico como "Wind chime".
 */
object YamnetLabelMap {

    const val GENRE = "genre"
    const val MOOD = "mood"
    const val INSTRUMENT = "instrument"
    const val SCENE = "scene"

    /** category -> nombre normalizado que se muestra al usuario. */
    private val CURATED: Map<String, Pair<String, String>> = mapOf(
        // ---- Géneros ----
        "pop music" to (GENRE to "pop"),
        "hip hop music" to (GENRE to "hip hop"),
        "beatboxing" to (GENRE to "hip hop"),
        "rock music" to (GENRE to "rock"),
        "rock and roll" to (GENRE to "rock"),
        "punk rock" to (GENRE to "rock"),
        "grunge" to (GENRE to "rock"),
        "progressive rock" to (GENRE to "rock"),
        "psychedelic rock" to (GENRE to "rock"),
        "heavy metal" to (GENRE to "metal"),
        "jazz" to (GENRE to "jazz"),
        "swing music" to (GENRE to "jazz"),
        "classical music" to (GENRE to "classical"),
        "opera" to (GENRE to "classical"),
        "electronic music" to (GENRE to "electronic"),
        "electronica" to (GENRE to "electronic"),
        "electronic dance music" to (GENRE to "electronic"),
        "house music" to (GENRE to "electronic"),
        "techno" to (GENRE to "electronic"),
        "dubstep" to (GENRE to "electronic"),
        "drum and bass" to (GENRE to "electronic"),
        "trance music" to (GENRE to "trance"),
        "ambient music" to (GENRE to "ambient"),
        "blues" to (GENRE to "blues"),
        "rhythm and blues" to (GENRE to "soul"),
        "soul music" to (GENRE to "soul"),
        "gospel music" to (GENRE to "soul"),
        "country" to (GENRE to "country"),
        "bluegrass" to (GENRE to "country"),
        "folk music" to (GENRE to "folk"),
        "music of latin america" to (GENRE to "latin"),
        "salsa music" to (GENRE to "latin"),
        "flamenco" to (GENRE to "latin"),
        "reggae" to (GENRE to "reggae"),
        "ska" to (GENRE to "reggae"),
        "funk" to (GENRE to "funk"),
        "disco" to (GENRE to "disco"),
        "afrobeat" to (GENRE to "afrobeat"),

        // ---- Estados de ánimo (YAMNet etiqueta el mood dentro del audio) ----
        "happy music" to (MOOD to "happy"),
        "sad music" to (MOOD to "sad"),
        "exciting music" to (MOOD to "energetic"),
        "angry music" to (MOOD to "aggressive"),
        "scary music" to (MOOD to "aggressive"),
        "tender music" to (MOOD to "romantic"),
        "wedding music" to (MOOD to "romantic"),
        "lullaby" to (MOOD to "calm"),
        "new-age music" to (MOOD to "calm"),

        // ---- Instrumentos ----
        "guitar" to (INSTRUMENT to "guitar"),
        "electric guitar" to (INSTRUMENT to "guitar"),
        "acoustic guitar" to (INSTRUMENT to "guitar"),
        "steel guitar, slide guitar" to (INSTRUMENT to "guitar"),
        "bass guitar" to (INSTRUMENT to "bass"),
        "piano" to (INSTRUMENT to "piano"),
        "electric piano" to (INSTRUMENT to "piano"),
        "synthesizer" to (INSTRUMENT to "synthesizer"),
        "sampler" to (INSTRUMENT to "synthesizer"),
        "organ" to (INSTRUMENT to "organ"),
        "hammond organ" to (INSTRUMENT to "organ"),
        "drum kit" to (INSTRUMENT to "drums"),
        "drum" to (INSTRUMENT to "drums"),
        "drum machine" to (INSTRUMENT to "drums"),
        "snare drum" to (INSTRUMENT to "drums"),
        "bass drum" to (INSTRUMENT to "drums"),
        "cymbal" to (INSTRUMENT to "drums"),
        "hi-hat" to (INSTRUMENT to "drums"),
        "violin, fiddle" to (INSTRUMENT to "violin"),
        "cello" to (INSTRUMENT to "strings"),
        "double bass" to (INSTRUMENT to "strings"),
        "string section" to (INSTRUMENT to "strings"),
        "brass instrument" to (INSTRUMENT to "brass"),
        "trumpet" to (INSTRUMENT to "brass"),
        "trombone" to (INSTRUMENT to "brass"),
        "french horn" to (INSTRUMENT to "brass"),
        "saxophone" to (INSTRUMENT to "saxophone"),
        "flute" to (INSTRUMENT to "flute"),
        "clarinet" to (INSTRUMENT to "clarinet"),
        "harp" to (INSTRUMENT to "harp"),
        "accordion" to (INSTRUMENT to "accordion"),
        "harmonica" to (INSTRUMENT to "harmonica"),

        // ---- Escenas / contexto ----
        "silence" to (SCENE to "silence"),
        "speech" to (SCENE to "speech"),
        "music" to (SCENE to "music"),
        "noise" to (SCENE to "noise"),
        "environmental noise" to (SCENE to "noise"),
        "white noise" to (SCENE to "noise"),
        "pink noise" to (SCENE to "noise"),
        "static" to (SCENE to "noise"),
        "field recording" to (SCENE to "noise"),
        "singing" to (SCENE to "vocals"),
        "rapping" to (SCENE to "vocals"),
        "laughter" to (SCENE to "laughter"),
        "applause" to (SCENE to "applause")
    )

    private fun key(audioSetClass: String): String =
        audioSetClass.trim().lowercase(Locale.ROOT)

    /**
     * Devuelve `genre`, `mood`, `instrument` o `scene` para una clase AudioSet conocida;
     * `null` para el resto de las 521 clases (se filtran).
     */
    fun categorize(audioSetClass: String): String? = CURATED[key(audioSetClass)]?.first

    /** `true` sólo si la clase es útil para el DJ IA. */
    fun isUseful(audioSetClass: String): Boolean = CURATED.containsKey(key(audioSetClass))

    /**
     * Nombre corto y estable para la UI (`"Rock music"` -> `"rock"`). Si la clase no está
     * curada, devuelve el texto original recortado.
     */
    fun normalize(audioSetClass: String): String =
        CURATED[key(audioSetClass)]?.second ?: audioSetClass.trim()
}
