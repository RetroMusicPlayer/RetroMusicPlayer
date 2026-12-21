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

import com.google.gson.annotations.SerializedName
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private const val LRCLIB_BASE_URL = "https://lrclib.net/"
private const val LRCLIB_USER_AGENT = "RetroMusicPlayer-DJIA/1.0 (offline local player)"

/**
 * A4 — Respuesta de LRCLIB (`/api/get` y `/api/search`).
 *
 * Todos los campos son opcionales/tolerantes: LRCLIB puede devolver `null` en letras
 * sincronizadas y el campo experimental `lyricsfile` (YAML con timing palabra por palabra)
 * no está garantizado en todas las instancias del servicio.
 */
data class LrclibTrack(
    @SerializedName("id") val id: Long? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("artistName") val artistName: String? = null,
    @SerializedName("albumName") val albumName: String? = null,
    @SerializedName("trackName") val trackName: String? = null,
    @SerializedName("duration") val duration: Double? = null,
    @SerializedName("instrumental") val instrumental: Boolean = false,
    @SerializedName("hasWordSync") val hasWordSync: Boolean = false,
    @SerializedName("plainLyrics") val plainLyrics: String? = null,
    @SerializedName("syncedLyrics") val syncedLyrics: String? = null,
    @SerializedName("lyricsfile") val lyricsfile: String? = null
)

/**
 * A4 — Cliente de letras de LRCLIB (https://lrclib.net, sin API key).
 *
 * `/api/get` es la consulta precisa (artista + título + álbum opcional + duración como
 * desambiguador). `/api/search?q=` es el fallback cuando `get` no encuentra coincidencia.
 *
 * El `Lrclib-App-Id` es público/opcional: se inyecta por parámetro, nunca se hardcodea.
 * No se instala logging de respuestas: las letras son datos del usuario y pueden ser sensibles.
 *
 * Rate limits (documentación oficial): ~45 req/min sin User-Agent, ~90 con User-Agent
 * identificado, ~180 con App-Id registrado. Ante 429/503 hay que respetar `Retry-After`;
 * el repositorio corta con null y el interceptor central de I4 hará el backoff con jitter.
 */
interface LrclibService {

    @GET("api/get")
    suspend fun get(
        @Query("artist_name") artistName: String,
        @Query("track_name") trackName: String,
        @Query("album_name") albumName: String? = null,
        @Query("duration") duration: Int? = null,
        @Header("User-Agent") userAgent: String = LRCLIB_USER_AGENT,
        @Header("Lrclib-App-Id") appId: String? = null
    ): LrclibTrack

    @GET("api/search")
    suspend fun search(
        @Query("q") query: String,
        @Header("User-Agent") userAgent: String = LRCLIB_USER_AGENT,
        @Header("Lrclib-App-Id") appId: String? = null
    ): List<LrclibTrack>

    companion object {
        operator fun invoke(): LrclibService {
            // Cliente propio: el proveedor global de la app tiene timeouts de 1 s (no sirve acá).
            val userAgentInterceptor = Interceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent").isNullOrBlank()) {
                    original.newBuilder()
                        .header("User-Agent", LRCLIB_USER_AGENT)
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .addInterceptor(userAgentInterceptor)
                .build()
            return Retrofit.Builder()
                .baseUrl(LRCLIB_BASE_URL)
                .callFactory(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create()
        }
    }
}
