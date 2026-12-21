# Inventario de funcionalidades — RetroMusicPlayer + TagFlow

**Fecha:** 20-dic-2026 (mapa de implementación: 21-dic-2026)
**Estado:** vivo. Toda idea nueva se agrega acá antes de implementarse.
**Ruta viable + cómo exprimir cada función:** ver `docs/IMPLEMENTATION_MAP.md` (investigación 21-dic-2026, roadmap de lo más difícil a lo más fácil).
**APK de referencia localizado:** `/public/projects/TagFlow/AutomaTag.apk (2)` — ver `docs/APK_NOTES.md` (package `com.fillobotto.mp3tagger`, v2.2.4.16).
**Leyenda de estado:** 💡 idea · 📐 diseño · 🚧 en curso · ✅ hecho · ⛔ bloqueado · 🅿️ parking (excluido por ahora)

---

## A. Tag editor y metadatos

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| A1 | Limpieza de títulos | Quitar “Official Video”, “320K”, “HD”, sufijos basura | ✅ | TagFlow scripts | jaudiotagger batch | 606 cambios en Music2 |
| A2 | Corrección de artista | Detectar artista equivocado y corregir | 🚧 | Shazam + MusicBrainz | AcoustID, IA audio | 47 conflictos en Music2; 33 aplicados |
| A3 | Corrección de álbum/año/track/disco | Completar y normalizar | ✅ | MusicBrainz | Deezer/iTunes | 654 metadatos seguros aplicados |
| A4 | Editor de tags avanzado | Batch, diff/preview, undo, ReplayGain, BPM, comment, custom | 📐 | jaudiotagger (`TagWriter.kt`) | — | Punto único: `TagWriter.writeTagsToFiles` |
| A5 | Portadas en máxima calidad | Cover Art Archive → Deezer → iTunes → Fanart.tv | ✅/🚧 | CAA | Deezer 1000px, iTunes 1000px | 1126/1270 con portada; 841 ≥1000px |
| A6 | Portadas de artista/fondos/logos | Fanart.tv, TheAudioDB | 💡 | Fanart.tv | TheAudioDB | Requiere MBID |
| A7 | Backup/undo de tags | Snapshot antes de escribir; restaurar | ✅ | JSON backups TagFlow | Room/DB | Ya usado en Music2 |
| A8 | SAF para Android 10+ | Escribir tags en archivos no accesibles por path | 📐 | DocumentFile/SAF | MediaStore | `activities/saf`, `SAFUtil` |
| A9 | Previews de audio | 30 s Deezer/iTunes | 💡 | Deezer | iTunes | Útil para confirmar match |

## B. Letras

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| B1 | Letras embebidas | USLT / `©lyr` | ✅ | TagFlow scripts | jaudiotagger | 928/1270 |
| B2 | Letras sincronizadas | SYLT / LRC | ✅/🚧 | LRCLIB | Megalobiz, Musixmatch | 383/1270 |
| B3 | Descarga online | `LyricsService.kt` sin usar | 📐 | LRCLIB | lyrics.ovh, Megalobiz | Punto de enganche listo |
| B4 | Edición manual | Letra normal y sincronizada | ✅ | Repo | — | Ya existe en RetroMusicPlayer |
| B5 | Traducciones | LRC con traducción | 💡 | NetEase (experimental) | — | Legalidad dudosa |

## C. Identificación de audio

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| C1 | Huella acústica | Chromaprint/fpcalc → AcoustID → MBID | ✅ | Chromaprint + AcoustID | ACRCloud, AudD | 1270 huellas listas en Music2 |
| C2 | Reconocimiento con IA | Identificar canción/artista/género/mood con modelos | 💡 | PANNs/YAMNet local | MERT, CLAP, ACRCloud, AudD | Regla 3; opt-in |
| C3 | Reconocimiento del entorno | Micrófono/AudioPlaybackCapture | 💡 | AudioRecord | MediaProjection | Requiere permiso RECORD_AUDIO |
| C4 | Deduplicación por huella | Detectar duplicados no exactos | 📐 | Comparación Hamming | Recording ID AcoustID | Offline; cuarentena |
| C5 | Identificación de archivos sin metadata | Flujo para “no match” | 🚧 | AcoustID + MB | IA audio | Casos Music2 sin coincidencia |
| C6 | Detección de artista erróneo | Ej. “Juan Luis Albornoz” vs Pedro Mateo | 💡 | IA audio + MB | Shazam | Regla 3 |

