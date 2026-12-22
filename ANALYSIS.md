# RetroMusicPlayer — Análisis técnico y puntos de extensión

> Fecha: 2026-12-20. Análisis **solo lectura** del checkout clonado en `/public/projects/RetroMusicPlayer`.
> Repo: https://github.com/RetroMusicPlayer/RetroMusicPlayer — rama `dev`, commit `41af88df479c9571592327d0ccc53901f6a67b6e`
> (`perf: count genre songs with one query on Android 11+ (#2080)`, autor `crunchbank`, 2026-11-20).
> Clon: `git clone --depth 1` (shallow, sin tags). Tamaño ~70 MB, 1139 archivos versionados.
> Licencia: GPLv3 (`LICENSE.md`). El repo trae su propio `AGENTS.md` con reglas de arquitectura (respetarlas).

---

## 1. Árbol de directorios (2 niveles)

```text
RetroMusicPlayer/
├── AGENTS.md  CODE_OF_CONDUCT.md  CONTRIBUTING.md  FAQ.md  LICENSE.md  README.md
├── build.gradle.kts            # top-level: plugins (versiones en gradle/libs.versions.toml)
├── settings.gradle.kts         # include(":app", ":appthemehelper") + repos + develocity
├── gradle.properties           # jvmargs -Xmx4g, parallel, caching, config-cache, nonTransitiveRClass
├── gradlew / gradlew.bat
├── gradle/
│   ├── libs.versions.toml      # version catalog (AGP, Kotlin, KSP, deps)
│   └── wrapper/gradle-wrapper.properties   # Gradle 8.14.2
├── app/
│   ├── build.gradle.kts        # módulo Android application (todo el código)
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/               # AndroidManifest.xml, assets/, res/, java/code/name/monkey/retromusic/
│       ├── normal/             # flavor Play: Cast, billing/Play, AppRater Play, RetroWebServer Cast
│       ├── fdroid/             # flavor F-Droid: stubs de Cast/WebServer/AppRater
│       └── debug/              # res de debug (fuentes/valores)
├── appthemehelper/             # módulo librería Android (temas/base UI), build.gradle Groovy legado
│   ├── build.gradle
│   └── src/main/{java/code/name/monkey/appthemehelper, res}/
├── assets/                     # google-play-badge.png
├── fastlane/metadata/          # textos de tienda
└── screenshots/                # capturas de estilos del player
```

### Paquetes principales de `:app` (`app/src/main/java/code/name/monkey/retromusic/`)

```text
retromusic/
├── App.kt  MainModule.kt (Koin)  Constants.kt  HomeSection.kt
├── activities/            MainActivity, DriveModeActivity, LockScreenActivity, PermissionActivity, ...
│   ├── base/              AbsBaseActivity, AbsMusicServiceActivity, AbsSlidingMusicPanelActivity, AbsThemeActivity
│   ├── bugreport/  saf/   reporte de bugs / guía SAF
│   └── tageditor/         AbsTagEditorActivity, SongTagEditorActivity, AlbumTagEditorActivity, TagWriter
├── adapter/               + album/, artist/, backup/, base/, playlist/, song/
├── appshortcuts/ (+shortcuttype/)   appwidgets/ (+base/)   auto/ (Android Auto)
├── db/                    RetroDatabase (Room v24), RoomMigrations, entidades/DAOs:
│                          Playlist, Song, History, PlayCount, BlackListStore, Lyrics (estas dos últimas no están en @Database)
├── dialogs/  extensions/  interfaces/  misc/  transform/  volume/
├── fragments/             home/, library/, songs/, albums/, artists/, genres/, playlists/, folder/, search/,
│   │                      queue/, other/ (MiniPlayer, Volume, DetailList), lyrics/, backup/, about/, base/, settings/
│   └── player/            26 estilos de now-playing (adaptive, blur, card, circle, classic, color, fit, flat, ...)
├── glide/                 + artistimage/ (Deezer), audiocover/, palette/, playlistPreview/
├── helper/ (+menu/)       MusicPlayerRemote, SongMenuHelper, WallpaperAccentManager, StopWatch, ...
├── lyrics/                LrcView.java, CoverLrcView.kt, Lrc.java, LrcEntry.java, LrcUtils.java
├── model/                 Song, Album, Artist, Genre, Playlist, AudioTagInfo, ArtworkInfo, ... + lyrics/, smartplaylist/
├── network/               RetrofitClient, LastFMService, DeezerService, LyricsService (sin uso), model/, conversion/
├── preferences/           preferencias custom (NowPlayingScreen, AlbumCoverStyle, Blacklist, Library, ...)
├── providers/             SQLiteOpenHelper legados: HistoryStore, SongPlayCountStore, BlacklistStore, MusicPlaybackQueueStore
├── repository/            Repository (facade), Song/Album/Artist/Genre/Playlist/Search/TopPlayed/Room/LocalData
├── service/               MusicService, PlaybackManager, RetroExoPlayer, CrossFadePlayer, AudioFader,
│   │                      SongPlayCountHelper, ThrottledSeekHandler, MediaSessionCallback, AudioManagerPlayback,
│   ├── notification/      PlayingNotification.kt
│   └── playback/          Playback.kt
├── util/ (+color/, theme/)  LyricUtil, MusicUtil, NavigationUtil, PreferenceUtil, SAFUtil, FileUtils, ...
└── views/ (+insets/)      vistas custom
```

