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
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private const val MB_BASE_URL = "https://musicbrainz.org/"

/** Enriquecimiento opcional tras AcoustID: géneros/año del recording por MBID. */
data class MbRecording(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("first-release-date") val firstReleaseDate: String? = null,
    @SerializedName("genres") val genres: List<MbGenre>? = null,
    @SerializedName("artist-credit") val artistCredit: List<MbArtistCredit>? = null,
    @SerializedName("releases") val releases: List<MbRelease>? = null
)

data class MbGenre(
    @SerializedName("name") val name: String? = null,
    @SerializedName("count") val count: Int? = null
)

data class MbArtistCredit(
    @SerializedName("name") val name: String? = null,
    @SerializedName("artist") val artist: MbArtist? = null
)

data class MbArtist(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null
)

data class MbRelease(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("date") val date: String? = null
)

/**
 * C1 — MusicBrainz Web Service. Respeta la política de 1 req/s (el repositorio hace
 * un lookup por identificación, no un barrido, así que no hace falta un rate limiter agresivo).
 * MusicBrainz exige un User-Agent con contacto; se usa el de la app (sin datos personales).
 */
interface MusicBrainzService {

    @GET("ws/2/recording/{mbid}")
    suspend fun getRecording(
        @Path("mbid") mbid: String,
        @Query("inc") inc: String = "artist-credits+genres+releases",
        @Query("fmt") fmt: String = "json",
        @Header("User-Agent") userAgent: String = "RetroMusicPlayer-DJIA/1.0 (offline local player)"
    ): MbRecording

    companion object {
        operator fun invoke(): MusicBrainzService {
            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            return Retrofit.Builder()
                .baseUrl(MB_BASE_URL)
                .callFactory(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create()
        }
    }
}
