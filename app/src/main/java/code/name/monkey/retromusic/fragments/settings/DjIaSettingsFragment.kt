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
package code.name.monkey.retromusic.fragments.settings

import android.app.Dialog
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ProgressBar
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.service.djia.LlmDjAdapter
import code.name.monkey.retromusic.service.djia.LlmPackConfig
import code.name.monkey.retromusic.service.djia.LlmPackManager
import code.name.monkey.retromusic.service.identify.AudioModelDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * DJ IA — Pantalla de Preferencias del copiloto.
 *
 * El eje de DJ IA es el LLM local descargable (Plan A), así que esta pantalla
 * expone el **Gestor de Pack DJ-LLM**: un botón único para descargar/actualizar
 * el modelo, el estado de lo instalado y un botón para borrar y liberar espacio.
 *
 * Sin pack instalado (o con RAM insuficiente) el DJ sigue funcionando en modo
 * determinista: esta pantalla nunca deja al usuario sin DJ, solo sin el análisis
 * del modelo. El modelo jamás se quema en el APK.
 */
class DjIaSettingsFragment : AbsSettingsFragment() {

    private val packManager by inject<LlmPackManager>()
    private val djAdapter by inject<LlmDjAdapter>()
    private val audioModelDownloader by inject<AudioModelDownloader>()

    /** Diálogo de progreso; se cierra si el usuario abandona la pantalla. */
    private var progressDialog: Dialog? = null

