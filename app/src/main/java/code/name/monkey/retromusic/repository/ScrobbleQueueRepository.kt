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
package code.name.monkey.retromusic.repository

import android.content.Context
import code.name.monkey.retromusic.util.logE
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * E4 — Un elemento de la cola de scrobbling.
 *
 * [id] es la clave de idempotencia `"<songId>:<startedAt>"`: la misma reproducción nunca se
 * encola dos veces (ni tras reinicios, porque el estado persiste en disco).
 *
 * Los flags `listenBrainzSent` / `lastFmSent` permiten que un destino tenga éxito mientras el
 * otro sigue reintentando. [attempts] cuenta solo fallos "duros" (auth/protocolo/configuración);
 * los fallos de red incrementan [netFails] (backoff) pero nunca descartan el elemento por sí solos.
 *
 * [lastError] guarda únicamente un código corto (p. ej. `"lb_401"`, `"lfm_9"`). JAMÁS se guarda
 * ni se loguea una credencial, un token o una session key.
 */
data class ScrobbleQueueItem(
    val id: String,
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    /** Epoch ms del INICIO de la reproducción (es lo que se envía como timestamp al servicio). */
    val startedAt: Long,
    val msPlayed: Long,
    val durationMs: Long,
    val inVault: Boolean,
    val queuedAt: Long,
    val attempts: Int = 0,
    val netFails: Int = 0,
    /** Epoch ms a partir del cual este elemento vuelve a ser elegible (puerta de backoff). */
    val nextAttemptAt: Long = 0L,
    val lastError: String? = null,
    val listenBrainzSent: Boolean = false,
    val lastFmSent: Boolean = false,
    /** true si el elemento se descartó definitivamente (fails duros agotados o expirado). */
    val dropped: Boolean = false
) {
    companion object {
        fun idOf(songId: Long, startedAt: Long): String = "$songId:$startedAt"
    }
}

/**
 * E4 — Cola de scrobbling PERSISTENTE entre reinicios.
 *
 * Decisión de almacenamiento: archivo JSON en `filesDir` (NO tabla Room). Justificación:
 * 1. La cola es chica y efímera (solo scrobbles pendientes; tope [MAX_ITEMS] = 500): no
 *    justifica una entidad Room + DAO + migración de esquema.
 * 2. Evita tocar `RetroDatabase`/`RoomMigrations` (otros dueños en esta tanda): cero
 *    migraciones, cero riesgo de romper la DB existente.
 * 3. Escritura atómica (tmp + rename): un kill del proceso a mitad de escritura deja el
 *    archivo anterior intacto (peor caso: se pierde el último enqueue, nunca la cola entera).
 * 4. Gson ya está en el classpath (converter de Retrofit); cero dependencias nuevas.
 * 5. Depurable a mano para debugging (`adb shell run-as ... cat filesDir/scrobble_queue.json`).
 *
 * Si en el futuro la cola crece o la UI necesita queries complejas, se puede migrar a Room
 * sin cambiar el resto (esta clase es la única fachada de persistencia de la cola).
 *
 * Privacidad: el archivo contiene snapshot de título/artista/álbum (la misma sensibilidad que
 * la tabla `play_events` de Room) y vive en `filesDir` privado de la app. Los eventos del
 * baúl SOLO llegan aquí si el usuario activó el opt-in explícito
 * ([code.name.monkey.retromusic.util.ScrobbleKeyProvider.vaultScrobbleOptIn]); el filtrado
 * previo lo hace [ScrobbleRepository.shouldScrobble], nunca esta clase.
 */
class ScrobbleQueueRepository(context: Context) {

    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val mutex = Mutex()
    private val gson = Gson()

    /** Estado en memoria (cache). Solo se toca dentro de [mutex]. */
    private var state: QueueState? = null

    private val _pendingCount = MutableStateFlow(0)

    /** Contador de elementos vivos (no descartados) para badges de UI. */
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    // ---- Estado persistido ----

    private data class ProcessedEntry(val id: String, val ts: Long)

