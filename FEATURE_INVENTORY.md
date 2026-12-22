# Inventario de funcionalidades — RetroMusicPlayer + TagFlow

**Fecha:** 20-dic-2026 (mapa de implementación: 21-dic-2026; auditoría funcional: 21-dic-2026 → `docs/AUDIT_FEATURES.md`)
**Estado:** vivo. Toda idea nueva se agrega acá antes de implementarse.
**Ruta viable + cómo exprimir cada función:** ver `docs/IMPLEMENTATION_MAP.md` (investigación 21-dic-2026, roadmap de lo más difícil a lo más fácil).
**APK de referencia localizado:** `/public/projects/TagFlow/AutomaTag.apk (2)` — ver `docs/APK_NOTES.md` (package `com.fillobotto.mp3tagger`, v2.2.4.16).
**Leyenda de estado:** 💡 idea · 📐 diseño · 🚧 en curso · ✅ hecho · ⛔ bloqueado · 🅿️ parking (excluido por ahora)

---

## A. Tag editor y metadatos

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| A1 | Limpieza de títulos | Quitar “Official Video”, “320K”, “HD”, sufijos basura | ✅ | `TitleCleaner` (lote) | jaudiotagger batch | **Auditado y completado 21-dic**: limpieza automática en el editor por lotes (botón «Limpiar títulos», preview + undo, `util/TitleCleaner.kt`). Los 606 cambios de Music2 se habían hecho con scripts TagFlow externos |
| A2 | Corrección de artista | Detectar artista equivocado y corregir | 🚧 | Shazam + MusicBrainz | AcoustID, IA audio | **Auditado 21-dic**: edición manual de artista en el editor + búsqueda MusicBrainz (`SongTagEditorActivity.startMetadataSearch`); falta detección automática de artista erróneo (C6). 47 conflictos en Music2 |
| A3 | Corrección de álbum/año/track/disco | Completar y normalizar | ✅ | MusicBrainz | Deezer/iTunes | **Auditado 21-dic**: edición manual en `SongTagEditorActivity`/`AlbumTagEditorActivity` + año desde MusicBrainz (`MetadataRepository`). 654 metadatos seguros aplicados |
| A4 | Editor de tags avanzado | Batch, diff/preview, undo, ReplayGain, BPM, comment, custom | 🚧 | jaudiotagger (`TagWriter.kt`) | — | **Auditado 21-dic**: batch, diff/preview y undo ya implementados (`BatchTagEditorActivity`, `TagWriter.writeTagsToFiles`/`writeTagsToFilesR`). Faltan ReplayGain, BPM, comment y campos custom. «Editar tags de varios» accesible desde la selección múltiple |
| A5 | Portadas en máxima calidad | Cover Art Archive → Deezer → iTunes → Fanart.tv | ✅ | CAA | Deezer 1000px, iTunes 1000px | **Cableado 21-dic**: `CoverArtService.fetchBestCover` (CAA `front-500` → Deezer `cover_xl` → iTunes `1000x1000bb`, valida con HEAD/GET sin cargar la imagen) y el botón «Buscar metadatos» la carga al editor con el pipeline Glide+paleta existente. Fanart.tv/TheAudioDB (A6) sigue pendiente |
| A6 | Portadas de artista/fondos/logos | Fanart.tv, TheAudioDB | 💡 | Fanart.tv | TheAudioDB | Requiere MBID |
| A7 | Backup/undo de tags | Snapshot antes de escribir; restaurar | 🚧 | Snapshot en `BatchTagEditorActivity` | JSON backups TagFlow | **Auditado 21-dic**: undo por archivo en el editor por lotes (cada archivo recupera sus propios tags) y en la limpieza de títulos. El editor individual no tiene undo y `BackupHelper` respalda biblioteca, no tags |
| A8 | SAF para Android 10+ | Escribir tags en archivos no accesibles por path | 🚧 | DocumentFile/SAF | MediaStore | **Auditado 21-dic**: `TagWriter.writeTagsToFilesR` usa `MediaStore.createWriteRequest` en Android R+ y `SAFUtil` existe; falta escribir por SAF cuando el archivo no es accesible por path |
| A9 | Previews de audio | 30 s Deezer/iTunes | 💡 | Deezer | iTunes | Útil para confirmar match |

