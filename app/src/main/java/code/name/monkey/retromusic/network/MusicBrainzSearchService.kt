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
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private const val MB_SEARCH_BASE_URL = "https://musicbrainz.org/"
private const val MB_SEARCH_USER_AGENT = "RetroMusicPlayer-DJIA/1.0 (offline local player)"

/** A4 — Envoltorio de `GET /ws/2/recording?query=...&fmt=json`. */
data class MbSearchResponse(
    @SerializedName("count") val count: Int? = null,
    @SerializedName("offset") val offset: Int? = null,
    @SerializedName("results") val results: List<MbSearchRecord>? = null
)

/**
 * Un resultado de búsqueda. Reutiliza [MbArtistCredit] y [MbRelease] de `MusicBrainzService.kt`
 * (C1) para no duplicar modelos. `length` viene en milisegundos y se usa para scoring por duración.
 */
data class MbSearchRecord(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("score") val score: Int? = null,
    @SerializedName("length") val length: Int? = null,
    @SerializedName("artist-credit") val artistCredit: List<MbArtistCredit>? = null,
    @SerializedName("releases") val releases: List<MbRelease>? = null
)

/**
 * A4 — Búsqueda textual en MusicBrainz, separada de [MusicBrainzService] (C1, dueño otro).
 *
 * Política de MusicBrainz: máximo ~1 petición/segundo. El repositorio hace UNA búsqueda por
 * acción del usuario (no un barrido), así que no hace falta un limitador agresivo acá; el
 * interceptor central de I4 se agregará después de forma transversal.
 *
 * El `limit` por defecto es 1 (según el contrato), pero el repositorio pide unos pocos
 * resultados para poder aplicar scoring por título + artista + duración antes de elegir.
 */
interface MusicBrainzSearchService {

    @GET("ws/2/recording")
    suspend fun searchRecordings(
        @Query("query") query: String,
        @Query("fmt") fmt: String = "json",
        @Query("limit") limit: Int = 1,
        @Header("User-Agent") userAgent: String = MB_SEARCH_USER_AGENT
    ): MbSearchResponse

    companion object {
        operator fun invoke(): MusicBrainzSearchService {
            // Cliente propio: el de Last.fm/RetrofitClient tiene timeouts de 1 s (no sirve acá).
            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            return Retrofit.Builder()
                .baseUrl(MB_SEARCH_BASE_URL)
                .callFactory(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create()
        }
    }
}
