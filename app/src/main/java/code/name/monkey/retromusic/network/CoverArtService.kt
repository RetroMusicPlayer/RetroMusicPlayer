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
package code.name.monkey.retromusic.network

import android.net.Uri
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val COVER_USER_AGENT = "RetroMusicPlayer-DJIA/1.0 (offline local player)"

/**
 * A5 — Cadena de fallback de portadas (de mayor a menor fidelidad al release):
 *
 * 1. Cover Art Archive (MusicBrainz): `https://coverartarchive.org/release/{mbid}/front-500`
 *    → es la portada del release exacto identificado, por eso va primero.
 * 2. Deezer: `https://api.deezer.com/search?q=...&limit=1` → `album.cover_xl` (1000 px).
 *    Se usa sólo si no hay MBID o CAA no responde imagen.
 * 3. iTunes Search API: `https://itunes.apple.com/search?term=...&entity=album&limit=1`
 *    → `artworkUrl100`, con `100x100bb` reemplazado por `1000x1000bb`.
 *
 * NO se descarga la imagen: sólo se validan headers (HEAD, o GET con rango de 1 byte si el
 * servidor rechaza HEAD) y se devuelve la URL para que Glide la cargue con su propio cache.
 * Ninguna de estas APIs requiere API key.
 */
class CoverArtService private constructor(private val client: OkHttpClient) {

    suspend fun fetchBestCover(
        mbid: String? = null,
        title: String,
        artist: String? = null
    ): String? = withContext(Dispatchers.IO) {
        try {
            val candidates = LinkedHashMap<String, String>()

            if (!mbid.isNullOrBlank()) {
                candidates[caaUrl(mbid)] = "CAA"
            }
            deezerCoverUrl(title, artist)?.let { candidates[it] = "Deezer" }
            iTunesArtworkUrl(title, artist)?.let { candidates[it] = "iTunes" }

            // firstOrNull con validación diferida: se prueba cada URL en orden de la cadena.
            candidates.keys.firstOrNull { isImageUrl(it) }
        } catch (e: Exception) {
            // Best-effort: la app funciona sin portada online.
            null
        }
    }

    /** Consulta de búsqueda de álbum en iTunes (la URL de la imagen se extrae del JSON). */
    fun iTunesUrl(term: String): String =
        "https://itunes.apple.com/search?term=${Uri.encode(term)}&entity=album&limit=1"

    private suspend fun deezerCoverUrl(title: String, artist: String?): String? {
        // Búsqueda simple por palabras (la sintaxis avanzada `artist:"" track:""` devuelve
        // demasiados vacíos en la práctica). El scoring ya lo hizo MusicBrainz antes de acá.
        val term = listOf(title, artist).filter { !it.isNullOrBlank() }.joinToString(" ")
        val url = "https://api.deezer.com/search?q=${Uri.encode(term)}&limit=1"
        val json = getJson(url) ?: return null
        val album = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("data")?.firstOrNull()?.asJsonObject
            ?.getAsJsonObject("album") ?: return null
        return listOf("cover_xl", "cover_big", "cover_medium")
            .mapNotNull { key -> album.get(key)?.asString?.takeIf { it.isNotBlank() } }
            .firstOrNull()
    }

    private suspend fun iTunesArtworkUrl(title: String, artist: String?): String? {
        val term = listOf(title, artist).filter { !it.isNullOrBlank() }.joinToString(" ")
        if (term.isBlank()) return null
        val json = getJson(iTunesUrl(term)) ?: return null
        val artwork = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("results")?.firstOrNull()?.asJsonObject
            ?.get("artworkUrl100")?.asString?.takeIf { it.isNotBlank() } ?: return null
        // iTunes devuelve 100 px; el mismo patrón de URL con 1000x1000bb sirve el tamaño grande.
        return artwork.replace("100x100bb", "1000x1000bb")
    }

    private suspend fun getJson(url: String): String? = try {
        val request = Request.Builder().url(url).header("User-Agent", COVER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) response.body?.string() else null
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Valida que la URL sirva una imagen sin cargarla en memoria.
     * Algunos CDNs (p. ej. CAA tras redirect) responden 405/403/501 a HEAD: en ese caso
     * se reintenta con GET + `Range: bytes=0-0` y se cierra el body sin leerlo.
     */
    private suspend fun isImageUrl(url: String): Boolean = try {
        val head = Request.Builder().url(url).header("User-Agent", COVER_USER_AGENT).head().build()
        client.newCall(head).execute().use { response ->
            if (isImageResponse(response)) {
                true
            } else if (response.code in setOf(403, 405, 501)) {
                val ranged = Request.Builder()
                    .url(url)
                    .header("User-Agent", COVER_USER_AGENT)
                    .header("Range", "bytes=0-0")
                    .build()
                client.newCall(ranged).execute().use { rangedResponse -> isImageResponse(rangedResponse) }
            } else {
                false
            }
        }
    } catch (e: Exception) {
        false
    }

    private fun isImageResponse(response: Response): Boolean {
        if (!response.isSuccessful && response.code != 206) return false
        val contentType = response.header("Content-Type")
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
        return contentType?.startsWith("image/") == true
    }

    companion object {
        /** URL directa de Cover Art Archive para un MBID de release. */
        fun caaUrl(mbid: String): String =
            "https://coverartarchive.org/release/${mbid.trim()}/front-500"

        operator fun invoke(): CoverArtService = CoverArtService(
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        )
    }
}
