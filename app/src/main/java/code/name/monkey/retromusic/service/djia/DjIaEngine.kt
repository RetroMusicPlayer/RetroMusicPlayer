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
package code.name.monkey.retromusic.service.djia

import code.name.monkey.retromusic.model.Song

/**
 * DJ IA — Plan C (100% determinista, dentro del APK, sin descargas ni LLM).
 *
 * Motor puro de reglas: analiza letra/título para mood y energía, detecta versiones
 * (Live/Acoustic/Remix...), arma sesiones con reglas anti-fatiga y titula bloques.
 * Es la capa que SIEMPRE funciona aunque el Pack DJ-LLM no esté descargado (Regla de voz A/B/C).
 * Cuando se integre el LLM (Planes A/B), este motor sigue siendo el fallback.
 */
object DjIaEngine {

    /** Mood resultante del análisis determinista. */
    enum class Mood { HAPPY, SAD, CALM, ENERGETIC, AGGRESSIVE, ROMANTIC, UNKNOWN }

    data class LyricsInsight(
        val mood: Mood,
        val energy: Float,      // 0..1
        val keywords: List<String>,
        val wordCount: Int
    )

    data class VersionInfo(
        val isLive: Boolean,
        val isAcoustic: Boolean,
        val isRemix: Boolean,
        val isInstrumental: Boolean,
        val label: String
    )

