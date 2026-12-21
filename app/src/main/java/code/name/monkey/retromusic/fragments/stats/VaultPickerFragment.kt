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

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.Nullable
import androidx.fragment.app.Fragment
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.FragmentVaultPickerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Selector de carpetas/archivos de audio para el baúl privado (SAF).
 *
 * El usuario elige una carpeta o archivos; el fragment los añade al baúl vía
 * [VaultRepository.addToVault]. No hay botón de "vaciar baúl": todo requiere confirmación.
 */
class VaultPickerFragment : Fragment(R.layout.fragment_vault_picker) {

    private var _binding: FragmentVaultPickerBinding? = null
    private val binding get() = _binding!!

    private val pickFolder = registerForActivityResult(OpenDocumentTree()) { uri ->
        uri?.let { onFolderSelected(it) }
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
            pickFolder.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
        }
        binding.btnPickFiles.setOnClickListener {
            // Se abre en una fase posterior (ACTION_OPEN_DOCUMENT múltiple).
        }
    }

    private suspend fun onFolderSelected(uri: Uri) {
        withContext(Dispatchers.IO) {
            // En fase 1 se añade la carpeta como referencia; los archivos se listan al reproducir.
            // Se persiste el URI persistible para acceso futuro.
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
