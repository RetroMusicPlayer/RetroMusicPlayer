/*
 * Copyright (c) 2026 RetroMusicPlayer contributors.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by
 *  the Free Software Foundation either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 */

package code.name.monkey.retromusic.repository

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import code.name.monkey.retromusic.Constants
import code.name.monkey.retromusic.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Resultado del preview de renombrado: qué se va a renombrar, qué se salta y por qué.
 */
data class RenameResult(
    val applied: List<RenamePreview> = emptyList(),
    val skipped: List<RenamePreview> = emptyList(),
    val errors: List<RenamePreview> = emptyList()
) {
    val total: Int get() = applied.size + skipped.size + errors.size
    val willRename: Int get() = applied.size
}

/**
 * Estado de una entrada del preview de renombrado.
 */
sealed class RenameStatus {
    object Ok : RenameStatus()
    data class SkipSameName(val reason: String = "Nombre sin cambios") : RenameStatus()
    data class SkipCollision(val reason: String) : RenameStatus()
    data class SkipVault(val reason: String = "Canción del baúl privada") : RenameStatus()
    data class SkipReadonly(val reason: String = "Archivo de solo lectura") : RenameStatus()
    data class Error(val reason: String) : RenameStatus()
}

/**
 * Una fila del preview: archivo actual → archivo propuesto, con su estado.
 */
data class RenamePreview(
    val song: Song,
    val currentPath: String,
    val proposedPath: String,
    val status: RenameStatus,
    val newFileName: String
) {
    val currentFileName: String get() = File(currentPath).name
    val canRename: Boolean get() = status is RenameStatus.Ok
}

/**
 * Motor de renombrado de archivos por patrón.
 *
 * No es destructivo: nunca borra un archivo. Si el nombre de destino ya existe
 * (colisión), se salta ese archivo y se reporta. Las canciones del baúl (rutas
 * privadas bajo filesDir/vault/) nunca se tocan.
 *
 * Todas las operaciones de filesystem corren en [Dispatchers.IO] y respetan
 * la cancelación de coroutines.
 */
interface RenameService {
    /**
     * Genera el preview para una lista de canciones y un patrón. No toca el
     * filesystem más que para comprobar si un destino ya existe (lectura).
     */
    suspend fun preview(songs: List<Song>, pattern: String): List<RenamePreview>

    /**
     * Aplica el renombrado sobre las previews marcadas como [RenameStatus.Ok].
     * Renombra el archivo de audio en el filesystem e intenta actualizar la
     * referencia en MediaStore para no dejar rutas colgadas.
     */
    suspend fun apply(previews: List<RenamePreview>): RenameResult
}

class RealRenameService(private val context: Context) : RenameService {

    private val vaultPrefix: String
        get() = context.filesDir.absolutePath + File.separator + "vault"

    override suspend fun preview(songs: List<Song>, pattern: String): List<RenamePreview> =
        withContext(Dispatchers.IO) {
            if (!isActive) return@withContext emptyList()
            val assigned = mutableSetOf<String>()
            val currentPaths = songs.map { it.data }.toSet()
            songs.map { song ->
                val currentPath = song.data
                if (!isActive) return@map RenamePreview(
                    song, currentPath, currentPath, RenameStatus.Error("Cancelado"), File(currentPath).name
                )
                buildPreview(song, currentPath, pattern, assigned, currentPaths)
            }
        }

    override suspend fun apply(previews: List<RenamePreview>): RenameResult =
        withContext(Dispatchers.IO) {
            val applied = mutableListOf<RenamePreview>()
            val skipped = mutableListOf<RenamePreview>()
            val errors = mutableListOf<RenamePreview>()

            for (preview in previews) {
                if (!isActive) break
                when (val status = preview.status) {
                    is RenameStatus.Ok -> {
                        val result = renameFile(preview.currentPath, preview.proposedPath)
                        when (result) {
                            is RenameFileResult.Ok -> {
                                updateMediaStore(preview.currentPath, preview.proposedPath)
                                scanFile(preview.proposedPath)
                                applied += preview.copy(status = result.status)
                            }
                            is RenameFileResult.Failed -> {
                                errors += preview.copy(status = RenameStatus.Error(result.reason))
                            }
                        }
                    }
                    else -> skipped += preview
                }
            }
            RenameResult(applied, skipped, errors)
        }

