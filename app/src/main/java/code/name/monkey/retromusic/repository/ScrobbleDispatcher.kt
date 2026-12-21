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

import code.name.monkey.retromusic.BuildConfig
import code.name.monkey.retromusic.db.PlayEventDao
import code.name.monkey.retromusic.db.PlayEventEntity
import code.name.monkey.retromusic.network.LastFmResponseParser
import code.name.monkey.retromusic.network.LastFmResult
import code.name.monkey.retromusic.network.LastFmScrobbleService
import code.name.monkey.retromusic.network.LastFmSigner
import code.name.monkey.retromusic.network.ListenBrainzAdditionalInfo
import code.name.monkey.retromusic.network.ListenBrainzListen
import code.name.monkey.retromusic.network.ListenBrainzService
import code.name.monkey.retromusic.network.ListenBrainzSubmitRequest
import code.name.monkey.retromusic.network.ListenBrainzTrackMetadata
import code.name.monkey.retromusic.util.ScrobbleKeyProvider
import code.name.monkey.retromusic.util.logD
import code.name.monkey.retromusic.util.logE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.random.Random

/**
 * E2/E3/E4 — Orquestador de scrobbling: toma eventos de reproducción terminados, filtra con
 * [ScrobbleRepository.shouldScrobble] (que excluye el baúl salvo opt-in explícito), los encola
 * en [ScrobbleQueueRepository] (persistente, sobrevive reinicios y falta de red) y los envía a
 * ListenBrainz y/o Last.fm con backoff y limpieza al éxito.
 *
 * Dos caminos de ingestión (el dueño elige uno o ambos):
 * 1. [onTrackFinished] — push: el servicio de reproducción pasa el [PlayEventEntity] recién
 *    cerrado por [code.name.monkey.retromusic.service.PlayEventRecorder].
 * 2. [ingestPendingEvents] — pull: lee `play_events` desde el watermark persistido (con solape
 *    de [INGEST_OVERLAP_MS] y dedup por id) y encola lo que califica. No requiere cambios en
 *    PlayEventRecorder; sirve además para drenar backlog tras reiniciar la app.
 *
 * Reglas de envío implementadas (verificadas contra la doc oficial el 21-dic-2026):
 * - ListenBrainz: 1 request/segundo (espaciado [LB_SPACING_MS] entre requests), lotes de hasta
 *   [LB_BATCH] listens (`import` para backlog, `single` para uno suelto), 429 respeta
 *   `X-RateLimit-Reset-In`, 401 = token inválido (fallo duro).
 * - Last.fm: lotes de hasta [LF_BATCH] scrobbles (máximo oficial 50), espaciado [LF_SPACING_MS],
 *   error 29 (rate limit) → backoff de [LF_RATE_BACKOFF_MS]; error 9 (session inválida) →
 *   backoff largo + re-autenticación desde la UI; errores 10/13/26 (configuración) → descarte
 *   inmediato sin reintentar; errores 11/16 → transitorio con backoff exponencial.
 * - Sin red: los fallos de IO NO descartan elementos; solo mueven [ScrobbleQueueItem.nextAttemptAt]
 *   con backoff exponencial + jitter (tope [MAX_NET_BACKOFF_MS]). La cola se drena sola cuando
 *   vuelve la red (llamá a [requestFlush] desde un callback de conectividad si querés inmediatez).
 * - Last.fm pide enviar los scrobbles en orden: la cola se recorre por startedAt ascendente.
 *
 * Seguridad: esta clase NUNCA loguea tokens, api keys, secrets ni session keys. Los logs llevan
 * solo cantidades, códigos HTTP y códigos de error de API. Las excepciones se registran por
 * nombre de clase (mismo patrón que IdentifyRepository) porque su mensaje podría filtrar datos.
 */
