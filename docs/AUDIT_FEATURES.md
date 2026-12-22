# Auditoría funcional del inventario — 21-dic-2026

**Base auditada:** rama `dev`, commit `5fb4530` (mapa e implementación hasta esa fecha).
**Fixes de esta auditoría:** `cb7681f` (menú/duplicados + selección múltiple), `9ca7086` (limpieza de títulos A1), `4211ba0` (rate limiter I4), `af5e7d2` (género y duración en `play_events` D2/D3), `fac9984` (cancelación de duplicados C4), `bda15bf` (deshacer por archivo A7) + commits de documentación.
**Alcance:** todas las filas de `FEATURE_INVENTORY.md` (secciones A–J, incluida la sección DJ IA).
**Leyenda:** ✅ completa y cableada (accesible por UI real) · 🚧 parcial (código existe, falta UI/datos/fase) · 💡/📐/🅿️ solo planeada o diseño (no se esperaba código).

---

## 1. Cómo se auditó

- **4 auditorías en paralelo** con subagentes de solo lectura, agrupadas por bloques: A+B+H, C+D+J1–J8, E+F+I, y G+DJ IA+coherencia documental. Cada una devolvió veredicto + evidencia `archivo:línea` por ID.
- **El orquestador** revisó el cableado global (manifest, Koin `MainModule.kt`, navegación, menús, strings, migraciones Room 23→27, FileProvider) y **re-ejecutó greps/lecturas** de cada hallazgo antes de tocarlo: no se aceptó ningún "está listo" sin verlo en el árbol.
- **Sin build local** (I2: faltan SDK 36 / `aapt2` x86-64); la verificación de compilación se hizo en GitHub Actions sobre el espejo `FisioMirror/RetroMusicPlayer-build` (`build-apk.yml` → `assembleNormalDebug`).

---

## 2. Veredicto por función

### A. Tag editor y metadatos

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| A1 Limpieza de títulos | ✅ | **Completado en auditoría**: `util/TitleCleaner.kt` + botón «Limpiar títulos» en `BatchTagEditorActivity` (preview + undo). Antes solo existían los scripts externos de TagFlow. |
| A2 Corrección de artista | 🚧 | Edición manual en `SongTagEditorActivity` + búsqueda MusicBrainz (`startMetadataSearch`); falta detección automática (es C6). |
| A3 Álbum/año/track/disco | ✅ | `SongTagEditorActivity`, `AlbumTagEditorActivity`, `MetadataRepository` (año MB). |
| A4 Editor avanzado | 🚧 | Batch + preview + undo + `TagWriter.writeTagsToFiles`/`writeTagsToFilesR`; faltan ReplayGain, BPM, comment y custom. |
| A5 Portadas máxima calidad | ✅ | `CoverArtService.fetchBestCover` (CAA → Deezer → iTunes) cableado a «Buscar metadatos». |
| A6 Portadas artista/fondos | 💡 | No existe (requiere MBID de artista). |
| A7 Backup/undo de tags | 🚧 | Undo por archivo (corregido en auditoría) en el editor por lotes y en limpieza de títulos: cada archivo recupera sus propios tags. Editor individual sin undo; `BackupHelper` respalda biblioteca, no tags. |
| A8 SAF Android 10+ | 🚧 | `writeTagsToFilesR` usa `MediaStore.createWriteRequest`; `SAFUtil` existe; falta escritura por SAF para archivos no accesibles por path. |
| A9 Previews de audio | 💡 | No existe. |

### B. Letras

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| B1 Letras embebidas | ✅ | `AbsTagEditorActivity`, `LyricsFragment`, `CoverLyricsFragment` (`FieldKey.LYRICS`). |
| B2 Letras sincronizadas | ✅/🚧 | LRC completo: archivos `.lrc` y letra con timestamps en `FieldKey.LYRICS` (`LyricUtil.getEmbeddedSyncedLyrics`). **No** se lee el frame ID3 SYLT. |
| B3 Descarga online | ✅ | `LrclibService` + `MetadataRepository.fetchLyrics` + botón en `SongTagEditorActivity`. `LyricsRestService` (makeitpersonal) quedó sin inyectar. |
| B4 Edición manual | ✅ | `LyricsFragment` (normal y sincronizada, con SAF en Android R+). |
| B5 Traducciones | 💡 | No existe. |