## B. Letras

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| B1 | Letras embebidas | USLT / `©lyr` | ✅ | TagFlow scripts | jaudiotagger | 928/1270 |
| B2 | Letras sincronizadas | SYLT / LRC | ✅/🚧 | LRCLIB | Megalobiz, Musixmatch | **Auditado 21-dic**: LRC completo (archivo `.lrc` y letra con timestamps en `FieldKey.LYRICS` vía `LyricUtil.getEmbeddedSyncedLyrics`). El frame ID3 SYLT embebido no se lee (pendiente). 383/1270 |
| B3 | Descarga online | `LyricsService.kt` sin usar | ✅ | LRCLIB | lyrics.ovh, Megalobiz | **Cableado 21-dic**: `LrclibService` + `MetadataRepository.fetchLyrics` + botón «Buscar metadatos» en `SongTagEditorActivity` (llena el campo de letra, distingue sincronizada/común, instrumental → `[Instrumental]`). **Auditado 21-dic**: `LyricsRestService` (makeitpersonal) existe sin inyectar en Koin; se usa `LrclibService` |
| B4 | Edición manual | Letra normal y sincronizada | ✅ | Repo | — | Ya existe en RetroMusicPlayer |
| B5 | Traducciones | LRC con traducción | 💡 | NetEase (experimental) | — | Legalidad dudosa |

## C. Identificación de audio

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| C1 | Huella acústica | Chromaprint/fpcalc → AcoustID → MBID | ✅ | Chromaprint + AcoustID | ACRCloud, AudD | 1270 huellas listas en Music2 |
| C2 | Reconocimiento con IA | Identificar canción/artista/género/mood con modelos | ✅ | PANNs/YAMNet local | MERT, CLAP, ACRCloud, AudD | **Auditado 21-dic (completo y cableado)**: MediaPipe `tasks-audio:1.5.0` + `AudioTagService` + `YamnetLabelMap` + **descargador del modelo** (`AudioModelDownloader`, `yamnet.tflite` 4 126 810 B, SHA-256 `4d8b4a53…84faf` recalculado y verificado, magia `TFL3`) con botón en Ajustes → DJ IA. **Botón de análisis cableado**: «Analizar audio con IA» en el editor de canciones, con progreso real y «Usar el género sugerido». El modelo NO va en el APK (se descarga); sin modelo el análisis degrada con aviso |
| C3 | Reconocimiento del entorno | Micrófono/AudioPlaybackCapture | 💡 | AudioRecord | MediaProjection | Requiere permiso RECORD_AUDIO |
| C4 | Deduplicación por huella | Detectar duplicados no exactos | ✅ | Comparación Hamming | Recording ID AcoustID | **Cableado 21-dic**: `FingerprintDecoder` + `DuplicateScanRepository` + `DuplicateModels`. Escáner offline con caché JSON atómico, umbral Hamming 0.30 configurable, cancelable. **UI cableada 21-dic**: `DuplicateScanActivity` lista grupos de duplicados, botón "Escanear duplicados" en menú ⋮. **Auditado 21-dic**: el handler del menú ⋮ del Home/Biblioteca/Recycler se agregó en esta pasada (antes el ítem no abría nada) y la cancelación ahora se propaga al repositorio (`Job` cooperativo). Regla 9: nunca borra ni mueve |
| C5 | Identificación de archivos sin metadata | Flujo para “no match” | 🚧 | AcoustID + MB | IA audio | **Auditado 21-dic**: existe identificación y aviso de «sin coincidencias» en el editor; no hay pantalla/flujo dedicado a archivos sin metadata. Casos Music2 sin coincidencia |
| C6 | Detección de artista erróneo | Ej. “Juan Luis Albornoz” vs Pedro Mateo | 💡 | IA audio + MB | Shazam | Regla 3 |

