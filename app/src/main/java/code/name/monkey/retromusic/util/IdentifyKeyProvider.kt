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
 * C1 — Guarda las credenciales de AcoustID del usuario en SharedPreferences privadas (modo privado,
 * solo accesible por esta app). NUNCA se escriben en el código fuente: el fork es público.
 *
 * La UI (Preferencias → DJ IA) podrá setearlas; [IdentifyRepository] las lee en el momento del lookup.
 * Los getters NUNCA se loguean.
 */
class IdentifyKeyProvider(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "retro_dj_identify_keys",
        Context.MODE_PRIVATE
    )

    /** AcoustID application key (parámetro `client`). */
    var appKey: String
        get() = prefs.getString(KEY_APP, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_APP, value.trim()).apply()

    /** AcoustID user key (obligatorio desde 2027-01-01). */
    var userKey: String
        get() = prefs.getString(KEY_USER, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_USER, value.trim()).apply()

    fun hasAppKey(): Boolean = appKey.isNotBlank()

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val KEY_APP = "acoustid_app_key"
        const val KEY_USER = "acoustid_user_key"
    }
}