### C. Identificación de audio

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| C1 Huella acústica | ✅ | `FingerprintService` (fpcalc) + `IdentifyRepository` + `AcoustidService` + `MusicBrainzService` + `IdentifyKeyProvider`; acción en `menu_tag_editor`. |
| C2 Reconocimiento con IA | ✅ | `AudioTagService` (MediaPipe `tasks-audio`), `AudioModelDownloader` (yamnet.tflite por SHA-256), `YamnetLabelMap`, botón «Analizar audio con IA» y ajuste DJ IA. El modelo se descarga (no va en el APK). |
| C3 Reconocimiento del entorno | 💡 | No existe; requeriría `RECORD_AUDIO` (no está en el manifest). |
| C4 Deduplicación por huella | ✅ | `DuplicateScanRepository` + `DuplicateScanActivity` + `FingerprintDecoder`. **Corregido en auditoría**: el ítem ⋮ no tenía handler, la cancelación no llegaba al repositorio, y las acciones de selección múltiple no incluían batch/renombrado. Regla 9: nunca borra. |
| C5 Archivos sin metadata | 🚧 | Solo aviso de «sin coincidencias» en el editor; sin flujo dedicado. |
| C6 Artista erróneo | 💡 | No existe. |

### D. Estadísticas y Wrapped

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| D1 Registro de eventos | ✅ | `PlayEventRecorder` + 3 hooks en `MusicService`. **Corregido en auditoría**: se guarda el género real y `durationMs` = duración de la canción (antes `genre=""` y duración 0). |
| D2 Wrapped | ✅ | `StatsViewModel`/`StatsFragment`, selector de período, transiciones (respeta «reducir movimiento»), top géneros con `genreAggregate`. **Corregido en auditoría** vía D1: antes «Top géneros» quedaba vacío. |
| D3 Emociones/mood | ✅ | `DjIaEngine.analyzeLyrics` + género→emoción en `StatsViewModel`; respeta `includeVault`. **Corregido** al poblarse el género. |
| D4 Stats públicas vs baúl | ✅ | `includeVault`, `PlayEventDao` con filtro SQL, triple toque en `StatsFragment`. |
| D5 Exportar Wrapped | ✅ | PNG (`StatsCardExporter`, FAB) + CSV/JSON (`StatsDataExporter`, overflow) con FileProvider; en modo público no exporta el baúl. |
| D6 Stats desde ListenBrainz/Last.fm | 💡 | No existe. |

### E. Scrobbling

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| E1 Compat Pano | ✅/📐 | `sendPublicIntent` reempaqueta a `com.android.music.*` y bloquea el baúl; `MediaSessionCompat`. Queda verificarlo en un dispositivo real con Pano Scrobbler. |
| E2 Last.fm nativo | ✅ | `LastFmScrobbleService` (auth + `track.scrobble`, firma `api_sig`), Ajustes → Scrobbling, claves las pone el usuario. |
| E3 ListenBrainz | ✅ | `ListenBrainzService` (`submit-listens`, token del usuario). |
| E4 Cola offline | ✅ | `ScrobbleQueueRepository` (JSON atómico en `filesDir`, 500 ítems, 14 días) + `ScrobbleDispatcher` (backoff 60 s→30 min, jitter, `Retry-After`); sin WorkManager por decisión. |
| E5 Privacidad del baúl | ✅ | `ScrobbleRepository.shouldScrobble` invocado por `ScrobbleDispatcher` antes de encolar; opt-in reforzado en Ajustes. ANTES figuraba 📐 por error. |

### F. Baúl privado

