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
package code.name.monkey.retromusic.fragments.stats

import android.content.Context
import android.content.Intent
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.repository.PlayEventRow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * D5 — Exporta las estadísticas como CSV (una fila por reproducción) o JSON
 * (resumen + tops + eventos) y abre el selector de compartir.
 *
 * Complementa a [StatsCardExporter], que exporta la tarjeta como imagen PNG.
 *
 * Privacidad (Regla 8): el export usa el mismo `includeVault` que la pantalla.
 * En modo público NO se incluyen las reproducciones del baúl; solo en modo
 * privado el archivo lleva esos eventos, y el propio JSON lo declara en el
 * campo `includesVault` para que sea imposible confundirse al compartirlo.
 *
 * Los archivos se escriben en `cacheDir` (ya expuesto por el FileProvider del
 * manifest) porque son desechables: el usuario los comparte o los pierde.
 */
object StatsDataExporter {

    private const val CSV_NAME = "retromusic_stats.csv"
    private const val JSON_NAME = "retromusic_stats.json"

    /** Encabezado fijo: permite importar el CSV en una planilla sin configuración. */
    private val CSV_HEADER =
        "fecha_iso,epoch_ms,cancion,artista,album,genero,duracion_seg,completada,saltada,origen,en_baul"

    fun exportCsv(
        context: Context,
        events: List<PlayEventRow>,
        fromMs: Long,
        toMs: Long,
        includeVault: Boolean
    ) {
        val file = File(context.cacheDir, CSV_NAME)
        file.bufferedWriter().use { writer ->
            writer.write(CSV_HEADER)
            writer.newLine()
            events.forEach { e ->
                writer.write(
                    listOf(
                        isoDate(e.startedAt),
                        e.startedAt.toString(),
                        csv(e.title),
                        csv(e.artist),
                        csv(e.album),
                        csv(e.genre),
                        (e.msPlayed / 1000L).toString(),
                        e.completed.toString(),
                        e.skipped.toString(),
                        csv(e.source),
                        e.inVault.toString()
                    ).joinToString(",")
                )
                writer.newLine()
            }
        }
        share(context, file, "text/csv", events.size)
    }

    fun exportJson(
        context: Context,
        events: List<PlayEventRow>,
        metrics: StatsViewModel.Metrics?,
        fromMs: Long,
        toMs: Long,
        includeVault: Boolean
    ) {
        val root = JSONObject()
        root.put("app", "RetroMusicPlayer")
        root.put("exportedAt", System.currentTimeMillis())
        root.put("includesVault", includeVault)

        val range = JSONObject()
        range.put("from", fromMs)
        range.put("to", toMs)
        range.put("fromIso", isoDate(fromMs))
        range.put("toIso", isoDate(toMs))
        root.put("range", range)

        if (metrics != null) {
            val summary = JSONObject()
            summary.put("events", metrics.countEvents)
            summary.put("minutes", metrics.totalMinutes)
            summary.put("distinctSongs", metrics.distinctSongs)
            summary.put("distinctArtists", metrics.distinctArtists)
            summary.put("activeDays", metrics.activeDays)
            summary.put("skipRate", metrics.skipRate)
            root.put("summary", summary)

            root.put("topSongs", JSONArray().apply {
                metrics.topSongs.forEach {
                    put(
                        JSONObject()
                            .put("title", it.title)
                            .put("artist", it.artist)
                            .put("album", it.album)
                            .put("plays", it.plays)
                            .put("minutes", it.minutes)
                    )
                }
            })
            root.put("topArtists", JSONArray().apply {
                metrics.topArtists.forEach {
                    put(
                        JSONObject()
                            .put("artist", it.artist)
                            .put("plays", it.plays)
                            .put("minutes", it.minutes)
                    )
                }
            })
            root.put("topAlbums", JSONArray().apply {
                metrics.topAlbums.forEach {
                    put(
                        JSONObject()
                            .put("album", it.album)
                            .put("artist", it.artist)
                            .put("plays", it.plays)
                            .put("minutes", it.minutes)
                    )
                }
            })
        }

        root.put("events", JSONArray().apply {
            events.forEach { e ->
                put(
                    JSONObject()
                        .put("startedAt", e.startedAt)
                        .put("title", e.title)
                        .put("artist", e.artist)
                        .put("album", e.album)
                        .put("genre", e.genre)
                        .put("msPlayed", e.msPlayed)
                        .put("completed", e.completed)
                        .put("skipped", e.skipped)
                        .put("source", e.source)
                        .put("inVault", e.inVault)
                )
            }
        })

        val file = File(context.cacheDir, JSON_NAME)
        file.writeText(root.toString(2))
        share(context, file, "application/json", events.size)
    }

    /** Escapa un campo CSV: comillas duplicadas y envoltura solo cuando hace falta. */
    private fun csv(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        val escaped = value.replace("\"", "\"\"")
        return if (needsQuotes) "\"$escaped\"" else escaped
    }

    private fun isoDate(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(millis))

    private fun share(context: Context, file: File, mime: String, count: Int) {
        val uri = FileProvider.getUriForFile(context, context.packageName, file)
        val subject = context.getString(R.string.stats_export_subject, count)
        val intent = ShareCompat.IntentBuilder.from(context as FragmentActivity)
            .setType(mime)
            .setStream(uri)
            .setSubject(subject)
            .intent
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.stats_share))
        )
    }
}