Tamaño: **372 archivos `.kt` + 44 `.java`** en `app/src` (todos los source sets), **155 layouts**. `appthemehelper`: 30 `.kt/.java`.
Source sets: `main` 912 archivos (kt/java/xml), `normal` 11, `fdroid` 6, `debug` 4.

---

## 2. Módulos y build

### `settings.gradle.kts`
- `include(":app", ":appthemehelper")`.
- `pluginManagement`: `google()`, `mavenCentral()`, `gradlePluginPortal()`.
- Plugin `com.gradle.develocity` 3.19.2 (build scans, publicación desactivada).
- `dependencyResolutionManagement`: `FAIL_ON_PROJECT_REPOS`; repos `google()`, `mavenCentral()`, `jitpack.io`.

### `:app` (`app/build.gradle.kts`, Kotlin DSL)
| Ítem | Valor |
|---|---|
| Plugin Android | `com.android.application` **8.13.0** (catálogo `gradle = "8.13.0"`) |
| Kotlin | **2.1.21** + `org.jetbrains.kotlin.plugin.parcelize` |
| KSP | **2.1.21-2.0.1** (Room y Glide) |
| Navigation SafeArgs | 2.9.0 |
| Gradle wrapper | **8.14.2** (`gradle-8.14.2-bin.zip`) |
| `namespace` / `applicationId` | `code.name.monkey.retromusic` |
| `compileSdk` / `targetSdk` / `minSdk` | **36 / 36 / 24** |
| Java / Kotlin JVM target | **21 / 21** (`sourceCompatibility`, `targetCompatibility`, `jvmTarget`) |
| Versión | `versionCode 10703`, `versionName "7.0.3"` |
| `buildFeatures` | `viewBinding = true`, `buildConfig = true` (sin Compose) |
| `lint` | `abortOnError = true`; warnings: ImpliedQuantity, Instantiatable, MissingQuantity, MissingTranslation, StringFormatInvalid |
| `packaging` | excluye `META-INF/LICENSE`, `META-INF/NOTICE`, `META-INF/java.properties` |
| `buildConfigField` | `GOOGLE_PLAY_LICENSING_KEY` leído de `public.properties` (si falta: string `"GOOGLE_PLAY_LICENSE_KEY missing"`) |

**Flavors** (dimensión `version`):
- `normal`: Play Store. Dependencias `normalImplementation`: `play-services-cast-framework 22.1.0`, `nanohttpd 2.3.1`, `feature-delivery 2.1.0`, `play-review 2.0.2`. Tiene `app/src/normal/AndroidManifest.xml` y código Cast (`CastHelper`, `CastOptionsProvider`, `RetroWebServer` con NanoHTTPD, `AppRater` Play).
- `fdroid`: sin Play Services. Stubs/implementaciones propias en `app/src/fdroid/` (`AbsCastActivity`, `RetroWebServer`, `CastPlayer`, `AppRater`, `extensions.kt`).

**Build types**:
- `release`: `minifyEnabled`, `shrinkResources`, ProGuard; firma tomada de `retro.properties` si existe; si no, usa firma **debug**.
- `debug`: `applicationIdSuffix ".debug"`, `versionNameSuffix " DEBUG"`.

**Reglas duras del repo (`AGENTS.md`)**: usar wrapper; Java 21; `normal` = billing/Cast/Play, `fdroid` = stubs; no referenciar clases `normal` desde `main`; `App.kt` startup + Koin; `MainModule.kt` es el mapa DI; cambios de esquema Room requieren migración real registrada en `Room.databaseBuilder(...).addMigrations(...)`; nada de Compose salvo pedido explícito; no agregar streaming/descarga (es reproductor local).

### `:appthemehelper`
Librería Android propia (`apply plugin: 'com.android.library'`, Groovy, `compileSdk 36`, `minSdk 24`, Java 21). Paquete `code.name.monkey.appthemehelper`: `ThemeStore`, `ThemeStorePrefKeys`, `ATH`, `ATHActivity`, `ATHUtil`, `ColorPalette`, preferencias custom (`ATEColorPreference`, `ATESwitchPreference`, ...), `TintHelper`, `MaterialValueHelper`, `VersionUtils`.

