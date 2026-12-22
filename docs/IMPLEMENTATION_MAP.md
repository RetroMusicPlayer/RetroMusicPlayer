# Mapa de implementación — ruta viable + cómo exprimir cada función

**Fecha:** 21-dic-2026. **Fuente de verdad de estado:** `FEATURE_INVENTORY.md`. Este documento responde *cómo* implementar y *cómo maximizar* cada función.
**Regla:** cada función tiene su ruta más eficiente (investigada 21-dic-2026) y una lista de mejoras para sacarle el mayor provecho.
**Leyenda esfuerzo:** 🟢 bajo · 🟡 medio · 🔴 alto. **Prioridad:** P1 (núcleo TagFlow) · P2 (alto valor) · P3 (complemento).

---

## Roadmap (de lo más difícil a lo más fácil, según lo pedido)

| # | Función | Sección | Ruta viable | Esfuerzo |
|---|---|---|---|---|
| 1 | IA audio (género/mood) | C2 | YAMNet TFLite (Java, sin NDK) | 🔴 |
| 2 | Huella acústica | C1 | fpcalc-android (Chromaprint) + AcoustID | 🔴 |
| 3 | Dedup por huella | C4 | Chromaprint + distancia Hamming | 🟡 |
| 4 | Editor tags + búsqueda online | A4/A2/A3 | jaudiotagger + MusicBrainz/Deezer/iTunes | 🟡 |
| 5 | Portadas | A5 | CAA → Deezer → iTunes | 🟡 |
| 6 | Letras online | B3 | LRCLIB (`/api/get` + duration) | 🟢 |
| 7 | Reproducción privada baúl | F3 | VaultDataSource + VaultPlaybackOrigin | 🟡 |
| 8 | Stats tipo Wrapped + UI | D2/D5 | Room + métricas Spotify-like | 🟡 |
| 9 | Scrobbling nativo | E2/E3 | ListenBrainz + Last.fm | 🟡 |
| 10 | SAF / renombrado / temas | A8/H3/G3 | DocumentFile / patrones / appthemehelper | 🟢 |
| 11 | Núcleo DJ IA 100 % en APK | DJ-A1–A4, B1–B6, C2, D1–D4 | Plan C determinista: Room + escaneo + tags + crossfade + loudness + Smart Mixes + Radar + Cápsula; reutiliza J1–J5, G1, B1/B2 | 🟡 |
| 12 | Clasificador local DJ IA | DJ-C1 | MediaPipe Tasks Audio + YAMNet (no `tflite-task-audio`); degradar a heurística si minSdk < 28 | 🔴 |
| 13 | Gestor de Pack DJ-LLM | DJ-PACK | `filesDir/models/`, barra de progreso, tamaño + checksum, borrado con confirmación; Plan C ya activo | 🟡 |
| 14 | LLM local A/B con fallback | DJ-LLM-A/B | GGUF 1.5B Q4_K_M (~1 GB) → 0.5B (~400 MB) → C; carga *lazy*, liberación en background, JSON estricto | 🔴 |
| 15 | Voz + STT opcional | DJ-V-A–E, DJ-V-STT | Silencio/Nota del DJ/stingers primero; Piper/Kokoro solo si compila limpio; nube desactivada; push-to-talk o texto | 🟡 |

**Apéndice DJ IA (filas 11–15):** se agrega al final del roadmap, pero **su orden de ejecución no es el de dificultad**: se rige por `docs/DJ_IA_PLAN.md` §4 — primero el núcleo dentro del APK, luego el Gestor del LLM (con Plan C desde el día 1) y por último la voz.

---

## A. Tag editor y metadatos

**Base existente:** `TagWriter.kt` (jaudiotagger, punto único de escritura), `AbsTagEditorActivity`, `AudioTagInfo` (`Map<FieldKey,String>`).

