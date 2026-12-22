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
package code.name.monkey.retromusic.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.ActivityDuplicateScanBinding
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.repository.DuplicateGroup
import code.name.monkey.retromusic.repository.DuplicateScanRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import org.koin.android.ext.android.inject

/**
 * C4 — Pantalla de duplicados por huella acústica.
 *
 * Escanea la biblioteca en busca de canciones que suenan igual (mismo tema aunque
 * no sean idénticas bit a bit: 320↔128 kbps, versiones en vivo, re-subidas).
 * Nunca borra ni mueve archivos (Regla 9): solo reporta grupos para que el usuario
 * decida qué hacer con ellos.
 */
class DuplicateScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDuplicateScanBinding
    private val duplicateScanRepository by inject<DuplicateScanRepository>()
    private val adapter = DuplicateGroupAdapter()

    /** Coroutine propio: se cancela al salir para no seguir escaneando con la vista muerta. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Job del escaneo en curso (para poder cancelarlo desde el botón Cancelar). */
    private var scanJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDuplicateScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.duplicate_scan_title)

        binding.listGroups.adapter = adapter

        binding.btnScan.setOnClickListener { startScan() }
        binding.btnCancel.setOnClickListener {
            scanJob?.cancel()
            scanJob = null
            binding.btnScan.isEnabled = true
            binding.btnCancel.isEnabled = false
            binding.tvStatus.text = getString(R.string.duplicate_cancelled)
            showToast(R.string.duplicate_cancelled, Toast.LENGTH_SHORT)
        }

        binding.btnScan.isEnabled = true
        binding.btnCancel.isEnabled = false

        // Si ya hay un escaneo previo, mostrarlo sin volver a escanear.
        scope.launch {
            val groups = duplicateScanRepository.groups()
            if (groups.isNotEmpty()) {
                adapter.submit(groups)
                binding.tvGroupsCount.text = getString(
                    R.string.duplicate_scan_done,
                    groups.size
                )
            }
        }
    }

    private fun startScan() {
        binding.btnScan.isEnabled = false
        binding.btnCancel.isEnabled = true
        binding.tvGroupsCount.text = getString(R.string.duplicate_scan_progress, 0, 0)
        binding.tvStatus.text = ""
        adapter.submit(emptyList())

        scanJob = scope.launch {
            val result = duplicateScanRepository.scan(
                progress = { processed, total ->
                    // El callback viene desde Dispatchers.IO; la UI va al hilo principal.
                    runOnUiThread {
                        binding.tvGroupsCount.text = getString(
                            R.string.duplicate_scan_progress, processed, total
                        )
                    }
                },
                // C4: pasa el Job del escaneo para que «Cancelar» corte la cooperación
                // dentro del repositorio (entre canciones) y no solo abandone la UI.
                job = coroutineContext[Job]
            )
            // El resultado llega desde Dispatchers.IO; volvemos al hilo principal.
            binding.btnScan.isEnabled = true
            binding.btnCancel.isEnabled = false

            adapter.submit(result.groups)

            if (result.cancelled) {
                binding.tvStatus.text = getString(R.string.duplicate_cancelled)
            } else if (result.groups.isEmpty()) {
                binding.tvStatus.text = getString(R.string.duplicate_scan_none)
                binding.tvGroupsCount.text = getString(R.string.duplicate_scan_done, 0)
            } else {
                binding.tvStatus.text = ""
                binding.tvGroupsCount.text = getString(
                    R.string.duplicate_scan_done,
                    result.groups.size
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        fun newIntent(context: Context): Intent =
            Intent(context, DuplicateScanActivity::class.java)
    }
}

/** Adaptador de grupos de duplicados: una fila por grupo con el representante y los miembros. */
private class DuplicateGroupAdapter :
    RecyclerView.Adapter<DuplicateGroupAdapter.ViewHolder>() {

    private val items = mutableListOf<DuplicateGroup>()

    fun submit(newItems: List<DuplicateGroup>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(android.R.layout.simple_list_item_2, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val group = items[position]
        val representative = group.representative
        val members = group.members
        holder.text1.text = "${representative.song.title} - ${representative.song.artistName}"
        holder.text2.text = "${group.size} canciones · ${(group.score * 100).toInt()}% similitud · ${members.size} copia${if (members.size != 1) "s" else ""}"
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val text1: TextView = view.findViewById(android.R.id.text1)
        val text2: TextView = view.findViewById(android.R.id.text2)
    }
}