### Dependencias clave (`gradle/libs.versions.toml`, ~45 `implementation`)
- **UI**: Material `1.12.0`, AppCompat `1.7.1`, ConstraintLayout `2.2.1`, RecyclerView `1.4.0`, Preference KTX `1.2.1`, Core KTX `1.16.0`, Splashscreen `1.0.1`, Palette `1.0.0`, Navigation `2.9.0`, Lifecycle `2.9.1`, MediaRouter `1.8.0`, Insetter `0.6.1`, ADVRecyclerView `1.0.0`, FadingEdgeLayout, FastScroll, CircularSeekBar, Snowfall, KeyboardVisibilityEvent, MaterialIntro, SlidableActivity, CustomActivityOnCrash `2.4.0`.
- **Reproducción**: `androidx.media3:media3-exoplayer 1.6.1` (clase `RetroExoPlayer.kt`).
- **DI**: Koin `3.5.6` (`koin-core`, `koin-android`).
- **Datos**: Room `2.7.1` (runtime/ktx/compiler vía KSP); Glide `4.15.1` (+ KSP + okhttp integration); Retrofit `3.0.0` + converter-gson + OkHttp logging `5.0.0-alpha.16`.
- **Tags**: `com.github.Adonai:jaudiotagger:2.3.15` (jitpack).
- **Red**: `org.eclipse.mylyn.github:org.eclipse.egit.github.core:2.1.5` (bug report).
- **Solo catálogo (no cableado en `app/build.gradle.kts`)**: `google-play-billing 7.0.0`, `dhaval2404-imagepicker`.
- **Tests**: no hay suite de tests en el repo.

### CI (`.github/workflows/android.yml`)
- `check`: JDK 21 (Zulu), wrapper validation, `./gradlew lint`.
- `build`: JDK 21 (Zulu), `./gradlew app:assemble`; artefactos `app-fdroid-release.apk` y `app-normal-release.apk`.

---

## 3. Funciones existentes

### 3.1 Reproducción
- `service/MusicService.kt` (~1500 líneas): servicio en primer plano, `MediaSession`, cola persistida (`MusicPlaybackQueueStore`), shuffle/repeat, notificación (`service/notification/PlayingNotification.kt`), sleep timer, playback speed, audio focus, broadcast de cambios (`notifyChange`, línea 628).
- Motor: `service/PlaybackManager.kt`, `service/playback/Playback.kt`, `service/RetroExoPlayer.kt` (Media3 ExoPlayer), crossfade/gapless (`CrossFadePlayer.kt`, `AudioFader.kt`), `ThrottledSeekHandler.kt`, `AudioManagerPlayback.kt`, `MediaButtonIntentReceiver.kt`, `MediaStoreObserver.kt`.
- Integraciones: Android Auto (`auto/AutoMusicProvider`), widgets (`appwidgets/`, 5+ estilos), atajos dinámicos (`appshortcuts/`), Cast (solo flavor `normal`), Drive Mode (`DriveModeActivity`), control por notificación/lockscreen.
- `helper/MusicPlayerRemote.kt` es la fachada que usan fragments/servicios para hablar con `MusicService`.

### 3.2 Editor de tags (básico/medio)
- `activities/tageditor/AbsTagEditorActivity.kt` (460 líneas): lógica común, lectura/escritura de campos.
- `SongTagEditorActivity.kt` (213) + `activity_song_tag_editor.xml`; `AlbumTagEditorActivity.kt` (217) + `activity_album_tag_editor.xml`.
- `TagWriter.kt` (223): **único punto de escritura**. `writeTagsToFiles(context, AudioTagInfo)` (línea 53) usa jaudiotagger (`AudioFileIO.read`, `tagOrCreateAndSetDefault`, `setField`, `audioFile.commit()` línea 107); `writeTagsToFilesR` (línea 132) variante que devuelve archivos; artwork con `AndroidArtwork` + `createAlbumArtFile`/`insertAlbumArt`/`deleteAlbumArt` (`MusicUtil`); al final `MediaScannerConnection.scanFile` para refrescar MediaStore.
- Modelo: `model/AudioTagInfo.kt` = `filePaths: List<String>?`, `fieldKeyValueMap: Map<FieldKey, String>?`, `artworkInfo: ArtworkInfo?`.
- Campos que edita hoy (`FieldKey`): `TITLE`, `ARTIST`, `ALBUM_ARTIST`, `ALBUM`, `GENRE`, `YEAR`, `TRACK`, `DISC_NO`, `COMPOSER`, `LYRICS` + portada.
- Entradas: `SongMenuHelper.kt` (menú de canción, multi-selección) y `fragments/base/AbsPlayerFragment.kt:162`.
- Limitaciones: no edita ReplayGain/BPM/comment/custom tags, no hay batch editor con diff/preview ni undo, no hay búsqueda online de tags (Last.fm/Deezer solo muestran biografía/portada), no hay manejo de archivos SAF-only (Android 10+ puede impedir escribir por path directo; `activities/saf`, `SAFUtil` solo cubren selección de carpeta).

### 3.3 Letras
- `fragments/lyrics/LyricsFragment.kt` (373) + `fragments/player/CoverLyricsFragment.kt` (portada con letra).
- Vistas custom: `lyrics/LrcView.java` (626), `CoverLrcView.kt` (581), parser `Lrc.java`, `LrcEntry.java`, `LrcUtils.java` (LRC sincronizado, arrastrar para buscar, click en línea).
- Fuentes (`util/LyricUtil.kt`): tag embebido (`FieldKey.LYRICS`), archivo `.lrc` junto al audio o en `/RetroMusic/lyrics/`, edición manual de letra normal (se guarda como tag) y sincronizada (archivo vía MediaStore/SAF).
- Fallback: abrir búsqueda de Google; **no descarga letras online**. `network/LyricsService.kt` define `LyricsRestService.getLyrics(artist,title)` pero **no se usa** en ningún lado (código muerto) → punto de enganche listo para LRCLIB/Genius/etc.

