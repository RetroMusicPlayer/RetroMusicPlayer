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

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.db.VaultItemEntity
import code.name.monkey.retromusic.databinding.FragmentVaultPickerBinding
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import java.io.File

/**
 * Selector de carpetas/archivos de audio para el baúl privado (SAF).
 *
 * El usuario elige una carpeta (árbol SAF) o archivos sueltos; los archivos de audio se
 * copian a `filesDir/vault/` vía [VaultRepository.addToVault] y se registran en `vault_items`.
 * No hay botón de "vaciar baúl": borrar originales requiere confirmación explícita.
 */
class VaultPickerFragment : Fragment(R.layout.fragment_vault_picker) {

    private var _binding: FragmentVaultPickerBinding? = null
    private val binding get() = _binding!!

    private val vaultRepository: VaultRepository by inject()

    /** Lista de lo ya guardado en el baúl (F3). */
    private val vaultAdapter = VaultItemAdapter(
        onPlay = { item -> MusicPlayerRemote.playFromVault(item.id) },
        onDelete = { item -> confirmDelete(item) }
    )

    /** Carpeta completa: se abre el árbol SAF y se recorren los hijos. */
    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let { onFolderSelected(it) }
    }

    /** Archivos sueltos: ACTION_OPEN_DOCUMENT con multi-selección. */
    private val pickFiles = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) addFiles(uris.toList())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVaultPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnPickFolder.setOnClickListener {
            pickFolder.launch(null)
        }
        binding.btnPickFiles.setOnClickListener {
            pickFiles.launch(arrayOf("audio/*"))
        }

        binding.rvVault.adapter = vaultAdapter

        // F3: reproducir todo el baúl, en orden o aleatorio.
        binding.btnPlayAll.setOnClickListener { playVault(shuffle = false) }
        binding.btnShuffle.setOnClickListener { playVault(shuffle = true) }

        reloadVault()
    }

    /** Vuelve a leer el baúl y refresca la lista (y los botones de reproducción). */
    private fun reloadVault() {
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { vaultRepository.listAll() }
            if (!isAdded) return@launch
            vaultAdapter.submit(items)
            val empty = items.isEmpty()
            binding.tvVaultEmpty.visibility = if (empty) View.VISIBLE else View.GONE
            binding.btnPlayAll.isEnabled = !empty
            binding.btnShuffle.isEnabled = !empty
        }
    }

    private fun playVault(shuffle: Boolean) {
        val ids = vaultAdapter.currentIds()
        if (ids.isEmpty()) {
            showToast(getString(R.string.vault_nothing_to_play))
            return
        }
        MusicPlayerRemote.playVaultQueue(ids, shuffle)
    }

    /** Regla 9: nada se borra sin confirmación explícita. */
    private fun confirmDelete(item: VaultItemEntity) {
        val name = item.customTitle ?: File(item.blobPath).nameWithoutExtension
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.vault_item_delete)
            .setMessage(getString(R.string.vault_delete_confirm, name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> deleteItem(item.id) }
            .show()
            .colorButtons()
    }

    private fun deleteItem(itemId: Long) {
        lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) { vaultRepository.deleteItem(itemId) }
            if (deleted != null) {
                // Saca la canción de la cola si estaba sonando (F3).
                MusicPlayerRemote.onVaultItemDeleted(itemId)
                showToast(getString(R.string.vault_item_deleted))
                reloadVault()
            }
        }
    }

    private fun onFolderSelected(treeUri: Uri) {
        lifecycleScope.launch {
            val uris = withContext(Dispatchers.IO) { collectAudioUris(treeUri) }
            val added = withContext(Dispatchers.IO) {
                uris.count { uri -> vaultRepository.addToVault(uri) != null }
            }
            showToast(getString(R.string.vault_added_files, added))
            reloadVault()
        }
    }

    private fun addFiles(uris: List<Uri>) {
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.count { uri -> vaultRepository.addToVault(uri) != null }
            }
            showToast(getString(R.string.vault_added_files, added))
            reloadVault()
        }
    }

    /**
     * Recorre el árbol SAF y devuelve los Uris de los archivos de audio encontrados.
     * Usa [DocumentsContract] (no depende de androidx.documentfile).
     */
    private fun collectAudioUris(treeUri: Uri): List<Uri> {
        val resolver = requireContext().contentResolver
        try {
            resolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            // El proveedor no permite permisos persistibles; el acceso dura esta ejecución.
        }

        val out = mutableListOf<Uri>()
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            ) ?: return out

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )

        val pending = ArrayDeque<Pair<String, String?>>() // docId to mimeType
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0)
                val mime = cursor.getString(1)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    pending.add(docId to mime)
                } else if (isAudioDoc(mime, cursor.getString(2))) {
                    out.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                }
            }
        }

        // Niveles anidados (profundidad acotada para no recorrer árboles gigantes).
        var depth = 0
        while (pending.isNotEmpty() && depth < 8) {
            depth++
            val docId = pending.removeFirst().first
            val nestedUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                ?: continue
            resolver.query(nestedUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0)
                    val mime = cursor.getString(1)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pending.add(childId to mime)
                    } else if (isAudioDoc(mime, cursor.getString(2))) {
                        out.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, childId))
                    }
                }
            }
        }
        return out
    }

    private fun isAudioDoc(mime: String?, name: String?): Boolean {
        if (mime != null && mime.startsWith("audio/")) return true
        val lower = name?.lowercase() ?: return false
        return lower.endsWith(".mp3") || lower.endsWith(".flac") ||
            lower.endsWith(".m4a") || lower.endsWith(".ogg") ||
            lower.endsWith(".opus") || lower.endsWith(".wav") ||
            lower.endsWith(".aac") || lower.endsWith(".wma")
    }

    private fun showToast(message: String) {
        if (isAdded) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        fun newInstance() = VaultPickerFragment()
    }
}

/**
 * Lista del baúl: un ítem por fila con el título (o el nombre de archivo si el usuario
 * no lo personalizó) y la duración. Tocar reproduce en privado (F3); mantener apretado
 * pregunta antes de quitar (Regla 9).
 */
private class VaultItemAdapter(
    private val onPlay: (VaultItemEntity) -> Unit,
    private val onDelete: (VaultItemEntity) -> Unit
) : RecyclerView.Adapter<VaultItemAdapter.VaultHolder>() {

    private val items = mutableListOf<VaultItemEntity>()

    fun submit(newItems: List<VaultItemEntity>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    /** Ids en el orden de la lista, para `playVaultQueue`. */
    fun currentIds(): List<Long> = items.map { it.id }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VaultHolder {
        val textView = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            )
            val pad = parent.context.resources.displayMetrics.density
            setPadding((pad * 8).toInt(), (pad * 14).toInt(), (pad * 8).toInt(), (pad * 14).toInt())
            textSize = 15f
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        return VaultHolder(textView)
    }

    override fun onBindViewHolder(holder: VaultHolder, position: Int) {
        val item = items[position]
        holder.textView.text = displayText(holder.textView.context, item)
        holder.textView.setOnClickListener { onPlay(item) }
        holder.textView.setOnLongClickListener {
            onDelete(item)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    private fun displayText(context: android.content.Context, item: VaultItemEntity): String {
        val name = item.customTitle ?: File(item.blobPath).nameWithoutExtension
        val minutes = item.durationMs / 60_000L
        return if (minutes > 0) "$name  ·  ${minutes} min" else name
    }

    class VaultHolder(val textView: TextView) : RecyclerView.ViewHolder(textView)
}
