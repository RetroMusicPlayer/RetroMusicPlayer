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
package code.name.monkey.retromusic.service.identify

import java.util.*

/**
 * C4 — Decodificador y comparador de huellas acústicas Chromaprint (fpcalc).
 *
 * fpcalc `-j` devuelve `{"duration":N,"fingerprint":"..."}` donde [fingerprint] es una
 * cadena base64. Chromaprint almacena la huella como un array de enteros de 32 bits,
 * donde cada bit es una característica binaria del espectrograma del audio.
 *
 * Decodificación: base64 → bytes, y cada bit de cada byte es un bit de la huella
 * (LSB primero dentro de cada byte, formato estándar de Chromaprint).
 *
 * Comparación: distancia de Hamming normalizada = popcount(xor(a, b)) / totalBits.
 *   0.0 = huellas idénticas (mismo tema), 1.0 = completamente diferentes.
 */
object FingerprintDecoder {

    /**
     * Decodifica una cadena de huella base64 de fpcalc en un array de bits (Boolean),
     * donde true = bit 1, false = bit 0.
     *
     * Devuelve null si la cadena está vacía o no es base64 válida.
     */
    fun decode(fingerprintBase64: String): BooleanArray? {
        if (fingerprintBase64.isBlank()) return null
        val bytes: ByteArray = try {
            Base64.getDecoder().decode(fingerprintBase64)
        } catch (e: IllegalArgumentException) {
            // fpcalc a veces devuelve base64 URL-safe o sin padding; intentamos alternativa.
            Base64.getUrlDecoder().decode(fingerprintBase64)
        }
        if (bytes.isEmpty()) return null

        val bits = BooleanArray(bytes.size * 8)
        for (i in bytes.indices) {
            val b = bytes[i].toInt() and 0xFF
            for (j in 0 until 8) {
                // LSB primero: bit 0 = valor 1, bit 1 = valor 2, etc.
                bits[i * 8 + j] = (b shr j and 1) == 1
            }
        }
        return bits
    }

    /**
     * Distancia de Hamming normalizada entre dos huellas decodificadas.
     *
     * Devuelve null si los arrays tienen longitud distinta (no comparables) o están vacíos.
     * Rango: 0.0 (idénticas) a 1.0 (completamente diferentes).
     */
    fun hammingDistance(a: BooleanArray, b: BooleanArray): Float? {
        if (a.size != b.size || a.isEmpty()) return null
        var diff = 0
        for (i in a.indices) {
            if (a[i] != b[i]) diff++
        }
        return diff / a.size.toFloat()
    }

    /**
     * Similitud = 1.0 - distancia. Rango 0.0 a 1.0.
     */
    fun similarity(a: BooleanArray, b: BooleanArray): Float? =
        hammingDistance(a, b)?.let { 1.0f - it }

    companion object {
        /**
         * Umbral de distancia de Hamming normalizada por debajo del cual dos huellas
         * se consideran el mismo tema.
         *
         * Justificación (evidencia Chromaprint / fpcalc):
         * - Chromaprint genera ~32 bits por segundo de audio. Con length=120 s → ~3840 bits.
         * - Misma canción a distinto bitrate (320 vs 128 kbps) o con ligera ecualización
         *   suele diferir en < 15-20 % de bits (distancia < 0.20).
         * - Versiones en vivo / remixes del mismo tema difieren más, típicamente 25-35 %.
         * - Canciones distintas suelen diferir en > 45-50 % de bits (distancia > 0.45).
         *
         * Umbral 0.30: equilibra precisión (pocos falsos positivos entre temas distintos)
         * y sensibilidad (captura 320↔128 kbps y algunas versiones en vivo). Es configurable
         * por el usuario desde la UI. Para ser más permisivo con versiones en vivo, subir a
         * 0.40-0.50; para ser más estricto, bajar a 0.20-0.25.
         */
        const val DEFAULT_HAMMING_THRESHOLD = 0.30f
    }
}