| ID | Veredicto | Evidencia / nota |
|---|---|---|
| F1 Importar al baúl | ✅ | `VaultPickerFragment` (SAF árbol + multi-archivo) + `VaultRepository.addToVault` (copia + sha256). |
| F2 Ocultar de otras apps | 🚧 | `filesDir/vault/` es privado de la app; cifrado at-rest = fase 2. `.nomedia` no hace falta en `filesDir`. |
| F3 Reproducción privada | ✅ (fase 1) | `VaultSong`, `VaultSongMapper`, `Song.playbackUri()` en `RetroExoPlayer`/`CrossFadePlayer`/`MusicService`; `VaultPlaybackOrigin`; `sendPublicIntent` bloquea; `MusicPlayerRemote.playFromVault`/`playVaultQueue`; picker con reproducir todo/aleatorio y long-press quitar. |
| F4 Acceso oculto | ✅ | `view_gesture_zone`: long-press → baúl (`action_stats_to_vault`); triple toque → modo privado; sin entrada en menús. |
| F5 Stats separadas | ✅ | `includeVault` en `StatsRepository`/`PlayEventDao`. |
| F6 Backup/export del baúl | 💡 | No existe; riesgo al desinstalar documentado. |

### G. Reproductor / biblioteca (existente)

| ID | Veredicto | Nota |
|---|---|---|
| G1 Reproducción | ✅ | `MusicService`, `PlaybackManager`, `RetroExoPlayer`, `CrossFadePlayer`. |
| G2 Notificación/lockscreen/Auto/widgets | ✅ | `startForeground`, `CastPlayer`; sin cambios. |
| G3 Temas (26 estilos) | ✅ | Sin cambios. |
| G4 Playlists/favoritos/historial/play counts | ✅ | DAOs Room y `PlaylistsUtil`. |
| G5 Ecualizador | ⛔/💡 | Delega en el panel del sistema (`NavigationUtil.stockEqualizer`); EQ interno pendiente. |
| G6 Búsqueda por voz | ✅ | `RecognizerIntent` en `SearchFragment`. |
| G7 Backup/restore | ✅ | `BackupFragment`/`RestoreActivity`. |
| G8 Blacklist | ✅ | `providers/BlacklistStore.java` activo; `db/BlackListStoreEntity` quedó obsoleta (la migración 23→24 la dropea). |

### H. Agrupación y organización

| ID | Veredicto | Nota |
|---|---|---|
| H1, H2 | 🅿️ | Excluidas por el usuario. |
| H3 Renombrado por patrón | ✅ | `RenameService` + `RenameFilesActivity` + `RenamePreviewAdapter`; preview, colisiones, baúl excluido, MediaStore actualizado. **Corregido en auditoría**: la acción ahora está en el menú de selección múltiple general (`menu_media_selection`), no solo dentro de playlists. |

### I. Infraestructura / verificación

| ID | Veredicto | Nota |
|---|---|---|
| I1 Build en CI | ✅ | Espejo público `FisioMirror/RetroMusicPlayer-build`, `build-apk.yml` (dispatch + push `dev`). El `android.yml` upstream también corre `./gradlew lint` y `app:assemble` release (no ejecutado en el espejo). |
| I2 Build local aarch64 | ⛔ | Faltan SDK 36/aapt2 x86-64 y JDK 21 en el dispositivo. |
| I3 Tests | 💡 | No existen `app/src/test` ni `app/src/androidTest`; no hay dependencias JUnit en Gradle. |
| I4 Rate limiter HTTP | ✅ | `HttpRateLimiter` (MB 1100 ms, LRCLIB 1500 ms, portadas 700 ms, AcoustID 500 ms; retry 429/503/502/408 con backoff+jitter). **Corregido en auditoría**: `IdentifyRepository` no lo usaba; ahora AcoustID y MusicBrainz pasan por el limitador. |
| I5 Cache metadata/portadas | 💡 | `MetadataRepository` usa Glide + `LruCache(32)` en memoria; no hay Coil ni caché en disco con TTL. |
| I6 APK generado | ✅ | Ver `docs/APK_NOTES.md` y la sección 5 de este informe. |

### J. Nuevas funciones (Wrapped + baúl)