### 3.4 Scrobbling
- **No hay scrobbling propio** (ni Last.fm auth ni envío de scrobbles).
- Contrato pasivo para apps externas: `MusicService.sendPublicIntent` (línea 1027) emite broadcasts sticky con acciones traducidas a `com.android.music.*`:
  - `...metachanged`, `...queuechanged`, `...playstatechanged` (constantes en líneas 1469-1473; el comentario advierte no cambiarlas porque rompen last.fm).
  - Extras: `id`, `artist`, `album`, `track`, `duration`, `position`, `playing`, `scrobbling_source = code.name.monkey.retromusic`.
- `notifyChange(what)` (línea 628) llama `handleAndSendChangeInternal` + `sendPublicIntent` en cada cambio de estado/cola/metadata.
- `MediaSession` actualizada con metadata (título, artista, álbum, portada) en `updateMediaSessionMetaData` (línea 1070) y estado en `updateMediaSessionPlaybackState` (línea 1044).
- Last.fm: `Constants.kt:33 AUDIO_SCROBBLER_URL = "https://ws.audioscrobbler.com/2.0/"`; `network/LastFMService.kt` + `RetrofitClient.kt:59-73` solo exponen `artist.getInfo` / `album.getInfo` (biografía, listeners, playcount) usados en `fragments/artists/AbsArtistDetailsFragment.kt:175-192` y `AlbumDetailsFragment.kt:265-284`. Sin API key ni session.

### 3.5 Ecualizador
- **No existe implementación interna**. `fragments/settings/AudioSettings.kt` (`hasEqualizer()`, línea 69) resuelve `AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL`; `NavigationUtil.openEqualizer` (`NavigationUtil.kt:61-79`) lanza ese intent con `EXTRA_AUDIO_SESSION = MusicService.audioSessionId`.
- `AndroidManifest.xml` declara `<queries><package android:name="com.android.musicfx"/></queries>` por visibilidad de paquetes en A11+.
- Si el dispositivo no trae panel de efectos (común en AOSP), la preferencia queda deshabilitada ("No equalizer found"). `pref_audio.xml` key `equalizer`; `menu_player.xml` `action_equalizer`.
- Oportunidad: implementar EQ propio con `android.media.audiofx.Equalizer`/`BassBoost`/`LoudnessEnhancer` atado al `audioSessionId` de ExoPlayer.

### 3.6 Temas y apariencia
- Módulo `appthemehelper`: `ThemeStore` (SharedPreferences de tema), `ThemeStorePrefKeys`, `ATH*` (Activities/Preference widgets), `ColorPalette`, `MaterialValueHelper`.
- `util/theme/ThemeManager.kt`, `ThemeMode.kt`; `util/ColorUtil.java`, `RetroColorUtil.java`, `util/color/`.
- `pref_general.xml`: `accent_color`, `adaptive_color_app`, `black_theme`, `material_you` (Material You / dynamic color A12+), `wallpaper_accent` (`helper/WallpaperAccentManager.kt`), `custom_font`, `general_theme`, `desaturated_color`, `category_color`.
- Paleta extraída de la portada (`glide/palette/`, `Palette` API) y 26 estilos de pantalla "Now Playing" (`fragments/player/*`) con preferencias (`NowPlayingScreenPreferenceDialog`, `AlbumCoverStylePreferenceDialog`), `values-night`, blur/blurred album art, snowfall.
- `App.kt` inicializa tema por defecto (deep purple) si no está configurado.

### 3.7 Biblioteca
- **MediaStore**: `repository/SongRepository.kt`, `AlbumRepository.kt`, `ArtistRepository.kt`, `GenreRepository.kt`, `SearchRepository.kt`, `SortedCursor.java`/`SortedLongCursor.java`, `TopPlayedRepository.kt`, `LastAddedSongsRepository.kt`. `MusicService` registra `MediaStoreObserver`.
- **Room** (`playlist.db`, versión **24**): entidades registradas `PlaylistEntity`, `SongEntity`, `HistoryEntity`, `PlayCountEntity`; `RoomMigrations.kt` solo `MIGRATION_23_24` (registrada en `MainModule.kt`); `exportSchema = false`. `LyricsEntity`/`LyricsDao` y `BlackListStoreEntity`/`Dao` existen en `db/` pero **no están en `@Database`** (el blacklist activo usa `providers/BlacklistStore.java`).
- **Legado SQLite** (sigue en uso en `MusicService.kt:1173-1176`): `providers/HistoryStore.java` (tabla `recent_history`: id, `time_played` ms) y `providers/SongPlayCountStore.java` (score, contadores semanales), `MusicPlaybackQueueStore.java`.
- **UI**: `fragments/home/` (secciones configurables vía `pref_ui.xml` `library_categories`), `songs/ albums/ artists/ genres/ playlists/ folder/ search/ queue/`, smart playlists (`model/smartplaylist`), blacklist/filtro (`pref_advanced.xml`), backup/restore (`fragments/backup/BackupFragment`, `BackupViewModel`, `RestoreActivity`), SAF (`activities/saf/SAFGuideActivity.java`, `util/SAFUtil.java`), búsqueda por voz (`RecognizerIntent` en `SearchFragment.kt:213`).
- Tabs/orden por preferencias: `preferences/LibraryPreference.kt`.