## D. Estadísticas y Wrapped

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| D1 | Registro de eventos | `play_events` con timestamp, ms_played, completed | ✅ | Room v25 | HistoryStore legado | `PlayEventRecorder` + 3 hooks en `MusicService` |
| D2 | Wrapped diario/semanal/mensual/anual | Tarjetas, transiciones, top artists/songs/albums/genres/minutes | 🚧 | Room + UI XML | — | MVP: tarjetas de resumen + top 5 (sin transiciones ni selector de período aún) |
| D3 | Emociones/mood | Tags de mood con IA | 💡 | PANNs/Essentia | — | Regla 3 |
| D4 | Stats públicas vs baúl | Flag `in_vault`; vista privada con 3 toques | ✅ | Room + UI | — | `includeVault` + gesto 3 toques (J5) |
| D5 | Exportar Wrapped | Imagen/CSV/JSON | 🚧 | Canvas/Bitmap | Share Instagram Story | `StatsCardExporter` (PNG vía FileProvider+ShareCompat). CSV/JSON pendiente |
| D6 | Stats desde ListenBrainz/Last.fm | Historial y agregados | 💡 | ListenBrainz | Last.fm (Pro) | Ver `alternatives.md` |

## E. Scrobbling

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| E1 | Compatibilidad Pano Scrobbler | Broadcasts `com.android.music.*` + MediaSession | ✅/📐 | Repo | — | Ya pasivo; verificar en dispositivo |
| E2 | Scrobbling nativo Last.fm | Auth + `track.scrobble` | 💡 | Last.fm API | — | Scrobbling gratis; lecturas Pro |
| E3 | Scrobbling ListenBrainz | `submit-listens` | 💡 | ListenBrainz API | Libre.fm | Recomendado para stats |
| E4 | Cola offline de scrobbles | Room + WorkManager + backoff | 💡 | WorkManager | — | Respetar 50%/4 min |
| E5 | Privacidad del baúl en scrobbling | No scrobblear canciones del baúl | 📐 | Flag `in_vault` | — | `ScrobbleRepository.shouldScrobble()` bloquea `in_vault` salvo opt-in. Aún no cableado al scrobble real (fase 2) |

## F. Baúl privado

| ID | Función | Descripción | Estado | Principal | Alternativas | Notas |
|---|---|---|---|---|---|---|
| F1 | Importar carpetas/archivos al baúl | SAF `ACTION_OPEN_DOCUMENT_TREE` + copia | 🚧 | SAF + app storage | MediaStore IS_PENDING | `VaultPickerFragment` (árbol SAF + multi-archivo) + `VaultRepository.addToVault` (copia + sha256). Alcanzable vía J8 |
| F2 | Ocultar de otras apps/gestor | Almacenamiento privado | 🚧 | `filesDir/vault/` | EncryptedFile, .nomedia | blobs en `filesDir` (invisibles p/ otras apps). **Cifrado at-rest = fase 2** |
| F3 | Reproducción privada | ExoPlayer desde almacenamiento privado | 💡 | Media3 (`VaultDataSource`) | — | `VaultDataSource`+`VaultPlaybackOrigin` existen pero **aún no cableados** a la cola de reproducción (fase 2) |
| F4 | Acceso oculto | Zona designada + ventana temporal | 🚧 | GestureDetector | — | Triple-toque = modo privado stats; long-press en misma zona = abrir baúl. Oculto de menús |
| F5 | Stats separadas | Público vs baúl | ✅ | Room `in_vault` | — | Filtro `includeVault` en `StatsRepository`/`PlayEventDao` |
| F6 | Backup/export del baúl | Exportar/restaurar cifrado | 💡 | EncryptedFile | — | Riesgo al desinstalar |

## G. Reproductor / biblioteca (existente, no romper)

| ID | Función | Estado | Notas |
|---|---|---|---|
| G1 | Reproducción Media3/ExoPlayer | ✅ | `MusicService`, `RetroExoPlayer` |
| G2 | Notificación/lockscreen/Android Auto/widgets | ✅ | No modificar estética |
| G3 | Temas/apariencia (26 estilos) | ✅ | No modificar |
| G4 | Playlists, favoritos, historial, play counts | ✅ | Base para Wrapped |
| G5 | Ecualizador | ⛔/💡 | Hoy delega en panel externo; EQ interno pendiente |
| G6 | Búsqueda por voz | ✅ | `RecognizerIntent` |
| G7 | Backup/restore de biblioteca | ✅ | `BackupFragment` |
| G8 | Blacklist/filtros | ✅ | `BlacklistStore` |

## H. Agrupación y organización

| ID | Función | Estado | Notas |
|---|---|---|---|
| H1 | Agrupación física por álbum/edición | 🅿️ | Excluida por el usuario en esta fase |
| H2 | Orden y tags de edición | 🅿️ | Depende de H1 |
| H3 | Renombrado de archivos por patrón | 💡 | No destructivo, con preview |

