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
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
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
import code.name.monkey.retromusic.extensions.showToast
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * Pantalla de estadísticas tipo Wrapped (MVP).
 *
 * - pública por defecto (sin canciones del baúl);
 * - privada con el gesto de tres toques sobre la zona designada (esquina superior derecha,
 *   sin botón visible, indicador sutil);
 * - FAB para exportar la tarjeta como imagen PNG.
 */
class StatsFragment : AbsMainActivityFragment(R.layout.fragment_stats) {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!

    private val statsViewModel: StatsViewModel by viewModel()
    private val statsRepository by inject<StatsRepository>()

    private val songsAdapter = SimpleTextAdapter()
    private val artistsAdapter = SimpleTextAdapter()

    /** Detector de gesto: 3 taps en <1200 ms → modo privado. */
    private lateinit var gestureDetector: GestureDetector
    private var lastTapTime = 0L
    private var tapCount = 0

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
        }

        statsViewModel.includeVault.observe(viewLifecycleOwner) { isPrivate ->
            binding.viewPrivateIndicator.visibility =
                if (isPrivate == true) View.VISIBLE else View.GONE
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
}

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
