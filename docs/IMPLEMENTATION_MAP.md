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

---

## A. Tag editor y metadatos

**Base existente:** `TagWriter.kt` (jaudiotagger, punto único de escritura), `AbsTagEditorActivity`, `AudioTagInfo` (`Map<FieldKey,String>`).

| ID | Función | Ruta viable (más eficiente) | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| A1 | Limpieza de títulos | jaudiotagger batch + regex (quitar `(Official Video)`, `[LYRICS]`, `320kbps`, `HD`, `Official Audio`) | Vista preview diff antes/aplicar; patrones configurables; undo por snapshot | 💡 · 🟢 |
| A2 | Corregir artista | MusicBrainz `recording/?query=` + Deezer search; puntuar por título+duración | Score de confianza; modo batch "auto-corregir si score>umbral"; log de cambios | 🚧 · 🟡 |
| A3 | Álbum/año/track/disco | MusicBrainz release-group por MBID; fallback Deezer/iTunes | Auto-rellenar campos vacíos desde el mejor match; normalizar año/track | ✅/🟡 |
| A4 | **Editor avanzado** | jaudiotagger: campos existentes + ReplayGain (`TXXX:replaygain_track_gain`), BPM (`TXXX:TBPM`/`TBPM`), comment, custom (`FieldKey` extra) | **Cola `pending_tag` estilo AutomaTag** (revisión batch), diff/preview, undo (backup JSON), autocompletar álbum/artista/género | 📐 · 🟡 |
| A5 | Portadas máxima calidad | CAA `coverartarchive.org/release/{mbid}/front-500` → Deezer `cover_xl` (1000px) → iTunes (600/1000px) | Cadena de fallback automática; resize; quitar portada; desde galería; cache disco TTL | ✅/🚧 · 🟡 |
| A6 | Portadas artista/fondos/logos | Fanart.tv `webservice.fanart.tv/v3/music/{mbid}` (key gratis) | Requiere MBID; opcional; TheAudioDB respaldo | 💡 · 🟡 |
| A7 | Backup/undo de tags | Snapshot JSON de tags antes de escribir (ya hay backups TagFlow) | Undo automático por operación; restaurar selección | ✅ · 🟢 |
| A8 | SAF Android 10+ | `DocumentFile`/`ContentResolver` cuando el path no es escribible; picker de carpeta SAF | Plan B: fork `jaudiotagger-kt` (escritura in-place vía FileDescriptor, R8-friendly) | 📐 · 🟡 |
| A9 | Previews de audio | Deezer `preview` 30s / iTunes `previewUrl` | Reproducir preview para confirmar el match antes de aplicar | 💡 · 🟢 |

**Pipeline A (orden):** tags locales → si faltan, huella (C1) → MusicBrainz por MBID → CAA → confirmar usuario → `TagWriter.writeTagsToFiles` + `MediaScannerConnection.scanFile`.

---

## B. Letras

**Base existente:** `LyricsFragment` + `LrcView` (LRC sync), `LyricUtil` (tag embebido + archivo `.lrc`), `LyricsService.kt` (**código muerto = enganche listo**).

| ID | Función | Ruta viable | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| B1 | Letras embebidas | Leer `FieldKey.LYRICS` (USLT/©lyr) | Ya funciona; mostrar origen (tag vs archivo vs online) | ✅ · 🟢 |
| B2 | Sincronizadas | LRC/SYLT vía `LrcView` | Ya funciona; resaltar línea actual + click para seek | ✅/🚧 · 🟢 |
| B3 | **Descarga online** | **LRCLIB** `GET /api/get?artist_name&track_name&album_name&duration` (duration = desambiguador ±2s); fallback `/api/search`. Header `User-Agent` para más límite | **Cablear `LyricsService`→LRCLIB**; guardar LRC como tag + archivo; búsqueda manual; **usar `lyricsfile` YAML con `hasWordSync` para karaoke palabra por palabra**; cache | 📐 · 🟢 |
| B4 | Edición manual | Ya existe (normal + sync) | Pegar desde portapapeles; editar LRC | ✅ · 🟢 |
| B5 | Traducciones | Experimental (NetEase) — **legalidad dudosa** | Marcar experimental o excluir; no bloquear | 💡 · 🟢 |