| ID | Función | Ruta viable (más eficiente) | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| A1 | Limpieza de títulos | jaudiotagger batch + regex (`TitleCleaner`, quita `(Official Video)`, `[LYRICS]`, `320kbps`, `HD`, `Official Audio`) | **Implementado**: botón «Limpiar títulos» en `BatchTagEditorActivity` con preview y undo por snapshot; patrones configurables queda como mejora | ✅ · 🟢 |
| A2 | Corregir artista | MusicBrainz `recording/?query=` + Deezer search; puntuar por título+duración | Score de confianza; modo batch "auto-corregir si score>umbral"; log de cambios | 🚧 · 🟡 |
| A3 | Álbum/año/track/disco | MusicBrainz release-group por MBID; fallback Deezer/iTunes | Auto-rellenar campos vacíos desde el mejor match; normalizar año/track | ✅/🟡 |
| A4 | **Editor avanzado** | jaudiotagger: campos existentes + ReplayGain (`TXXX:replaygain_track_gain`), BPM (`TXXX:TBPM`/`TBPM`), comment, custom (`FieldKey` extra) | **Batch + diff/preview + undo implementados** (`BatchTagEditorActivity`, accesible desde la selección múltiple); faltan ReplayGain, BPM, comment y custom; autocompletar álbum/artista/género desde MusicBrainz | 🚧 · 🟡 |
| A5 | Portadas máxima calidad | CAA `coverartarchive.org/release/{mbid}/front-500` → Deezer `cover_xl` (1000px) → iTunes (600/1000px) | Cadena de fallback automática; resize; quitar portada; desde galería; cache disco TTL (pendiente, I5) | ✅ · 🟡 |
| A6 | Portadas artista/fondos/logos | Fanart.tv `webservice.fanart.tv/v3/music/{mbid}` (key gratis) | Requiere MBID; opcional; TheAudioDB respaldo | 💡 · 🟡 |
| A7 | Backup/undo de tags | Snapshot de tags antes de escribir en `BatchTagEditorActivity` | **Parcial**: undo por archivo en el editor por lotes (también en limpieza de títulos); falta undo en el editor individual y backup de tags | 🚧 · 🟢 |
| A8 | SAF Android 10+ | `TagWriter.writeTagsToFilesR` (`MediaStore.createWriteRequest` en R+); `SAFUtil` existe | Escribir por SAF cuando el path no es accesible (hoy solo el editor de letras usa SAF); plan B: fork `jaudiotagger-kt` | 🚧 · 🟡 |
| A9 | Previews de audio | Deezer `preview` 30s / iTunes `previewUrl` | Reproducir preview para confirmar el match antes de aplicar | 💡 · 🟢 |

**Pipeline A (orden):** tags locales → si faltan, huella (C1) → MusicBrainz por MBID → CAA → confirmar usuario → `TagWriter.writeTagsToFiles` + `MediaScannerConnection.scanFile`.

---

## B. Letras

**Base existente:** `LyricsFragment` + `LrcView` (LRC sync), `LyricUtil` (tag embebido + archivo `.lrc`), `LrclibService` (activo) y `LyricsService.kt` (código muerto).

| ID | Función | Ruta viable | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| B1 | Letras embebidas | Leer `FieldKey.LYRICS` (USLT/©lyr) | Ya funciona; mostrar origen (tag vs archivo vs online) | ✅ · 🟢 |
| B2 | Sincronizadas | LRC/SYLT vía `LrcView` | Ya funciona; resaltar línea actual + click para seek | ✅/🚧 · 🟢 |
| B3 | **Descarga online** | **LRCLIB** `GET /api/get?artist_name&track_name&album_name&duration` (duration = desambiguador ±2s); fallback `/api/search`. Header `User-Agent` para más límite | **Implementado**: `LrclibService` + `MetadataRepository.fetchLyrics` + botón «Buscar metadatos» en el editor; quedan `lyricsfile` YAML con `hasWordSync` (karaoke) y la caché | ✅ · 🟢 |
| B4 | Edición manual | Ya existe (normal + sync) | Pegar desde portapapeles; editar LRC | ✅ · 🟢 |
| B5 | Traducciones | Experimental (NetEase) — **legalidad dudosa** | Marcar experimental o excluir; no bloquear | 💡 · 🟢 |