### 3.8 Otros
Android Auto (`auto/`), widgets (`appwidgets/`), atajos (`appshortcuts/`), crash handler (`CustomActivityOnCrash` → `ErrorActivity`), bug report (`activities/bugreport`, GitHub API), `ShareInstagramStory`, `SupportDevelopmentActivity`, `LicenseActivity`, `WhatsNewFragment`, notificación con portada.

---

## 4. Puntos de inserción para nuevas funciones

### 4.1 Editor de tags avanzado
| Punto | Archivo / línea | Uso |
|---|---|---|
| UI de campos | `activities/tageditor/SongTagEditorActivity.kt`, `AlbumTagEditorActivity.kt`, `AbsTagEditorActivity.kt`, layouts `activity_song_tag_editor.xml` / `activity_album_tag_editor.xml` | agregar inputs nuevos (ReplayGain, BPM, comment, letra, custom) y leerlos en `fillViewsWithFileTags()` |
| Modelo | `model/AudioTagInfo.kt` | ya es genérico (`Map<FieldKey,String>` + `filePaths`); agregar claves nuevas no requiere cambiar estructura |
| Escritura | `TagWriter.kt:53` (`writeTagsToFiles`) y `:132` (`writeTagsToFilesR`) | **punto único** para validar/normalizar, escribir `FieldKey` extra con `tag.setField`, artefactos de portada y `audioFile.commit()` + `MediaScannerConnection.scanFile` |
| Portada | `AudioTagInfo.artworkInfo`, `MusicUtil.createAlbumArtFile/insertAlbumArt/deleteAlbumArt` | reemplazo/extracción de arte |
| Disparadores | `helper/menu/SongMenuHelper.kt:97`, `fragments/base/AbsPlayerFragment.kt:162` | abrir editor desde menú de canción / player |
| Online metadata | `network/LastFMService.kt`, `network/DeezerService.kt`, `network/RetrofitClient.kt`, `MainModule.kt` (`networkModule`) | agregar `iTunes/Deezer/LRCLIB` como servicios Retrofit + ViewModel; patrón ya probado en el proyecto hermano `TagFlow` |
| SAF / Android 10+ | `activities/saf`, `util/SAFUtil.java` | si el archivo no es escribible por path, usar `DocumentFile`/`ContentResolver` o pedir carpeta SAF |
| Dependencia | `gradle/libs.versions.toml` + `app/build.gradle.kts` | jaudiotagger 2.3.15 soporta MP3/FLAC/OGG/M4A/WAV; agregar `androidx.documentfile` si se usa SAF |

Riesgo: escribir tags modifica archivos del usuario → hacer backup/undo, correr en `Dispatchers.IO` (regla AGENTS.md) y re-escanear MediaStore.

### 4.2 Estadísticas / "Wrapped"
| Punto | Archivo / línea | Uso |
|---|---|---|
| Evento de reproducción | `service/MusicService.kt:1158` (`META_CHANGED`), `:1138` (`PLAY_STATE_CHANGED`), `:1173-1177` (HistoryStore + SongPlayCountStore) | único lugar donde ya se registra historial y play count; añadir aquí el registro de eventos enriquecido (timestamp, `ms_played`, completion) |
| Heurística actual | `service/SongPlayCountHelper.kt` (`shouldBumpPlayCount` = 50% de duración; el bump del tema anterior se hace en el siguiente `META_CHANGED`) | corregir/extender: contar skips, tiempo real escuchado, `completed` |
| Persistencia | `db/HistoryEntity.kt`, `db/PlayCountEntity.kt`, `db/HistoryDao.kt`, `db/PlayCountDao.kt`, `db/RetroDatabase.kt` (v24, `@Database(entities=[...])`), `db/RoomMigrations.kt`, `MainModule.kt` (`roomModule`: `addMigrations(MIGRATION_23_24)` y factories de DAOs) | nueva tabla `play_events` ⇒ subir versión a 25, agregar `Entity`/`Dao`, incluirla en `entities`, migración real y registrar en `addMigrations` + factory en `roomModule` |
| Legado | `providers/HistoryStore.java` (`recent_history.time_played`), `providers/SongPlayCountStore.java` (`play_count_score`, semanas) | fuentes ya existentes para estadísticas retroactivas (sin duración escuchada) |
| Agregación | `repository/TopPlayedRepository.kt` (topTracks/topAlbums/topArtists/recentlyPlayed/notRecentlyPlayed) | ampliar con consultas por rango de fechas/artista/género |
| UI | `fragments/home/`, `fragments/songs/`, `model/Home.kt`, `HomeSection.kt`, `res/navigation/main_graph.xml`, `fragments/settings/MainSettingsFragment.kt` | nueva entrada "Estadísticas/Wrapped", fragment + SafeArgs + ViewModel en `MainModule.viewModules` |
| Export | `activities/ShareInstagramStory.kt`, `util/Share.kt` | compartir imagen resumen (compose/Canvas) |