**Notas LRCLIB:** sin key; ~45/min genérico, ~90/min con User-Agent, ~180/min con `Lrclib-App-Id` (registrar app es opcional y el ID no es secreto). `429` + `Retry-After` (esperar + jitter). `instrumental=true` es respuesta válida.

---

## C. Identificación de audio (el núcleo "WAU" de TagFlow)

| ID | Función | Ruta viable | Cómo exprimirla / completarla | Estado · Esfuerzo |
|---|---|---|---|---|
| C1 | **Huella acústica** | **`fpcalc-android` (JitPack, `.so` arm64 precompilados, NO compila NDK)** → `FpCalc.fpCalc(["-length","16",path])` → lookup **AcoustID** (`api.acoustid.org/v2/lookup?client=APP&user=USER&fingerprint=...&meta=recordings`) → MBID | Cachear `acoustid/mbid/isrc` en Room (no repetir); estrategia "huella como último recurso" (AutomaTag); batch; **ya hay credenciales** (app `Xff6YVtFIm`, user `n92mCjlWFQ`) | 💡 · 🔴 |
| C2 | **IA (género/mood/instrumentos)** | **YAMNet TFLite** `org.tensorflow:tensorflow-lite-task-audio:0.4.4` + modelo `yamnet.tflite` (~4MB, 521 clases AudioSet). API `AudioClassifier.createFromFile` — **Java/Kotlin, sin NDK** | Etiquetar género/mood/instrumento con confianza; sugerir tags; filtrar ruido; **opt-in** (privacidad); modelo desde HuggingFace `litert-community/MediaPipe-AudioClassifier-YAMNet` | 💡 · 🔴 |
| C3 | Reconocimiento del entorno | `AudioRecord` (mic) o `AudioPlaybackCapture` (API 29+) | Botón "reconocer" que graba ~10s; permiso `RECORD_AUDIO`; opt-in | 💡 · 🔴 |
| C4 | Dedup por huella | Chromaprint (C1) + **distancia Hamming** entre fingerprints; AcoustID Recording ID | Cuarentena de duplicados (no borrar, Regla 9); informe de duplicados | 📐 · 🟡 |
| C5 | Archivos sin metadata | Flujo C1→AcoustID→MB para "no match" | Cola de "sin identificar"; reintento con IA (C2) | 🚧 · 🟡 |
| C6 | Artista erróneo | IA (C2) + MusicBrainz cross-check | Detectar discrepancia artista-tag vs artista-recording; sugerir corrección | 💡 · 🟡 |

**Dependencias C (a agregar):**
- `implementation("com.github.QuickLyric:fpcalc-android:1.0.1")` — JitPack **ya está en `settings.gradle.kts`**.
- `implementation("org.tensorflow:tensorflow-lite-task-audio:0.4.4")` — Maven Central.
- Modelo `yamnet.tflite` en `assets/` + `aaptOptions { noCompress("tflite") }`.
- ABI: filtrar a `arm64-v8a` (+`armeabi-v7a`) para no inflar el APK.

---

## D. Estadísticas / Wrapped (exprimir al máximo)

**Base:** `play_events` (J1-J5 hechos). **Metricas a sumar inspiradas en Spotify Wrapped 2024/2025:**

| Métrica | Cómo se mide (Spotify) | En nuestro caso |
|---|---|---|
| Top canciones | listens >30s, sin ponderar duración | `play_events` completed/ms_played ≥30s |
| Top artistas | **streams ponderados** (primario > feat.) | ponderar por posición en artista |
| Top álbumes | escuchó ≥70% de pistas + uniformidad | agrupar por album, % de pistas |
| Top géneros | score por género (tags) |needs genre (hoy `play_events.genre=""`); usar C2 IA o MusicBrainz |
| Minutos | tiempo real (en minutos + días) | ya existe; mostrar también en días |
| Rachas (streak) | días consecutivos | calcular de `started_at` |
| Días notables | "Archive": día más escuchado, más descubrimiento | detectar picos por día |
| Evolución musical | fases por género/década | distribución por año/década de los audios |
| Novedades | artistas/álbumes nuevos del año | first-play por artista |
| Heatmap | hora/día de más escucha | histograma por hora |

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| D2 | Wrapped completo | Room SQL sobre `play_events` + tarjetas Material3 | Sumar géneros, rachas, heatmap, novelty, álbumes (70%), minutos-en-días; **armonizar UI con tema RetroMusicPlayer** (no injertado) | 🚧 · 🟡 |
| D5 | Exportar | `StatsCardExporter` (PNG) ya hecho | Sumar CSV/JSON; varias tarjetas (story vertical) | 🚧 · 🟢 |
| D6 | Stats desde ListenBrainz | `api.listenbrainz.org/1/stats/user/{u}/artists?range=month` | Combinar local + LB si conecta cuenta | 💡 · 🟡 |