| ID | Veredicto | Nota |
|---|---|---|
| J1 Room v25 `play_events` | ✅ | `MIGRATION_24_25`, DDL = entidad; DB en v27 con 24_25, 25_26, 26_27. |
| J2 `PlayEventRecorder` + hooks | ✅ | 3 hooks en `MusicService` (start/pause/complete) en `serviceScope.launch(IO)`. |
| J3 `StatsRepository` | ✅ | Top canciones/artistas/álbumes/géneros, minutos, skip rate, días activos, `includeVault`. |
| J4 `StatsViewModel` + `StatsFragment` | ✅ | Navegación `stats_fragment`, vista por Binding, menú overflow `action_stats`. |
| J5 Triple toque modo privado | ✅ | `view_gesture_zone` + `view_private_indicator`. |
| J6 Scrobbling excluyendo baúl | ✅ | ANTES figuraba 📐 como «placeholder»; está conectado al envío real (ver E5). |
| J7 Baúl (datos + import + UI) | ✅ (fase 1) | Fase 1 completa, incluida reproducción privada; fase 2 = cifrado + export (F2/F6). |
| J8 Long-press → baúl | ✅ | `action_stats_to_vault` desde `view_gesture_zone`. |

### DJ IA (sección J.LLM / J.A / J.B / J.C / J.D / J.V)

| ID | Veredicto | Nota |
|---|---|---|
| DJ-PACK | ✅ | `LlmPackManager` + `LlmPackConfig` + `DjIaSettingsFragment`/`pref_dj_ia.xml` (descarga con progreso, SHA-256, `.part` atómico; borrar con confirmación). El modelo no va en el APK. |
| DJ-LLM-A (1.5B) | ✅ (código) | `LlmDjAdapter` con llama-android 0.1.1 (arm64-v8a, gate 2,5 GB RAM, liberación en background). Modelo se descarga. |
| DJ-LLM-B (0.5B JSON) | ✅ (código) | `LlmDjAdapter.installedFallbackPack()`, `LlmPackConfig.FALLBACK_FILE`, validación de JSON. |
| DJ-LLM-C (determinista) | ✅ | `DjIaEngine`: `analyzeLyrics`, `detectVersion`, `buildMix` anti-fatiga, `sessionTitle`, `applyLiveCommand`. Usado por D3 y el adaptador LLM. |
| DJ-A1 Crossfade adaptativo | 🚧 | Crossfade de duración fija en `CrossFadePlayer`; adaptativo (silencio/rampa) pendiente. |
| DJ-A2 BPM/key/loudness | 🚧 | Tabla `dj_audio_features` + migración 26→27 creadas (vacías); falta el cálculo. |
| DJ-A3 Álbumes continuos | 💡 | No existe. |
| DJ-A4 Silencios/intro-outro | 💡 | No existe. |
| DJ-B1 Sesiones por bloques | 🚧 | `buildMix`/`sessionTitle` en el motor; sin UI de sesiones. |
| DJ-B2 Smart Mixes | 🚧 | Scoring básico por mood/energía; sin UI. |
| DJ-B3 Recomendaciones offline | 🚧 | Scoring por energía; sin vectores ni UI. |
| DJ-B4 Anti-fatiga | 🚧 | Regla implementada en el motor; falta UI de sesiones. |
| DJ-B5 Controles en vivo | 🚧 | `applyLiveCommand` implementado; faltan botones UI. |
| DJ-B6 Curaduría temporal | 🚧 | `maxMinutes` en `buildMix`; falta planificador por momento del día. |
| DJ-C1 Clasificador local | ✅ | `AudioTagService` + `AudioModelDownloader` + `YamnetLabelMap` + botón en editor y Ajustes (modelo descargable; en API<28 se oculta). |
| DJ-C2 Versiones/duplicados | 🚧 | `detectVersion` + dedup C4; sin clustering de audio. |
| DJ-D1 Perfil de gustos | 🚧 | Eventos y stats listos (con género/duración); sin pesos aprendidos. |
| DJ-D2 Radar de salud | 💡 | No existe. |
| DJ-D3 Sesión de rescate | 💡 | No existe. |
| DJ-D4 Modo Cápsula | 💡 | No existe. |
| DJ-V-A…E y DJ-V-STT | 💡 | Voz/STT no implementados; el selector de voz no existe y no hay dependencias TTS. |

---

## 3. Gaps reales corregidos en esta auditoría

