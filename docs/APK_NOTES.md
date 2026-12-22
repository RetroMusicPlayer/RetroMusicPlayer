# APK Notes — Automatic Tag Editor (AutomaTag)

**Fecha:** 21-dic-2026
**APK analizado:** `/public/projects/TagFlow/AutomaTag.apk (2)` (10.753.836 bytes)
**SHA-256:** `8deb6dfaabd41d79ea44867e04d9da915c8c8a280c714c9d4b5a0c1af98fcb62`
**Copia idéntica:** `/public/projects/TagFlow/AutomaTag.apk` (mismo SHA-256, 5-dic-2026)
**Nota:** `AutomaTag.apk` es el APK de **Automatic Tag Editor** (AutomaTag), la app de referencia para este proyecto.

---

## 1. Identidad

| Campo | Valor |
|---|---|
| Package | `com.fillobotto.mp3tagger` |
| App / marca | **AutomaTag** — Automatic Tag Editor (automatag.com) |
| Versión | `2.2.4.16` (versionCode `771`) — confirmado con pyaxmlparser |
| minSdk / targetSdk | `19` / `34` (Android 4.4 → Android 14) |
| Fabricante / firma | Fillobotto (META-INF/MOD_SIGN.*) |
| Web / comunidad | automatag.com, facebook.com/automatagapp, t.me/AutomaTagOfficial |
| Monetización | Google Play Billing + AdMob + Firebase (Analytics/Crashlytics/Remote Config) |
| Permisos clave | `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_AUDIO`, `READ/WRITE_EXTERNAL_STORAGE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, `QUERY_ALL_PACKAGES`, `BILLING`, `ACCESS_ADSERVICES_*`, `AD_ID` |
| Android | minSdk 19, targetSdk 34; `READ_MEDIA_AUDIO` y `POST_NOTIFICATIONS` para Android 13+; `requestLegacyExternalStorage` presente |

> Observación: el APK está **ofuscado parcialmente**. Los nombres de clases propias se conservan en paquetes `activities`, `services`, `helpers`, `objects`, `fragments`, `adapters`, `cloud`, `tasks`, `ui`; el resto (R8) usa `a`, `b`, `c0`, `d5`, etc. No hay `apktool`/`jadx` en el entorno; el análisis se hizo con `unzip`, `strings` y Python sobre DEX/recursos.

---

## 2. Estructura extraída

- `classes.dex` (8,7 MB), `classes2.dex` (7,7 MB), `classes3.dex` (98 KB).
- `resources.arsc`, `AndroidManifest.xml` binario, `res/`, `assets/` (solo `dexopt`).
- NATIVAS (`lib/arm64-v8a` y `armeabi-v7a`):
  - `libchromaprint.so` + `libchromaprint-wrapper.so` → **Chromaprint** (fingerprint acústico) vía JNI (`objects/Chromaprint`).
  - `libtaglib.so` → **TagLib** nativo para leer/escribir tags (wrapper `helpers/tag/*`).
  - `libucd.so` → soporte de charset/Unicode (`helpers/media/CharsetDetector`).
  - `libauth-2.so` → `Java_helpers_Auth_isOriginal` (verificación de licencia/compra).

---

## 3. Componentes Android

### Actividades
`AutomaActivity`, `HomeActivity`, `MainActivity`, `SongActivity`, `SettingsActivity` (fragmentos `GeneralPrefsFragment`, `TaggingPrefsFragment`, `RenamingPrefsFragment`, `NotificationPrefsFragment`, `CustomizationPrefsFragment`, `AdvancedPrefsFragment`), `IntroActivity`, `PurchaseActivity`, `FeedbackActivity`, `FaqActivity`, `SupportActivity`.

### Servicios
- `services.AutoSearchService` — búsqueda automática de metadatos/portadas.
- `services.AutoTagService` — modo automático (aplica tags en lote).
- `services.MatchService` — emparejamiento canción↔resultado.
- `services.StorageScannerService` — escaneo de almacenamiento.
- `services.TagReaderService` / `services.TagWriterService` — lectura/escritura de tags.
- `services.ContentObserverService` — observa cambios de contenido.
- `cloud.NotificationService` — notificaciones push (Firebase).

### Base de datos local (SQL de strings)
```sql
CREATE TABLE IF NOT EXISTS pending_tag (
  _id INTEGER PRIMARY KEY AUTOINCREMENT,
  file_path TEXT, title TEXT, artist TEXT, album TEXT, album_artist TEXT,
  genre TEXT, year TEXT, track_no TEXT, track_count TEXT, disc_no TEXT,
  disc_count TEXT, art TEXT, lyrics TEXT, status INTEGER DEFAULT 0
)
```
Cola de tags pendientes/por revisar en modo batch.

---

## 4. APIs y fuentes externas detectadas

| Fuente | Uso | Evidencia |
|---|---|---|
| `http://automatag.com/api/get_best_match.php?` | Mejor coincidencia de tag (backend propio) | URL en DEX |
| `http://automatag.com/api/get_fingerprint.php?d=` | Lookup de huella acústica en backend | URL en DEX |
| `http://automatag.com/api/submit.php?` | Envío de tags a la base comunitaria | URL + strings "submission" |
| `http://automatag.com/api/feedback.php`, `log.php`, `verify_purchase.php` | Feedback, logs, verificación de compra | URLs en DEX |
| **AcoustID** | Respuesta de lookup (`objects/acoustIdResponse`, `helpers/Auth`, `getApiKey`) | Clases/objetos |
| **Chromaprint** | Huella local (`objects/Chromaprint`, `libchromaprint*.so`) | JNI |
| **Deezer** | `https://api.deezer.com/2.0/search?q=`, `/2.0/track/` | URLs en DEX |
| **iTunes Search** | `https://itunes.apple.com/search?` (con país configurable `itunesCountries`) | URL + preferencias |
| **TagLib** | Escritura de tags | `libtaglib.so` |
| **Google Play Billing / AdMob / Firebase** | Compras, ads, analítica, crashlytics | Manifest/DEX |

No se detectaron MusicBrainz, Discogs ni Last.fm en el APK.

---

## 5. Funcionalidades (strings y clases)

### Modos de trabajo
- **Fully automatic / Complete automatic**: busca la mejor coincidencia de cada canción, opcionalmente pide revisar la lista y aplica todo; se puede minimizar la app.
- **Semi-automatic**: muestra solo la mejor coincidencia por canción; el usuario salta o aplica.
- **Manual** (`SongActivity`, `SongBottomFragment`, `tagsAdapter`, `coversAdapter`): edición por canción.
- **Batch/fragmentos** `fragments/batch/Automa0Fragment`, `Automa4Fragment`, `Automa5Fragment` (cola y revisión).

### Fingerprinting
- Preferencias: **Use fingerprinting as last chance**, **Always use fingerprinting**, **Fingerprinting disabled**.
- Progreso y estados: "Calculating fingerprint", "Matching fingerprint", "Fingerprint audio", "Fingerprint audio recognition allows AutomaTag to match songs depending on the real audio content even though the songs haven't any metadata yet!".
- Es una función **premium** (`purchase_fingerprint_*`, `alert_buy_fingerprint`, `fingerprint_required`).

### Portadas
- **Cover web lookup**, **Paste cover web URL**, **Download artwork**, **Remove artwork**, **Add cover from gallery**, **Save cover to memory**.
- Búsqueda por iTunes/Deezer; `coverTagsAdapter`, `coversAdapter`, `item_cover`, `item_cover_gallery`.
- Avisos sobre el bug de Android al reutilizar portadas en canciones sin álbum.
- `Artwork resizing` y `cover_size`.

### Letras (BETA)
- `Lyrics (BETA)`, `Lyrics look up`, `lyrics_clipboard_action`, `lyrics_popup`, `song_label_lyrics`.
- Edición/pegado desde portapapeles; no hay indicios de letras sincronizadas (LRC/SYLT) en esta versión.

### Organización de archivos
- **Renombrado automático** al editar un tag (`preference_file_renaming`, `renameModes`, `renameModeValues`, `preference_renaming_patterns`, `preference_renaming_digits`).
- **Corrección automática de extensiones** faltantes/erróneas (`preference_extension_correction`).
- **Filtros de carpetas** (`preference_folder_filters`, `FolderFilterAdapter`) para limitar el escaneo.
- Autocompletado de álbumes/artistas/géneros (`preference_autocomplete_albums/artists/genres`).

### Ajustes y otros
- `SettingsActivity` con pestañas: General, Tagging, Renaming, Notifications, Customization, Advanced.
- Preferencias: `preference_id3`, `preference_match`, `preference_cache`, `preference_itunes_country`, `preference_resize`, `preference_theme`, `preference_log_title`, `preference_translation`, `preference_news_sub`, `preference_notifi_*`.
- Feedback/comunidad: `FeedbackActivity`, `submit.php`, advertencia "tag submissions are rated by other users".
- Intro/onboarding con explicación de permisos SAF ("Show internal storage", selección de SD/interna).

---

## 6. Qué sirve de plantilla para RetroMusicPlayer

| Idea de AutomaTag | Aplicación en nuestro proyecto |
|---|---|
| Fingerprint local con Chromaprint + lookup AcoustID | Motor de identificación para A4/C1; JNI o librería Kotlin/NDK |
| Backend de coincidencias + cola `pending_tag` | Inspiración para cola de revisión batch (tag editor A4) |
| Modos automático/semi-automático | UX del tag editor y del flux de IA (Regla 3) |
| Preferencias "fingerprint como último recurso" | Estrategia de fallback: tags → MusicBrainz → huella → IA |
| Lookup de portadas iTunes/Deezer + URL manual | Fallback de portada (A5) |
| Renombrado por patrones + corrección de extensiones | Fase posterior, no destructiva (H3) |
| Filtros de carpetas | Escaneo selectivo y baúl (F1/F2) |
| Letras con lookup/pegado | B3 (descarga online) |
| `pending_tag` y estados | Base para revisión y undo |
| TagLib nativo | Complemento/alternativa a jaudiotagger en RetroMusicPlayer |

---

## 7. Hallazgos de la descompilación (jadx 1.5.0, 91 % de 5040 clases)

- `objects/Chromaprint.java`: wrapper JNI sobre `libchromaprint.so` + `libchromaprint-wrapper.so`. Métodos nativos: `create/destroy/feed/finish/getFingerprint/getRawFingerprint/getApiKey(Context)`. Carga `System.loadLibrary("chromaprint")` y `"chromaprint-wrapper"` en bloque estático.
- `objects/AcoustIDItem.java`: modelo de respuesta AcoustID con Gson: `artists`, `title`, `genre`, `year`, `album`, `group_artists`, `track_position`, `cover` (portada), `meta_id`. Implementa `Parcelable`.
- `objects/MusicbrainzItem.java`: modelo MusicBrainz con `provider = "musicbrainz"`, campos `id`, `score`, `title`, `date`, `artist_credit` (lista de `artist_credit.artist`). Implica que el APK consulta MusicBrainz (aunque la URL de backend principal sea `automatag.com/api/*`).
- `objects/acoustIdResponse.java`: contenedor de respuesta de lookup de huella.
- `services/TagReaderService.java` + `services/TagWriterService.java`: servicios de lectura y escritura de tags en segundo plano (hilo único / Executor single-thread), con `ReadProcess`/`WriteProcess` y receptores de resultado.
- `helpers/tag/`: 3 clases (`a`, `b`, `h`) — wrappers sobre TagLib nativo para leer/escribir tags ID3.
- Backend propio: `http://automatag.com/api/get_best_match.php?`, `get_fingerprint.php?d=`, `submit.php?`, `feedback.php`, `log.php`, `verify_purchase.php`.
- Fuentes externas: Deezer (`api.deezer.com/2.0`), iTunes (`itunes.apple.com/search` con país configurable `itunesCountries`), Firebase (Analytics/Crashlytics/Remote Config), AdMob, Google Play Billing.

> Corregido respecto al análisis inicial con solo `strings`: **MusicBrainz SÍ está presente** en el APK (clase `MusicbrainzItem`), no solo AcoustID/Chromaprint.

## 8. Limitaciones del análisis

- No se pudo usar `apktool` ni `aapt` en este entorno (solo `unzip`, `strings`, Python; `jadx 1.5.0` sí se usó para descompilar).
- El código está ofuscado con R8; los nombres de clases propias se conservan, pero la lógica interna no se reconstruyó por completo.
- El APK es de la versión 2.2.4.16; puede haber cambiado en Play Store.
- Los strings de `resources.arsc` están en varios idiomas; se citan los ingleses.
- No se ejecutó la app en un dispositivo.

---

## 8. Evidencia

- `unzip -l "/public/projects/TagFlow/AutomaTag.apk (2)"` → OK.
- `sha256sum` → `8deb6dfa…`; idéntico a `AutomaTag.apk`.
- `strings` sobre `classes.dex`, `classes2.dex`, `classes3.dex`, `AndroidManifest.xml`, `resources.arsc`, `libchromaprint-wrapper.so`, `libauth-2.so`.
- Archivos extraídos en `/tmp/opencode/atemap/` (temporales).
