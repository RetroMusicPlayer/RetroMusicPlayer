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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentVaultPickerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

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
    }

    private fun onFolderSelected(treeUri: Uri) {
        lifecycleScope.launch {
            val uris = withContext(Dispatchers.IO) { collectAudioUris(treeUri) }
            val added = withContext(Dispatchers.IO) {
                uris.count { uri -> vaultRepository.addToVault(uri) != null }
            }
            showToast(getString(R.string.vault_added_files, added))
        }
    }

    private fun addFiles(uris: List<Uri>) {
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.count { uri -> vaultRepository.addToVault(uri) != null }
            }
            showToast(getString(R.string.vault_added_files, added))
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
