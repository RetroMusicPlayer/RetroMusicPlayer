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

import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentStatsBinding
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import code.name.monkey.retromusic.repository.StatsRepository
import code.name.monkey.retromusic.repository.TopGenreRow
import code.name.monkey.retromusic.extensions.showToast
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * Pantalla de estadísticas tipo Wrapped (MVP + D2 géneros + D3 emociones).
 *
 * - pública por defecto (sin canciones del baúl);
 * - privada con el gesto de tres toques sobre la zona designada (esquina superior derecha,
 *   sin botón visible, indicador sutil);
 * - FAB para exportar la tarjeta como imagen PNG;
 * - overflow CSV/JSON (D5);
 * - selector de período (hoy/semana/mes/año) con transiciones entre tarjetas;
 * - D2: top géneros; D3: distribución de emociones (determinista, local).
 *
 * Las transiciones entre tarjetas usan [ViewPropertyAnimator] y se desactivan cuando el
 * sistema tiene "reducir movimiento" activado.
 */
class StatsFragment : AbsMainActivityFragment(R.layout.fragment_stats) {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!

    private val statsViewModel: StatsViewModel by viewModel()
    private val statsRepository by inject<StatsRepository>()

    private val songsAdapter = SimpleTextAdapter()
    private val artistsAdapter = SimpleTextAdapter()
    private val genresAdapter = GenreAdapter()
    private val emotionsAdapter = EmotionAdapter()

    /** Vista raíz del card de emociones (inflado vía <include> en el layout). */
    private val emotionsCard: View
        get() = binding.includeEmotions.root

    private val rvEmotions: RecyclerView
        get() = emotionsCard.findViewById(R.id.rv_emotions)
    private val tvEmotionsEmpty: TextView
        get() = emotionsCard.findViewById(R.id.tv_emotions_empty)

    /** Detector de gesto: 3 taps en <1200 ms → modo privado. */
    private lateinit var gestureDetector: GestureDetector
    private var lastTapTime = 0L
    private var tapCount = 0

    /** Rango previamente mostrado, para saber cuándo animar la transición entre tarjetas. */
    private var lastFromMs = 0L
    private var lastToMs = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.collapsingToolbar.title = getString(R.string.stats_title)

        binding.rvTopSongs.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTopSongs.adapter = songsAdapter
        binding.rvTopArtists.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTopArtists.adapter = artistsAdapter

        binding.rvTopGenres.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTopGenres.adapter = genresAdapter

        rvEmotions.layoutManager = LinearLayoutManager(requireContext())
        rvEmotions.adapter = emotionsAdapter

        binding.viewPrivateIndicator.visibility = View.GONE

