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

import com.geecko.fpcalc.FpCalc
import java.io.File

/**
 * C1 — Genera la huella acústica Chromaprint de un archivo de audio usando fpcalc (nativo,
 * vía `fpcalc-android`; no compila NDK, usa `.so` precompilados arm64/armeabi).
 *
 * Riesgo-known: la librería es antigua (Chromaprint 1.4.3 / FFmpeg 3.3.6); en Android moderno
 * la `.so` podría no cargar. Se captura [UnsatisfiedLinkError] para degradar con elegancia
 * (devuelve null) en vez de crashear. Plan B/C en `docs/PLAN_BC_FUNCIONES_DIFICILES.md`.
 */
object FingerprintService {

    /**
     * Genera la huella de [file].
     *
     * @param lengthSeconds cuántos segundos fingerprintear (máx. recommended ~120 para AcoustID).
     * @return `Pair(duracionSegundos, fingerprint)` o `null` si el archivo no existe, la librería
     *         nativa no carga, o fpcalc falla.
     */
    fun generateFingerprint(file: File, lengthSeconds: Int = 120): Pair<Int, String>? {
        if (!file.exists() || !file.canRead()) return null
        return try {
            val out = FpCalc.fpCalc(
                arrayOf("-j", "-length", lengthSeconds.toString(), file.absolutePath)
            )
            parseFpcalcJson(out)
        } catch (e: UnsatisfiedLinkError) {
            // libfpcalc.so no disponible/cargable en este dispositivo/ABI
            null
        } catch (e: Exception) {
            null
        }
    }

    /** fpcalc `-j` devuelve `{"duration":N,"fingerprint":"..."}`. */
    private fun parseFpcalcJson(json: String): Pair<Int, String>? {
        val duration = Regex(""""duration"\s*:\s*(\d+)""").find(json)
            ?.groupValues?.get(1)?.toIntOrNull()
        val fp = Regex(""""fingerprint"\s*:\s*"([^"]+)"""").find(json)
            ?.groupValues?.get(1)
        return if (duration != null && fp != null) duration to fp else null
    }
}
