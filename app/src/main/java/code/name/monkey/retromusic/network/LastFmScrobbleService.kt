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

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val LASTFM_BASE_URL = "https://ws.audioscrobbler.com/"

/**
 * E2/E3 — Firma `api_sig` de Last.fm según la spec oficial de autenticación (sección 8):
 * ordenar los parámetros alfabéticamente por nombre, concatenarlos como `<nombre><valor>`
 * SIN incluir `format`, `callback` ni `api_sig`, se añade el API secret del usuario al final y
 * se calcula MD5 en UTF-8 (hex minúsculas de 32 caracteres).
 *
 * Verificado el 21-dic-2026 contra `https://ws.audioscrobbler.com/2.0/`: con `sk` + `api_sig`
 * presentes la API responde con el código de error real (13 = firma inválida con secret falso);
 * sin `sk` o sin `api_sig` el borde devuelve HTTP 400 con el texto plano
 * "FAILED Incorrect protocol version (missing clientID/version/username)" — por eso SIEMPRE
 * se mandan ambos y el parser tolera cuerpos que no son JSON.
 */
object LastFmSigner {

    /** Parámetros que la spec oficial manda excluir de la firma. */
    private val EXCLUDED_FROM_SIGNATURE = setOf("format", "callback", "api_sig")

    fun sign(parameters: Map<String, String>, apiSecret: String): String {
        val builder = StringBuilder()
        parameters.keys
            .filterNot { it in EXCLUDED_FROM_SIGNATURE }
            .sorted() // orden alfabético (los nombres de parámetros de Last.fm son ASCII)
            .forEach { key ->
                builder.append(key)
                builder.append(parameters.getValue(key))
            }
        builder.append(apiSecret)
        val digest = MessageDigest.getInstance("MD5")
            .digest(builder.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Resultado de interpretar el cuerpo de una respuesta de Last.fm.
 *
 * Last.fm señala fallos de tres formas distintas (doc oficial de scrobbling): código HTTP,
 * atributo `status` del XML/JSON y código de error. Además, ante ciertos rechazos del borde
 * devuelve texto plano NO-JSON, por lo que el parseo debe ser tolerante.
 */
sealed class LastFmResult {
    /** Respuesta `ok`: el scrobble fue aceptado o filtrado por Last.fm (ignored). */
    data class Success(val accepted: Int, val ignored: Int) : LastFmResult()

    /** La API devolvió un error estructurado `{"error":N,"message":"..."}`. */
    data class ApiError(val code: Int, val message: String) : LastFmResult()

    /** El cuerpo no es JSON (p. ej. el gate "FAILED Incorrect protocol version..."). */
    data class Malformed(val rawPrefix: String) : LastFmResult()
}

/**
 * Parser tolerante de respuestas de Last.fm. Se usa manualmente (en vez del converter de
 * Retrofit) porque el cuerpo puede ser JSON de éxito, JSON de error o texto plano.
 */
object LastFmResponseParser {

    private val gson = Gson()

    fun parse(body: String?): LastFmResult {
        val trimmed = body?.trim().orEmpty()
        return try {
            // Gson es leniente: el texto plano del gate del borde ("FAILED Incorrect protocol
            // version..."), el HTML de un 5xx o un cuerpo vacío lanzan excepción o devuelven
            // null, y todo cae en Malformed. Solo un objeto JSON de verdad llega hasta abajo.
            val root: JsonObject = gson.fromJson(trimmed, JsonObject::class.java)
                ?: return LastFmResult.Malformed(trimmed.take(120))
            val errorElement = root.get("error")
            if (errorElement != null && errorElement.isJsonPrimitive) {
                val code = errorElement.asIntOrNull()
                val message = root.getAsJsonPrimitiveOrNull("message")?.asString.orEmpty()
                if (code != null) {
                    return LastFmResult.ApiError(code, message)
                }
            }
            // Sin campo error => éxito. Los contadores accepted/ignored pueden venir como
            // número o como string según el método; se toleran ambas formas.
            val scrobbles = root.getAsJsonObjectOrNull("scrobbles")
            val accepted = scrobbles?.get("accepted")?.asIntOrNull() ?: 0
            val ignored = scrobbles?.get("ignored")?.asIntOrNull() ?: 0
            LastFmResult.Success(accepted, ignored)
        } catch (e: Exception) {
            LastFmResult.Malformed(trimmed.take(120))
        }
    }

    private fun JsonElement.asIntOrNull(): Int? = try {
        asInt
    } catch (e: Exception) {
        // NumberFormatException (string no numérico) o UnsupportedOperationException (boolean etc.)
        null
    }

    private fun JsonObject.getAsJsonPrimitiveOrNull(name: String): JsonPrimitive? {
        val element = get(name)
        return if (element != null && element.isJsonPrimitive) element.asJsonPrimitive else null
    }

    private fun JsonObject.getAsJsonObjectOrNull(name: String): JsonObject? {
        val element = get(name)
        return if (element != null && element.isJsonObject) element.asJsonObject else null
    }
}

/**
 * E2/E3 — Cliente de scrobbling de Last.fm (`track.scrobble` y `auth.getMobileSession`).
 *
 * Seguridad (fork público, credenciales del usuario):
 * - `api_key`, `api_secret` y `sk` (session key) los ingresa el usuario por UI y viven en
 *   [code.name.monkey.retromusic.util.ScrobbleKeyProvider] (SharedPreferences privadas).
 * - NUNCA se hardcodean ni se loguean. Este cliente NO instala interceptor de logging:
 *   el body lleva `sk` y `api_sig`.
 * - `auth.getMobileSession` recibe usuario + password SOLO en el momento del login; la
 *   password nunca se guarda (la UI debe descartarla tras obtener la session key).
 *
 * Protocolo verificado el 21-dic-2026 (doc oficial last.fm/api/scrobbling + curl):
 * - POST form-urlencoded a `https://ws.audioscrobbler.com/2.0/` (el borde exige POST).
 * - Parámetros de autenticación obligatorios en CADA llamada autenticada: `sk`, `api_key`,
 *   `api_sig`. Si falta alguno, el borde responde HTTP 400 texto plano "FAILED Incorrect
 *   protocol version (missing clientID/version/username)" (gate anti-abuso de 2026).
 * - Batches: hasta 50 scrobbles por request con `artist[i]`, `track[i]`, `timestamp[i]`,
 *   `album[i]` (el dispatcher usa lotes de 25 por cortesía). Retrofit/OkHttp codifica los
 *   corchetes como %5B/%5D y Last.fm los decodifica (mismo comportamiento que los clientes
 *   de referencia actuales).
 * - Códigos de error que indican reintento (doc oficial): 11 (servicio offline),
 *   16 (servicio no disponible) y 9 (session key inválida → re-autenticar). El 29 es rate
 *   limit. Los códigos 10 (api key inválida), 13 (firma inválida) y 26 (key suspendida)
 *   son de configuración: NO se reintentan.
 *
 * El scrobbling es gratuito en Last.fm (el resto de la API requiere cuenta Pro, no aplica acá).
 */
interface LastFmScrobbleService {

    /**
     * `track.scrobble`. El map [fields] debe venir YA firmado (con `api_sig`) e incluir
     * `format=json`; [LastFmSigner.sign] excluye `format`/`api_sig` de la firma.
     * Devuelve [Response] cruda ([ResponseBody]) porque el cuerpo puede no ser JSON.
     */
    @FormUrlEncoded
    @POST("2.0/")
    suspend fun scrobble(@FieldMap fields: Map<String, String>): Response<ResponseBody>

    /**
     * `auth.getMobileSession` — login de aplicación móvil (doc oficial, sección 5):
     * `username` + `password` + `api_key` + `api_sig`, POST HTTPS. Devuelve
     * `{"session":{"key":"...","name":"..."}}`. La password se usa una sola vez y no se guarda.
     */
    @FormUrlEncoded
    @POST("2.0/")
    suspend fun getMobileSession(@FieldMap fields: Map<String, String>): Response<ResponseBody>

    companion object {
        operator fun invoke(): LastFmScrobbleService {
            // Cliente propio: el global de la app (provideOkHttp) tiene timeouts de 1 s y
            // logging de BODY en debug — vetado acá porque el body lleva credenciales.
            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
            return Retrofit.Builder()
                .baseUrl(LASTFM_BASE_URL)
                .callFactory(client)
                .build()
                .create(LastFmScrobbleService::class.java)
        }
    }
}