    /**
     * Construye una sola fila del preview. Detecta colisiones dentro del lote
     * (set `assigned`) y contra archivos ya existentes en el disco.
     */
    private fun buildPreview(
        song: Song,
        currentPath: String,
        pattern: String,
        assigned: MutableSet<String>,
        currentPaths: Set<String>
    ): RenamePreview {
        // Regla dura: nunca tocar canciones del baúl (rutas privadas).
        if (isVaultPath(currentPath)) {
            return RenamePreview(song, currentPath, currentPath, RenameStatus.SkipVault(), File(currentPath).name)
        }
        val file = File(currentPath)
        if (!file.exists()) {
            return RenamePreview(song, currentPath, currentPath, RenameStatus.Error("Archivo no encontrado"), file.name)
        }
        if (!file.canWrite()) {
            return RenamePreview(song, currentPath, currentPath, RenameStatus.SkipReadonly(), file.name)
        }

        val proposed = buildProposedPath(song, pattern, currentPath)
        val newFileName = File(proposed).name

        // Sin cambios respecto al original.
        if (proposed.equals(currentPath, ignoreCase = true)) {
            return RenamePreview(song, currentPath, proposed, RenameStatus.SkipSameName(), newFileName)
        }

        // Colisión dentro del mismo lote de renombrado.
        if (assigned.contains(proposed)) {
            return RenamePreview(song, currentPath, proposed, RenameStatus.SkipCollision("Nombre duplicado en el lote"), newFileName)
        }

        // Colisión contra un archivo ya existente en el disco que no sea el origen.
        val destFile = File(proposed)
        if (destFile.exists() && !destFile.equals(file)) {
            return RenamePreview(song, currentPath, proposed, RenameStatus.SkipCollision("El archivo destino ya existe"), newFileName)
        }

        // Si el destino coincide con el path de otra canción del lote que aún no se ha procesado,
        // también es colisión (evita que dos canciones se pisasen entre sí).
        if (currentPaths.contains(proposed) && !proposed.equals(currentPath, ignoreCase = true)) {
            return RenamePreview(song, currentPath, proposed, RenameStatus.SkipCollision("Otra canción del lote ya usa ese nombre"), newFileName)
        }

        assigned += proposed
        return RenamePreview(song, currentPath, proposed, RenameStatus.Ok, newFileName)
    }

    /**
     * Genera la ruta completa de destino sustituyendo placeholders y manteniendo
     * la extensión original del archivo de audio.
     */
    private fun buildProposedPath(song: Song, pattern: String, currentPath: String): String {
        val parent = File(currentPath).parent
        var name = pattern
            .replace("{artista}", song.artistName)
            .replace("{título}", song.title)
            .replace("{álbum}", song.albumName)
            .replace("{año}", if (song.year > 0) song.year.toString() else "desconocido")
            .replace("{nroPista}", song.trackNumber.toString().padStart(2, '0'))

        name = sanitizeFileName(name)
        if (name.isBlank()) name = "desconocido"

        return File(parent, name + extensionOf(currentPath)).path
    }

    /**
     * Sustituye caracteres no válidos para nombres de archivo en Android.
     */
    private fun sanitizeFileName(name: String): String {
        return name
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\p{Cc}"), "")   // caracteres de control
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extensionOf(path: String): String {
        val lastDot = path.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < path.length - 1) path.substring(lastDot) else ""
    }

    private fun isVaultPath(path: String): Boolean {
        return path.contains("$vaultPrefix${File.separator}") ||
            path.startsWith(context.filesDir.absolutePath + File.separator + "vault")
    }

    private sealed class RenameFileResult {
        object Ok : RenameFileResult() {
            val status: RenameStatus get() = RenameStatus.Ok
        }
        data class Failed(val reason: String) : RenameFileResult()
    }

    /**
     * Renombra el archivo físico. Respeta Regla 9: si el movimiento falla no
     * borra ni toca el archivo original; reporta error y lo deja intacto.
     */
    private fun renameFile(currentPath: String, proposedPath: String): RenameFileResult {
        val current = File(currentPath)
        val proposed = File(proposedPath)
        return try {
            if (current.renameTo(proposed)) {
                RenameFileResult.Ok
            } else {
                // Fallback: mismo filesystem pero renameTo devolvió false sin motivo claro.
                // No usamos copy+delete porque eso borraría el original (Regla 9).
                RenameFileResult.Failed("No se pudo renombrar el archivo")
            }
        } catch (e: Exception) {
            RenameFileResult.Failed(e.message ?: "Error renombrando archivo")
        }
    }

    /**
     * Actualiza la columna _data de MediaStore para que la ruta no quede colgada.
     * Es mejor esfuerzo: si no se puede actualizar, el escaneo posterior re-indexa.
     */
    private fun updateMediaStore(oldPath: String, newPath: String) {
        try {
            val values = android.content.ContentValues().apply {
                put(Constants.DATA, newPath)
            }
            val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                Media.EXTERNAL_CONTENT_URI
            }
            context.contentResolver.update(uri, values, "$Constants.DATA = ?", arrayOf(oldPath))
        } catch (e: Exception) {
            // Mejor esfuerzo: no fallar el renombrado por esto.
        }
    }

    /**
     * Pide al MediaScanner que re-indexe el archivo renombrado.
     */
    private fun scanFile(path: String) {
        try {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(path),
                null,
                null
            )
        } catch (e: Exception) {
            // Mejor esfuerzo.
        }
    }
}

/**
 * Placeholders soportados por el patrón de renombrado.
 */
object RenamePatterns {
    const val ARTISTA = "{artista}"
    const val TITULO = "{título}"
    const val ALBUM = "{álbum}"
    const val ANIO = "{año}"
    const val NRO_PISTA = "{nroPista}"

    /** Todos los placeholders válidos. */
    val all: List<String> = listOf(ARTISTA, TITULO, ALBUM, ANIO, NRO_PISTA)

    /**
     * Patrones de ejemplo predefinidos (clave = patrón, valor = etiqueta legible).
     * Las etiquetas se resuelven desde strings.xml desde la UI.
     */
    val presets: List<String> = listOf(
        "$ARTISTA - $TITULO",
        "$TITULO",
        "$ALBUM - $NRO_PISTA - $TITULO",
        "$ARTISTA - $ALBUM - $TITULO",
        "$ARTISTA - $ALBUM - $NRO_PISTA - $TITULO"
    )
}