**UI/estética (pediste armonizar):** usar los mismos `?attr/` y componentes que el resto de RetroMusicPlayer (MaterialCardView, colores del tema, `appthemehelper`). Evitar looks "pegados". Investigar patrones Spotify/Apple Music: tarjetas grandes, tipografía display, color por álbum, transiciones suaves.

---

## E. Scrobbling

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| E1 | Pano Scrobbler | Broadcasts `com.android.music.*` (ya pasivos) | Verificar en dispositivo; agregar extras (albumArtist, trackNumber) | ✅/📐 · 🟢 |
| E2 | Last.fm nativo | `auth.getMobileSession` + `track.scrobble` (api_sig MD5) | Requiere API key + login usuario; session en Keystore | 💡 · 🟡 |
| E3 | ListenBrainz | `POST api.listenbrainz.org/1/submit-listens` (Token) | **Recomendado** (gratis, stats); token del usuario | 💡 · 🟡 |
| E4 | Cola offline | Room + WorkManager + backoff | Regla 50%/4min; reintentos | 💡 · 🟡 |
| E5 | Privacidad baúl | `ScrobbleRepository.shouldScrobble` (ya bloquea `in_vault`) | Cablear al scrobble real | 📐 · 🟢 |

---

## F. Baúl privado

| ID | Función | Ruta viable | Mejoras | Estado · Esfuerzo |
|---|---|---|---|---|
| F1 | Importar | SAF + `VaultRepository.addToVault` (hecho) | Mover (no solo copar) con confirmación; progreso | 🚧 · 🟢 |
| F2 | Ocultar | `filesDir/vault` (hecho) | **Cifrado at-rest** Jetpack Security/Tink + Keystore (fase 2) | 🚧 · 🟡 |
| F3 | **Reproducción privada** | Cablear `VaultDataSource`+`VaultPlaybackOrigin` a `MusicService`; cola desde `vault_items`; metadata genérica en notificación/MediaSession/lockscreen | No filtrar título/artista/portada real; widgets/recents limpios | 💡 · 🟡 |
| F4 | Acceso oculto | 3 toques (modo privado stats) + long-press (baúl) (hecho) | — | 🚧 · 🟢 |
| F5 | Stats separadas | `includeVault` (hecho) | — | ✅ · 🟢 |
| F6 | Backup/export | Export cifrado | Riesgo al desinstalar; documentar | 💡 · 🟡 |

---

## G/H/I (resumen)

- **G (reproductor/biblioteca existentes):** no romper. G5 EQ interno = oportunidad (`android.media.audiofx.Equalizer` + `audioSessionId`).
- **H3 renombrado:** patrones estilo AutomaTag (`%track% - %title%`), no destructivo, con preview.
- **G3/temas:** RetroMusicPlayer usa `appthemehelper` (26 estilos Now Playing + Material You). **Última opción:** crear temas nuevos basados en los existentes o nuevos; el sistema ya soporta accent color + dynamic color.
- **I4 rate limiter:** interceptor OkHttp con backoff + jitter (AcoustID 3/s, MB 1/s, LRCLIB ~45-90/min). **I5 cache:** disco con TTL (letras/portadas/MBID).

---

## Principios transversales (aplican a todo)

1. **Solo añadir, no romper** (Regla 7): nuevas pantallas/servicios/preferencias; tocar lo existente solo si es imprescindible.
2. **Privacidad** (Regla 8): baúl nunca filtra; IA opt-in; stats pública por defecto.
3. **Nada se borra sin confirmación** (Regla 9): cuarentena/backup.
4. **Rate limits + cache** (I4/I5): interceptor central + caché por MBID/track.
5. **Verificar antes de "hecho"** (Regla 10): compilar en CI, migraciones Room probadas, probar red offline.
6. **UI armonizada:** mismos attrs/componentes/tema que RetroMusicPlayer; nada "injertado".
