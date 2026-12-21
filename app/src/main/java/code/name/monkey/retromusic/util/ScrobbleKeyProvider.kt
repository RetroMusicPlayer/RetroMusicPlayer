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
package code.name.monkey.retromusic.util

import android.content.Context

/**
 * E2/E3 — Guarda las credenciales y preferencias de scrobbling del usuario en SharedPreferences
 * privadas (modo privado, solo accesible por esta app). NUNCA se escriben en el código fuente:
 * el fork es público. Mismo patrón que [IdentifyKeyProvider].
 *
 * La UI (Preferencias → Scrobbling) setea estos valores; [code.name.monkey.retromusic.repository.ScrobbleDispatcher]
 * los lee en el momento del envío. Los getters NUNCA se loguean.
 *
 * Qué pide cada servicio (verificado el 21-dic-2026):
 * - ListenBrainz: solo el user token (listenbrainz.org/settings). Header `Authorization: Token <token>`.
 * - Last.fm: api_key + api_secret de una app registrada en last.fm/api/account/create (gratis)
 *   y la session key (sk) obtenida con auth.getMobileSession. El scrobbling es gratuito;
 *   el resto de la API de Last.fm requiere cuenta Pro (no se usa acá).
 */
class ScrobbleKeyProvider(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "retro_scrobble_keys",
        Context.MODE_PRIVATE
    )

    // ---- ListenBrainz ----

    /** User token de ListenBrainz (listenbrainz.org/settings). Se envía como `Authorization: Token <token>`. */
    var listenBrainzToken: String
        get() = prefs.getString(KEY_LB_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LB_TOKEN, value.trim()).apply()

    /** Interruptor maestro de ListenBrainz (la UI lo expone como checkbox "Activar ListenBrainz"). */
    var listenBrainzEnabled: Boolean
        get() = prefs.getBoolean(KEY_LB_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LB_ENABLED, value).apply()

    /** true si ListenBrainz está activado Y hay token configurado. */
    fun hasListenBrainz(): Boolean = listenBrainzEnabled && listenBrainzToken.isNotBlank()

    // ---- Last.fm ----

    /** API key de la app de Last.fm del usuario (last.fm/api/account/create). 32 caracteres. */
    var lastFmApiKey: String
        get() = prefs.getString(KEY_LFM_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LFM_API_KEY, value.trim()).apply()

    /** API secret de esa app. Se usa SOLO para firmar localmente (api_sig); nunca sale en claro. */
    var lastFmApiSecret: String
        get() = prefs.getString(KEY_LFM_API_SECRET, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LFM_API_SECRET, value.trim()).apply()

    /** Session key (sk) de Last.fm. Se obtiene con auth.getMobileSession (la password no se guarda). */
    var lastFmSessionKey: String
        get() = prefs.getString(KEY_LFM_SESSION_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LFM_SESSION_KEY, value.trim()).apply()

    /** Usuario de Last.fm (no es secreto; sirve para mostrar "Conectado como X" en la UI). */
    var lastFmUsername: String
        get() = prefs.getString(KEY_LFM_USERNAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LFM_USERNAME, value.trim()).apply()

    /** Interruptor maestro de Last.fm. */
    var lastFmEnabled: Boolean
        get() = prefs.getBoolean(KEY_LFM_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LFM_ENABLED, value).apply()

    /** true si Last.fm está activado Y hay key+secret+session configurados. */
    fun hasLastFm(): Boolean =
        lastFmEnabled &&
            lastFmApiKey.isNotBlank() &&
            lastFmApiSecret.isNotBlank() &&
            lastFmSessionKey.isNotBlank()

    // ---- Privacidad / baúl ----

    /**
     * Opt-in EXPLÍCITO para scrobblear canciones del baúl privado. Default false:
     * [code.name.monkey.retromusic.repository.ScrobbleRepository.shouldScrobble] excluye
     * siempre los eventos `in_vault` salvo que esto sea true. La UI debe pedir confirmación
     * reforzada al activarlo (rompe la promesa de privacidad del baúl).
     */
    var vaultScrobbleOptIn: Boolean
        get() = prefs.getBoolean(KEY_VAULT_OPT_IN, false)
        set(value) = prefs.edit().putBoolean(KEY_VAULT_OPT_IN, value).apply()

    /** true si al menos un destino de scrobbling está listo para enviar. */
    fun hasAnyDestination(): Boolean = hasListenBrainz() || hasLastFm()

    /** Borra TODAS las credenciales y preferencias (la UI lo expone como "Desconfigurar scrobbling"). */
    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val KEY_LB_TOKEN = "listenbrainz_token"
        const val KEY_LB_ENABLED = "listenbrainz_enabled"
        const val KEY_LFM_API_KEY = "lastfm_api_key"
        const val KEY_LFM_API_SECRET = "lastfm_api_secret"
        const val KEY_LFM_SESSION_KEY = "lastfm_session_key"
        const val KEY_LFM_USERNAME = "lastfm_username"
        const val KEY_LFM_ENABLED = "lastfm_enabled"
        const val KEY_VAULT_OPT_IN = "vault_scrobble_opt_in"
    }
}