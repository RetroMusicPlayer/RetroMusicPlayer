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

import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.preference.Preference
import code.name.monkey.appthemehelper.common.prefs.supportv7.ATESwitchPreference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.colorButtons
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.network.LastFmScrobbleService
import code.name.monkey.retromusic.network.LastFmSigner
import code.name.monkey.retromusic.repository.ScrobbleQueueRepository
import code.name.monkey.retromusic.util.ScrobbleKeyProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koin.android.ext.android.inject

/**
 * E2/E3/E4 — Preferencias del scrobbling.
 *
 * El usuario carga sus propias credenciales: el token de ListenBrainz y la app de
 * Last.fm (api key + secret + sesión). Nada se hardcodea ni se loguea, y la
 * contraseña se usa una sola vez para obtener la session key.
 *
 * El baúl queda excluido salvo opt-in explícito con confirmación reforzada, porque
 * activarlo publica en la red social las canciones que el usuario guardó en privado.
 */
class ScrobbleSettingsFragment : AbsSettingsFragment() {

    private val keys by inject<ScrobbleKeyProvider>()
    private val queue by inject<ScrobbleQueueRepository>()
    private val lastFm by inject<LastFmScrobbleService>()

    /** Scope propio: se cancela al salir para no observar la cola con la vista muerta. */
    private val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_scrobble)
    }

    override fun invalidateSettings() {
        bindSwitch(KEY_LB_ENABLED) { keys.listenBrainzEnabled = it }
        bindSwitch(KEY_LFM_ENABLED) { keys.lastFmEnabled = it }

        findPreference<Preference>(KEY_LB_TOKEN)?.setOnPreferenceClickListener {
            showTokenDialog()
            true
        }
        findPreference<Preference>(KEY_LFM_API_KEY)?.setOnPreferenceClickListener {
            showSecretDialog(KEY_LFM_API_KEY, R.string.scrobble_lastfm_api_key)
            true
        }
        findPreference<Preference>(KEY_LFM_API_SECRET)?.setOnPreferenceClickListener {
            showSecretDialog(KEY_LFM_API_SECRET, R.string.scrobble_lastfm_api_secret)
            true
        }
        findPreference<Preference>(KEY_LFM_LOGIN)?.setOnPreferenceClickListener {
            showLoginDialog()
            true
        }

        // Privacidad del baúl: opt-in con confirmación reforzada (Regla 8).
        findPreference<ATESwitchPreference>(KEY_VAULT_OPT_IN)?.apply {
            isChecked = keys.vaultScrobbleOptIn
            setOnPreferenceChangeListener { _, newValue ->
                val enabled = newValue as Boolean
                if (!enabled || keys.vaultScrobbleOptIn) {
                    keys.vaultScrobbleOptIn = enabled
                    true
                } else {
                    confirmVaultOptIn(enabled)
                    false // el switch vuelve solo si el usuario confirma
                }
            }
        }

        findPreference<Preference>(KEY_DISCARD)?.setOnPreferenceClickListener {
            confirmDiscard()
            true
        }
        findPreference<Preference>(KEY_CLEAR)?.setOnPreferenceClickListener {
            confirmClear()
            true
        }

        refreshSummaries()
        observePending()
    }

    /** Engancha un switch a un valor del [ScrobbleKeyProvider] sin persistir por su cuenta. */
    private fun bindSwitch(key: String, onToggle: (Boolean) -> Unit) {
        val preference = findPreference<ATESwitchPreference>(key) ?: return
        preference.isChecked = when (key) {
            KEY_LB_ENABLED -> keys.listenBrainzEnabled
            else -> keys.lastFmEnabled
        }
        // Devolvemos false: quien guarda el valor es el key provider, no SharedPreferences.
        preference.setOnPreferenceChangeListener { _, newValue ->
            onToggle(newValue as Boolean)
            false
        }
    }

    private fun confirmVaultOptIn(enabled: Boolean) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.scrobble_vault_opt_in)
            .setMessage(R.string.scrobble_vault_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                keys.vaultScrobbleOptIn = enabled
                findPreference<ATESwitchPreference>(KEY_VAULT_OPT_IN)?.isChecked = enabled
            }
            .show()
            .colorButtons()
    }

    private fun showTokenDialog() {
        showTextDialog(
            R.string.scrobble_lb_login_title,
            R.string.scrobble_lb_login_hint,
            keys.listenBrainzToken
        ) { value ->
            keys.listenBrainzToken = value
            refreshSummaries()
            showToast(R.string.scrobble_saved, Toast.LENGTH_SHORT)
        }
    }

    private fun showSecretDialog(which: String, titleRes: Int) {
        val current = when (which) {
            KEY_LFM_API_KEY -> keys.lastFmApiKey
            else -> keys.lastFmApiSecret
        }
        showTextDialog(titleRes, null, current) { value ->
            when (which) {
                KEY_LFM_API_KEY -> keys.lastFmApiKey = value
                else -> keys.lastFmApiSecret = value
            }
            refreshSummaries()
            showToast(R.string.scrobble_saved, Toast.LENGTH_SHORT)
        }
    }

    /**
     * Login de Last.fm: usuario + contraseña → `auth.getMobileSession` → session key.
     * La contraseña se usa una sola vez y NO se guarda en ningún lado.
     */
    private fun showLoginDialog() {
        val apiKey = keys.lastFmApiKey
        val apiSecret = keys.lastFmApiSecret
        if (apiKey.isBlank() || apiSecret.isBlank()) {
            showToast(R.string.scrobble_missing_config, Toast.LENGTH_LONG)
            return
        }
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.displayMetrics.density.toInt() * 16
            setPadding(pad, pad, pad, 0)
        }
        val userInput = EditText(requireContext()).apply {
            hint = getString(R.string.scrobble_lfm_username)
            setText(keys.lastFmUsername)
        }
        val passInput = EditText(requireContext()).apply {
            hint = getString(R.string.scrobble_lfm_password)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(userInput)
        container.addView(passInput)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.scrobble_lfm_login_title)
            .setView(container)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .show()
            .colorButtons()
        // El positivo lo pisamos para validar antes de cerrar el diálogo.
        dialog.getButton(android.app.Dialog.BUTTON_POSITIVE).setOnClickListener {
            val user = userInput.text.toString().trim()
            val pass = passInput.text.toString()
            if (user.isEmpty() || pass.isEmpty()) return@setOnClickListener
            workScope.launch {
                val result = withContext(Dispatchers.IO) { login(user, pass, apiKey, apiSecret) }
                dialog.dismiss()
                if (result == null) {
                    showToast(
                        getString(R.string.scrobble_login_error, "revisá la API key/secret"),
                        Toast.LENGTH_LONG
                    )
                } else {
                    keys.lastFmSessionKey = result.first
                    keys.lastFmUsername = result.second
                    refreshSummaries()
                    showToast(
                        getString(R.string.scrobble_login_ok, result.second),
                        Toast.LENGTH_LONG
                    )
                }
            }
        }
    }

    /** Devuelve (sessionKey, usuario) o null si falló. La password nunca se persiste. */
    private suspend fun login(
        username: String,
        password: String,
        apiKey: String,
        apiSecret: String
    ): Pair<String, String>? = try {
        val fields = mutableMapOf(
            "username" to username,
            "password" to password,
            "api_key" to apiKey
        )
        fields["api_sig"] = LastFmSigner.sign(fields, apiSecret)
        val response = lastFm.getMobileSession(fields)
        val body = response.body()?.string() ?: return null
        val json = JSONObject(body)
        val session = json.optJSONObject("session") ?: return null
        val sessionKey = session.optString("key")
        val name = session.optString("name")
        if (sessionKey.isBlank()) null else sessionKey to name
    } catch (e: Exception) {
        null
    }

    private fun showTextDialog(
        titleRes: Int,
        hintRes: Int?,
        current: String,
        onSaved: (String) -> Unit
    ) {
        val input = EditText(requireContext()).apply {
            setText(current)
            hintRes?.let { hint = getString(it) }
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(titleRes)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onSaved(input.text.toString().trim())
            }
            .show()
            .colorButtons()
    }

    private fun confirmDiscard() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.scrobble_pending_discard)
            .setMessage(R.string.scrobble_discard_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                workScope.launch {
                    withContext(Dispatchers.IO) { queue.clear() }
                    refreshSummaries()
                    showToast(R.string.scrobble_discarded, Toast.LENGTH_SHORT)
                }
            }
            .show()
            .colorButtons()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.scrobble_clear)
            .setMessage(R.string.scrobble_clear_confirm)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                keys.clear()
                refreshSummaries()
                invalidateSettings()
                showToast(R.string.scrobble_cleared, Toast.LENGTH_SHORT)
            }
            .show()
            .colorButtons()
    }

    /** Refresca los resúmenes con el estado real (qué hay configurado y cuánta cola hay). */
    private fun refreshSummaries() {
        findPreference<Preference>(KEY_LB_TOKEN)?.summary = if (keys.listenBrainzToken.isBlank()) {
            getString(R.string.scrobble_lb_token_summary)
        } else {
            getString(R.string.scrobble_saved)
        }
        findPreference<Preference>(KEY_LFM_LOGIN)?.summary =
            if (keys.lastFmSessionKey.isBlank()) {
                getString(R.string.scrobble_lastfm_login_summary)
            } else {
                getString(R.string.scrobble_login_ok, keys.lastFmUsername)
            }
    }

    /** Muestra cuántos scrobbles están esperando envio (cola offline). */
    private fun observePending() {
        val pending = findPreference<Preference>(KEY_PENDING) ?: return
        workScope.launch {
            queue.pendingCount.collect { count ->
                pending.summary = getString(R.string.scrobble_pending_count, count)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Corta la observación de la cola: la vista ya no está para mostrarla.
        workScope.cancel()
    }

    private companion object {
        const val KEY_LB_ENABLED = "scrobble_lb_enabled"
        const val KEY_LB_TOKEN = "scrobble_lb_token"
        const val KEY_LFM_ENABLED = "scrobble_lfm_enabled"
        const val KEY_LFM_API_KEY = "scrobble_lfm_api_key"
        const val KEY_LFM_API_SECRET = "scrobble_lfm_api_secret"
        const val KEY_LFM_LOGIN = "scrobble_lfm_login"
        const val KEY_VAULT_OPT_IN = "scrobble_vault_opt_in"
        const val KEY_PENDING = "scrobble_pending"
        const val KEY_DISCARD = "scrobble_discard"
        const val KEY_CLEAR = "scrobble_clear"
    }
}