## D. Estadísticas y Wrapped

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| D1 | Registro de eventos | `play_events` con timestamp, ms_played, completed | ✅ | Room v25 | HistoryStore legado | `PlayEventRecorder` + 3 hooks en `MusicService` |
| D2 | Wrapped diario/semanal/mensual/anual | Tarjetas, transiciones, top artists/songs/albums/genres/minutes | ✅ | Room + UI XML | — | **Cableado 21-dic**: selector de período (hoy/semana/mes/año), top géneros con `genreAggregate` en Room (sin migración), transiciones entre tarjetas con `ViewPropertyAnimator` respetando "reducir movimiento". **Auditado 21-dic**: `play_events.genre` no se poblaba (`genre=""` fijo) y `durationMs` quedaba en 0; corregido en `PlayEventRecorder` (lee género con MediaMetadataRetriever y guarda `song.duration`), así «Top géneros» y el mapeo género→emoción tienen datos |
| D3 | Emociones/mood | Tags de mood con IA | ✅ | `DjIaEngine.analyzeLyrics` + diccionario género→emoción | — | **Cableado 21-dic**: distribución de emociones determinista y local (sin red, sin LLM). Combina género del evento + análisis de título con `DjIaEngine`. Respeta `includeVault` (baúl excluido en modo público). **Auditado 21-dic**: funciona también el camino género→emoción desde que `play_events.genre` se llena |
| D4 | Stats públicas vs baúl | Flag `in_vault`; vista privada con 3 toques | ✅ | Room + UI | — | `includeVault` + gesto 3 toques (J5) |
| D5 | Exportar Wrapped | Imagen/CSV/JSON | ✅ | Canvas/Bitmap | Share Instagram Story | PNG (`StatsCardExporter`, FAB) + **CSV y JSON (`StatsDataExporter`, overflow de stats)** vía FileProvider+ShareCompat. El CSV lleva una fila por reproducción con género/duración/completada/saltada/origen; el JSON agrega resumen y tops. Respeta `includeVault`: en modo público nunca exporta el baúl |
| D6 | Stats desde ListenBrainz/Last.fm | Historial y agregados | 💡 | ListenBrainz | Last.fm (Pro) | Ver `alternatives.md` |

## E. Scrobbling

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| E1 | Compatibilidad Pano Scrobbler | Broadcasts `com.android.music.*` + MediaSession | ✅/📐 | Repo | — | Ya pasivo; verificar en dispositivo |
| E2 | Scrobbling nativo Last.fm | Auth + `track.scrobble` | ✅ | Last.fm API | — | **Cableado 21-dic**: `LastFmScrobbleService` (firma `api_sig` MD5 verificada contra el endpoint real: con secret falso devuelve error 13, no el gate 400) + login `auth.getMobileSession` + UI en Ajustes → Scrobbling. Scrobblear es gratis; las lecturas siguen siendo Pro (no se usan) |
| E3 | Scrobbling ListenBrainz | `submit-listens` | ✅ | ListenBrainz API | Libre.fm | **Cableado 21-dic**: `ListenBrainzService` (`POST 1/submit-listens`, `single`/`import`, epoch en segundos, User-Agent obligatorio). Endpoint verificado con curl (401 sin token) |
| E4 | Cola offline de scrobbles | Room + WorkManager + backoff | ✅ | WorkManager | — | **Decisión**: JSON atómico en `filesDir` (tmp+rename), **sin tabla Room ni migración** y sin WorkManager (no está en el gradle): tope 500 items, expiración 14 días, backoff exponencial 60 s→30 min + jitter, respeta `X-RateLimit-Reset-In` (LB) y el error 29 (LF). Push desde `PlayEventRecorder.trackCompleted` + pull de backlog por watermark |
| E5 | Privacidad del baúl en scrobbling | No scrobblear canciones del baúl | ✅ | Flag `in_vault` | — | **Auditado 21-dic**: `ScrobbleDispatcher.ingestEvent()` consulta `ScrobbleRepository.shouldScrobble()` antes de encolar (bloquea `in_vault` salvo opt-in reforzado en Ajustes → Scrobbling) y envía a ListenBrainz/Last.fm reales |

## F. Baúl privado

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| F1 | Importar carpetas/archivos al baúl | SAF `ACTION_OPEN_DOCUMENT_TREE` + copia | ✅ | SAF + app storage | MediaStore IS_PENDING | `VaultPickerFragment` (árbol SAF + multi-archivo) + `VaultRepository.addToVault` (copia + sha256). Alcanzable vía J8 (long-press en la zona de gestos). **Auditado 21-dic**: completo y cableado |
| F2 | Ocultar de otras apps/gestor | Almacenamiento privado | 🚧 | `filesDir/vault/` | EncryptedFile, .nomedia | blobs en `filesDir` (invisibles p/ otras apps). **Cifrado at-rest = fase 2**. Auditado 21-dic: `filesDir` ya es privado, `.nomedia` no hace falta |
| F3 | Reproducción privada | ExoPlayer desde almacenamiento privado | ✅ | Media3 (`VaultDataSource`) | — | **Cableado 21-dic**: `VaultSong` (id sintético ≥ 1e12) + `VaultSongMapper` + `Song.playbackUri()` (`file://` para el baúl, `content://` igual que antes para el resto) aplicados en `RetroExoPlayer`, `CrossFadePlayer` y `MusicService`. `in_vault` lo pone `VaultPlaybackOrigin` según el **tipo** del ítem, nunca el path. `sendPublicIntent` no emite broadcast para pistas del baúl (Pano Scrobbler no las ve). API: `MusicPlayerRemote.playFromVault(id)` / `playVaultQueue(ids, shuffle)`. **UI cableada 21-dic**: `VaultPickerFragment` lista el baúl (tocar reproduce, long-press pregunta antes de quitar — Regla 9) con botones «Reproducir todo» y «Aleatorio». **Limitación honesta**: la notificación, el lockscreen y la MediaSession todavía muestran título/artista; el modo "oculto" total viaja con F2 (cifrado) en fase 2. **Auditado 21-dic**: verificado el uso de `playbackUri()` en `RetroExoPlayer`/`CrossFadePlayer`/`MusicService`, el bloqueo en `sendPublicIntent` y `playFromVault`/`playVaultQueue` desde el picker |
| F4 | Acceso oculto | Zona designada + ventana temporal | ✅ | GestureDetector | — | Triple-toque = modo privado stats; long-press en misma zona = abrir baúl. Oculto de menús. **Auditado 21-dic**: `view_gesture_zone` + `action_stats_to_vault` cableados |
| F5 | Stats separadas | Público vs baúl | ✅ | Room `in_vault` | — | Filtro `includeVault` en `StatsRepository`/`PlayEventDao` |
| F6 | Backup/export del baúl | Exportar/restaurar cifrado | 💡 | EncryptedFile | — | Riesgo al desinstalar |