    /**
     * Alcance propio para la descarga, cancelado en [onDestroyView].
     *
     * Se prefiere a `Fragment.lifecycleScope` (que también existe en el proyecto)
     * porque ese vive atado al ciclo del fragment y no al de la vista: así la
     * descarga se aborta en el momento en que el usuario abandona la pantalla,
     * y el diálogo de progreso nunca intenta actualizarse sobre una vista muerta.
     */
    private val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Posts al hilo principal: el progreso llega desde Dispatchers.IO. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Igual que el resto de pantallas de settings del proyecto: carga el XML acá. */
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_dj_ia)
    }

    override fun invalidateSettings() {
        updatePackStatus()

        findPreference<Preference>(KEY_STATUS)?.isSelectable = false
        findPreference<Preference>(KEY_NOTE)?.isSelectable = false

        findPreference<Preference>(KEY_DOWNLOAD)?.setOnPreferenceClickListener {
            if (!packManager.isDownloading) startDownload()
            true
        }

        findPreference<Preference>(KEY_DELETE)?.setOnPreferenceClickListener {
            confirmDelete()
            true
        }

        setupAudioAi()
    }

    /**
     * C2 — descarga del modelo de clasificación de audio.
     *
     * MediaPipe Tasks Audio exige API 28, así que en Android 7/8 ocultamos la sección
     * completa: bajar 4 MB de un modelo que nunca se va a poder usar es regalar espacio.
     */
    private fun setupAudioAi() {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        findPreference<PreferenceCategory>(KEY_CATEGORY_AUDIO_AI)?.isVisible = supported
        for (key in listOf(KEY_AUDIO_STATUS, KEY_AUDIO_DOWNLOAD, KEY_AUDIO_REMOVE)) {
            findPreference<Preference>(key)?.isVisible = supported
        }
        if (!supported) return

        updateAudioAiStatus()
        findPreference<Preference>(KEY_AUDIO_DOWNLOAD)?.setOnPreferenceClickListener {
            if (!audioModelDownloader.isDownloading) startAudioAiDownload()
            true
        }
        findPreference<Preference>(KEY_AUDIO_REMOVE)?.setOnPreferenceClickListener {
            confirmAudioAiDelete()
            true
        }
    }

    private fun updateAudioAiStatus() {
        val status = findPreference<Preference>(KEY_AUDIO_STATUS) ?: return
        val installed = audioModelDownloader.installed()
        status.summary = if (installed != null) {
            getString(R.string.audio_ai_installed, installed.length() / MB)
        } else {
            getString(R.string.audio_ai_not_installed)
        }
    }

    private fun startAudioAiDownload() {
        val ctx = context ?: return
        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            setPadding(48, 48, 48, 24)
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.audio_ai_title)
            .setMessage(R.string.audio_ai_note)
            .setView(progressBar)
            .setCancelable(false)
            .show()
            .colorButtons()
        workScope.launch {
            // El progreso llega desde Dispatchers.IO: la UI va al hilo principal.
            val result = audioModelDownloader.download { fraction ->
                val percent = (fraction * 100).toInt().coerceIn(0, 100)
                mainHandler.post { progressBar.progress = percent }
            }
            dialog.dismiss()
            if (result.isSuccess) {
                showToast(R.string.audio_ai_downloaded, Toast.LENGTH_LONG)
            } else {
                showToast(
                    getString(R.string.audio_ai_download_error, result.exceptionOrNull()?.message ?: "?"),
                    Toast.LENGTH_LONG
                )
            }
            updateAudioAiStatus()
        }
    }

    private fun confirmAudioAiDelete() {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.audio_ai_remove)
            .setMessage(R.string.audio_ai_delete_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (audioModelDownloader.delete()) {
                    showToast(R.string.audio_ai_removed, Toast.LENGTH_LONG)
                }
                updateAudioAiStatus()
            }
            .show()
            .colorButtons()
    }

    /** Muestra qué pack hay instalado y cuánto ocupa, sin cargar el modelo. */
    private fun updatePackStatus() {
        val status = findPreference<Preference>(KEY_STATUS) ?: return
        val installed = packManager.installedPack()
        status.summary = if (installed != null) {
            getString(R.string.dj_ia_pack_installed, installed.name, installed.length() / MB)
        } else {
            getString(R.string.dj_ia_pack_not_installed)
        }
    }

    private fun startDownload() {
        val ctx = context ?: return
        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            setPadding(48, 48, 48, 24)
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.dj_ia_pack_title)
            .setMessage(R.string.dj_ia_pack_downloading_wait)
            .setView(progressBar)
            .setCancelable(false)
            .show()
            .colorButtons()
        progressDialog = dialog

        // Aviso de espacio ANTES de empezar: bajar 1 GB para a la mitad es mala UX.
        val free = packManager.availableBytes()
        if (free > 0 && free < LlmPackConfig.PRIMARY_SIZE) {
            dialog.dismiss()
            if (progressDialog === dialog) progressDialog = null
            showToast(
                getString(R.string.dj_ia_pack_error, "espacio insuficiente"),
                Toast.LENGTH_LONG
            )
            return
        }

        workScope.launch {
            val result = packManager.downloadPack(
                url = LlmPackConfig.PRIMARY_URL,
                onProgress = { fraction ->
                    // El callback llega desde Dispatchers.IO: la UI va al hilo principal.
                    val percent = (fraction * 100).toInt().coerceIn(0, 100)
                    mainHandler.post { progressBar.progress = percent }
                },
                expectedSize = LlmPackConfig.PRIMARY_SIZE,
                expectedSha256 = LlmPackConfig.PRIMARY_SHA256,
                targetName = LlmPackConfig.PRIMARY_FILE
            )
            // workScope ya vive en el hilo principal: esto corre en Main.
            dialog.dismiss()
            if (progressDialog === dialog) progressDialog = null
            if (result.isSuccess) {
                showToast(R.string.dj_ia_pack_ok, Toast.LENGTH_LONG)
            } else {
                showToast(
                    getString(R.string.dj_ia_pack_error, result.exceptionOrNull()?.message ?: "?"),
                    Toast.LENGTH_LONG
                )
            }
            updatePackStatus()
        }
    }

    private fun confirmDelete() {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.dj_ia_pack_delete)
            .setMessage(R.string.dj_ia_pack_delete_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (packManager.deletePack()) {
                    // Bajamos el modelo de memoria nativa: ya no existe el pack.
                    djAdapter.onBackground()
                    showToast(R.string.dj_ia_pack_deleted, Toast.LENGTH_LONG)
                }
                updatePackStatus()
            }
            .show()
            .colorButtons()
    }

    /** Al salir de la pantalla liberamos la memoria nativa del modelo si estaba cargada. */
    override fun onDestroyView() {
        super.onDestroyView()
        // Aborta la descarga en curso: el .part queda y se limpia al reintentar.
        workScope.cancel()
        if (progressDialog?.isShowing == true) {
            // La descarga queda abortada; el .part se limpia al reintentar.
            progressDialog?.dismiss()
            progressDialog = null
        }
        djAdapter.onBackground()
    }

    private companion object {
        const val KEY_STATUS = "dj_ia_pack_status"
        const val KEY_DOWNLOAD = "dj_ia_pack_download"
        const val KEY_DELETE = "dj_ia_pack_delete"
        const val KEY_NOTE = "dj_ia_note"

        // C2 — modelo de clasificación de audio.
        const val KEY_CATEGORY_AUDIO_AI = "audio_ai_category"
        const val KEY_AUDIO_STATUS = "audio_ai_status"
        const val KEY_AUDIO_DOWNLOAD = "audio_ai_download"
        const val KEY_AUDIO_REMOVE = "audio_ai_remove"

        const val MB = 1024L * 1024L
    }
}