**Notas LRCLIB:** sin key; ~45/min genérico, ~90/min con User-Agent, ~180/min con `Lrclib-App-Id` (registrar app es opcional y el ID no es secreto). `429` + `Retry-After` (esperar + jitter). `instrumental=true` es respuesta válida.

---

## C. Identificación de audio (el núcleo "WAU" de TagFlow)

| ID | Función | Ruta viable | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| C1 | **Huella acústica** | **`fpcalc-android` (JitPack, `.so` arm64 precompilados, NO compila NDK)** → `FpCalc.fpCalc(["-length","16",path])` → lookup **AcoustID** (`api.acoustid.org/v2/lookup?client=APP&user=USER&fingerprint=...&meta=recordings`) → MBID | Cachear `acoustid/mbid/isrc` en Room (no repetir); estrategia "huella como último recurso" (AutomaTag); batch; credenciales AcoustID que carga el usuario en Preferencias → DJ IA (nunca hardcodeadas) | ✅ · 🔴 |
| C2 | **IA (género/mood/instrumentos)** | **MediaPipe Tasks Audio** `com.google.mediapipe:tasks-audio:1.5.0` + YAMNet `yamnet.tflite` (~4 MB, 521 clases AudioSet). Modelo **descargable** (`AudioModelDownloader` → `filesDir/models/`, SHA-256 verificado; no va en el APK) | **Implementado**: `AudioTagService` + `YamnetLabelMap` + botón «Analizar audio con IA» en el editor y descarga en Ajustes → DJ IA; minSdk 28 (degrada con aviso en <28) | ✅ · 🔴 |
| C3 | Reconocimiento del entorno | `AudioRecord` (mic) o `AudioPlaybackCapture` (API 29+) | Botón "reconocer" que graba ~10s; permiso `RECORD_AUDIO`; opt-in | 💡 · 🔴 |
| C4 | Dedup por huella | Chromaprint (C1) + **distancia Hamming** entre fingerprints (`FingerprintDecoder`, umbral 0.30) | **Implementado**: `DuplicateScanRepository` + `DuplicateScanActivity` (menú ⋮), cancelación cooperativa; nunca borra ni mueve (Regla 9) | ✅ · 🟡 |
| C5 | Archivos sin metadata | Flujo C1→AcoustID→MB para "no match" | **Parcial**: aviso de «sin coincidencias» en el editor; falta la pantalla/cola de "sin identificar" y reintento con IA (C2) | 🚧 · 🟡 |
| C6 | Artista erróneo | IA (C2) + MusicBrainz cross-check | Detectar discrepancia artista-tag vs artista-recording; sugerir corrección | 💡 · 🟡 |

**Dependencias C (a agregar):**
- `implementation("com.github.QuickLyric:fpcalc-android:1.0.1")` — **integrado** (JitPack ya está en `settings.gradle.kts`).
- `implementation("com.google.mediapipe:tasks-audio:1.5.0")` — **integrado** (reemplaza al obsoleto `tensorflow-lite-task-audio:0.4.4`, estancado desde jul-2023).
- Modelo `yamnet.tflite` **descargable en runtime** (`AudioModelDownloader` → `filesDir/models/`, verificado SHA-256; NO va en assets del APK), con `androidResources { noCompress("tflite") }` por si se empaqueta.
- ABI: filtrar a `arm64-v8a` (+`armeabi-v7a`) para no inflar el APK.

---

## D. Estadísticas / Wrapped (exprimir al máximo)

**Base:** `play_events` (J1-J5 hechos). **Metricas a sumar inspiradas en Spotify Wrapped 2024/2025:**