1. **C4 — «Duplicados por huella» en el menú ⋮ no abría nada.** `menu_main.xml` tenía `action_duplicates` con 0 referencias en Kotlin. Se agregó el handler en `HomeFragment`, `LibraryFragment` y `AbsRecyclerViewFragment` → `DuplicateScanActivity.newIntent(requireContext())`.
2. **A4/H3 — acciones de lote y renombrado poco accesibles.** «Editar tags de varios» y «Renombrar archivos» solo existían en `menu_playlists_songs_selection.xml` (playlists). Se agregaron a `menu_media_selection.xml`, que usan los adapters de canciones, álbumes, artistas y carpetas (todos derivan a `SongsMenuHelper`).
3. **D2/D3 — «Top géneros» y emociones por género nunca tenían datos.** `PlayEventRecorder.trackStarted` fijaba `genre = ""` y `durationMs = 0`, y ninguna consulta actualizaba el evento. Ahora lee el género del archivo con `MediaMetadataRetriever` (en IO) y guarda `song.duration`. Con eso `PlayEventDao.genreAggregate` y `StatsViewModel.computeEmotionDistribution` reciben datos reales; también corrige el campo `duration_ms` de las exportaciones.
4. **I4 — rate limiter incompleto.** `IdentifyRepository` llamaba a AcoustID y MusicBrainz directo. Ahora ambos pasan por `HttpRateLimiter` (AcoustID 500 ms; MusicBrainz comparte el cupo de 1100 ms con `MetadataRepository`) con reintento ante 429/503.
5. **A1 — limpieza de títulos solo existía como script externo.** Se agregó `util/TitleCleaner.kt` (quita sufijos entre paréntesis/corchetes, con separador y técnicos al final; conservador para no mutilar títulos legítimos) y el botón «Limpiar títulos» en el editor por lotes, con preview por archivo y snapshot para que «Deshacer» siga funcionando.
6. **C4 — «Cancelar» no detenía el escaneo.** `DuplicateScanActivity` no pasaba el `Job` a `scan()`. Ahora pasa `coroutineContext[Job]`, así el repositorio corta cooperativamente entre canciones.
7. **A7 — «Deshacer» del editor por lotes restauraba mal.** `performUndo` armaba un único mapa con los valores del último archivo del snapshot y lo escribía a todos: al deshacer un lote, todas las canciones quedaban con el título/artista/álbum del último archivo. Ahora recorre el snapshot y le escribe a cada archivo sus propios valores originales (también aplica a la limpieza de títulos).

Cada fix quedó en su propio commit y se verificó re-ejecutando grep/lectura de los archivos tocados.

## 4. Gaps documentados que quedan (no se implementaron en esta pasada)

- **A2/C6**: detección automática de artista erróneo (Shazam/IA + MusicBrainz cross-check).
- **A4**: ReplayGain, BPM, comentario y campos custom en el editor.
- **A7**: undo en el editor individual y backup de tags.
- **A8**: escritura por SAF para archivos no accesibles por path.
- **B2**: lectura del frame ID3 **SYLT** embebido (hoy sí funcionan `.lrc` y timestamps dentro de `LYRICS`).
- **C5**: pantalla/flujo dedicado para archivos sin metadata.
- **F2/F6**: cifrado at-rest del baúl y backup/export (al desinstalar se pierde).
- **I3**: suite de tests (no hay infraestructura JUnit).
- **I5**: caché en disco con TTL / Coil (hoy Glide + `LruCache(32)`).
- **DJ**: adaptativo A1, cálculo A2 (la tabla existe), A3/A4, UI de sesiones y controles B1–B6, clustering C2, pesos D1, radar/cápsula D2–D4 y voz/STT.
- **E1**: verificar en dispositivo real que Pano Scrobbler recibe los broadcasts.
- **G5**: ecualizador interno. **G8**: la entidad Room `BlackListStoreEntity` quedó obsoleta (se puede limpiar en otra pasada).

## 5. Cómo probar lo corregido en el teléfono

