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
import java.io.File
import java.security.MessageDigest

/**
 * Operaciones de bajo nivel del baúl privado (capa de almacenamiento).
 *
 * Fase 1 (MVP): archivos en `filesDir/vault/` sin cifrar (opcionalmente cifrables en Fase 2).
 * Fase 2: cifrado at-rest con Jetpack Security/Tink + Android Keystore.
 */
object VaultStore {

    /** Carpeta privada del baúl. */
    fun vaultDir(context: Context): File = File(context.filesDir, "vault")

    /** Ruta del blob destino para un ítem. */
    fun blobPathFor(context: Context, fileName: String): String =
        File(vaultDir(context), fileName).absolutePath

    /** Crea la carpeta privada si no existe. */
    fun ensureDir(context: Context) {
        vaultDir(context).mkdirs()
    }

    /** Cálculo sha256 de un archivo. */
    fun sha256Of(file: File): String {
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

    /** Cálculo sha256 de un stream (usa para verificar copia fiel). */
    fun sha256Of(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            if (read > 0) digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Borra un archivo del baúl (solo dentro de filesDir/vault, nunca fuera). */
    fun deleteVaultFile(context: Context, blobPath: String): Boolean {
        val file = File(blobPath)
        val dir = vaultDir(context)
        // Seguridad: nunca borrar fuera de la carpeta privada del baúl.
        return if (file.absolutePath.startsWith(dir.absolutePath + File.separator) || file.absolutePath == dir.absolutePath) {
            file.delete()
        } else {
            false
        }
    }

    companion object {
        @Volatile private var instance: VaultStore? = null
        fun getInstance(): VaultStore = instance ?: synchronized(this) {
            instance ?: VaultStore().also { instance = it }
        }
    }
}