Cuidado: `HistoryStore` se escribe en cada `META_CHANGED` y el bump de play count usa el `songPlayCountHelper.song` previo (no el actual): al diseñar Wrapped hay que definir si el evento cuenta al 50%, al 90% o al terminar.

### 4.3 Integración Pano Scrobbler
| Punto | Archivo / línea | Uso |
|---|---|---|
| Broadcast legacy | `MusicService.kt:1027-1042` (`sendPublicIntent`) y `:1469-1476` (constantes `metachanged`, `queuechanged`, `playstatechanged`) | Pano Scrobbler consume el contrato `com.android.music.*` (scrobbler broadcast) y `scrobbling_source`; no tocar los nombres; opcional agregar extras (albumArtist, trackNumber) y emitir en seek/pause si falta |
| Disparo | `MusicService.kt:628` (`notifyChange`) | todas las transiciones pasan por acá; verificar que `PLAY_STATE_CHANGED` se dispare en play/pause reales (lo hace `handleChangeInternal`) |
| MediaSession | `MusicService.kt:1070` (`updateMediaSessionMetaData`), `:1044` (`updateMediaSessionPlaybackState`) | Pano también lee sesión/notificación (Notification Listener); asegurar metadata completa (title, artist, album, duration, artwork) |
| Config/UI | `res/xml/pref_audio.xml` o `pref_advanced.xml`, `AudioSettings.kt` / `OtherSettingsFragment.kt` | toggle "Compatibilidad scrobblers externos", explicación, botón para abrir Pano Scrobbler |
| Scrobbling nativo opcional | `network/LastFMService.kt`, `network/RetrofitClient.kt:59-73`, `Constants.kt:33`, `MainModule.kt` (`networkModule`) | implementar `auth.getMobileSession` + `track.scrobble` con API key propia (no hay credenciales en el repo) |
| Evento de umbral | `service/SongPlayCountHelper.kt` + `MusicService.kt:1173` | disparar scrobble al superar ~50% o 4 min (regla Last.fm) |

Hoy la integración con Pano es **pasiva**: depende de que Pano escuche los broadcasts `com.android.music.*` y/o la MediaSession; el repo no tiene código específico de Pano. Verificar en dispositivo con Pano instalado (no hay tests).

### 4.4 Reconocimiento de audio
- **No existe nada** (solo `RecognizerIntent` de voz para buscar en `SearchFragment.kt:213`). No hay NDK, ni Chromaprint, ni SDK de ACRCloud/AudD.
- Puntos de inserción:
  1. **Captura**: nuevo servicio en primer plano (`FOREGROUND_SERVICE_MICROPHONE`, permiso `RECORD_AUDIO` en `AndroidManifest.xml`; permisos se piden en `activities/PermissionActivity.kt`) o `AudioPlaybackCapture` (API 29+) con `MediaProjection` para audio interno. Alternativa simple: botón "reconocer" que graba unos segundos con `AudioRecord`.
  2. **Gatillo UI**: `res/menu/menu_player.xml` (`action_*`), handler en `fragments/base/AbsPlayerFragment.kt` / `helper/menu/`, y pantalla en `fragments/lyrics/` o un fragment nuevo.
  3. **Red**: servicio Retrofit en `network/` + `networkModule` de `MainModule.kt` (patrón `provideLastFmRetrofit`/`provideDefaultCache`), credenciales en `local.properties`/`BuildConfig`.
  4. **Resultado**: mostrar en diálogo/overlay; si se acepta, escribir tags con `TagWriter.writeTagsToFiles` (reutiliza el pipeline de edición).
  5. **Nativo on-device** (fingerprint tipo Chromaprint): requeriría NDK + librería nativa; en este entorno aarch64/Android es un build extra que no está configurado.
- Privacidad: es un reproductor 100% local; cualquier envío de audio a la nube debe ser opt-in explícito.

---

## 5. Cómo se compila

### Requisitos reales (según los archivos del repo)
- **JDK 21** (obligatorio: `sourceCompatibility/targetCompatibility 21`, `jvmTarget 21`; CI usa `java-version: 21`, distribución Zulu).
- **Android SDK Platform 36** (`compileSdk = 36`, `targetSdk = 36`) y build-tools acordes (AGP 8.13.0).
- **Gradle 8.14.2** vía wrapper (`./gradlew`), no hace falta instalarlo aparte.
- Red para: `services.gradle.org` (distribución), `dl.google.com/dl/android/maven2` + `maven.google.com`, `repo.maven.apache.org` (Maven Central), `plugins.gradle.org`, `jitpack.io`.
- AGP 8.13.0 + Kotlin 2.1.21 + KSP 2.1.21-2.0.1 (KSP genera código de Room y Glide; sin KSP falla la compilación).
- Opcional: `local.properties` con `sdk.dir=...` (o variables `ANDROID_HOME`/`ANDROID_SDK_ROOT`).
- Opcional: `public.properties` (`GOOGLE_PLAY_LICENSE_KEY=...`) y `retro.properties` (`storeFile`, `keyAlias`, `storePassword`, `keyPassword`). Sin ellos compila igual: clave `"GOOGLE_PLAY_LICENSE_KEY missing"` y release firmado con debug.

