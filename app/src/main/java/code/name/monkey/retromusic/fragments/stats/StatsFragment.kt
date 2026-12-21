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
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.lifecycle.Lifecycle
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentStatsBinding
import code.name.monkey.retromusic.fragments.base.AbsMainActivityFragment
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * Pantalla de estadísticas tipo Wrapped (MVP).
 *
 * Muestra métricas agregadas sobre [PlayEventEntity]:
 * - pública por defecto (sin canciones del baúl);
 * - privada con el gesto de tres toques en zona designada (esquina superior derecha,
 *   sin botón visible, indicador sutil).
 *
 * Incluye FAB para compartir la tarjeta como imagen (PNG) vía [StatsCardExporter].
 */
class StatsFragment : AbsMainActivityFragment(R.layout.fragment_stats),
    MenuProvider, View.OnTouchListener {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!

    private val statsViewModel by viewModel<StatsViewModel>()

    private lateinit var songsAdapter: ArrayAdapter<String>
    private lateinit var artistsAdapter: ArrayAdapter<String>

    /** Detector de gesto: 3 taps en <1200 ms en zona designada → modo privado. */
    private lateinit var gestureDetector: GestureDetector
    private var lastTapTime = 0L
    private var tapCount = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.STARTED)

        // Toolbar como ActionBar (tema oscuro del AppBarLayout).
        val activity = requireActivity()
        if (activity is AppCompatActivity) {
            activity.setSupportActionBar(binding.toolbar)
            activity.supportActionBar?.setDisplayHomeAsUpEnabled(false)
            activity.supportActionBar?.setDisplayShowHomeEnabled(false)
        }
        binding.collapsingToolbar.title = getString(R.string.stats_title)

        songsAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1)
        artistsAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1)

        binding.rvTopSongs.adapter = songsAdapter
        binding.rvTopArtists.adapter = artistsAdapter

        binding.viewPrivateIndicator.visibility = View.GONE

        // Zona designada para los 3 toques: tercio superior derecho del fragment.
        binding.root.setOnTouchListener(this)
        gestureDetector = GestureDetector(requireContext(), object :
            GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                handleTap(e)
                return true
            }
        })

        // FAB: compartir tarjeta como imagen.
        binding.fabShare.setOnClickListener {
            StatsCardExporter.exportAndShare(activity, binding.root)
        }

        statsViewModel.metrics.observe(viewLifecycleOwner) { metrics ->
            if (metrics == null) return@observe
            binding.tvTotalMinutes.text = getString(R.string.stats_minutes, metrics.totalMinutes)
            binding.tvSongs.text = getString(R.string.stats_songs_count, metrics.distinctSongs)
            binding.tvArtists.text = getString(R.string.stats_artists_count, metrics.distinctArtists)
            binding.tvDays.text = getString(R.string.stats_days_count, metrics.activeDays)

            val songs = metrics.topSongs.map { "$it.title — ${it.artist} (${it.plays}x)" }
            val artistLines = metrics.topArtists.map { "${it.artist} (${it.plays}x)" }
            songsAdapter.clear(); songsAdapter.addAll(songs); songsAdapter.notifyDataSetChanged()
            artistsAdapter.clear(); artistsAdapter.addAll(artistLines); artistsAdapter.notifyDataSetChanged()

            binding.tvSkipRate.text = getString(R.string.stats_skip_rate, (metrics.skipRate * 100).toInt())
        }

        statsViewModel.includeVault.observe(viewLifecycleOwner) { isPrivate ->
            binding.viewPrivateIndicator.visibility =
                if (isPrivate == true) View.VISIBLE else View.GONE
        }

        statsViewModel.loading.observe(viewLifecycleOwner) { /* placeholder */ }

        // Rango predeterminado: último año.
        val (from, to) = StatsViewModel.Companion.defaultRange()
        statsViewModel.setRange(from, to)
    }

    /**
     * Gesto de tres toques: activa/desactiva el modo privado.
     * Zona designada: tercio superior derecho de la pantalla. Ventana de 1200 ms entre taps.
     * No hay botón visible: el único indicador es el punto de color sutil al activarse.
     */
    private fun handleTap(e: MotionEvent): Boolean {
        val now = System.currentTimeMillis()
        val width = binding.root.width
        val height = binding.root.height
        val inZone = e.x > width * 0.6f && e.y < height * 0.33f

        if (!inZone) {
            tapCount = 0
            lastTapTime = 0L
            return true
        }

        if (lastTapTime == 0L || now - lastTapTime > 1200) {
            tapCount = 1
        } else {
            tapCount++
        }
        lastTapTime = now

        if (tapCount >= 3) {
            tapCount = 0
            lastTapTime = 0L
            statsViewModel.togglePrivateMode()
        }
        return true
    }

    override fun onTouch(v: View?, event: MotionEvent?): Boolean {
        if (event != null) {
            gestureDetector.onTouchEvent(event)
        }
        return true
    }

    override fun onCreateMenu(menu: android.view.Menu, menuInflater: android.view.MenuInflater) {
        // Sin ítems de menú por ahora (el FAB de compartir cubre la acción principal).
    }

    override fun onMenuItemSelected(menuItem: android.view.MenuItem): Boolean = false

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