1. **Duplicados**: Home → ⋮ → «Duplicados por huella» → «Escanear duplicados». Durante el escaneo, «Cancelar» debe cortar el progreso (no sigue procesando en segundo plano).
2. **Limpieza de títulos**: seleccionar varias canciones (o un álbum) → menú de selección → «Editar tags de varios» → «Limpiar títulos». Ver el preview, aplicar y probar «Deshacer».
3. **Renombrar**: seleccionar varias canciones → «Renombrar archivos» (además de playlists, ahora también en álbumes/artistas/carpetas).
4. **Wrapped**: reproducir algunas canciones con género etiquetado → menú ⋮ → Estadísticas → «Top géneros» debe listar géneros; la tarjeta de emociones debe moverse del vacío.
5. **Scrobbling**: Ajustes → Scrobbling, cargar token de ListenBrainz (o claves Last.fm) → reproducir una canción completa y confirmar en el perfil; una canción del baúl no debe enviarse salvo opt-in.
6. **AcoustID**: editor de una canción → «Identificar con AcoustID» con key cargada; la UI debe mostrar el error de límite en vez de colgarse si el servicio responde 429.

## 6. Verificación de compilación y entrega

- **Build de auditoría (verde)**: espejo `FisioMirror/RetroMusicPlayer-build`, workflow `build-apk.yml` disparado por `workflow_dispatch`, tarea `app:assembleNormalDebug`.
  - **Run**: [`51062959965`](https://github.com/FisioMirror/RetroMusicPlayer-build/actions/runs/51062959965) (attempt 1), job `157663746869`, conclusión **success** (22-dic-2026, 12:56–13:00 UTC).
  - **Commit compilado**: snapshot `741dd3b0584a8db34ba8781c2fbb17bfcd962d91` (`audit build 23764fa`), con el árbol exacto de `23764fa2cee925331fb23d601d1e4bdd4e90550c` (rama `dev`, base `5fb4530`). Los commits posteriores a `23764fa` solo tocan documentación (`FEATURE_INVENTORY.md`, esta matriz), no el binario.
  - **Artifact**: `retro-debug-apk` (id `17548908398`, zip de 50 975 228 bytes con `normal/debug/app-normal-debug.apk`, 86 022 567 bytes).
  - **SHA-256 del APK**: `e64d661e04df78c55c965fe2d352500a30445380ff10d42413124f12942e47e9`.
  - **Copias**: `/public/projects/RetroMusicPlayer-APK/RetroMusicPlayer-audit-funcional-debug-741dd3b0.apk` y `/storage/emulated/0/Download/RetroMusicPlayer-audit-funcional-debug-741dd3b0.apk` (mismo SHA-256).
  - **Validación estática del APK** (script `/tmp/opencode/audit/validate-apk.py`, sin aapt/apksigner): ZIP íntegro (`testzip` OK, 2540 entradas), `AndroidManifest.xml` con package `code.name.monkey.retromusic`, bloque de firma APK Sig presente (par v2 `0x7109871a` + relleno verity `0x42726577`, 4088 bytes, tamaños coherentes; sin firma v1 `META-INF`, normal en debug moderno), 18 libs nativas (11 `arm64-v8a` + 7 `armeabi-v7a`, incluidas `libfpcalc.so`, `libllama.so`, `libLiteRt.so`, `libmediapipe_tasks_audio_jni.so`), y presentes en `resources.arsc`/dex los strings `batch_tag_clean_titles`, `batch_tag_cleaned`, «Limpiar títulos» y las clases `TitleCleaner`, `DuplicateScanActivity`, `PlayEventRecorder`, `BatchTagEditorActivity`.
- **Antecedentes**: los runs `50960633621` (`DuplicateScanActivity.kt:105`, argumento `Job?`) y `50961668223` (`RenameService.kt:126`, `Unresolved reference 'status'`) fallaron en `:app:compileNormalDebugKotlin` y se corrigieron en commits posteriores; `50962293650` (snapshot `35b29847`) terminó verde antes de los últimos fixes. El run `50964863435` (snapshot `2bbe6c08`) quedó encolado sin runner y su cancelación devolvió 409. El run vigente es `51062959965`.
- `./gradlew lint`, `test` y `app:assemble` release (los de `android.yml`) **no** se ejecutaron en el espejo: siguen pendientes de verificación.