| Métrica | Cómo se mide (Spotify) | En nuestro caso |
|---|---|---|
| Top canciones | listens >30s, sin ponderar duración | `play_events` completed/ms_played ≥30s |
| Top artistas | **streams ponderados** (primario > feat.) | ponderar por posición en artista |
| Top álbumes | escuchó ≥70% de pistas + uniformidad | agrupar por album, % de pistas |
| Top géneros | score por género (tags) | `play_events.genre` ya se guarda al abrir el evento (`PlayEventRecorder` + MediaMetadataRetriever; auditoría 21-dic); usar C2 IA o MusicBrainz como fallback |
| Minutos | tiempo real (en minutos + días) | ya existe; mostrar también en días |
| Rachas (streak) | días consecutivos | calcular de `started_at` |
| Días notables | "Archive": día más escuchado, más descubrimiento | detectar picos por día |
| Evolución musical | fases por género/década | distribución por año/década de los audios |
| Novedades | artistas/álbumes nuevos del año | first-play por artista |
| Heatmap | hora/día de más escucha | histograma por hora |

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| D2 | Wrapped completo | Room SQL sobre `play_events` + tarjetas Material3 | **Implementado** (selector de período, tops, top géneros, transiciones); sumar rachas, heatmap, novelty, álbumes (70%), minutos-en-días; **armonizar UI con tema RetroMusicPlayer** (no injertado) | ✅ · 🟡 |
| D5 | Exportar | `StatsCardExporter` (PNG) + `StatsDataExporter` (CSV/JSON) implementados | Varias tarjetas (story vertical) | ✅ · 🟢 |
| D6 | Stats desde ListenBrainz | `api.listenbrainz.org/1/stats/user/{u}/artists?range=month` | Combinar local + LB si conecta cuenta | 💡 · 🟡 |

**UI/estética (pediste armonizar):** usar los mismos `?attr/` y componentes que el resto de RetroMusicPlayer (MaterialCardView, colores del tema, `appthemehelper`). Evitar looks "pegados". Investigar patrones Spotify/Apple Music: tarjetas grandes, tipografía display, color por álbum, transiciones suaves.

---

## E. Scrobbling

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| E1 | Pano Scrobbler | Broadcasts `com.android.music.*` (ya pasivos) | Verificar en dispositivo; agregar extras (albumArtist, trackNumber) | ✅/📐 · 🟢 |
| E2 | Last.fm nativo | `auth.getMobileSession` + `track.scrobble` (api_sig MD5) | Requiere API key + login usuario; session en Keystore | ✅ · 🟢 |
| E3 | ListenBrainz | `POST api.listenbrainz.org/1/submit-listens` (Token) | **Recomendado** (gratis, stats); token del usuario | ✅ · 🟢 |
| E4 | Cola offline | JSON atómico en `filesDir` (tmp+rename), sin WorkManager; tope 500, 14 días, backoff 60 s→30 min | Implementado (`ScrobbleQueueRepository` + `ScrobbleDispatcher`) | ✅ · 🟢 |
| E5 | Privacidad baúl | `ScrobbleDispatcher` consulta `shouldScrobble` antes de encolar | Opt-in reforzado en Ajustes → Scrobbling | ✅ · 🟢 |

---

## F. Baúl privado

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| F1 | Importar | SAF + `VaultRepository.addToVault` (hecho; árbol + multi-archivo) | Mover (no solo copiar) con confirmación; progreso | ✅ · 🟢 |
| F2 | Ocultar | `filesDir/vault` (hecho) | **Cifrado at-rest** Jetpack Security/Tink + Keystore (fase 2) | 🚧 · 🟡 |
| F3 | **Reproducción privada** | Implementado: `VaultSong` + `VaultPlaybackOrigin` + `Song.playbackUri()` en `RetroExoPlayer`/`CrossFadePlayer`/`MusicService`; cola desde `vault_items`; picker con reproducir todo/aleatorio | Falta metadata genérica en notificación/MediaSession/lockscreen (fase 2, con cifrado F2); widgets/recents limpios | ✅ · 🟡 |
| F4 | Acceso oculto | 3 toques (modo privado stats) + long-press (baúl) (hecho) | — | ✅ · 🟢 |
| F5 | Stats separadas | `includeVault` (hecho) | — | ✅ · 🟢 |
| F6 | Backup/export | Export cifrado | Riesgo al desinstalar; documentar | 💡 · 🟡 |

---

## G/H/I (resumen)