## G. Reproductor / biblioteca (existente, no romper)

| ID | Función | Estado | Notas |
|---|---|---|---|
| G1 | Reproducción Media3/ExoPlayer | ✅ | `MusicService`, `RetroExoPlayer` |
| G2 | Notificación/lockscreen/Android Auto/widgets | ✅ | No modificar estética |
| G3 | Temas/apariencia (26 estilos) | ✅ | No modificar |
| G4 | Playlists, favoritos, historial, play counts | ✅ | Base para Wrapped |
| G5 | Ecualizador | ⛔/💡 | Hoy delega en panel externo (`AudioSettings` → `stockEqualizer`); EQ interno pendiente. Auditado 21-dic |
| G6 | Búsqueda por voz | ✅ | `RecognizerIntent` |
| G7 | Backup/restore de biblioteca | ✅ | `BackupFragment` |
| G8 | Blacklist/filtros | ✅ | `BlacklistStore` activo (`providers/BlacklistStore.java`, `blacklist.db`, usado por `SongRepository`/menús). Auditado 21-dic: `db/BlackListStoreEntity` quedó obsoleta (la migración 23→24 la dropea) |

## H. Agrupación y organización

| ID | Función | Estado | Notas |
|---|---|---|---|
| H1 | Agrupación física por álbum/edición | 🅿️ | Excluida por el usuario en esta fase |
| H2 | Orden y tags de edición | 🅿️ | Depende de H1 |
| H3 | Renombrado de archivos por patrón | ✅ | No destructivo, con preview. **Cableado 21-dic**: `RenameService` + `RenameFilesActivity` + `RenamePreviewAdapter`. Preview de cambios antes de aplicar, colisiones detectadas, baúl excluido, MediaStore actualizado. **Entrada de menú cableada 21-dic**: "Renombrar archivos" en el menú de selección múltiple de canciones. **Auditado 21-dic**: también en la selección múltiple general (listas, álbumes, artistas, carpetas) vía `menu_media_selection` |

## I. Infraestructura / verificación

