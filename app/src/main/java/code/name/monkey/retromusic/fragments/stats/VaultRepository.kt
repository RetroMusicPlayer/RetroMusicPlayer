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
import android.net.Uri
import android.provider.OpenableColumns
import code.name.monkey.retromusic.db.VaultItemDao
import code.name.monkey.retromusic.db.VaultItemEntity
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Repositorio de uso del baúl privado.
 *
 * Responsabilidades:
 * - Copiar/mover archivos de audio seleccionados por el usuario (SAF) a la carpeta privada
 *   de la app (`filesDir/vault/`).
 * - Verificar integridad con sha256 antes de borrar el original (si se pide mover).
 * - Persistir cada ítem en `vault_items` (Room).
 * - Nunca borrar originales sin confirmación explícita del llamante (parametro [deleteOriginal]).
 */
class VaultRepository(
    private val context: Context,
    private val vaultItemDao: VaultItemDao
) {

    /** Carpeta privada del baúl (solo accesible por esta app). */
    private val vaultDir: File
        get() = File(context.filesDir, "vault")

    /** Inicializa la carpeta privada si no existe. */
    init {
        vaultDir.mkdirs()
    }

    // ── consultas ────────────────────────────────────────────────────────────

    suspend fun listAll(): List<VaultItemEntity> = vaultItemDao.listAll()

    suspend fun findBySha256(sha256: String): VaultItemEntity? = vaultItemDao.findBySha256(sha256)

    suspend fun findById(id: Long): VaultItemEntity? = vaultItemDao.findById(id)

    suspend fun listByIds(ids: List<Long>): List<VaultItemEntity> =
        if (ids.isEmpty()) emptyList() else vaultItemDao.listByIds(ids)

    /**
     * Borra un ítem del baúl: fila de `vault_items` + blob privado en `filesDir/vault/`.
     *
     * Devuelve la entidad borrada (o null si no existía) para que el llamante pueda purgar la
     * cola de reproducción vía `MusicPlayerRemote.onVaultItemDeleted(id)`. OJO (Regla 9):
     * el llamante debe pedir confirmación explícita al usuario antes de invocar esto.
     */
    suspend fun deleteItem(id: Long): VaultItemEntity? {
        val item = vaultItemDao.findById(id) ?: return null
        vaultItemDao.deleteById(id)
        VaultStore.deleteVaultFile(context, item.blobPath)
        return item
    }

    // ── copiar/mover al baúl ─────────────────────────────────────────────────

    /**
     * Copia un archivo desde un [Uri] (SAF) al baúl privado.
     *
     * @param uri Uri del archivo obtenido vía SAF (ACTION_OPEN_DOCUMENT / ACTION_OPEN_DOCUMENT_TREE).
     * @param deleteOriginal si es true, borra el original SOLO tras verificar que el sha256
     *                       del destino coincide con el del origen.
     * @return [VaultItemEntity] persistido, o null si falló.
     */
    suspend fun addToVault(uri: Uri, deleteOriginal: Boolean = false): VaultItemEntity? {
        return try {
            val sourceStream = context.contentResolver.openInputStream(uri) ?: return null
            val sourceName = getDisplayName(uri)
            val sourceSize = getSize(uri)
            val mime = context.contentResolver.getType(uri) ?: "audio/*"

            // Calcular sha256 del origen mientras se copia al destino.
            val destFile = File(vaultDir, uniqueFileName(sourceName))
            val (copiedBytes, sha256) = copyAndDigest(sourceStream, destFile)
            sourceStream.close()

            if (copiedBytes != sourceSize && sourceSize != -1L) {
                // Tamaño distinto: posible copia incompleta. No persistimos.
                destFile.delete()
                return null
            }

            // Si se pide mover, verificar integridad antes de borrar el original.
            if (deleteOriginal) {
                val destSha = sha256File(destFile)
                if (destSha != sha256) {
                    destFile.delete()
                    return null
                }
                // Borrar original vía SAF (DocumentFile o content resolver delete).
                deleteOriginalUri(uri)
            }

            val entity = VaultItemEntity(
                sha256 = sha256,
                blobPath = destFile.absolutePath,
                uri = uri.toString(),
                sizeBytes = copiedBytes,
                durationMs = -1, // se rellena tras leer metadata (fase posterior)
                addedAt = System.currentTimeMillis(),
                originalDeleted = deleteOriginal,
                mimeType = mime
            )
            val id = vaultItemDao.insert(entity)
            return entity.copy(id = id)
        } catch (e: Exception) {
            null
        }
    }

    /** Restaura un ítem del baúl a su ubicación original (copia de vuelta, no borra del baúl). */
    suspend fun restoreToOriginal(item: VaultItemEntity): Boolean {
        val uri = Uri.parse(item.uri ?: return false)
        return try {
            val sourceStream = context.contentResolver.openInputStream(uri) ?: return false
            val destStream = context.contentResolver.openOutputStream(uri) ?: return false
            sourceStream.copyTo(destStream)
            sourceStream.close()
            destStream.close()
            true
        } catch (e: Exception) {
            false
        }
    }

    // ── helpers privados ─────────────────────────────────────────────────────

    private fun getDisplayName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else "audio"
                } else "audio"
            } ?: "audio"
        } catch (e: Exception) {
            "audio"
        }
    }

    private fun getSize(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) cursor.getLong(idx) else -1L
                } else -1L
            } ?: -1L
        } catch (e: Exception) {
            -1L
        }
    }

    private fun uniqueFileName(suggested: String): String {
        val base = suggested.takeIf { it.isNotEmpty() } ?: "audio"
        val ts = System.currentTimeMillis()
        return "$ts-$base"
    }

    /**
     * Copia [input] a [dest] y devuelve (bytes copiados, sha256 del contenido copiado).
     * Calcula el digest sobre lo que se escribe (es el mismo que el origen si la copia es fiel).
     */
    private fun copyAndDigest(input: InputStream, dest: File): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        FileOutputStream(dest).use { out ->
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                if (read > 0) {
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
            out.flush()
        }
        return total to digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        java.io.FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deleteOriginalUri(uri: Uri) {
        // Intentar borrar vía content resolver (funciona para documentos SAF con permiso de escritura).
        try {
            context.contentResolver.delete(uri, null, null)
        } catch (e: Exception) {
            // Si falla, se deja el original (no se borra a la fuerza).
        }
    }

    companion object {
        @Volatile
        private var instance: VaultRepository? = null

        fun getInstance(context: Context, vaultItemDao: VaultItemDao): VaultRepository {
            return instance ?: synchronized(this) {
                instance ?: VaultRepository(context, vaultItemDao).also { instance = it }
            }
        }
    }
}
