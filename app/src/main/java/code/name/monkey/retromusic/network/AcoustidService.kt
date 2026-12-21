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
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

private const val ACOUSTID_BASE_URL = "https://api.acoustid.org/v2/"

/** Respuesta de `AcoustID /v2/lookup`. Campos opcionales para tolerar cambios de esquema. */
data class AcoustidResponse(
    @SerializedName("status") val status: String? = null,
    @SerializedName("results") val results: List<AcoustidResult>? = null,
    @SerializedName("error") val error: AcoustidError? = null
)

data class AcoustidError(
    @SerializedName("code") val code: Int? = null,
    @SerializedName("message") val message: String? = null
)

data class AcoustidResult(
    @SerializedName("id") val id: String? = null,
    @SerializedName("score") val score: Double? = null,
    @SerializedName("recordings") val recordings: List<AcoustidRecording>? = null
)

data class AcoustidRecording(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("artists") val artists: List<AcoustidArtist>? = null,
    @SerializedName("releasegroups") val releaseGroups: List<AcoustidReleaseGroup>? = null,
    @SerializedName("sources") val sources: Int? = null
)

data class AcoustidArtist(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null
)

data class AcoustidReleaseGroup(
    @SerializedName("id") val id: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("type") val type: String? = null
)

/**
 * C1 — Lookup de huella Chromaprint contra AcoustID.
 *
 * Seguridad: el fork de este repo es PÚBLICO, así que las credenciales NO se hardcodean.
 * Se inyectan por parámetros desde [code.name.monkey.retromusic.util.IdentifyKeyProvider]
 * (preferencias locales del usuario). Desde 2027-01-01 AcoustID exige user key; ambos
 * valores se envían como headers `Acoustid-App-Key` / `Acoustid-User-Key` además del
 * parámetro clásico `client` por compatibilidad.
 *
 * Se usa POST form porque una huella de 120 s puede superar el límite de URL de un GET.
 */
interface AcoustidService {

    @FormUrlEncoded
    @POST("lookup")
    suspend fun lookupPost(
        @Field("client") client: String,
        @Field("fingerprint") fingerprint: String,
        @Field("duration") duration: Int,
        @Field("meta") meta: String = "recordings releasegroups",
        @Field("user") user: String? = null,
        @Header("Acoustid-App-Key") appKey: String? = null,
        @Header("Acoustid-User-Key") userKey: String? = null
    ): AcoustidResponse

    @GET("lookup")
    suspend fun lookupGet(
        @Query("client") client: String,
        @Query("fingerprint") fingerprint: String,
        @Query("duration") duration: Int,
        @Query("meta") meta: String = "recordings releasegroups",
        @Query("user") user: String? = null,
        @Header("Acoustid-App-Key") appKey: String? = null,
        @Header("Acoustid-User-Key") userKey: String? = null
    ): AcoustidResponse

    companion object {
        operator fun invoke(): AcoustidService {
            val client = OkHttpClient.Builder()
                // AcoustID recomienda timeouts generosos; el cliente de Last.fm tiene 1 s (no sirve acá).
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
            return Retrofit.Builder()
                .baseUrl(ACOUSTID_BASE_URL)
                .callFactory(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create()
        }
    }
}
