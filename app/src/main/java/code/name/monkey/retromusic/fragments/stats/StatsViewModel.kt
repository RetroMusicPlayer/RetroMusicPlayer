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
package code.name.monkey.retromusic.fragments.stats

import androidx.lifecycle.*
import code.name.monkey.retromusic.repository.StatsRepository
import code.name.monkey.retromusic.repository.TopAlbumRow
import code.name.monkey.retromusic.repository.TopArtistRow
import code.name.monkey.retromusic.repository.TopGenreRow
import code.name.monkey.retromusic.repository.TopSongRow
import code.name.monkey.retromusic.service.djia.DjIaEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * ViewModel de la pantalla de estadísticas (MVP Wrapped + D2 géneros + D3 emociones).
 *
 * Expone métricas agregadas sobre [PlayEventEntity] para un rango de fechas y un modo
 * [includeVault] (público por defecto; privado solo tras el gesto de tres toques).
 *
 * D2 — [topGenres]: agregado por género desde `play_events`, respetando `includeVault`.
 * D3 — [emotionDistribution]: distribución de emociones del período, determinista y 100 %
 * local. Combina:
 *   (a) el género de cada evento, mapeado a emoción con un diccionario local; y
 *   (b) [DjIaEngine.analyzeLyrics] sobre el título (+ letra cuando esté disponible),
 *       usado como refinamiento cuando resuelva un mood distinto de UNKNOWN.
 * Nunca consulta la red: todo se calcula sobre los eventos ya cargados de Room.
 */