class ScrobbleDispatcher(
    private val queue: ScrobbleQueueRepository,
    private val scrobbleRepository: ScrobbleRepository,
    private val keys: ScrobbleKeyProvider,
    private val listenBrainz: ListenBrainzService,
    private val lastFm: LastFmScrobbleService,
    private val playEventDao: PlayEventDao
) {

    // ---- Constantes de ritmo y backoff ----

    private companion object {
        /** Solape del ingest por DAO: cubre pistas que empezaron hace rato y terminaron ahora. */
        const val INGEST_OVERLAP_MS = 6L * 60 * 60 * 1000

        const val LB_BATCH = 25
        const val LF_BATCH = 25

        /** ListenBrainz: 1 req/s oficial; 1100 ms da margen. */
        const val LB_SPACING_MS = 1_100L

        /** Last.fm: conservador entre requests de scrobble. */
        const val LF_SPACING_MS = 1_500L

        /** Ciclos de drenaje por flush (backlog offline grande se vacía en varios flushes). */
        const val MAX_DRAIN_CYCLES = 4
        const val DRAIN_DELAY_MS = 3_000L

        const val BASE_BACKOFF_MS = 60_000L
        const val MAX_NET_BACKOFF_MS = 30L * 60 * 1000
        const val BACKOFF_CAP_EXP = 5

        /** Fallos duros (auth/protocolo): backoff creciente y descarte a los [MAX_HARD_ATTEMPTS]. */
        const val HARD_BACKOFF_BASE_MS = 30L * 60 * 1000
        const val MAX_HARD_ATTEMPTS = 5

        /** Last.fm error 29 (rate limit): ventana de 5 minutos. */
        const val LF_RATE_BACKOFF_MS = 5L * 60 * 1000

        /** Last.fm error 9 (session inválida): backoff largo; la UI debe re-autenticar. */
        const val LF_SESSION_BACKOFF_MS = 60L * 60 * 1000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushing = AtomicBoolean(false)

    // ---- Ingestión ----

    /**
     * Camino PUSH: encola el evento recién cerrado por PlayEventRecorder e intenta el envío.
     * No lanza nunca: los fallos de scrobble no deben interferir con la reproducción.
     */
    suspend fun onTrackFinished(event: PlayEventEntity) = withContext(Dispatchers.IO) {
        try {
            ingestEvent(event)
        } catch (e: Exception) {
            logE("ingest push de scrobble falló (${e.javaClass.simpleName})")
        }
    }

    /**
     * Camino PULL: lee `play_events` desde el watermark persistido (primera ejecución: solo
     * eventos nuevos, sin backfill histórico) y encola los que califiquen. Al final intenta
     * drenar la cola (cubre backlog de sesiones anteriores y activaciones tardías).
     */
    suspend fun ingestPendingEvents() = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val watermark = queue.watermark()
            // Primera pasada: watermark=0 → no scrobblear histórico previo a la activación.
            val from = if (watermark <= 0L) now else (watermark - INGEST_OVERLAP_MS).coerceAtLeast(0L)
            val events = playEventDao.getEvents(from, now, includeVault = true)
            var enqueuedAny = false
            // Orden cronológico ascendente: Last.fm pide enviar scrobbles en orden.
            events.sortedBy { it.startedAt }.forEach { event ->
                if (ingestEvent(event)) enqueuedAny = true
            }
            queue.setWatermark(now)
            if (enqueuedAny || queue.pendingCount.value > 0) {
                requestFlush()
            }
        } catch (e: Exception) {
            logE("ingest pull de scrobble falló (${e.javaClass.simpleName})")
        }
    }

    /**
     * Filtra con [ScrobbleRepository.shouldScrobble], encola (idempotente por songId+startedAt)
     * y dispara el flush si hay algo nuevo. Devuelve true si encola un elemento nuevo.
     */
    private suspend fun ingestEvent(event: PlayEventEntity): Boolean {
        val id = ScrobbleQueueItem.idOf(event.songId, event.startedAt)
        if (queue.isProcessed(id)) return false
        if (!scrobbleRepository.shouldScrobble(event, keys.vaultScrobbleOptIn)) {
            // No califica (muy corto o del baúl sin opt-in): marcar procesado para no reevaluar.
            queue.markProcessed(id, event.startedAt)
            return false
        }
        if (!keys.hasAnyDestination()) {
            // Sin destino configurado: se marca procesado (no se hace backfill al activar después;
            // Last.fm/ListenBrainz ignorarían timestamps viejos de todos modos).
            queue.markProcessed(id, event.startedAt)
            return false
        }
        val enqueued = queue.enqueue(
            ScrobbleQueueItem(
                id = id,
                songId = event.songId,
                title = event.title,
                artist = event.artist,
                album = event.album,
                startedAt = event.startedAt,
                msPlayed = event.msPlayed,
                durationMs = event.durationMs,
                inVault = event.inVault,
                queuedAt = System.currentTimeMillis()
            )
        )
        queue.markProcessed(id, event.startedAt)
        if (enqueued) requestFlush()
        return enqueued
    }

    // ---- Flush / drenaje ----

    /** Dispara el flush en background (fire-and-forget, protegido contra reentradas). */
    fun requestFlush() {
        if (!keys.hasAnyDestination()) return
        if (!flushing.compareAndSet(false, true)) return
        scope.launch {
            try {
                flushInternal()
            } catch (e: Exception) {
                logE("flush de scrobble interrumpido (${e.javaClass.simpleName})")
            } finally {
                flushing.set(false)
            }
        }
    }

    /**
     * Drena la cola en ciclos: por ciclo envía como máximo 1 lote a ListenBrainz y 1 lote a
     * Last.fm (con el espaciado de rate limit entre ambos). Si queda backlog, espera
     * [DRAIN_DELAY_MS] y repite hasta [MAX_DRAIN_CYCLES] ciclos; el resto se drena en el
     * próximo flush (evento nuevo, arranque de app o callback de red).
     */
    private suspend fun flushInternal() {
        var cycle = 0
        while (cycle < MAX_DRAIN_CYCLES) {
            if (!keys.hasAnyDestination()) return
            val lbEnabled = keys.hasListenBrainz()
            val lfEnabled = keys.hasLastFm()
            val now = System.currentTimeMillis()
            val eligible = queue.liveItems().filter { it.nextAttemptAt <= now }
            if (eligible.isEmpty()) {
                queue.removeCompleted(lbEnabled, lfEnabled)
                return
            }

            var sentSomething = false

            if (lbEnabled) {
                val batch = eligible.filter { !it.listenBrainzSent }.take(LB_BATCH)
                if (batch.isNotEmpty()) {
                    sendListenBrainzBatch(batch)
                    sentSomething = true
                    delay(LB_SPACING_MS)
                }
            }

            if (lfEnabled) {
                // Recargar: el lote de ListenBrainz pudo haber modificado/descartar elementos.
                val refreshed = queue.liveItems().filter { it.nextAttemptAt <= System.currentTimeMillis() }
                val batch = refreshed.filter { !it.lastFmSent }.take(LF_BATCH)
                if (batch.isNotEmpty()) {
                    sendLastFmBatch(batch)
                    sentSomething = true
                    delay(LF_SPACING_MS)
                }
            }

            queue.removeCompleted(lbEnabled, lfEnabled)

            if (!sentSomething) return // todo en backoff: no girar en vacío
            if (queue.pendingCount.value == 0) return
            cycle++
            if (cycle < MAX_DRAIN_CYCLES) delay(DRAIN_DELAY_MS)
        }
    }

    // ---- ListenBrainz ----

    private suspend fun sendListenBrainzBatch(batch: List<ScrobbleQueueItem>) {
        val now = System.currentTimeMillis()
        val version = BuildConfig.VERSION_NAME.removeSuffix(" DEBUG")
        val request = ListenBrainzSubmitRequest(
            // "single" = un listen en el momento; "import" = backlog guardado (doc oficial).
            listenType = if (batch.size == 1) "single" else "import",
            payload = batch.map { item ->
                ListenBrainzListen(
                    // La doc exige epoch en SEGUNDOS = inicio de la reproducción, sin ajustes de zona.
                    listenedAt = item.startedAt / 1000,
                    trackMetadata = ListenBrainzTrackMetadata(
                        artistName = item.artist,
                        trackName = item.title,
                        releaseName = item.album.takeIf { it.isNotBlank() },
                        additionalInfo = ListenBrainzAdditionalInfo(
                            durationMs = item.durationMs.takeIf { it > 0 },
                            mediaPlayer = "RetroMusicPlayer",
                            mediaPlayerVersion = version,
                            submissionClient = "RetroMusicPlayer",
                            submissionClientVersion = version
                        )
                    )
                )
            }
        )

        val response = try {
            listenBrainz.submitListens("Token ${keys.listenBrainzToken}", request)
        } catch (e: Exception) {
            // Sin red / timeout / 5xx de transporte: transitorio, NO loguear el mensaje.
            markTransient(batch, now, "lb_net", e)
            return
        }

        when (response.code()) {
            in 200..299 -> {
                batch.forEach { item ->
                    // nextAttemptAt=0: un éxito borra cualquier backoff viejo (si no, el otro
                    // destino quedaría bloqueado por el backoff de un intento anterior fallido).
                    queue.update(
                        item.copy(
                            listenBrainzSent = true,
                            lastError = null,
                            netFails = 0,
                            nextAttemptAt = 0L
                        )
                    )
                }
                logD("ListenBrainz: ${batch.size} listen(s) aceptados")
            }

            401 -> {
                // Token inválido/revocado: fallo duro. La UI debe pedir re-ingresar el token.
                logD("ListenBrainz: token inválido (401)")
                markHard(batch, now, "lb_401")
            }

            429 -> {
                // Rate limit: respetar X-RateLimit-Reset-In (doc oficial; resilience ante relojes).
                val resetIn = response.headers()?.get("X-RateLimit-Reset-In")?.toIntOrNull()
                val backoffMs = (resetIn ?: 60).coerceIn(1, 3600) * 1000L
                batch.forEach { item ->
                    queue.update(
                        item.copy(
                            nextAttemptAt = System.currentTimeMillis() + backoffMs + jitter(backoffMs),
                            netFails = item.netFails + 1,
                            lastError = "lb_429"
                        )
                    )
                }
                logD("ListenBrainz: rate limit (429), reintento en ${backoffMs / 1000}s")
            }

            400 -> {
                // Request mal formado (no debería pasar con este cliente). El mensaje de error
                // de ListenBrainz no contiene credenciales, es seguro registrarlo.
                val message = response.body()?.error.orEmpty()
                logD("ListenBrainz: request inválido (400): $message")
                markHard(batch, now, "lb_400")
            }

            else -> {
                markTransient(batch, now, "lb_${response.code()}", null)
            }
        }
    }

    // ---- Last.fm ----

    private suspend fun sendLastFmBatch(batch: List<ScrobbleQueueItem>) {
        val now = System.currentTimeMillis()
        val apiKey = keys.lastFmApiKey
        val sessionKey = keys.lastFmSessionKey
        val apiSecret = keys.lastFmApiSecret
        if (apiKey.isBlank() || sessionKey.isBlank() || apiSecret.isBlank()) return

        // Parámetros firmables (LastFmSigner excluye format/api_sig/callback de la firma).
        val signable = LinkedHashMap<String, String>()
        signable["method"] = "track.scrobble"
        signable["api_key"] = apiKey
        signable["sk"] = sessionKey
        batch.forEachIndexed { index, item ->
            signable["artist[$index]"] = item.artist
            signable["track[$index]"] = item.title
            signable["timestamp[$index]"] = (item.startedAt / 1000).toString()
            item.album.takeIf { it.isNotBlank() }?.let { signable["album[$index]"] = it }
        }

        val fields = LinkedHashMap(signable)
        fields["api_sig"] = LastFmSigner.sign(signable, apiSecret)
        fields["format"] = "json" // DESPUÉS de firmar: la spec oficial lo excluye de la firma

        val response = try {
            lastFm.scrobble(fields)
        } catch (e: Exception) {
            markTransient(batch, now, "lfm_net", e)
            return
        }

        // El cuerpo puede ser JSON de éxito, JSON de error o texto plano (gate del borde):
        // se consume una sola vez y se parsea a mano (LastFmResponseParser).
        val body = try {
            response.body()?.string()
        } catch (e: Exception) {
            null
        }
        val httpCode = response.code()

        when (val result = LastFmResponseParser.parse(body)) {
            is LastFmResult.Success -> {
                // "ok" con accepted/ignored: los filtrados por Last.fm no se reintentan.
                // nextAttemptAt=0: el éxito borra el backoff viejo (ver comentario en LB).
                batch.forEach { item ->
                    queue.update(
                        item.copy(
                            lastFmSent = true,
                            lastError = null,
                            netFails = 0,
                            nextAttemptAt = 0L
                        )
                    )
                }
                if (result.ignored > 0) {
                    logD("Last.fm: ${result.accepted} aceptados, ${result.ignored} filtrados por Last.fm")
                } else {
                    logD("Last.fm: ${batch.size} scrobble(s) aceptados")
                }
            }

            is LastFmResult.ApiError -> when (result.code) {
                9 -> {
                    // Session key inválida (doc oficial: re-autenticar). Backoff largo para que
                    // la UI alcance a pedir re-login; el elemento NO se descarta de inmediato.
                    logD("Last.fm: session key inválida (9); se requiere re-autenticación")
                    markHard(batch, now, "lfm_9", backoffBaseMs = LF_SESSION_BACKOFF_MS)
                }

                29 -> {
                    // Rate limit de scrobbling: ventana fija de 5 minutos + jitter.
                    batch.forEach { item ->
                        queue.update(
                            item.copy(
                                nextAttemptAt = System.currentTimeMillis() + LF_RATE_BACKOFF_MS + jitter(LF_RATE_BACKOFF_MS),
                                netFails = item.netFails + 1,
                                lastError = "lfm_29"
                            )
                        )
                    }
                    logD("Last.fm: rate limit (29), reintento en 5 min")
                }

                10, 13, 26 -> {
                    // api key inválida / firma inválida / key suspendida: error de configuración,
                    // reintentar nunca va a funcionar. Descartar YA (la UI muestra lastError).
                    logD("Last.fm: error de configuración (${result.code}); no se reintentará")
                    markHard(batch, now, "lfm_${result.code}", dropImmediately = true)
                }

                else -> {
                    // 11/16 (servicio) y el resto: transitorio con backoff exponencial.
                    markTransient(batch, now, "lfm_${result.code}", null)
                }
            }

            is LastFmResult.Malformed -> {
                if (httpCode in 500..599) {
                    markTransient(batch, now, "lfm_http_$httpCode", null)
                } else if (httpCode in 400..499) {
                    // 4xx + no-JSON: gate del borde o cambio de protocolo. Este cliente siempre
                    // manda sk+api_sig, así que no debería ocurrir; se trata como duro con
                    // descarte tras varios intentos (el prefijo no contiene credenciales).
                    logD("Last.fm: respuesta no-JSON ($httpCode): ${result.rawPrefix}")
                    markHard(batch, now, "lfm_malformed_$httpCode")
                } else {
                    markTransient(batch, now, "lfm_malformed", null)
                }
            }
        }
    }

    // ---- Backoff ----

    /**
     * Fallo transitorio (red, timeout, 5xx, servicio ocupado): backoff exponencial con jitter,
     * tope [MAX_NET_BACKOFF_MS]. NUNCA descarta el elemento: los fallos de red no cuentan como
     * intentos duros ([ScrobbleQueueItem.attempts]).
     */
    private suspend fun markTransient(
        batch: List<ScrobbleQueueItem>,
        now: Long,
        code: String,
        cause: Exception?
    ) {
        batch.forEach { item ->
            val netFails = item.netFails + 1
            val exponent = min(netFails, BACKOFF_CAP_EXP)
            val backoff = min(BASE_BACKOFF_MS shl exponent, MAX_NET_BACKOFF_MS)
            queue.update(
                item.copy(
                    netFails = netFails,
                    lastError = code,
                    nextAttemptAt = now + backoff + jitter(backoff)
                )
            )
        }
        if (cause != null) {
            // Solo el nombre de la clase: el mensaje podría contener datos de la request.
            logD("scrobble transitorio [$code]: ${cause.javaClass.simpleName}")
        }
    }

    /**
     * Fallo duro (auth, configuración, protocolo): backoff creciente y descarte tras
     * [MAX_HARD_ATTEMPTS] intentos (o inmediato con [dropImmediately]).
     */
    private suspend fun markHard(
        batch: List<ScrobbleQueueItem>,
        now: Long,
        code: String,
        backoffBaseMs: Long = HARD_BACKOFF_BASE_MS,
        dropImmediately: Boolean = false
    ) {
        batch.forEach { item ->
            val attempts = item.attempts + 1
            val backoff = backoffBaseMs * attempts
            queue.update(
                item.copy(
                    attempts = attempts,
                    dropped = dropImmediately || attempts >= MAX_HARD_ATTEMPTS,
                    lastError = code,
                    nextAttemptAt = now + backoff + jitter(backoff)
                )
            )
        }
    }

    /** Jitter de hasta 15% para no sincronizar reintentos (thundering herd con otros clientes). */
    private fun jitter(backoffMs: Long): Long =
        if (backoffMs <= 0) 0 else Random.nextLong(backoffMs / 7 + 1)

    /** Libera el scope (Koin singleton: se llama al morir la app/proceso si se desea). */
    fun shutdown() {
        scope.cancel()
    }
}