    /** Dictámenes de palabras clave, en español e inglés (biblioteca del usuario suele ser mixta). */
    private val HAPPY = listOf("happy", "joy", "smile", "dance", "party", "love", "sun", "feliz", "alegr", "bailar", "amor", "sonr")
    private val SAD = listOf("sad", "cry", "tears", "alone", "miss", "goodbye", "triste", "llor", "soledad", "extrañ", "adiós", "pena")
    private val CALM = listOf("calm", "quiet", "sleep", "peace", "soft", "slow", "tranquil", "silenc", "dormir", "paz", "suave", "lento")
    private val ENERGETIC = listOf("energy", "run", "jump", "loud", "fast", "power", "energ", "correr", "saltar", "fuerte", "rápido", "fuego")
    private val AGGRESSIVE = listOf("rage", "war", "hate", "fight", "blood", "broken", "rabia", "guerra", "odio", "pelea", "sangre", "roto")
    private val ROMANTIC = listOf("love", "kiss", "heart", "you", "together", "amor", "beso", "corazón", "juntos", "querer")

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "de", "la", "el", "los", "las", "y", "o", "que", "en", "un", "una"
    )

    /**
     * Analiza un texto de letras (LRC ya limpio o plano) y devuelve mood determinista.
     * No usa red: ideal para el fallback sin Pack DJ-LLM.
     */
    fun analyzeLyrics(lyrics: String?): LyricsInsight {
        if (lyrics.isNullOrBlank()) return LyricsInsight(Mood.UNKNOWN, 0.5f, emptyList(), 0)
        // Quitar timestamps [mm:ss.xx] del LRC antes de contar palabras.
        val clean = lyrics.replace(Regex("""\[\d{1,3}:\d{2}(?:\.\d+)?\]"""), " ")
        val tokens = clean.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 2 && it !in STOP_WORDS }
        if (tokens.isEmpty()) return LyricsInsight(Mood.UNKNOWN, 0.5f, emptyList(), 0)

        fun score(words: List<String>) = words.count { w -> tokens.any { it.startsWith(w) || it.contains(w) } }

        val scores = mapOf(
            Mood.HAPPY to score(HAPPY),
            Mood.SAD to score(SAD),
            Mood.CALM to score(CALM),
            Mood.ENERGETIC to score(ENERGETIC),
            Mood.AGGRESSIVE to score(AGGRESSIVE),
            Mood.ROMANTIC to score(ROMANTIC)
        )
        val best = scores.maxByOrNull { it.value }
        val mood = if (best != null && best.value > 0) best.key else Mood.UNKNOWN
        val energy = when (mood) {
            Mood.ENERGETIC, Mood.AGGRESSIVE -> 0.85f
            Mood.HAPPY, Mood.ROMANTIC -> 0.65f
            Mood.SAD -> 0.35f
            Mood.CALM -> 0.2f
            Mood.UNKNOWN -> 0.5f
        }
        val keywords = tokens.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }
            .take(6)
            .map { it.key }
        return LyricsInsight(mood, energy, keywords, tokens.size)
    }

    /** Detecta versiones por título/álbum: sirve para no mezclar una versión acústica en un bloque高能. */
    fun detectVersion(title: String, album: String = ""): VersionInfo {
        val text = "$title $album".lowercase()
        val isLive = listOf("live", "en vivo", "directo").any { text.contains(it) }
        val isAcoustic = listOf("acoustic", "unplugged", "acústico").any { text.contains(it) }
        val isRemix = listOf("remix", "mix", "edit", "version", "versión").any { text.contains(it) }
        val isInstrumental = listOf("instrumental", "karaoke").any { text.contains(it) }
        val label = when {
            isLive -> "Live"
            isAcoustic -> "Acoustic"
            isRemix -> "Remix"
            isInstrumental -> "Instrumental"
            else -> "Original"
        }
        return VersionInfo(isLive, isAcoustic, isRemix, isInstrumental, label)
    }

    data class MixRules(
        val targetMood: Mood = Mood.UNKNOWN,
        val targetEnergy: Float = 0.5f,           // 0..1
        val maxMinutes: Int = 45,
        val avoidSameArtist: Boolean = true,
        val avoidSameAlbum: Boolean = true,
        val deepCuts: Boolean = false,            // priorizar canciones poco reproducidas
        val throwbacks: Boolean = false           // priorizar años antiguos
    )

    data class MixResult(
        val songs: List<Song>,
        val title: String,
        val totalMinutes: Int,
        val skippedByRule: Int
    )

    /**
     * Arma una sesión con reglas anti-fatiga: no repite artista/álbum seguido, balancea energía
     * hacia [rules.targetEnergy] y respeta duración exacta. 100% local.
     *
     * @param playCountByName veces reproducidas (para deep cuts / throwbacks).
     */
    fun buildMix(
        candidates: List<Song>,
        rules: MixRules,
        playCountByName: Map<String, Int> = emptyMap()
    ): MixResult {
        var lastArtist = -1L
        var lastAlbum = -1L
        var accumulatedMs = 0L
        var skipped = 0
        val picked = mutableListOf<Song>()

        val sorted = candidates.sortedWith(
            compareBy<Song> { -it.energyScore(rules.targetEnergy) }
                .thenBy { if (rules.deepCuts) (playCountByName[it.artistName.lowercase()] ?: 0) else 0 }
                .thenBy { if (rules.throwbacks) it.year else -it.year }
        )

        for (song in sorted) {
            if (accumulatedMs + song.duration > rules.maxMinutes * 60_000L) continue
            if (rules.avoidSameArtist && song.artistId == lastArtist && lastArtist != -1L) {
                skipped++; continue
            }
            if (rules.avoidSameAlbum && song.albumId == lastAlbum && lastAlbum != -1L) {
                skipped++; continue
            }
            if (rules.targetMood != Mood.UNKNOWN) {
                val titleMood = analyzeLyrics(song.title).mood
                if (titleMood != Mood.UNKNOWN && titleMood != rules.targetMood) {
                    skipped++; continue
                }
            }
            picked += song
            accumulatedMs += song.duration
            lastArtist = song.artistId
            lastAlbum = song.albumId
        }

        val title = sessionTitle(rules, picked.size)
        return MixResult(picked, title, (accumulatedMs / 60_000L).toInt(), skipped)
    }

    /** Distancia al objetivo de energía (para ordenar con `compareBy` decreciente). */
    private fun Song.energyScore(target: Float): Float {
        val rough = when {
            title.contains("remix", true) || title.contains("edit", true) -> 0.85f
            title.contains("acoustic", true) || title.contains("unplugged", true) -> 0.25f
            title.contains("live", true) -> 0.7f
            else -> 0.5f
        }
        return 1f - kotlin.math.abs(rough - target)
    }

    /** Título de sesión por plantillas (Plan C: sin LLM). */
    fun sessionTitle(rules: MixRules, songCount: Int): String {
        val moodPart = when (rules.targetMood) {
            Mood.ENERGETIC -> "Sube la energía"
            Mood.CALM -> "Baja el ritmo"
            Mood.SAD -> "Madrugada"
            Mood.HAPPY -> "Buena vibra"
            Mood.ROMANTIC -> "Romántico"
            Mood.AGGRESSIVE -> "Modo intenso"
            Mood.UNKNOWN -> "Mix del día"
        }
        val timePart = when {
            rules.deepCuts -> " · Deep cuts"
            rules.throwbacks -> " · Throwbacks"
            else -> ""
        }
        return "$moodPart$timePart · ${rules.maxMinutes} min · $songCount canciones"
    }

    /** Controles en vivo: mapea una orden del usuario a cambios de reglas. */
    fun applyLiveCommand(rules: MixRules, command: String): MixRules = when (command.lowercase().trim()) {
        "más energía", "mas energia", "more energy" -> rules.copy(targetEnergy = (rules.targetEnergy + 0.2f).coerceAtMost(1f))
        "baja el ritmo", "calm down" -> rules.copy(targetEnergy = (rules.targetEnergy - 0.2f).coerceAtLeast(0f))
        "cambia de vibra", "change vibe" -> rules.copy(targetMood = Mood.values().random())
        "siguiente bloque", "next block" -> rules.copy(throwbacks = !rules.throwbacks)
        else -> rules
    }
}