## I. Infraestructura / verificación

| ID | Función | Estado | Notas |
|---|---|---|---|
| I1 | Build en CI (GitHub Actions) | ✅ | `FisioMirror/RetroMusicPlayer` fork. Workflow `build-apk.yml` → `app:assembleNormalDebug` |
| I2 | Build local aarch64 | ⛔ | `aapt2` x86-64; JDK 21 y SDK 36 ausentes |
| I6 | **APK generado** | ✅ | `app-normal-debug.apk` (~19.5 MB, firmado v2/v3, minSdk 24). Run 50814024696 SUCCESS (commit `1a3b5d5`, fix crash bottom-nav). SHA-256 `3e55b747…`. En `/public/projects/RetroMusicPlayer-APK/RetroMusicPlayer-stats-vault-debug.apk` |
| I3 | Tests | 💡 | El repo no trae suite |
| I4 | Rate limiter HTTP | 📐 | AcoustID 3/s, MB 1/s, LRCLIB ~45/min |
| I5 | Cache de metadata/portadas | 💡 | Coil + disco con TTL |

---

## J. Nuevas funciones (estadísticas Wrapped + baúl privado)

| ID | Función | Estado | Notas |
|---|---|---|---|
| J1 | Room v25: `play_events` + `PlayEventDao` + `PlayEventEntity` | ✅ | `MIGRATION_24_25`; sin tocar tablas existentes. DDL == entidad (verificado) |
| J2 | `PlayEventRecorder` + hook en `MusicService` (start/pause/complete) | ✅ | 3 hooks en `META_CHANGED`/`PLAY_STATE_CHANGED`/`onTrackEnded`, todos en `serviceScope.launch(IO)`. `inVault`/`source` desde `PlaybackOrigin` (nunca del path) |
| J3 | `StatsRepository` (top canciones/artistas/álbumes, minutos, skip rate, días activos, `includeVault`) | ✅ | Vista pública por defecto; privada con flag. Filtro SQL `(in_vault=0 OR :includeVault=1)` |
| J4 | `StatsViewModel` + `StatsFragment` (MVP Wrapped: resumen, top 5, skip rate, rango año) | ✅ | ViewBinding inflado, Koin, navigation `stats_fragment`. **Entrada: menú overflow** (`action_stats` en Home/Library/AbsRecyclerView), NO bottom nav (límite 5 ítems de `TintedBottomNavigationView`) |
| J5 | Tres toques para vista privada (indicador sutil sin botón visible) | ✅ | `togglePrivateMode()` + `view_private_indicator`. Zona = overlay `view_gesture_zone` (esquina sup.der.) |
| J6 | Scrobbling excluyendo `in_vault` (Pano/ListenBrainz/Last.fm) | 📐 | `ScrobbleRepository.shouldScrobble()` con regla `in_vault` + opt-in. **Placeholder**: aún no conectado a API real ni WorkManager (fase 2) |
| J7 | Baúl privado: almacenamiento, importación, acceso oculto | 🚧 | Capa de datos `vault_items` (MIGRATION_25_26) + `VaultRepository` (copia SAF + sha256) + `VaultPickerFragment` alcanzable. **Fase 2**: reproducción privada, cifrado at-rest, export |
| J8 | Acceso al baúl: long-press en zona designada (oculto de menús) | ✅ | `action_stats_to_vault` + `setOnLongClickListener` en `view_gesture_zone`. El triple-toque sigue siendo el toggle de modo privado (J5) |

## Referencia APK — AutomaTag (Automatic Tag Editor)

- APK: `/public/projects/TagFlow/AutomaTag.apk (2)` — package `com.fillobotto.mp3tagger`, v2.2.4.16 (771), minSdk 19, targetSdk 34.
- Análisis: `docs/APK_NOTES.md`.
- Hallazgos usados como plantilla: Chromaprint/AcoustID, TagLib nativo, modos automático/semi-automático, cola `pending_tag`, portadas iTunes/Deezer, letras, renombrado por patrones, filtros de carpetas.
- Descompilación: `jadx 1.5.0` en curso sobre 5040 clases (resultado en `/tmp/opencode/atemap/jadx-out`).

## Caso de prueba Music2 (estado al 20-dic-2026)

- 1270 audios; 1126 con portada; 841 ≥1000×1000; 928 con letra; 383 con SYLT; 1226 álbum; 1225 artista; 869 año/pista.
- Huellas: `out/music2_fingerprints_20261212-170459.csv` (1270 filas).
- Pendiente: AcoustID/MB masivo (red), sync masivo de letras, dedup por huella, baúl.