    private data class QueueState(
        val version: Int = SCHEMA_VERSION,
        /** Watermark del ingest por DAO: eventos con started_at >= watermark - solape ya fueron vistos. */
        val watermarkMs: Long = 0L,
        /** Ids recently procesados (dedup del ingest con solape). Retención acotada. */
        val processed: MutableList<ProcessedEntry> = mutableListOf(),
        val items: MutableList<ScrobbleQueueItem> = mutableListOf()
    )

    // ---- API de la cola ----

    /**
     * Encola un elemento si su [ScrobbleQueueItem.id] no existe ya (en la cola o en los
     * procesados recientes). Devuelve false si era duplicado. Aplica tope y expiración.
     */
    suspend fun enqueue(item: ScrobbleQueueItem): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            val now = System.currentTimeMillis()
            pruneExpiredLocked(s, now)
            if (s.items.any { it.id == item.id } || s.processed.any { it.id == item.id }) {
                return@withLock false
            }
            s.items.add(item)
            enforceCapLocked(s)
            saveStateLocked(s)
            publishCountLocked(s)
            true
        }
    }

    /** Reemplaza un elemento por su [ScrobbleQueueItem.id] (actualiza flags/backoff tras un intento). */
    suspend fun update(item: ScrobbleQueueItem) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            val index = s.items.indexOfFirst { it.id == item.id }
            if (index >= 0) {
                s.items[index] = item
            } else {
                s.items.add(item)
            }
            saveStateLocked(s)
            publishCountLocked(s)
        }
    }

    /**
     * Elementos elegibles para envío ahora mismo: no descartados, no enviados a un destino
     * habilitado y con la puerta de backoff ([ScrobbleQueueItem.nextAttemptAt]) vencida.
     * El filtrado por destino lo hace el dispatcher; aquí solo se devuelve la lista viva.
     */
    suspend fun liveItems(): List<ScrobbleQueueItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            val now = System.currentTimeMillis()
            var changed = false
            if (pruneExpiredLocked(s, now)) changed = true
            // Descartar elementos cuyo envío ya está completo para TODOS los destinos vivos
            // (esta poda la hace el dispatcher vía removeCompleted; aquí solo se lee).
            if (changed) saveStateLocked(s)
            s.items.filter { !it.dropped }.toList()
        }
    }

    /**
     * Elimina elementos terminados: enviados a todos los destinos habilitados, descartados
     * (fails duros) o expirados. Devuelve cuántos eliminó.
     */
    suspend fun removeCompleted(listenBrainzNeeded: Boolean, lastFmNeeded: Boolean): Int =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val s = loadStateLocked()
                val now = System.currentTimeMillis()
                pruneExpiredLocked(s, now)
                val before = s.items.size
                // Los elementos "completos" (todos los destinos habilitados enviados) se eliminan.
                // Los descartados (dropped) NO se borran acá: se conservan hasta 24 h para que la
                // UI pueda mostrar el motivo del fallo (lastError); los poda pruneExpiredLocked.
                s.items.removeAll { item ->
                    now - item.startedAt > EXPIRY_MS ||
                        ((!listenBrainzNeeded || item.listenBrainzSent) &&
                            (!lastFmNeeded || item.lastFmSent))
                }
                val removed = before - s.items.size
                if (removed > 0) saveStateLocked(s)
                publishCountLocked(s)
                removed
            }
        }

    /** Snapshot completo (vivo + descartados) para depuración / UI de "pendientes". */
    suspend fun snapshot(): List<ScrobbleQueueItem> = withContext(Dispatchers.IO) {
        mutex.withLock { loadStateLocked().items.toList() }
    }

    /** Vacía la cola entera (la UI lo expone como "descartar pendientes"). */
    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            s.items.clear()
            saveStateLocked(s)
            publishCountLocked(s)
        }
    }

    // ---- Watermark + dedup del ingest por DAO (ScrobbleDispatcher.ingestPendingEvents) ----

    suspend fun watermark(): Long = withContext(Dispatchers.IO) {
        mutex.withLock { loadStateLocked().watermarkMs }
    }

    suspend fun setWatermark(value: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            s.watermarkMs = value
            saveStateLocked(s)
        }
    }

    suspend fun isProcessed(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { loadStateLocked().processed.any { it.id == id } }
    }

    /**
     * Marca un id como procesado (aunque no se scrobbee: filtro de shouldScrobble o sin
     * destino habilitado) para no reevaluarlo en cada ingest. Retención acotada por edad
     * ([PROCESSED_RETENTION_MS]) y cantidad ([MAX_PROCESSED]).
     */
    suspend fun markProcessed(id: String, ts: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = loadStateLocked()
            if (s.processed.none { it.id == id }) {
                s.processed.add(ProcessedEntry(id, ts))
                val cutoff = System.currentTimeMillis() - PROCESSED_RETENTION_MS
                s.processed.removeAll { it.ts < cutoff }
                while (s.processed.size > MAX_PROCESSED) {
                    s.processed.removeAt(0) // los más viejos primero (lista en orden de inserción)
                }
                saveStateLocked(s)
            }
        }
    }

    // ---- Persistencia ----

    private suspend fun loadStateLocked(): QueueState {
        state?.let { return it }
        val loaded = try {
            if (!file.exists()) {
                QueueState()
            } else {
                gson.fromJson(file.readText(), QueueState::class.java) ?: QueueState()
            }
        } catch (e: Exception) {
            // Archivo corrupto (kill a mitad de escritura en el fallback): empezar de cero.
            // Solo se pierde la cola pendiente, nunca el resto de la app.
            logE("scrobble queue ilegible, se reinicia (${e.javaClass.simpleName})")
            QueueState()
        }
        // Esquema JSON v1: los campos nuevos tienen default en el data class, así que un
        // archivo de una versión anterior deserializa sin romperse (punto de migración futuro).
        state = loaded
        _pendingCount.value = loaded.items.count { !it.dropped }
        return loaded
    }

    private fun saveStateLocked(s: QueueState) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(gson.toJson(s))
            if (!tmp.renameTo(file)) {
                // Mismo directorio => rename atómico en Linux/Android; esto es el último recurso.
                file.writeText(gson.toJson(s))
                tmp.delete()
            }
        } catch (e: Exception) {
            logE("no se pudo persistir la cola de scrobble (${e.javaClass.simpleName})")
        }
    }

    /** Quita elementos expirados (más viejos que [EXPIRY_MS]) y los descartados hace rato. Devuelve true si cambió algo. */
    private fun pruneExpiredLocked(s: QueueState, now: Long): Boolean {
        val before = s.items.size
        s.items.removeAll { item ->
            (item.dropped && now - item.queuedAt > DROPPED_RETENTION_MS) ||
                now - item.startedAt > EXPIRY_MS
        }
        return s.items.size != before
    }

    /** Tope duro: si la cola crece más que [MAX_ITEMS], se descartan las más viejas. */
    private fun enforceCapLocked(s: QueueState) {
        if (s.items.size <= MAX_ITEMS) return
        s.items.sortBy { it.startedAt }
        val excess = s.items.size - MAX_ITEMS
        s.items.subList(0, excess).clear()
    }

    private fun publishCountLocked(s: QueueState) {
        _pendingCount.value = s.items.count { !it.dropped }
    }

    companion object {
        private const val FILE_NAME = "scrobble_queue.json"
        private const val SCHEMA_VERSION = 1

        /** Tope de elementos vivos; más que esto se descartan las reproducciones más viejas. */
        private const val MAX_ITEMS = 500

        /** Un scrobble más viejo que 14 días ya es ignorado por Last.fm (timestamp too old); no reintentar. */
        private const val EXPIRY_MS = 14L * 24 * 60 * 60 * 1000

        /** Los elementos descartados se limpian del archivo a las [DROPPED_RETENTION_MS] de ser descartados. */
        private const val DROPPED_RETENTION_MS = 24L * 60 * 60 * 1000

        /** Cuánto tiempo se recuerdan los ids procesados para el dedup del ingest con solape. */
        private const val PROCESSED_RETENTION_MS = 48L * 60 * 60 * 1000
        private const val MAX_PROCESSED = 1000
    }
}