- **G (reproductor/biblioteca existentes):** no romper. G5 EQ interno = oportunidad (`android.media.audiofx.Equalizer` + `audioSessionId`).
- **H3 renombrado:** patrones estilo AutomaTag (`%track% - %title%`), no destructivo, con preview.
- **G3/temas:** RetroMusicPlayer usa `appthemehelper` (26 estilos Now Playing + Material You). **Última opción:** crear temas nuevos basados en los existentes o nuevos; el sistema ya soporta accent color + dynamic color.
- **I4 rate limiter:** interceptor OkHttp con backoff + jitter (AcoustID 3/s, MB 1/s, LRCLIB ~45-90/min). **I5 cache:** disco con TTL (letras/portadas/MBID).

---

## J. DJ IA — ruta de implementación

**Fuente de verdad de estado:** `FEATURE_INVENTORY.md` → «J. DJ IA». **Diseño completo y matrices A/B/C:** `docs/DJ_IA_PLAN.md`.
**Hardware objetivo:** 8 GB RAM física (swap = red de seguridad, **no** RAM de cómputo), ~50 GB libres, offline-first.
**Regla de orden:** núcleo 100 % dentro del APK → Gestor del LLM → voz (ver §4 del plan).

| ID | Función | Ruta viable (más eficiente) | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| DJ-A1 | Crossfade | C: `fadeOut`/`fadeIn` sobre Media3 existente (G1); A: doble instancia + rampa; B: `AudioProcessor` con *skip silence* | Crossfade fijo ya existe (`CrossFadePlayer`); falta adaptar por silencios; no tocar notificación/MediaSession; B evita segunda instancia | 🚧 · 🟡/🔴 |
| DJ-A2 | BPM / key / LUFS | C: tags ID3/Vorbis + energía por densidad/pico; B: ventana 30–45 s; A: DSP en background | Tabla `dj_audio_features` creada (migración 26→27, vacía); falta el cálculo y persistir al escanear; muestrear para bibliotecas grandes | 🚧 · 🟡 |
| DJ-A3 | Álbumes continuos | Regla por `album`+`disc`: sin crossfade dentro del álbum | Añadir heurística para Live/DJ set/conceptual | 💡 · 🟢 |
| DJ-A4 | Silencios e intro/outro | Umbrales fijos como default; marcadores en metadata, nunca borrar audio | A/B: umbrales configurables y marcadores editables | 💡 · 🟢 |
| DJ-B1–B2 | Bloques + Smart Mixes | Bloques fijos y filtros duros (género/década/BPM/idioma/mood); B: scoring ponderado | Motor `DjIaEngine.buildMix`/`sessionTitle`; falta UI de sesiones; perfiles gym/madrugada/enfoque/fiesta; tolerar campos vacíos | 🚧 · 🟡 |
| DJ-B3–B4 | Similitud + anti-fatiga | B: scoring ponderado; C: aleatorio inteligente; anti-fatiga como filtro final | Scoring básico por energía y regla anti-fatiga en `DjIaEngine.buildMix`; faltan vectores y UI; no repetir artista/álbum seguido, balancear duración | 🚧 · 🟡 |
| DJ-B5–B6 | Controles en vivo + curaduría temporal | Cuatro botones deterministas; planificador de duración y momento del día | `DjIaEngine.applyLiveCommand` y `maxMinutes` en el motor; faltan botones UI y planificador por momento del día; texto libre solo con LLM | 🚧 · 🟢 |
| DJ-C1 | Clasificador local | MediaPipe Tasks Audio + YAMNet (4,13 MB, log-mel interno) | **Implementado y cableado**: `AudioTagService` + `AudioModelDownloader` + botón «Analizar audio con IA» en el editor y descarga en Ajustes → DJ IA; minSdk 28 → degrada con aviso en <28; mood = beta | ✅ · 🔴 |
| DJ-C2 | Versiones/duplicados | Regex Live/Acoustic/Remix + bitrate; reutilizar huella C1/C4 si ya está cableada | `DjIaEngine.detectVersion` + dedup C4 (`DuplicateScanRepository`); falta clustering de audio; cuarentena/informe, jamás borrado automático (Regla 9) | 🚧 · 🟢 |
| DJ-D1–D3 | Perfil + Radar + Rescate | Room sobre `play_events` (J1/J2), `StatsRepository` (J3); radar solo reporta | Perfil: eventos y stats listos (`play_events` guarda género y duración; auditado 21-dic), faltan pesos aprendidos; radar y sesión de rescate no implementados; `in_vault` respetado | 🚧 · 🟡 |
| DJ-D4 | Modo Cápsula | ZIP/JSON local con Antes vs Después, playlists DJ, reglas de renombrado, perfil | Reutilizar patrón de backup (A7/F6) sin nube | 💡 · 🟢 |
| DJ-PACK | Gestor de Pack DJ-LLM | Descarga a `context.filesDir/models/` con progreso, tamaño + SHA-256 y borrado confirmado | **Implementado** (`LlmPackManager` + `DjIaSettingsFragment`); modelo **no quemado en APK**; conservar versión anterior hasta validar | ✅ · 🟡 |
| DJ-LLM-A/B | LLM descargable | Qwen2.5-1.5B / Gemma 3 1B-it Q4_K_M (~1 GB) → 0.5B (~400 MB) → C | **Implementado** (`LlmDjAdapter` + `llama-android 0.1.1`, arm64-v8a, gate 2,5 GB, fallback 0.5B y C); modelos se descargan; carga *lazy*, JSON estricto en B; falta UI de curaduría | ✅ · 🔴 |
| DJ-V-A–E / STT | Voz | E (silencio) + D (Nota del DJ) + A (stingers) primero; B solo si compila limpio; C desactivada con key del usuario | Regla estricta: 0 % robótica por defecto; push-to-talk o campo de texto, nunca escucha continua | 💡 · 🟡 |