        // Zona designada para los 3 toques: overlay transparente esquina superior derecha.
        gestureDetector = GestureDetector(
            requireContext(),
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    handleTap()
                    return true
                }
            }
        )
        // Triple toque (ráfaga <1200 ms) → modo privado de stats (J5).
        // Long press en la misma zona designada → abrir el baúl privado (F1/F4, oculto de menús).
        binding.viewGestureZone.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            false // dejamos que la View procese también el long-press
        }
        binding.viewGestureZone.setOnLongClickListener {
            findNavController().navigate(R.id.action_stats_to_vault)
            true
        }

        // FAB: exportar y compartir la tarjeta como imagen.
        binding.fabShare.setOnClickListener {
            StatsCardExporter.exportAndShare(requireActivity(), binding.root)
        }

        statsViewModel.metrics.observe(viewLifecycleOwner) { metrics ->
            if (metrics == null) return@observe

            val rangeChanged = metrics != null &&
                (lastFromMs != statsViewModel.fromMs.value ?: -1 ||
                 lastToMs != statsViewModel.toMs.value ?: -1)

            binding.tvTotalMinutes.text =
                getString(R.string.stats_minutes, metrics.totalMinutes)
            binding.tvSongs.text =
                getString(R.string.stats_songs_count, metrics.distinctSongs)
            binding.tvArtists.text =
                getString(R.string.stats_artists_count, metrics.distinctArtists)
            binding.tvDays.text =
                getString(R.string.stats_days_count, metrics.activeDays)
            binding.tvSkipRate.text =
                getString(R.string.stats_skip_rate, (metrics.skipRate * 100).toInt())

            songsAdapter.submit(
                metrics.topSongs.map { "${it.title} — ${it.artist} (${it.plays}x)" }
            )
            artistsAdapter.submit(
                metrics.topArtists.map { "${it.artist} (${it.plays}x)" }
            )

            // D2: top géneros.
            genresAdapter.submit(metrics.topGenres)

            // D3: distribución de emociones.
            emotionsAdapter.submit(metrics.emotionDistribution)
            tvEmotionsEmpty.visibility =
                if (metrics.emotionDistribution.isEmpty()) View.VISIBLE else View.GONE

            lastFromMs = statsViewModel.fromMs.value ?: 0L
            lastToMs = statsViewModel.toMs.value ?: 0L

            // Transición entre tarjetas al cambiar el rango/modo.
            if (rangeChanged) animateContentChange()
        }

        statsViewModel.includeVault.observe(viewLifecycleOwner) { isPrivate ->
            binding.viewPrivateIndicator.visibility =
                if (isPrivate == true) View.VISIBLE else View.GONE
            // Cambiar de modo público↔privado también implica transición de tarjetas.
            animateContentChange()
        }

        // D2: selector de período. Se marca «Año» primero (que es el rango por defecto)
        // y recién después se engancha el listener, para no disparar un setRange doble.
        binding.groupPeriod.check(R.id.btn_period_year)
        binding.groupPeriod.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val period = when (checkedId) {
                R.id.btn_period_day -> StatsViewModel.Period.DAY
                R.id.btn_period_week -> StatsViewModel.Period.WEEK
                R.id.btn_period_month -> StatsViewModel.Period.MONTH
                else -> StatsViewModel.Period.YEAR
            }
            val (from, to) = StatsViewModel.rangeFor(period)
            statsViewModel.setRange(from, to)
        }

        // Rango predeterminado: último año.
        val (from, to) = StatsViewModel.defaultRange()
        statsViewModel.setRange(from, to)
    }

    /**
     * Transición entre tarjetas al cambiar el rango de período o el modo público/privado.
     *
     * Usa [ViewPropertyAnimator] (alpha + escala suave). Si el sistema tiene "reducir
     * movimiento" activado, la duración es 0 (sin animación), respetando la preferencia
     * de accesibilidad del usuario. No hay librerías nuevas.
     */
    private fun animateContentChange() {
        val reduceMotion = shouldReduceMotion()
        val duration = if (reduceMotion) 0 else 300L
        val target = binding.root
        target.animate().cancel()
        if (duration == 0L) {
            // Sin animación: aplicar estado final inmediatamente (reducir movimiento).
            target.alpha = 1f
            return
        }
        target.alpha = 0f
        target.animate().alpha(1f).setDuration(duration).start()
    }

    /**
     * Devuelve true si el usuario pidió reducir/quitar animaciones del sistema.
     * Lee la escala global de animación sin requerir permisos especiales.
     */
    private fun shouldReduceMotion(): Boolean {
        return try {
            Settings.Global.getFloat(
                requireContext().contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Gesto de tres toques: activa/desactiva el modo privado.
     *
     * La zona ya está garantizada por [binding.viewGestureZone]; aquí solo se cuenta
     * la ráfaga dentro de una ventana de 1200 ms. No hay botón visible: el único
     * indicador es el punto sutil al activarse.
     */
    private fun handleTap() {
        val now = SystemClock.uptimeMillis()
        tapCount = if (lastTapTime == 0L || now - lastTapTime > 1200) 1 else tapCount + 1
        lastTapTime = now

        if (tapCount >= 3) {
            tapCount = 0
            lastTapTime = 0L
            statsViewModel.togglePrivateMode()
        }
    }

    // MenuProvider heredado de AbsMainActivityFragment: el PNG lo cubre el FAB y
    // acá van las dos salidas de datos (D5).
    override fun onCreateMenu(menu: android.view.Menu, menuInflater: android.view.MenuInflater) {
        menuInflater.inflate(R.menu.menu_stats, menu)
    }

    override fun onMenuItemSelected(menuItem: android.view.MenuItem): Boolean =
        when (menuItem.itemId) {
            R.id.action_export_csv -> {
                exportData(asJson = false)
                true
            }
            R.id.action_export_json -> {
                exportData(asJson = true)
                true
            }
            else -> false
        }

    /**
     * Arma y comparte el archivo. Usa el MISMO rango y el MISMO modo público/privado
     * que la pantalla muestra, para que lo exportado coincida con lo que se ve.
     */
    private fun exportData(asJson: Boolean) {
        val from = statsViewModel.fromMs.value ?: 0L
        val to = statsViewModel.toMs.value ?: System.currentTimeMillis()
        val includeVault = statsViewModel.includeVault.value ?: false
        val activity = requireActivity()
        lifecycleScope.launch {
            val events = statsRepository.getEvents(from, to, includeVault)
            if (events.isEmpty()) {
                showToast(R.string.stats_export_empty, Toast.LENGTH_LONG)
                return@launch
            }
            if (asJson) {
                StatsDataExporter.exportJson(
                    activity,
                    events,
                    statsViewModel.metrics.value,
                    from,
                    to,
                    includeVault
                )
            } else {
                StatsDataExporter.exportCsv(activity, events, from, to, includeVault)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // ════════════════════════════════════════════════════════════════════════════════
    // Adapters internos (una fila por ítem, colores del tema, sin hardcodear).
    // ════════════════════════════════════════════════════════════════════════════════

    /** Adapter mínimo de una columna de texto para las listas "Top". */
    private class SimpleTextAdapter : RecyclerView.Adapter<SimpleTextAdapter.RowHolder>() {

        private val items = mutableListOf<String>()

        fun submit(newItems: List<String>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val textView = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                )
                setPadding(0, dp(parent.context, 6), 0, dp(parent.context, 6))
                textSize = 15f
            }
            return RowHolder(textView)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            holder.textView.text = items[position]
        }

        override fun getItemCount(): Int = items.size

        class RowHolder(val textView: TextView) : RecyclerView.ViewHolder(textView)

        private fun dp(context: android.content.Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()
    }

    /** D2: adapter de top géneros (usa item_stat_genre.xml, colores del tema). */
    private class GenreAdapter : RecyclerView.Adapter<GenreAdapter.RowHolder>() {

        private val items = mutableListOf<TopGenreRow>()

        fun submit(newItems: List<TopGenreRow>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_stat_genre, parent, false)
            return RowHolder(view)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val g = items[position]
            holder.tvGenre.text = g.genre.capitalize()
            holder.tvPlays.text = "${g.plays} reproducciones · ${g.minutes} min"
        }

        override fun getItemCount(): Int = items.size

        class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvGenre: TextView = view.findViewById(R.id.tv_genre)
            val tvPlays: TextView = view.findViewById(R.id.tv_genre_plays)
        }
    }

    /** D3: adapter de emociones con barra de progreso (usa item_stat_emotion.xml). */
    private class EmotionAdapter : RecyclerView.Adapter<EmotionAdapter.RowHolder>() {

        private val items = mutableListOf<Map.Entry<String, Float>>()

        fun submit(newDistribution: Map<String, Float>) {
            items.clear()
            items.addAll(newDistribution.entries.sortedByDescending { it.value })
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_stat_emotion, parent, false)
            return RowHolder(view)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val (key, pct) = items[position]
            holder.tvName.text = emotionLabel(key)
            holder.tvPct.text = "${pct.toInt()}%"
            holder.progress.max = 100
            holder.progress.progress = pct.coerceIn(0f, 100f).toInt()
            // colorPrimary y colorSurface ya vienen del tema en el layout (progressTint).
        }

        override fun getItemCount(): Int = items.size

        /** Convierte la clave de mood (ej. "energetic") en un label legible para el usuario. */
        private fun emotionLabel(key: String): String = when (key.lowercase()) {
            "happy" -> "Feliz"
            "sad" -> "Triste"
            "calm" -> "Tranquila"
            "energetic" -> "Enérgica"
            "aggressive" -> "Intensa"
            "romantic" -> "Romántica"
            else -> key.capitalize()
        }

        class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tv_emotion_name)
            val tvPct: TextView = view.findViewById(R.id.tv_emotion_pct)
            val progress: ProgressBar = view.findViewById(R.id.pb_emotion)
        }
    }

    /** Primera letra mayúscula, resto igual. */
    private fun String.capitalize(): String =
        if (isEmpty()) this else this[0].uppercase() + substring(1)
}