### Comandos
```sh
# debug F-Droid (sin Play Services, firma debug) — el más liviano
./gradlew :app:assembleFdroidDebug
# debug Play
./gradlew :app:assembleNormalDebug
# lint (CI)
./gradlew lint
# build completo (CI produce los dos release)
./gradlew app:assemble
```
Salidas: `app/build/outputs/apk/<flavor>/<buildType>/app-<flavor>-<buildType>.apk`.

---

## 6. Estado de este entorno y riesgos de compilar en Alpine proot

### Medido el 2026-12-20
| Ítem | Estado |
|---|---|
| SO | Alpine Linux 3.21.9, `aarch64`, proot (Android), kernel 5.4 |
| Recursos | 8 núcleos, 7432 MB RAM total (**~3.3 GB disponibles** al inicio), disco 33.7 GB libres (85% usado) |
| JDK | **OpenJDK 17.0.18** (`/usr/lib/jvm/java-17-openjdk`). **JDK 21 NO instalado**. `apk search openjdk21` → `openjdk21-21.0.10_p7-r0` disponible en repos Alpine |
| Gradle | wrapper funciona: `./gradlew --version` → **Gradle 8.14.2**, exit 0 (se descargó a `/public/.gradle/wrapper`). Corre sobre JVM 17 |
| SDK Android | existen `/opt/android-sdk` y `/opt/android-sdk-local` (no `ANDROID_HOME` exportado por defecto) |
| Plataformas instaladas | **solo `android-35`** (en ambos SDK) — **falta `android-36`** |
| Build-tools instalados | `35.0.0` y `34.0.0`; `file` dice **ELF x86-64** en todos los binarios (`aapt2`, `aapt`, `zipalign`) → no corren en aarch64 |
| cmdline-tools | `sdkmanager` 12.0 funciona (wrapper sh+Java); `--list` remoto OK y **ofrece `platforms;android-36` y `build-tools;36.0.0`**. Licencias presentes |
| Restos previos | `build-tools_aarch64.zip` y `build-tools/35.0.0/aapt2-aarch64.jar` son **archivos de 0 bytes** (intento incompleto anterior) |
| Emulación x86-64 | sin `qemu-x86_64`, sin `box64`, sin `binfmt_misc` |
| `aapt2` en Maven (AGP 8.13.0-13719691) | `linux` → HTTP 200; **`linux-arm64` → 404; `linux-aarch64` → 404**; osx/windows 200. Solo existe binario Linux **x86-64** |
| Repos Alpine | no hay paquetes `aapt2`/`zipalign`/`android-sdk` |
| Proyectos previos | `TagFlow` (otro proyecto Android) fue compilado **en GitHub Actions**, no localmente; `local.properties` apunta a `/opt/android-sdk` |

### Riesgos (ordenados por impacto)
1. **`aapt2` sin binario aarch64 (bloqueante principal)**. AGP descarga `com.android.tools.build:aapt2:8.13.0-13719691:linux` (x86-64 verificado) y no hay artefacto `linux-arm64`/`linux-aarch64` (404). En aarch64 falla con `Exec format error`. Los `build-tools` instalados también son x86-64. Mitigación posible: conseguir un `aapt2` nativo aarch64 (p. ej. paquete de Termux o prebuilt de AndroidIDE) y pasarlo con `android.aapt2FromMavenOverride=/ruta/aapt2` en `gradle.properties` o `-P`; probablemente también haga falta `zipalign`/`aidl` nativos o que AGP use `zipflinger` (Java) para alinear. No hay paquete Alpine; no instalar sin confirmar.
2. **JDK 17 vs Java 21**. El build exige nivel 21; con JDK 17 falla kotlinc/javac (`invalid source release: 21` / `Unknown JVM target version: 21`). Mitigación: `apk add openjdk21` (existe en repos) y `JAVA_HOME=/usr/lib/jvm/java-21-openjdk`. Es un cambio de sistema, no del repo.
3. **Falta Android SDK Platform 36**. Solo hay `android-35`. Mitigación: `sdkmanager "platforms;android-36" "build-tools;36.0.0"` en `/opt/android-sdk-local` (~150–250 MB). AGP también puede autodescargar si `android.builder.sdkDownload=true` (default) y las licencias están aceptadas. aun así serían binarios x86-64 → vuelve al riesgo 1.
4. **RAM insuficiente para el build**. `gradle.properties` fija `-Xmx4g` + `parallel=true` + KSP + Kotlin daemon; con ~3.3 GB disponibles y el `opencode serve`/Android corriendo, hay riesgo de OOM/swap/lmk. Mitigación: `./gradlew ... -Dorg.gradle.jvmargs="-Xmx2g" --no-daemon --max-workers=2` (sin tocar el repo) y liberar RAM (cerrar Chromium, no lanzar agentes).
5. **Disco y tiempo**. 33.7 GB libres alcanzan (~2–4 GB entre Gradle caches, SDK 36, build outputs), pero la flash es lenta y la primera compilación descarga cientos de MB (AGP, Kotlin, KSP, AndroidX, Media3, Glide, Room, Koin, jaudiotagger desde jitpack) y puede tardar decenas de minutos.
6. **Red / Jitpack**. Verificado acceso a `services.gradle.org`, `dl.google.com` (Maven + sdkmanager) y `gradlePluginPortal` vía plugin develocity; restan Maven Central y jitpack (jaudiotagger, advrecyclerview, fadingedgelayout, snowfall, etc.). Un fallo de jitpack corta la resolución.
7. **Sin firmas/secretos**. No existen `public.properties` ni `retro.properties`: el release usa firma debug y la licencia Play queda como `"GOOGLE_PLAY_LICENSE_KEY missing"` (no rompe el build). No crear claves reales.
8. **Propiedades deprecadas / plugins**. `org.gradle.unsafe.configuration-cache=true` (deprecada en Gradle 8.x) y `org.gradle.configureondemand=true` pueden emitir warnings o incompatibilidades con KSP; el plugin `com.gradle.develocity` requiere red en la primera configuración.
9. **Flavor `normal`** arrastra Play Services/Cast (más descargas); para pruebas locales conviene `fdroidDebug`.
10. **Sin tests**. La única verificación es compilar + `lint`; no hay tests unitarios/instrumentados en el repo.