| ID | Función | Estado | Notas |
|---|---|---|---|
| I1 | Build en CI (GitHub Actions) | ✅ | `FisioMirror/RetroMusicPlayer` fork + espejo público `FisioMirror/RetroMusicPlayer-build`. Workflow `build-apk.yml` → `app:assembleNormalDebug`. Auditado 21-dic: `android.yml` upstream también corre `./gradlew lint` (abortOnError) y `app:assemble` release |
| I2 | Build local aarch64 | ⛔ | `aapt2` x86-64; JDK 21 y SDK 36 ausentes |
| I6 | **APK generado** | ✅ | Run [`51062959965`](https://github.com/FisioMirror/RetroMusicPlayer-build/actions/runs/51062959965) (success, snapshot `741dd3b0` = árbol de `23764fa`): APK debug de 86 022 567 bytes, SHA-256 `e64d661e…2e47e9`, en `/public/projects/RetroMusicPlayer-APK/RetroMusicPlayer-audit-funcional-debug-741dd3b0.apk` y en Descargas. Detalle y validación en `docs/AUDIT_FEATURES.md` §6 |
| I3 | Tests | 💡 | Auditado 21-dic: no existen `app/src/test` ni `androidTest`; no hay dependencias JUnit en Gradle |
| I4 | Rate limiter HTTP | ✅ | `network/HttpRateLimiter.kt`: `acquire()` serializa por servicio (AcoustID 500 ms ≈ 2 req/s, MB 1100 ms, LRCLIB 1500 ms, portadas 700 ms) y `withRetryOnRateLimit()` reintenta 429/503/502/408 con backoff exponencial + jitter, respetando `Retry-After`. **Auditado y completado 21-dic**: aplicado a los 5 puntos de `MetadataRepository` **y** a AcoustID + MusicBrainz de `IdentifyRepository`; scrobbling tiene backoff propio en `ScrobbleDispatcher` |
| I5 | Cache de metadata/portadas | 💡 | Auditado 21-dic: `MetadataRepository` usa Glide + `LruCache(32)` en memoria; no hay Coil ni caché en disco con TTL |

---

## J. Nuevas funciones (estadísticas Wrapped + baúl privado)

| ID | Función | Estado | Notas |
|---|---|---|---|
| J1 | Room v25: `play_events` + `PlayEventDao` + `PlayEventEntity` | ✅ | `MIGRATION_24_25`; sin tocar tablas existentes. DDL == entidad (verificado) |
| J2 | `PlayEventRecorder` + hook en `MusicService` (start/pause/complete) | ✅ | 3 hooks en `META_CHANGED`/`PLAY_STATE_CHANGED`/`onTrackEnded`, todos en `serviceScope.launch(IO)`. `inVault`/`source` desde `PlaybackOrigin` (nunca del path) |
| J3 | `StatsRepository` (top canciones/artistas/álbumes, minutos, skip rate, días activos, `includeVault`) | ✅ | Vista pública por defecto; privada con flag. Filtro SQL `(in_vault=0 OR :includeVault=1)` |
| J4 | `StatsViewModel` + `StatsFragment` (MVP Wrapped: resumen, top 5, skip rate, rango año) | ✅ | ViewBinding inflado, Koin, navigation `stats_fragment`. **Entrada: menú overflow** (`action_stats` en Home/Library/AbsRecyclerView), NO bottom nav (límite 5 ítems de `TintedBottomNavigationView`) |
| J5 | Tres toques para vista privada (indicador sutil sin botón visible) | ✅ | `togglePrivateMode()` + `view_private_indicator`. Zona = overlay `view_gesture_zone` (esquina sup.der.) |
| J6 | Scrobbling excluyendo `in_vault` (Pano/ListenBrainz/Last.fm) | ✅ | `ScrobbleRepository.shouldScrobble()` con regla `in_vault` + opt-in. **Auditado 21-dic**: conectado al envío real (`ScrobbleDispatcher.ingestEvent` → `shouldScrobble` → cola JSON → ListenBrainz/Last.fm con backoff); no usa WorkManager por decisión documentada en E4 |
| J7 | Baúl privado: almacenamiento, importación, acceso oculto | ✅ | Fase 1 completa: `vault_items` (MIGRATION_25_26) + `VaultRepository` (copia SAF + sha256) + `VaultPickerFragment`. **Auditado 21-dic**: incluye reproducción privada (`VaultSong`/`VaultPlaybackOrigin`/`playFromVault`). **Fase 2**: cifrado at-rest y export/backup (F2/F6) |
| J8 | Acceso al baúl: long-press en zona designada (oculto de menús) | ✅ | `action_stats_to_vault` + `setOnLongClickListener` en `view_gesture_zone`. El triple-toque sigue siendo el toggle de modo privado (J5) |

## J. DJ IA (planes A/B/C — detalle en `docs/DJ_IA_PLAN.md`)

> **Dos secciones J:** la sección J anterior («Nuevas funciones — Wrapped + baúl», IDs `J1`–`J8`) se conserva intacta por compatibilidad con referencias ya existentes. Esta sección cubre DJ IA y usa IDs `DJ-*` para evitar colisiones.
> **Hardware objetivo:** 8 GB de RAM **física** (los +8 GB de swap son solo red de seguridad del SO, **no** RAM de cómputo); ~50 GB libres; offline-first, sin muros de pago ni anuncios.
> **Estado honesto (auditoría 21-dic-2026):** hay base implementada y cableada: motor determinista Plan C (`DjIaEngine`), adaptador LLM Plan A/B (`LlmDjAdapter` + `LlamaDjAdapter`), gestor del Pack descargable (`LlmPackManager` + Ajustes → DJ IA), clasificador YAMNet (`AudioTagService` + `AudioModelDownloader`) con botón en el editor y tabla Room `dj_audio_features` (migración 26→27). **Pendiente:** UI de sesiones/curaduría y controles en vivo, cálculo de BPM/loudness, radar de salud, voz/STT. La base reutilizable (`play_events`/`StatsRepository`, `LyricsFragment`/`LrcView`, `TagWriter`, G1) está operativa.
> **Orden de ejecución:** núcleo 100 % en APK → Gestor del LLM → voz. Plan rector: `docs/DJ_IA_PLAN.md`.

### J.LLM — Pack DJ-LLM y arquitectura local

| ID | Función | Descripción | Estado | Principal (Plan A) | Alternativas (Plan B / Plan C) | Notas |
|---|---|---|---|---|---|---|
| DJ-PACK | Gestor de Pack DJ-LLM | En Preferencias / DJ IA: «Descargar / Actualizar Pack DJ-LLM» con barra de progreso, verificación de tamaño y checksum, y botón para eliminar y liberar espacio | ✅ | Descarga a `context.filesDir/models/`; temporal + SHA-256; confirmación antes de borrar | B: ofrecer pack 0.5B · C: funcionar sin pack | **El modelo NO va quemado en el APK**; conservar versión anterior hasta validar la nueva (Regla 9). **Auditado 21-dic**: implementado (`LlmPackManager` + `LlmPackConfig` + `DjIaSettingsFragment`/`pref_dj_ia.xml`) |
| DJ-LLM-A | LLM local descargable | Qwen2.5-1.5B-Instruct o Gemma 3 1B-it, GGUF Q4_K_M (~1 GB); llama.cpp/JNI o MediaPipe LLM Inference | ✅ | Carga **lazy** bajo demanda: letras, nombres de sesión, explicaciones de mix; liberar memoria al terminar o al pasar a segundo plano | B si poca RAM o falla init nativa · C determinista | Sin red durante el análisis; RAM física, no swap. **Auditado 21-dic**: `LlmDjAdapter` (llama-android 0.1.1, arm64-v8a, gate 2,5 GB, release en background) |
| DJ-LLM-B | LLM 0.5B con JSON estricto | Q4_K_M (~400 MB), prompts ultracortos, salida solo `mood`/`tema` de letras y `título` de playlists | ✅ | Destino automático del fallback por RAM o init | C si el JSON no valida | Nunca mostrar salida sin validar. **Auditado 21-dic**: `LlmDjAdapter.installedFallbackPack()` + `LlmPackConfig.FALLBACK_FILE` (el pack 0.5B se descarga, no va en el APK) |
| DJ-LLM-C | Motor determinista embebido | Reglas, plantillas, títulos de sesión, análisis de palabras clave de `.lrc`/`.txt`, transiciones con diccionarios locales + estadísticas de audio | ✅ | Funciona **dentro del APK desde el día 1**, sin pack ni red | A/B se montan encima, no lo reemplazan | **Auditado 21-dic**: `DjIaEngine` implementado (`analyzeLyrics`, `detectVersion`, `buildMix` anti-fatiga, `sessionTitle`, `applyLiveCommand`); usado por D3 y `LlmDjAdapter` |

### J.A — Motor de audio y cabina (A1–A4)

| ID | Función | Descripción | Estado | Principal (Plan A) | Alternativas (Plan B / Plan C) | Notas |
|---|---|---|---|---|---|---|
| DJ-A1 | Crossfade fijo/adaptativo | Crossfade con detección de silencios para adaptar la rampa | 🚧 | Media3/ExoPlayer doble instancia + rampa | B: `AudioProcessor` custom con *skip silence* · C: `fadeOut`/`fadeIn` básico | C por defecto; A requiere medir RAM real y notificación/MediaSession. **Auditado 21-dic**: crossfade de duración fija en `CrossFadePlayer`; adaptativo pendiente |
| DJ-A2 | BPM, key y loudness | BPM, tonalidad y loudness (LUFS/ReplayGain) por pista | 🚧 | DSP local ligero en background, guardado en Room al escanear | B: estimar solo primeros/centrales 30–45 s · C: leer BPM/ReplayGain de tags ID3/Vorbis o energía por densidad/pico | Cachear en Room para no recalcular en cada reproducción. **Auditado 21-dic**: tabla `dj_audio_features` + migración 26→27 creadas (vacías); falta el cálculo |
| DJ-A3 | Regla de álbumes continuos | Desactivar crossfade dentro de álbumes Live/DJ set/conceptual | 💡 | Detectar álbum continuo por heurística | B: flag en Room · C: regla fija por `album`+`disc` | No cortar transiciones ya diseñadas del álbum |
| DJ-A4 | Silencios e intro/outro | Recorte de silencios y marcadores de intro/outro por umbrales | 💡 | Umbrales + marcadores persistentes editables | B: umbrales automáticos configurables · C: umbral fijo | Marcadores = metadata; **nunca borrar audio** (Regla 9) |

### J.B — Curaduría y listas estilo Spotify DJ (B1–B6)

| ID | Función | Descripción | Estado | Principal (Plan A) | Alternativas (Plan B / Plan C) | Notas |
|---|---|---|---|---|---|---|
| DJ-B1 | Sesiones por bloques | Bloques de energía arriba, cierre tranquilo, throwbacks y deep cuts | 🚧 | El LLM nombra y justifica cada bloque | B: plantillas ponderadas · C: bloques fijos | C funciona sin pack. **Auditado 21-dic**: `DjIaEngine.buildMix`/`sessionTitle` (motor determinista); sin UI de sesiones |
| DJ-B2 | Smart Mixes | Mezclas por género, década, BPM, idioma y mood (gym, madrugada, enfoque, fiesta) | 🚧 | Similitud audio + tags + letras | B: scoring ponderado género/BPM/año/artista/idioma · C: filtros duros | B es el equilibrio con metadata incompleta. **Auditado 21-dic**: scoring básico por mood/energía en `DjIaEngine.buildMix`; sin UI |
| DJ-B3 | Recomendaciones offline | Similitud sin red | 🚧 | Vectores audio+tags+letras con coseno en Room | B: scoring ponderado · C: aleatorio inteligente anti-fatiga | Todo local; sin llamadas externas. **Auditado 21-dic**: scoring por proximidad de energía en `buildMix`; sin vectores |
| DJ-B4 | Reglas anti-fatiga | No repetir artista/álbum seguido; balancear duración | 🚧 | Modelo con decaimiento temporal | B: reglas explícitas · C: ventana deslizante | Filtro final siempre activo, no opcional. **Auditado 21-dic**: regla anti-fatiga implementada en `DjIaEngine.buildMix`; falta UI de sesiones |
| DJ-B5 | Controles en vivo | «Más energía», «Baja el ritmo», «Cambia de vibra», «Siguiente bloque» | 🚧 | Interpretar lenguaje natural con LLM local | B/C: los cuatro botones con efectos deterministas | Botones existen sin pack; el texto libre es extra. **Auditado 21-dic**: `DjIaEngine.applyLiveCommand` implementado; faltan botones UI |
| DJ-B6 | Curaduría temporal | Sesiones de duración exacta (ej. «45 min para correr») y por momento del día | 🚧 | LLM arma sesión con narrativa | B: planificador duración+momento · C: corte por duración acumulada | Gate: duración objetivo cumplida. **Auditado 21-dic**: `maxMinutes` respetado en `DjIaEngine.buildMix`; falta planificador por momento del día |

### J.C — Análisis de géneros y letras (C1–C2)

| ID | Función | Descripción | Estado | Principal (Plan A) | Alternativas (Plan B / Plan C) | Notas |
|---|---|---|---|---|---|---|
| DJ-C1 | Clasificador local | Género/mood a partir de título, artista, letra y audio | ✅ | Modelo ONNX/TFLite liviano: **MediaPipe Tasks Audio + YAMNet** | B: LLM local descargado (título+artista+letra) · C: heurística offline con tags+BPM+diccionario | **No usar `tensorflow-lite-task-audio`** (estancado jul-2023); `tasks-audio` exige minSdk 28 vs minSdk 24 actual → degradar a C en <28. Mood = beta (AudioSet ≠ géneros). **Auditado 21-dic**: implementado y cableado (`AudioTagService`, `AudioModelDownloader`, `YamnetLabelMap`, botón «Analizar audio con IA» + ajuste DJ IA); el modelo se descarga |
| DJ-C2 | Versiones y duplicados | Detectar Live/Acoustic/Remix y duplicados con distinto bitrate | 🚧 | Clustering por similitud de audio (reutiliza huella C1/C4 del mapa) | B: reglas título+duración+bitrate · C: regex de versión + bitrate | Duplicados a cuarentena/informe; nunca borrado automático (Regla 9). **Auditado 21-dic**: `DjIaEngine.detectVersion` + dedup C4 (`DuplicateScanRepository`); sin clustering de audio |

### J.D — Perfil, radar de salud y respaldo (D1–D4)

| ID | Función | Descripción | Estado | Principal (Plan A) | Alternativas (Plan B / Plan C) | Notas |
|---|---|---|---|---|---|---|
| DJ-D1 | Perfil de gustos local | Reproducciones, skips rápidos con penalización suave, favoritos, horarios, rachas | 🚧 | Pesos aprendidos localmente | B: tablas Room sobre eventos · C: contadores simples | Reutiliza `play_events` (J1), `PlayEventRecorder` (J2), `StatsRepository` (J3); respeta `in_vault` (Regla 8). **Auditado 21-dic**: eventos + estadísticas listos (`play_events` ya guarda género y duración real); sin pesos aprendidos |
| DJ-D2 | Radar de salud de biblioteca | Detectar sin portada HD, sin `.lrc`/`.txt`, bitrate bajo, nombres sucios (`%20`, `[320K]`) y archivos dañados | 💡 | Score global priorizado | B: lista por categorías · C: escaneo que solo reporta | **Solo lectura**: 1126/1270 con portada, 841 ≥1000 px, 928 con letra, 383 con SYLT |
| DJ-D3 | Sesión de rescate | Sesión útil mientras el usuario corrige el radar | 💡 | Generada automáticamente | B: cola guiada · C: cola manual por severidad | No bloquear la reproducción normal |
| DJ-D4 | Modo Cápsula | Exportar/importar ZIP/JSON local: historial **Antes vs Después**, playlists DJ, reglas de renombrado y perfil de gustos | 💡 | ZIP con JSON y diffs explicados | B: ZIP/JSON local completo · C: JSON mínimo | Sin nube; si incluye baúl aplica Regla 8 |

### J.V — Módulo de voz (A–E) y STT

**Regla estricta:** prohibida voz robótica por defecto; si suena robótica o tarda → **silencio total** + subtítulo discreto opcional. Selector arranca en **Apagado**.

| ID | Función | Descripción | Estado | Detalle | Notas |
|---|---|---|---|---|---|
| DJ-V-A | Stingers pregrabados | Locuciones cortas en caché local | 💡 | 0 latencia, offline, 0 % robótico | Primera opción si se quiere audio |
| DJ-V-B | TTS neuronal local | Piper/Kokoro cuantizado ONNX | 💡 | Solo si **compila limpio** y no retrasa la build | Fallback: silencio; no bloquear la build |
| DJ-V-C | ElevenLabs API | API de nube **opcional y DESACTIVADA por defecto** | 💡 | Solo con **API Key del usuario en Preferencias**, cachear audio, **nunca hardcodear** | Opt-in explícito; red y costo bajo responsabilidad del usuario |
| DJ-V-D | Nota del DJ | Subtítulos / tarjeta en cápsula esmerilada estilo iOS, sin audio | 💡 | 0 latencia, sin síntesis | Activa en lugar de voz |
| DJ-V-E | Silencio puro | Sin audio, con *ducking* preparado | 💡 | Selector en **Apagado por defecto** | Estado inicial del módulo |
| DJ-V-STT | STT opcional | Push-to-talk manual para «más energía», «cambia de vibra», «siguiente bloque» | 💡 | **Nunca escucha continua**; si no hay STT offline confiable, campo de texto rápido | Atajo de DJ-B5, no dependencia |

**Referencia completa:** `docs/DJ_IA_PLAN.md` (matrices A/B/C por bloque, riesgos, roadmap «núcleo en APK → LLM → voz» y criterios de verificación).

## Referencia APK — AutomaTag (Automatic Tag Editor)

- APK: `/public/projects/TagFlow/AutomaTag.apk (2)` — package `com.fillobotto.mp3tagger`, v2.2.4.16 (771), minSdk 19, targetSdk 34.
- Análisis: `docs/APK_NOTES.md`.
- Hallazgos usados como plantilla: Chromaprint/AcoustID, TagLib nativo, modos automático/semi-automático, cola `pending_tag`, portadas iTunes/Deezer, letras, renombrado por patrones, filtros de carpetas.
- Descompilación: `jadx 1.5.0` en curso sobre 5040 clases (resultado en `/tmp/opencode/atemap/jadx-out`).

## Caso de prueba Music2 (estado al 20-dic-2026)

- 1270 audios; 1126 con portada; 841 ≥1000×1000; 928 con letra; 383 con SYLT; 1226 álbum; 1225 artista; 869 año/pista.
- Huellas: `out/music2_fingerprints_20261212-170459.csv` (1270 filas).
- Pendiente: AcoustID/MB masivo (red), sync masivo de letras, dedup por huella, baúl.