### Hallazgos críticos para DJ IA

1. **MediaPipe Tasks Audio > `tensorflow-lite-task-audio`.** La dependencia `org.tensorflow:tensorflow-lite-task-audio:0.4.4` está estancada desde **12-jul-2023**; la ruta mantenida es `com.google.mediapipe:tasks-audio` con YAMNet oficial (4,13 MB, calcula log-mel internamente). Afecta DJ-C1. Ojo: `tasks-audio` exige **minSdk 28** mientras el APK de referencia declara **minSdk 24** (I6) → degradar a la heurística del Plan C en versiones menores, sin subir `minSdk` sin justificación.
2. **AcoustID exigirá `user key` desde 1-ene-2027** (error 21 `user_key_required`, headers `Acoustid-App-Key`/`Acoustid-User-Key`). Si DJ IA reutiliza identificación/huella (DJ-C2 o álbumes continuos), el **onboarding de keys del DJ IA** debe soportar pegar la key del usuario antes de esa fecha y guardarla fuera de logs; sin key, seguir con metadata local y Plan C.
3. **El LLM no se quema en el APK.** Va como Pack DJ-LLM descargable a `context.filesDir/models/`; el APK se mantiene ligero (~19,5 MB según I6). Toda descarga lleva barra de progreso, verificación de tamaño/checksum y botón para eliminar y liberar espacio, con confirmación (Regla 9). Plan C garantiza que la función exista desde el día 1 sin pack.
4. **PANNs CNN14 LiteRT (162 MB) queda fuera por defecto:** exige GPU delegate (XNNPACK rechaza fp16), log-mel en host y pesos CC-BY-4.0; no confundir con el pack LLM ni incluirlo en la descarga inicial.

Fuente de estos hallazgos: `docs/PLAN_BC_FUNCIONES_DIFICILES.md` (verificado 21-dic-2026).

---

## Principios transversales (aplican a todo)

1. **Solo añadir, no romper** (Regla 7): nuevas pantallas/servicios/preferencias; tocar lo existente solo si es imprescindible.
2. **Privacidad** (Regla 8): baúl nunca filtra; IA opt-in; stats pública por defecto.
3. **Nada se borra sin confirmación** (Regla 9): cuarentena/backup.
4. **Rate limits + cache** (I4/I5): interceptor central + caché por MBID/track.
5. **Verificar antes de "hecho"** (Regla 10): compilar en CI, migraciones Room probadas, probar red offline.
6. **UI armonizada:** mismos attrs/componentes/tema que RetroMusicPlayer; nada "injertado".