### Conclusión de viabilidad
- **Compilación local en este proot**: bloqueada hoy por JDK 21 ausente, Platform 36 ausente y, sobre todo, `aapt2` x86-64. Con JDK 21 + SDK 36 descargables se podría intentar, pero sin un `aapt2` aarch64 nativo (override) el build de recursos no va a correr; sumado a RAM justa.
- **Alternativa robusta**: build remoto en **GitHub Actions** (el propio repo ya tiene `.github/workflows/android.yml` con JDK 21 y `./gradlew app:assemble` en `ubuntu-latest` x86-64), o máquina x86-64. Requiere subir el código a un fork/repo con Actions.
- **Para modificar código sin compilar local**: se puede editar y validar sintaxis/estilo, pero no garantizar el build hasta usar CI o un entorno con `aapt2` aarch64.

---

## 7. Verificación ejecutada

| Comando | Resultado | Exit |
|---|---|---|
| `git clone --depth 1 https://github.com/RetroMusicPlayer/RetroMusicPlayer` en `/public/projects` | OK (1139 archivos, ~70 MB) | 0 |
| `git -C /public/projects/RetroMusicPlayer log -1 --oneline` | `41af88d perf: count genre songs with one query on Android 11+ (#2080)` | 0 |
| `ls /public/projects/RetroMusicPlayer` | `AGENTS.md CODE_OF_CONDUCT.md CONTRIBUTING.md FAQ.md LICENSE.md README.md app appthemehelper assets build.gradle.kts ci_signing_setup.sh crowdin.yml fastlane gradle gradle.properties gradlew gradlew.bat renovate.json screenshots settings.gradle.kts spotless.license.kt` | 0 |
| `grep -r "scrobble" --include=*.kt /public/projects/RetroMusicPlayer \| head` | **falla en este entorno**: el `grep` es BusyBox 1.37 y no soporta `--include` (`grep: unrecognized option: include=*.kt`) | 2 |
| Equivalente sin `--include`: `find app/src/main/java -name '*.kt' -exec grep -Hn "scrobble" {} + \| head` | coincidencias en `Constants.kt:33`, `AlbumDetailsFragment.kt:278-283`, `AbsArtistDetailsFragment.kt:187-191`, `RetrofitClient.kt:65`, `MusicService.kt:1026,1037,1470` (todas `scrobbles`/`scrobbling`/`audioscrobbler`; no hay envío de scrobbles) | 0 |
| `grep -rni "scrobbl" app/src/main/java \| head` | mismas coincidencias (70 en todo el repo contando `strings.xml` de traducciones con `scrobbles_label`) | 0 |
| `./gradlew --version` (JAVA_HOME=JDK 17) | Gradle 8.14.2 OK | 0 |
| `sdkmanager --list` | ofrece `platforms;android-36` y `build-tools;36.0.0`; instalados solo 35/35.0.0 | 0 |
| `curl -I` aapt2 Maven (linux / linux-arm64 / linux-aarch64 / osx / windows) | 200 / 404 / 404 / 200 / 200 | 0 |
| `file` sobre aapt2 instalados | `ELF 64-bit ... x86-64` | 0 |
| `apk search openjdk21` | `openjdk21-21.0.10_p7-r0` disponible (no instalado) | 0 |

### Archivos tocados
- **Único archivo nuevo**: `/public/projects/RetroMusicPlayer/ANALYSIS.md` (este documento).
- **Código fuente del repo: sin modificaciones** (`git status --short` solo muestra `?? ANALYSIS.md`).
- Efectos colaterales del entorno: el clone creó `/public/projects/RetroMusicPlayer/.git`; `./gradlew --version` descargó la distribución Gradle 8.14.2 en `/public/.gradle/wrapper`; `sdkmanager --list` actualizó `/opt/android-sdk-local/.knownPackages` y creó `/public/.gradle` (native/notifications si no existían). No se instaló JDK 21, ni SDK 36, ni se tocó `/opt`.