class StatsViewModel(
    private val statsRepository: StatsRepository
) : ViewModel() {

    private val _includeVault = MutableLiveData<Boolean>(false)
    val includeVault: LiveData<Boolean> = _includeVault

    private val _fromMs = MutableLiveData<Long>(0L)
    val fromMs: LiveData<Long> = _fromMs

    private val _toMs = MutableLiveData<Long>(0L)
    val toMs: LiveData<Long> = _toMs

    private val _metrics = MutableLiveData<Metrics>()
    val metrics: LiveData<Metrics> = _metrics

    private val _loading = MutableLiveData<Boolean>(false)
    val loading: LiveData<Boolean> = _loading

    /** Cambia el modo público/privado. El privado solo se activa con el gesto de 3 toques. */
    fun setIncludeVault(value: Boolean) {
        _includeVault.value = value
        reload()
    }

    fun setRange(from: Long, to: Long) {
        _fromMs.value = from
        _toMs.value = to
        reload()
    }

    /** Activa el modo privado (tres toques). No hay botón visible: se llama desde el gesture detector. */
    fun togglePrivateMode() {
        setIncludeVault(!(_includeVault.value ?: false))
    }

    private fun reload() {
        val from = _fromMs.value ?: 0L
        val to = _toMs.value ?: System.currentTimeMillis()
        val includeVault = _includeVault.value ?: false

        _loading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val count = statsRepository.countEvents(from, to, includeVault)
                val minutes = statsRepository.totalMinutes(from, to, includeVault)
                val songs = statsRepository.distinctSongs(from, to, includeVault)
                val artists = statsRepository.distinctArtists(from, to, includeVault)
                val skipRate = statsRepository.skipRate(from, to, includeVault)
                val activeDays = statsRepository.activeDays(from, to, includeVault)
                val topSongs = statsRepository.topSongs(from, to, 5, includeVault)
                val topArtists = statsRepository.topArtists(from, to, 5, includeVault)
                val topAlbums = statsRepository.topAlbums(from, to, 5, includeVault)
                // D2 — top géneros del período.
                val topGenres = statsRepository.topGenres(from, to, 10, includeVault)
                // D3 — distribución de emociones (determinista, local, sin red).
                val events = statsRepository.getEvents(from, to, includeVault)
                val emotionDistribution = computeEmotionDistribution(events)

                withContext(Dispatchers.Main) {
                    _metrics.value = Metrics(
                        countEvents = count,
                        totalMinutes = minutes,
                        distinctSongs = songs,
                        distinctArtists = artists,
                        skipRate = skipRate,
                        activeDays = activeDays,
                        topSongs = topSongs,
                        topArtists = topArtists,
                        topAlbums = topAlbums,
                        topGenres = topGenres,
                        emotionDistribution = emotionDistribution
                    )
                }
            } finally {
                withContext(Dispatchers.Main) {
                    _loading.value = false
                }
            }
        }
    }

    /**
     * D3 — Calcula la distribución de emociones (porcentaje 0..100) de una lista de eventos.
     *
     * Fuente (a): el género del evento, mapeado a emoción con un diccionario local.
     * Fuente (b): [DjIaEngine.analyzeLyrics] sobre el título (letra cuando esté disponible),
     * usado como refinamiento si devuelve un mood distinto de UNKNOWN.
     *
     * Es determinista (mismo input → mismo output) y local (sin red, sin LLM, sin disco).
     * Los eventos del baúl solo entran si [includeVault] es true, por lo que en modo
     * público nunca se filtran emociones del baúl.
     */
    private fun computeEmotionDistribution(events: List<code.name.monkey.retromusic.repository.PlayEventRow>): Map<String, Float> {
        val counts = mutableMapOf<DjIaEngine.Mood, Int>()
        for (event in events) {
            // (a) género → emoción (diccionario local).
            var mood = genreToMood(event.genre)
            // (b) analyzeLyrics sobre el título como refinamiento local y determinista.
            // Cuando haya letra embebida disponible, se pasa en lugar del título.
            val lyricMood = DjIaEngine.analyzeLyrics(event.title).mood
            if (lyricMood != DjIaEngine.Mood.UNKNOWN) {
                mood = lyricMood
            }
            if (mood != null) {
                counts[mood] = (counts[mood] ?: 0) + 1
            }
        }
        val total = counts.values.sum()
        if (total == 0) return emptyMap()
        return counts.mapKeys { it.key.name }
            .mapValues { (it.value.toFloat() / total) * 100f }
    }

    /**
     * D3 — Mapea un género (tag del archivo, en `play_events.genre`) a una emoción.
     * Diccionario pequeño, fijo y local. Devuelve null si el género no se reconoce.
     * Las minúsculas/espacios ya fueron normalizadas en el repositorio.
     */
    private fun genreToMood(genre: String): DjIaEngine.Mood? = when (genre.lowercase()) {
        "pop", "dance", "disco", "funk", "electronic", "house", "techno", "trance",
        "edm", "electronic dance music" -> DjIaEngine.Mood.ENERGETIC
        "rock", "metal", "punk", "punk rock", "grunge", "heavy metal", "hard rock" ->
            DjIaEngine.Mood.ENERGETIC
        "hip hop", "rap", "trap" -> DjIaEngine.Mood.ENERGETIC
        "jazz", "blues", "soul", "rhythm and blues", "r&b", "gospel" ->
            DjIaEngine.Mood.ROMANTIC
        "classical", "ambient", "new-age", "lullaby", "relaxing" ->
            DjIaEngine.Mood.CALM
        "country", "folk", "bluegrass" -> DjIaEngine.Mood.CALM
        "reggae", "ska", "afrobeat", "latin", "salsa", "flamenco", "bossa nova" ->
            DjIaEngine.Mood.HAPPY
        "romantic", "love ballad" -> DjIaEngine.Mood.ROMANTIC
        "angry", "aggressive" -> DjIaEngine.Mood.AGGRESSIVE
        "sad", "blues" -> DjIaEngine.Mood.SAD
        else -> null
    }

    data class Metrics(
        val countEvents: Long,
        val totalMinutes: Long,
        val distinctSongs: Int,
        val distinctArtists: Int,
        val skipRate: Float,
        val activeDays: Int,
        val topSongs: List<TopSongRow>,
        val topArtists: List<TopArtistRow>,
        val topAlbums: List<TopAlbumRow>,
        // D2 — top géneros del período.
        val topGenres: List<TopGenreRow> = emptyList(),
        // D3 — distribución de emociones (emoción → porcentaje 0..100).
        val emotionDistribution: Map<String, Float> = emptyMap()
    )

    /** Períodos que el usuario puede elegir en la pantalla de estadísticas (D2). */
    enum class Period { DAY, WEEK, MONTH, YEAR }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Rango predeterminado: el año completo, que es lo que se mostraba antes. */
        fun defaultRange(): Pair<Long, Long> = rangeFor(Period.YEAR)

        /**
         * Ventana de fechas de cada período.
         *
         * - [Period.DAY] es el día de hoy **local** (desde la medianoche), no las últimas
         *   24 h: al tocar «Hoy» la gente espera el día de hoy, aunque sean las 00:10.
         * - [Period.WEEK] son los últimos 7 días contados hacia atrás desde hoy.
         * - [Period.MONTH] y [Period.YEAR] usan calendario (mismo día el mes/año pasado),
         *   que coincide con la intuición de «este mes» / «este año».
         */
        fun rangeFor(period: Period): Pair<Long, Long> {
            val now = System.currentTimeMillis()
            val calendar = Calendar.getInstance()
            return when (period) {
                Period.DAY -> {
                    calendar.set(Calendar.HOUR_OF_DAY, 0)
                    calendar.set(Calendar.MINUTE, 0)
                    calendar.set(Calendar.SECOND, 0)
                    calendar.set(Calendar.MILLISECOND, 0)
                    calendar.timeInMillis to now
                }
                Period.WEEK -> startOfDay(now - 6 * DAY_MS) to now
                Period.MONTH -> {
                    calendar.timeInMillis = now
                    calendar.add(Calendar.MONTH, -1)
                    calendar.timeInMillis to now
                }
                Period.YEAR -> {
                    calendar.timeInMillis = now
                    calendar.add(Calendar.YEAR, -1)
                    calendar.timeInMillis to now
                }
            }
        }

        /** Alinea el inicio a la medianoche local para que «7 días» no quede cortito. */
        private fun startOfDay(millis: Long): Long {
            val calendar = Calendar.getInstance()
            calendar.timeInMillis = millis
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar.timeInMillis
        }
    }
}
