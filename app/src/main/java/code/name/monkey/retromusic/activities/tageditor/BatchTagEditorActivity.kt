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
package code.name.monkey.retromusic.activities.tageditor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import code.name.monkey.retromusic.model.AudioTagInfo
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.util.TitleCleaner
import code.name.monkey.retromusic.databinding.ActivityBatchTagEditorBinding
import code.name.monkey.retromusic.extensions.showToast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey as JaudioFieldKey
import java.io.File
import java.util.LinkedHashMap

/**
 * A4 — Editor de tags por lotes.
 *
 * Recibe una lista de rutas (`EXTRA_PATHS`) y permite editar varios archivos a la vez:
 * 1. El usuario elige qué archivos del lote quiere editar (todos seleccionados por defecto).
 * 2. Abre un diálogo con los campos a cambiar (título, artista, álbum, género, año).
 *    Los campos vacíos no se tocan.
 * 3. Muestra un preview del diff antes/aplicar.
 * 4. Al confirmar, escribe con [TagWriter] y guarda un snapshot para [deshacer].
 *
 * Ningún archivo se modifica sin que el usuario vea y confirme el preview.
 */
class BatchTagEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBatchTagEditorBinding
    private lateinit var adapter: BatchFileAdapter

    /** Rutas de los archivos del lote. */
    private lateinit var songPaths: List<String>
    /** Títulos para mostrar (pueden venir del receptor). */
    private lateinit var songTitles: List<String>

    /** Qué archivos del lote están seleccionados. */
    private val selectedPaths = mutableSetOf<String>()

    /** Snapshot para undo: path -> campo -> valor original. */
    private val undoSnapshot = LinkedHashMap<String, LinkedHashMap<JaudioFieldKey, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBatchTagEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val intent = intent ?: return
        songPaths = intent.getStringArrayListExtra(EXTRA_PATHS) ?: emptyList()
        songTitles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: songPaths.map { File(it).name }

        if (songPaths.isEmpty()) {
            showToast(R.string.batch_tag_empty, Toast.LENGTH_SHORT)
            finish()
            return
        }

        selectedPaths.addAll(songPaths)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = getString(R.string.batch_tag_title, songPaths.size)

        adapter = BatchFileAdapter(this, songPaths, songTitles, selectedPaths)
        binding.listFiles.adapter = adapter

        binding.btnSelectAll.setOnClickListener {
            selectedPaths.clear()
            selectedPaths.addAll(songPaths)
            adapter.notifyDataSetChanged()
        }

        binding.btnEditTags.setOnClickListener {
            if (selectedPaths.isEmpty()) {
                showToast(R.string.batch_tag_empty_selection, Toast.LENGTH_SHORT)
                return@setOnClickListener
            }
            openEditDialog()
        }

        binding.btnUndo.setOnClickListener {
            if (undoSnapshot.isEmpty()) {
                showToast(R.string.batch_tag_nothing_to_undo, Toast.LENGTH_SHORT)
                return@setOnClickListener
            }
            confirmUndo()
        }
        binding.btnCleanTitles.setOnClickListener { previewCleanTitles() }
        updateUndoButton()
    }

    /** A1 — Previsualiza y aplica la limpieza de sufijos basura ("Official Video", "320K", "HD"). */
    private fun previewCleanTitles() {
        if (selectedPaths.isEmpty()) {
            showToast(R.string.batch_tag_empty_selection, Toast.LENGTH_SHORT)
            return
        }

        val changes = LinkedHashMap<String, Pair<String, String>>()
        for (path in selectedPaths) {
            val current = readTags(path)[JaudioFieldKey.TITLE] ?: ""
            val cleaned = TitleCleaner.clean(current)
            if (current.isNotBlank() && cleaned != current) {
                changes[path] = current to cleaned
            }
        }

        if (changes.isEmpty()) {
            showToast(R.string.batch_tag_nothing_to_clean, Toast.LENGTH_SHORT)
            return
        }

        val lines = changes.map { (path, pair) ->
            val (old, new) = pair
            "• ${File(path).name}\n    $old → $new"
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.batch_tag_clean_preview_title)
            .setMessage(lines.joinToString("\n"))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.batch_tag_clean_apply) { _, _ ->
                applyCleanedTitles(changes)
            }
            .show()
    }

    /** Escribe los títulos limpios por archivo; guarda snapshot para que Deshacer siga funcionando. */
    private fun applyCleanedTitles(changes: Map<String, Pair<String, String>>) {
        undoSnapshot.clear()
        for (path in changes.keys) {
            undoSnapshot[path] = LinkedHashMap(readTags(path))
        }

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                for ((path, pair) in changes) {
                    val info = code.name.monkey.retromusic.model.AudioTagInfo(
                        filePaths = listOf(path),
                        fieldKeyValueMap = mapOf(JaudioFieldKey.TITLE to pair.second),
                        artworkInfo = null
                    )
                    TagWriter.writeTagsToFiles(this@BatchTagEditorActivity, info)
                }
            }
            withContext(Dispatchers.Main) {
                adapter.notifyDataSetChanged()
                updateUndoButton()
                showToast(R.string.batch_tag_cleaned, Toast.LENGTH_SHORT)
            }
        }
    }

    /** Abre el diálogo de edición por lotes. Los campos vacíos no se escriben. */
    private fun openEditDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_batch_tag_edit, null, false)
        val etTitle = view.findViewById<android.widget.EditText>(R.id.et_batch_title)
        val etArtist = view.findViewById<android.widget.EditText>(R.id.et_batch_artist)
        val etAlbum = view.findViewById<android.widget.EditText>(R.id.et_batch_album)
        val etGenre = view.findViewById<android.widget.EditText>(R.id.et_batch_genre)
        val etYear = view.findViewById<android.widget.EditText>(R.id.et_batch_year)

        // Rellenar con los valores del primer archivo seleccionado (referencia visual).
        val firstPath = selectedPaths.first()
        val firstTags = readTags(firstPath)
        etTitle.setText(firstTags[JaudioFieldKey.TITLE] ?: "")
        etArtist.setText(firstTags[JaudioFieldKey.ARTIST] ?: "")
        etAlbum.setText(firstTags[JaudioFieldKey.ALBUM] ?: "")
        etGenre.setText(firstTags[JaudioFieldKey.GENRE] ?: "")
        etYear.setText(firstTags[JaudioFieldKey.YEAR] ?: "")

        AlertDialog.Builder(this)
            .setTitle(R.string.batch_tag_edit_title)
            .setView(view)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.batch_tag_apply) { _, _ ->
                val changes = mutableMapOf<JaudioFieldKey, String>()
                if (etTitle.text.toString().isNotBlank()) changes[JaudioFieldKey.TITLE] = etTitle.text.toString()
                if (etArtist.text.toString().isNotBlank()) changes[JaudioFieldKey.ARTIST] = etArtist.text.toString()
                if (etAlbum.text.toString().isNotBlank()) changes[JaudioFieldKey.ALBUM] = etAlbum.text.toString()
                if (etGenre.text.toString().isNotBlank()) changes[JaudioFieldKey.GENRE] = etGenre.text.toString()
                if (etYear.text.toString().isNotBlank()) changes[JaudioFieldKey.YEAR] = etYear.text.toString()

                if (changes.isEmpty()) {
                    showToast(R.string.batch_tag_no_changes, Toast.LENGTH_SHORT)
                    return@setPositiveButton
                }

                showPreviewDialog(changes, etTitle.text.toString(), etArtist.text.toString(),
                    etAlbum.text.toString(), etGenre.text.toString(), etYear.text.toString())
            }
            .show()
    }

    /** Muestra el preview del diff para cada archivo seleccionado. */
    private fun showPreviewDialog(
        changes: Map<JaudioFieldKey, String>,
        newTitle: String, newArtist: String, newAlbum: String, newGenre: String, newYear: String
    ) {
        val lines = mutableListOf<String>()
        for (path in selectedPaths) {
            val current = readTags(path)
            val fileName = File(path).name
            val sb = StringBuilder("• $fileName\n")
            var changed = false
            for ((field, newValue) in changes) {
                val currentValue = current[field] ?: ""
                if (currentValue != newValue) {
                    sb.append("    ${fieldName(field)}: \"$currentValue\" → \"$newValue\"\n")
                    changed = true
                }
            }
            if (changed) lines.add(sb.toString())
        }

        if (lines.isEmpty()) {
            showToast(R.string.batch_tag_no_changes_detected, Toast.LENGTH_SHORT)
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.batch_tag_preview_title)
            .setMessage(lines.joinToString("\n"))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.batch_tag_apply_preview) { _, _ ->
                applyChanges(changes, newTitle, newArtist, newAlbum, newGenre, newYear)
            }
            .show()
    }

    /** Escribe los cambios en los archivos seleccionados y guarda snapshot para undo. */
    private fun applyChanges(
        changes: Map<JaudioFieldKey, String>,
        newTitle: String, newArtist: String, newAlbum: String, newGenre: String, newYear: String
    ) {
        // Guardar snapshot ANTES de escribir (para el undo).
        undoSnapshot.clear()
        for (path in selectedPaths) {
            undoSnapshot[path] = LinkedHashMap(readTags(path))
        }

        val fieldKeyValueMap = LinkedHashMap<JaudioFieldKey, String>()
        for ((field, value) in changes) {
            fieldKeyValueMap[field] = value
        }

        val info = code.name.monkey.retromusic.model.AudioTagInfo(
            filePaths = selectedPaths.toList(),
            fieldKeyValueMap = fieldKeyValueMap,
            artworkInfo = null
        )

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                TagWriter.writeTagsToFiles(this@BatchTagEditorActivity, info)
            }
            withContext(Dispatchers.Main) {
                // Refresh: re-leer para que el preview siguiente sea correcto.
                adapter.notifyDataSetChanged()
                updateUndoButton()
                showToast(R.string.batch_tag_applied, Toast.LENGTH_SHORT)
            }
        }
    }

    /** Confirma y ejecuta el undo (re-escribe los valores originales). */
    private fun confirmUndo() {
        AlertDialog.Builder(this)
            .setTitle(R.string.batch_tag_undo_title)
            .setMessage(R.string.batch_tag_undo_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.batch_tag_undo_apply) { _, _ ->
                performUndo()
            }
            .show()
    }

    private fun performUndo() {
        val changes = mutableMapOf<JaudioFieldKey, String>()
        for ((path, originals) in undoSnapshot) {
            for ((field, value) in originals) {
                changes[field] = value
            }
        }

        val fieldKeyValueMap = LinkedHashMap<JaudioFieldKey, String>()
        for ((field, value) in changes) {
            fieldKeyValueMap[field] = value
        }

        val info = code.name.monkey.retromusic.model.AudioTagInfo(
            filePaths = undoSnapshot.keys.toList(),
            fieldKeyValueMap = fieldKeyValueMap,
            artworkInfo = null
        )

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                TagWriter.writeTagsToFiles(this@BatchTagEditorActivity, info)
            }
            withContext(Dispatchers.Main) {
                undoSnapshot.clear()
                adapter.notifyDataSetChanged()
                updateUndoButton()
                showToast(R.string.batch_tag_undone, Toast.LENGTH_SHORT)
            }
        }
    }

    private fun updateUndoButton() {
        binding.btnUndo.isEnabled = undoSnapshot.isNotEmpty()
    }

    /** Lee los tags actuales de un archivo. */
    private fun readTags(path: String): Map<JaudioFieldKey, String> {
        return try {
            val tag = AudioFileIO.read(File(path)).tagOrCreateAndSetDefault
            mapOf(
                JaudioFieldKey.TITLE to (tag.getFirst(JaudioFieldKey.TITLE) ?: ""),
                JaudioFieldKey.ARTIST to (tag.getFirst(JaudioFieldKey.ARTIST) ?: ""),
                JaudioFieldKey.ALBUM to (tag.getFirst(JaudioFieldKey.ALBUM) ?: ""),
                JaudioFieldKey.GENRE to (tag.getFirst(JaudioFieldKey.GENRE) ?: ""),
                JaudioFieldKey.YEAR to (tag.getFirst(JaudioFieldKey.YEAR) ?: "")
            )
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun fieldName(field: JaudioFieldKey): String = when (field) {
        JaudioFieldKey.TITLE -> "Título"
        JaudioFieldKey.ARTIST -> "Artista"
        JaudioFieldKey.ALBUM -> "Álbum"
        JaudioFieldKey.GENRE -> "Género"
        JaudioFieldKey.YEAR -> "Año"
        else -> field.toString()
    }

    companion object {
        const val EXTRA_PATHS = "batch_tag_paths"
        const val EXTRA_TITLES = "batch_tag_titles"

        fun intent(context: Context, paths: List<String>, titles: List<String>): Intent {
            return Intent(context, BatchTagEditorActivity::class.java).apply {
                putStringArrayListExtra(EXTRA_PATHS, paths.toCollection(ArrayList()))
                putStringArrayListExtra(EXTRA_TITLES, titles.toCollection(ArrayList()))
            }
        }
    }
}

/** Adaptador simple: lista de archivos con checkbox para seleccionar/deseleccionar del lote. */
private class BatchFileAdapter(
    context: Context,
    private val paths: List<String>,
    private val titles: List<String>,
    private val selected: MutableSet<String>
) : ArrayAdapter<String>(context, 0, paths) {

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(parent.context)
            .inflate(android.R.layout.simple_list_item_multiple_choice, parent, false)
        val path = paths[position]
        val title = titles[position]
        val cb = view as CheckBox
        cb.text = if (titles[position].isNotEmpty()) title else File(path).name
        cb.isChecked = selected.contains(path)
        cb.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) selected.add(path) else selected.remove(path)
        }
        return view
    }
}