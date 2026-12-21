# Planes B y C — Funciones difíciles de RetroMusicPlayer (TagFlow)

**Fecha:** 21-dic-2026. **Base:** `docs/IMPLEMENTATION_MAP.md` + `.infra/audio-tools/research/alternatives.md` (verificados 20-21 dic 2026). Este documento **no repite** la investigación base: agrega Plan B y Plan C concretos por función, con versiones, costos, límites y auth verificados contra las fuentes el 21-dic-2026.
**Entorno:** builds en GitHub Actions (ubuntu-latest, JDK 21, `./gradlew`); dispositivo objetivo Android 13 aarch64 (arm64-v8a). No se compila NDK localmente → toda dependencia nativa debe venir con `.so` precompilados o ser pura Java/Kotlin.
**Licencia del repo:** GPLv3. Todo lo propuesto abajo es compatible (LGPL/Apache/BSD/CC).

---

## Tabla resumen

| Función | Plan A (primario) | Plan B | Plan C | Recomendación |
|---|---|---|---|---|
| **C1** Identificar canción | fpcalc-android (JitPack, `.so` arm64) + AcoustID | **AudD** (HTTP simple, trial 300 req, Indie USD 5/mes) | **ACRCloud** (comercial) o posponer: dedup local (C4) + búsqueda textual | A como núcleo; B como fallback de red cuando AcoustID falle o el usuario no tenga user key (2027) |
| **C2** IA audio (género/mood/instrumentos) | tensorflow-lite-task-audio 0.4.4 + yamnet.tflite | **MediaPipe Tasks AudioClassifier** (`com.google.mediapipe:tasks-audio`) + YAMNet oficial 4.13 MB | **PANNs CNN14 LiteRT** (162 MB, GPU/NPU, tagging musical superior) | **Cambiar A→B**: tflite-task-audio está estancado desde 2023; MediaPipe Tasks es el camino mantenido. C como módulo "premium" opt-in |
| **C3** Reconocimiento del entorno | Mic (AudioRecord) → WAV → fpcalc → AcoustID | **AudioPlaybackCapture** (API 29+, MediaProjection) para capturar lo que suena en otras apps | **Posponer con diseño**: "¿qué suena?" con YAMNet (C2) = tags de escena, sin identificar canción | A para archivos propios (no requiere captura); B solo si el usuario paga el consentimiento MediaProjection; C como MVP barato |
| **A4** Editor tags + búsqueda online + batch | MusicBrainz WS2 (1 req/s) + Deezer/iTunes + cola `pending_tag` | **Discogs** (token personal, 60/min) + **TheAudioDB** (key "123") para estilo/género/bio | Posponer búsqueda online: editor local puro (A1/A7: regex, diff, undo) con diseño listo para enchufar fuentes | A tal cual; B como enriquecimiento opcional; C es el minimum viable del editor |
| **A8** Escritura de tags vía SAF | SAF persistable URI + jaudiotagger (copy→cache→write→copy-back) | **jaudiotagger-kt** (`com.github.Anrimian.jaudiotagger-kt:3.0.2-kt`): `FileDescriptorIo` escribe **in-place** vía content URI, sin copias, R8-friendly | **MANAGE_EXTERNAL_STORAGE** opt-in (Android 11+) + jaudiotagger directo sobre `File` | A hoy (probado); **evaluar B en una rama**: elimina el copy-back de archivos completos; C solo para builds F-Droid/power users |
| **E2/E3** Scrobbling nativo | Last.fm (`track.scrobble`, api_sig) + ListenBrainz (`submit-listens`, Token), cola Room+WorkManager | **Libre.fm** (API GNU FM compatible con Last.fm, gratis, open source, auto-hostable) | Posponer nativo: quedarse con Pano Scrobbler (broadcasts E1, ya pasivos) + export CSV/JSONL | A (ambos destinos, opt-in); B para el usuario privacy-first; C como red de seguridad sin código de red |
| **F2/F3** Baúl privado (cifrado + playback limpio) | Jetpack Security Crypto **1.1.0** (EncryptedFile + MasterKey/Keystore) + VaultDataSource/metadata genérica | **Tink 1.24.0** (AEAD AES-256-GCM + Keystore) por archivo; o **SQLCipher CE 4.22.0** (BSD-3) para la DB del baúl | Confiar en FBE de Android 13 + hardening: `allowBackup=false`, excluir vault de backup rules, nombres/caratúlas genéricos, sin entrada en MediaStore | A + hardening de C como fase 1 (el vault ya vive en `filesDir`, cifrado por FBE y en sandbox); cifrado explícito B en fase 2 |

---

## Hallazgos críticos (leer primero)

1. **`tensorflow-lite-task-audio` está muerto.** La última versión (0.4.4) es de **12-jul-2023** y no hubo releases desde ([Maven Central](https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-task-audio/)). Google renombró TFLite a **LiteRT** (`com.google.ai.edge.litert:litert:2.3.0`, Kotlin, API 24+) y la ruta mantenida para YAMNet es **MediaPipe Tasks AudioClassifier** ([setup Android](https://ai.google.dev/edge/mediapipe/solutions/setup_android), [modelo oficial](https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet)). El Plan A de C2 sigue *funcionando* (el artefacto está en Maven Central y YAMNet no cambia), pero conviene migrar el wrapper a MediaPipe desde el día 1.
2. **AcoustID exige user key desde 1-ene-2027** (error 21 `user_key_required` en lookups). Ya hay credenciales del usuario (app `Xff6YVtFIm`, user `n92mCjlWFQ`), pero la app debe soportar el flujo "pegar user key" o el flujo nuevo de **enlace por código** (`/v2/user/request_link` + `link_status`, verificado en [acoustid.org/webservice](https://acoustid.org/webservice)). además recomienda headers `Acoustid-App-Key`/`Acoustid-User-Key` en vez de params en URL (las keys quedan fuera de logs).
3. **Media3 NO escribe tags.** Verificado en el índice de artefactos de Google Maven: no existe `media3-metadata-editor`; Media3 1.12.0-beta01 solo lee metadata. La escritura en SAF pasa forzosamente por jaudiotagger (Plan A) o por un fork con soporte de file descriptor (Plan B de A8).
4. **`jaudiotagger-kt` existe y ataca exactamente el problema de A8**: reescritura Kotlin Multiplatform de jaudiotagger 3.0.2 con `FileDescriptorIo` que edita archivos MediaStore/SAF **in-place** vía `contentResolver.openFileDescriptor(uri, "rw")` (`Os.pread`/`pwrite`/`ftruncate`), sin copias temporales y sin reflexión (R8-friendly). LGPL-2.1 (compatible con GPLv3). JitPack: `com.github.Anrimian.jaudiotagger-kt:jaudiotagger-kt:3.0.2-kt` ([repo](https://github.com/Anrimian/jaudiotagger-kt), actualizado 13-oct-2026). Riesgo: proyecto novo (0 stars), porting asistido por IA (divulgado en el README), aunque testado contra el suite de tests original.
5. **Last.fm: scrobble gratis, todo lo demás de pago.** ToS dic-2026: el scrobbling sigue siendo gratuito; cualquier otro uso de la API (getInfo, user.*, etc.) requiere cuenta **Pro** y es no comercial ([last.fm/api/tos](https://www.last.fm/api/tos), verificado en la base 20-dic). No usar Last.fm para metadatos ni stats.
6. **Deezer API sigue viva y sin auth** (verificado 21-dic-2026: `GET https://api.deezer.com/search?q=daft+punk` devuelve ISRC, `cover_xl` 1000px y preview 30 s). iTunes Search también (sin key, ~20 req/min). Siguen siendo APIs *no oficiales para terceros*: usar solo como enriquecimiento con caché, nunca como fuente única.
7. **SQLCipher Community Edition es BSD-3 y está muy activo** (`net.zetetic:sqlcipher-android:4.22.0`, publicado 15-dic-2026, [repo](https://github.com/sqlcipher/sqlcipher)): AES-256 con overhead 5-15%. Opción real para cifrar la DB del baúl si se pasa de `filesDir` plano.

---

## C1 — Huella acústica / identificar canción

### Plan A (primario): fpcalc-android + AcoustID — por qué es el más eficiente
- **fpcalc-android** ([github.com/QuickLyric/fpcalc-android](https://github.com/QuickLyric/fpcalc-android)): wrapper de fpcalc con **Chromaprint 1.4.3 + FFmpeg 3.3.6** embebidos. Versiones en JitPack: `1.0.0`, `1.0.1`, `1.0.2`, **`1.0.2b`** (la más nueva; el README del repo aún referencia 1.0.1). Provee `.so` para **arm64-v8a**, armeabi-v7a, x86, x86_64 → **no se compila NDK**, encaja con el CI de GitHub Actions. JitPack ya está en `settings.gradle.kts`. Uso: `FpCalc.fpCalc(arrayOf("-length", "16", path))` → fingerprint base64.
- **AcoustID** ([acoustid.org/webservice](https://acoustid.org/webservice), verificado 21-dic-2026): `GET https://api.acoustid.org/v2/lookup` con `client` (app key, obligatoria), `user` (user key, **obligatoria desde 1-ene-2027**), `duration` (segundos, del archivo completo), `fingerprint`, `meta=recordings+releasegroups+compress`. Devuelve MBIDs con score. Límite **3 req/s por usuario**; 429 con código 14 → backoff. POST con `Content-Encoding: gzip` soportado (preferido para huellas largas). Headers recomendados: `Acoustid-App-Key` / `Acoustid-User-Key`.
- **Por qué es el mejor:** gratis para uso no comercial (el repo es GPLv3 y la app es local/gratuita), huella **on-device** (nada del audio sale del teléfono, solo la huella de ~16 s), open source de punta a punta (Chromaprint LGPL-2.1, base de datos colaborativa de >1 M contribuidores), y los MBIDs devueltos alimentan directo el pipeline A4→CAA→letras. Es el mismo motor que usa Picard (el estándar de facto de escritorio).
- **Ya hay credenciales** en el proyecto (app `Xff6YVtFIm`, user `n92mCjlWFQ` según IMPLEMENTATION_MAP).

### Plan B: AudD — la mejor alternativa real
- **Qué es:** API HTTP de reconocimiento ([audd.io](https://audd.io), [pricing verificado 2026-10-07](https://audd.io/pricing)). El servidor hace el fingerprinting: la app **sube el audio** (no necesita Chromaprint ni huella local). Base de datos propia de **160 M canciones**.
- **Endpoint:** `POST https://api.audd.io/` (multipart `file` o `url`), auth = `api_token` en el form (token personal del usuario, lo genera en su dashboard). SDKs oficiales para **Kotlin y Java** (11 SDKs: Python, Node, Go, Rust, PHP, Swift, Kotlin, .NET, Java, C, C++).
- **Costos y límites (verificado):** trial **300 requests / 14 días sin tarjeta**; **Indie USD 5/mes** → 1.000 req, extra USD 5.00/1.000; Startup USD 450/mes → 100.000; Pro USD 850/mes → 200.000; custom hasta ~USD 2/1.000. Endpoint estándar analiza **los primeros 12 s**; el endpoint enterprise (`enterprise.audd.io`) toma archivos de cualquier largo a razón de 1 request por cada 12 s escaneados (con `skip`/`every` para muestrear). ISRC/UPC y score son features enterprise (on request). **Uso comercial permitido en planes pagos.**
- **Por qué es buena Plan B:** (1) cero código nativo — si fpcalc-android fallara en algún dispositivo/ABI, AudD identifica subiendo el archivo; (2) cobertura comercial mayor que la base colaborativa de AcoustID para éxitos comerciales recientes; (3) barato para volúmenes chicos; (4) el usuario ya está dispuesto a dar API keys.
- **Encaje:** feature "identificación avanzada" opt-in en Ajustes; el token se guarda en Keystore/EncryptedSharedPreferences.

### Plan C: ACRCloud, o posponer con diseño
- **ACRCloud** ([acrcloud.com/music-recognition](https://www.acrcloud.com/music-recognition), base verificada 20-dic): trial 14 días sin tarjeta, 5 QPS free/100 QPS premium, ~150 M tracks, auth **access key + firma HMAC-SHA1** (`POST\n/v1/identify\nACCESS_KEY\ndata_type\ntimestamp`), precios en consola (opacos), SDK Android propio, soporta humming. Es la opción "empresarial": más cara y más fricción de auth que AudD → por eso queda como Plan C de C1 y no como Plan B.
- **Plan C alternativo (más simple, posponer):** no implementar identificación online todavía. Entregar primero **C4 (dedup por huella, 100% local con el mismo fpcalc)** + **búsqueda textual A4** (MusicBrainz/Deezer/iTunes por título+artista+duración). El motor de huella queda cableado y probado; la identificación online se activa después cambiando una bandera. Cero costo, cero ToS, cero red.

### Criterio de decisión
| Situación | Elección |
|---|---|
| App gratuita/open source, usuario con user key | **A** (AcoustID) |
| AcoustID sin match, o usuario sin user key antes de 2027, o se quiere cobertura comercial | **B** (AudD, token del usuario) |
| La app se monetiza fuerte y se requiere SLA/cobertura máxima | C (ACRCloud) |
| Presupuesto cero / MVP | C-posponer (dedup local + búsqueda textual) |

### Riesgos / margen de error
- **A:** Chromaprint 1.4.3/FFmpeg 3.3.6 son viejos (2016-2021) → funcionan pero no reciben fixes; el repo tiene 13 stars y 32 commits (mantenimiento bajo, aunque el binario es estable). Cambios de ToS de AcoustID (commercial → acoustid.biz). Huecos en la base colaborativa para música underground/local. Desde 2027 sin user key → error 21 (diseñar el onboarding de key desde el día 1). Rate limit 3 req/s en batches grandes → cola + caché obligatoria.
- **B:** solo 12 s por request en endpoint estándar (para un track completo hay que usar enterprise = cobra por 12 s); cobertura "menor que Shazam" según la propia base; trial de 14 días; token del usuario = responsabilidad de seguridad; depende de red.
- **C (ACRCloud):** precios opacos, firma HMAC frágil (orden de campos), trial corto; vendor lock-in.
- **C-posponer:** no identifica canción (solo busca por texto); el usuario con archivos sin tags queda manualmente.

---

## C2 — IA de audio (género / mood / instrumentos)

### Plan A (como está en el mapa): tensorflow-lite-task-audio 0.4.4 + yamnet.tflite — por qué se propuso
- API Java/Kotlin simple (`AudioClassifier.createFromFile`), modelo de **~4 MB** (521 clases AudioSet), sin NDK, en `assets/` con `noCompress("tflite")`. Eficiente en APK y RAM.
- **PERO (hallazgo crítico):** 0.4.4 es de **jul-2023**, sin releases desde ([Maven](https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-task-audio/)). TFLite Support quedó en mantenimiento y Google migró todo a **LiteRT** + **MediaPipe Tasks**. El Plan A funciona hoy, pero es una tecnología en retirada.

### Plan B (recomendado como nuevo primario): MediaPipe Tasks AudioClassifier + YAMNet oficial
- **Librería:** `com.google.mediapipe:tasks-audio` (Kotlin, **minSdk 28**, CPU y `Delegate.GPU`) ([setup oficial](https://ai.google.dev/edge/mediapipe/solutions/setup_android)). Solución **AudioClassifier** activa, con samples Android/iOS/Web/Flutter en [mediapipe-samples](https://github.com/google-ai-edge/mediapipe-samples) (repo vivo, 1.3k+ commits).
- **Modelo:** `yamnet.tflite` oficial **4.13 MB float32** (Apache-2.0), descargable de `https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite` o del mirror [litert-community/MediaPipe-AudioClassifier-YAMNet](https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet) (11.2k downloads/mes; byte-identical al oficial; incluye `yamnet_label_list.txt` embebido).
- **Especificación:** entrada waveform 16 kHz mono float32 en [-1,1], ventana 15.600 samples (0,975 s); salida [1, 521] scores. **MediaPipe calcula el log-mel internamente** (a diferencia de usar YAMNet a pelo con LiteRT, que obliga a implementar el preprocessing a mano). Latencia reportada: **12,29 ms en Pixel 6 (CPU)** — sobra para el Poco X4 Pro (SD695).
- **Por qué es mejor que A:** mismo modelo y mismo tamaño, pero runtime mantenido por Google, preprocessing gratis, GPU delegate opcional, y API estable con samples. Mismo output (tags de sonido/escena con confianza), mismo esfuerzo de mapeo a géneros/mood.
- **Costo:** gratis, on-device, sin auth, sin red. Privacidad total (opt-in igual, por política).

### Plan C: PANNs CNN14 vía LiteRT — tagging musical "premium"
- **Modelo:** [litert-community/PANNs-CNN14-AudioSet-LiteRT](https://huggingface.co/litert-community/PANNs-CNN14-AudioSet-LiteRT) — CNN14 (`Cnn14_mAP=0.431`), **mucho mejor que YAMNet para tagging musical** (género/instrumentos más finos), 527 clases AudioSet, multi-label. Código Apache-2.0, **pesos CC-BY-4.0** (Zenodo) → compatibles con GPLv3.
- **Realidad técnica (verificada en la model card):** 162 MB fp16 → **no entra en assets**; hay que descargarlo en runtime (staged a `filesDir`). El log-mel se calcula **en el host** (CPU) porque el front-end spectral convertida a GPU es inutilizable (overflow fp16 en Mali); el cuerpo CNN va **fully-GPU** vía `CompiledModel` (LiteRT). Rendimiento medido: Pixel 8a GPU ~124 ms + ~99 ms host por clip de 10 s (~0,22 s total); **NPU Snapdragon 3,89 ms**; Raspberry Pi 5 CPU 390 ms. **XNNPACK rechaza el grafo fp16** → en dispositivos sin GPU delegate usable no hay path CPU razonable (kernels de referencia ~20× más lentos).
- **Uso:** módulo opt-in "tagging musical avanzado" que corre sobre los primeros 10 s de cada pista, genera tags con confianza y los sugiere en la cola batch de A4. No reemplaza a YAMNet para detección de escena en tiempo real.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Tags rápidos de escena/suceso, APK chico, cualquier dispositivo | **B** (MediaPipe + YAMNet) |
| Tagging musical fino (género/instrumentos) en dispositivo con GPU/NPU, usuario acepta descarga de 162 MB | **C** (PANNs LiteRT), opt-in |
| Ya implementado con tflite-task-audio 0.4.4 y funciona | A vale la pena **solo** como puente; planificar migración a B |

### Riesgos / margen de error
- **A:** biblioteca estancada (sin fixes desde 2023); si Android/Kotlin evoluciona (R8, targetSdk), puede romperse sin arreglo oficial.
- **B:** `tasks-audio` pesa ~varios MB de ABI nativas en el APK (una `.so` por ABI → filtrar a arm64-v8a + armeabi-v7a); YAMNet da **clases AudioSet**, no géneros musicales → el mapeo AudioSet→género/mood es una tabla manual con margen de error (ej. "Music" ≠ "Rock"); no identifica canción (eso es C1).
- **C:** 162 MB de descarga (costo de datos del usuario); requiere GPU delegate (en el Poco X4 Pro, Adreno 610 con OpenCL, debería correr pero **hay que medirlo** — los benchmarks publicados son Pixel 8a/S26); log-mel host-side a mano (sigue la receta de la model card, validada con corr 1.000000); pesos CC-BY-4.0 exigen atribución.
- **Transversal:** ninguna de las tres da "mood" real (ej. "melancólico") de forma fiable — AudioSet tiene pocas clases de emotion; el mood debe estimarse como heurística sobre tags + tempo, y marcarse como "beta".

---

## C3 — Reconocimiento del entorno (micrófono / audio interno)

### Plan A (primario): micrófono → WAV → fpcalc → AcoustID
- Botón "¿Qué suena?" (estilo Shazam): `AudioRecord` (permiso `RECORD_AUDIO`, opt-in) ~10-12 s → escribir WAV temporal → `FpCalc.fpCalc(["-length","16",wav])` → lookup AcoustID (C1 Plan A) → mostrar match.
- **Por qué es el más eficiente:** reutiliza **todo** el pipeline C1 ya planificado (mismo fpcalc, misma cola, mismo cache en Room); no requiere MediaProjection ni permisos de captura; funciona con lo que suene en la habitación (aunque también con ruido).
- **Nota de diseño:** para archivos *propios* de la biblioteca no hace falta capturar nada — se huella el archivo directamente (más limpio y sin permisos). C3-mic es solo para audio externo (otra app, radio, vivo).

### Plan B: AudioPlaybackCapture (audio interno de otras apps)
- **API verificada** ([AudioPlaybackCaptureConfiguration](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration), API 29+): capturar lo que reproducen **otras apps** requiere `MediaProjection` + consentimiento del usuario (dialog del sistema) y cumple condiciones estrictas:
  - el reproductor origen debe usar `USAGE_MEDIA`/`USAGE_GAME`/`USAGE_UNKNOWN` (el default de MediaPlayer/Media3 ✓);
  - la app origen debe permitir captura (`ALLOW_CAPTURE_BY_ALL` — **la mayoría de apps de streaming la bloquean**; Spotify y similares no se dejan capturar);
  - misma user profile; en Android 14+ además hay diálogo por-proyección y servicio foreground `mediaProjection` (no aplica al objetivo Android 13, pero planificar el day-2).
- **Flujo:** `MediaProjectionManager` → `AudioPlaybackCaptureConfiguration.addMatchingUsage(USAGE_MEDIA)` → `AudioRecord.Builder().setAudioPlaybackCaptureConfig(...)` → WAV → misma cadena C1.
- **Por qué es buena Plan B:** es la única forma legal/soportada de "Shazam contra Spotify"; sin esto, C3-mic es lo único posible. El usuario ve el diálogo del sistema (transparencia).
- **Costo/límites:** gratis; límite = UX (diálogo cada sesión de captura en A13) + apps que bloquean captura.

### Plan C: posponer con diseño — "reconocer" = tags de escena (C2), no canción
- MVP barato: botón "¿Qué suena?" que graba 10 s del mic y corre **YAMNet vía MediaPipe (C2 Plan B)** → devuelve "música / habla / instrumento: guitarra / ambiente: lluvia" con confianzas. Cero AcoustID, cero red, cero permisos de captura (solo `RECORD_AUDIO`), privacidad total. La identificación de canción real queda como siguiente iteración.
- Variante B' (si se quiere canción sin Chromaprint): grabar 12 s del mic y subir a **AudD** (C1 Plan B) — un solo POST, sin huella local.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Identificar lo que suena afuera (vivo, otra app permitida) | **A** (mic) — y **B** si el usuario quiere capturar el playback de otras apps |
| MVP rápido, privacidad, sin dependencias de red | **C** (YAMNet escena) |
| Canción sin escribir código nativo extra | C-variante B' (AudD mic) |

### Riesgos / margen de error
- **A:** permiso `RECORD_AUDIO` (Play/F-Droid lo aceptan para un reproductor con justificación); ruido ambiente degrada la huella (Chromaprint es robusto pero 10 s con mucho ruido → scores bajos); el WAV temporal debe borrarse (privacidad).
- **B:** la UX del MediaProjection dialog asusta y many users lo Cancelan; apps de streaming bloquean captura → la feature "parece rota" cuando no matchea nada (manejar con mensaje claro); en Android 14+ requiere foreground service type (trabajo futuro).
- **C:** YAMNet no identifica canción (expectativa del usuario mal calibrada → UI honesta "esto suena a…"); 521 clases ≠ géneros.

---

## A4 — Editor de tags avanzado + búsqueda online + cola batch

### Plan A (primario, ya en el mapa): MusicBrainz WS2 + Deezer/iTunes + cola `pending_tag`
- **MusicBrainz** ([API docs](https://musicbrainz.org/doc/MusicBrainz_API), [rate limiting](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting), verificado en base 20-dic): `GET https://musicbrainz.org/ws/2/recording/?query=...&fmt=json&limit=5`; **1 req/s**, `User-Agent: RetroMusicPlayer/x.y (contacto)` obligatorio (sin eso → 503/bloqueo); datos CC0; devuelve MBIDs/ISRC. Fuente canónica.
- **Deezer** (verificado vivo 21-dic, sin key): search por artista/título, devuelve ISRC, `cover_xl`, preview, BPM. **iTunes Search** (sin key, ~20 req/min): covers 600-1000px + previews. Solo enriquecimiento/cache, no fuente única.
- **Cola batch estilo AutomaTag:** tabla `pending_tag` en Room (archivo, campos nuevos, origen, score, timestamp, estado) + Worker que aplica con `TagWriter.kt` (jaudiotagger, punto único de escritura ya existente) + diff/preview + undo por snapshot JSON (A7 ya hecho). Scoring por título+artista+duración (±3 s) con umbral configurable para "auto-corregir".
- **Por qué es el más eficiente:** MusicBrainz es gratis, canónico y open data; Deezer/iTunes cubren los huecos sin auth; todo el pipeline ya tiene base en el repo (TagWriter, AbsTagEditorActivity, AudioTagInfo).

### Plan B: Discogs + TheAudioDB (enriquecimiento profundo opcional)
- **Discogs** ([developers guidelines](https://www.discogs.com/developers/guidelines), verificado en base 20-dic): **autenticación obligatoria desde 1-dic-2026**; token personal del usuario (`Authorization: Discogs token=...` + User-Agent único); 60 req/min autenticado (25/min sin auth, que desaparece); headers `X-Discogs-Ratelimit*`. Aporta lo que MusicBrainz no: **ediciones/prensados, géneros y estilos finos, créditos, imágenes**. ToS restrictivas (no redistribuir datos en masa).
- **TheAudioDB** ([free API](https://www.theaudiodb.com/free_music_api)): key free `"123"` (30 req/min; premium USD 8/mes → 100/min); `GET https://www.theaudiodb.com/api/v1/json/123/searchtrack.php?s=...&t=...` → **bios, fanart, tags por artista/álbum**. Calidad variable pero cubre lo que MB/Deezer no.
- **Por qué es buena Plan B:** son las dos fuentes gratuitas que *agregan* dimensiones que MusicBrainz no trae (estilos Discogs, bios TheAudioDB) sin costo; el usuario ya está dispuesto a dar una API key (token Discogs personal).
- **Encaje:** fuente "enriquecer" opcional en Ajustes, después del match principal; caché por MBID/track con TTL (I5).

### Plan C: posponer búsqueda online — editor local puro
- Entregar el editor avanzado **sin red**: A1 (limpieza regex: `(Official Video)`, `[LYRICS]`, `320kbps`…), A3 (rellenar vacíos desde tags existentes/estructura de carpeta), A7 (undo/snapshots), cola batch + diff/preview, autocompletar desde la propia biblioteca (otras pistas del mismo álbum ya etiquetadas). El diseño deja `MetadataSource` como interfaz → MusicBrainz/Deezer se enchufan después sin tocar la UI.
- **Por qué:** desbloquea valor inmediato (el 80% del dolor de AutomaTag es limpieza + batch + undo, no la búsqueda), cero rate limits, cero ToS, cero red → perfecto para privacy-first.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Match automático confiable + portadas + MBIDs | **A** |
| Usuario power que quiere estilos/bios/ediciones | A + **B** (tokens propios) |
| MVP / offline / privacidad | **C** |

### Riesgos / margen de error
- **A:** 1 req/s de MusicBrainz hace lento un batch de 500 pistas (≈8 min solo en MB; la cola debe ser paciente y reanudable); datos MB incomptos en música local/underground; scoring falsos positivos → siempre preview + umbral; Deezer/iTunes pueden cambiar/bloquear (no oficiales para terceros).
- **B:** Discogs exige token (fricción) y sus ToS prohíben redistribución; TheAudioDB calidad irregular; más fuentes = más código de parsing.
- **C:** sin búsqueda online no hay "auto-tag" real; el usuario escribe o acepta lo heurístico.

---

## A8 — Escritura de tags vía SAF (Android 10+)

### Plan A (primario, ya en el mapa): SAF persistable + jaudiotagger copy-back
- Flujo: picker de carpeta SAF (`ACTION_OPEN_DOCUMENT_TREE`) → `takePersistableUriPermission` (permiso sobrevive reboots) → para cada archivo: `ContentResolver.openFileDescriptor(uri, "rw")` → copiar a cache → **jaudiotagger** (`com.github.Adonai:jaudiotagger:2.3.15`, fork Kaned1as con soporte mp4-dash/opus, [repo](https://github.com/Kaned1as/jaudiotagger)) sobre el `File` de cache → copiar de vuelta → `MediaScannerConnection.scanFile`.
- **Por qué es el más eficiente con lo conocido:** jaudiotagger es el library de tagging Java más maduro (2 décadas, 13 formatos), ya está en el repo (2.3.15) y cubre ID3v2/Vorbis/MP4/ASF/APE; el copy-back es el patrón probado cuando solo se tiene un content URI (SAF no expone `File` ni random-access confiable).
- **Coste:** doble E/S (leer+escribir el archivo completo) — para un FLAC de 40 MB con portada, eso se nota en batches.

### Plan B: jaudiotagger-kt con `FileDescriptorIo` (escritura in-place)
- **Library:** [Anrimian/jaudiotagger-kt](https://github.com/Anrimian/jaudiotagger-kt) — reescritura Kotlin Multiplatform de jaudiotagger **3.0.2**, JitPack `com.github.Anrimian.jaudiotagger-kt:jaudiotagger-kt:3.0.2-kt` (usar el group de tres partes, no el aggregate). LGPL-2.1 (compatible GPLv3). Actualizado 13-oct-2026.
- **La pieza clave:** `FileDescriptorIo` hace positioned reads/writes con `Os.pread`/`Os.pwrite` y redimensiona con `Os.ftruncate` → **edita el tag directamente dentro del archivo que MediaStore/SAF te dio**, sin copias temporales:
  ```kotlin
  contentResolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
      val io = FileDescriptorIo(pfd.fileDescriptor)
      val file = AudioTagger.read(io, AudioFormat.MP3)
      file.tag.set(FieldKey.TITLE, "Nuevo título")
      AudioTagger.write(io, file.tag, AudioFormat.MP3)
  }
  ```
- **Extras:** sin reflexión (R8 shrink sin keep rules — el jaudiotagger original usa `Class.forName` y exige keep rules), writers in-place (solo mueve audio cuando el tag no entra), API Kotlin idiomática, artwork vía `Artwork(data, mimeType)`, testado contra los samples y expected-values del suite original (encontró y fijó bugs del original).
- **Por qué es buena Plan B:** ataca exactamente el cuello de botella de A8 (copy-back de archivos grandes) manteniendo la madurez de formatos del original. 13 formatos: MP3/FLAC/Ogg/Opus/MP4/WAV/AIFF/WMA/APE/WV/DSF (+DFF/RA read-only).
- **Contraindicaciones conocidas (divulgadas):** ID3v2 compressed frames se preservan opacos (no se decodifican); DFF/RealAudio read-only.

### Plan C: MANAGE_EXTERNAL_STORAGE opt-in (solo builds F-Droid / power users)
- Android 11+: permiso "Acceso a todos los archivos" (`MANAGE_EXTERNAL_STORAGE`) → la app ve `File` reales → jaudiotagger 2.3.15 directo, sin SAF ni copias, batch de biblioteca completa trivial.
- **Por qué es tercera vía:** es el camino de menor código para el usuario power que edita 10.000 pistas; **no** recomendado para Play Store (política restrictiva, requiere justificación y formulario), pero RetroMusicPlayer se distribuye vía GitHub/F-Droid donde es aceptable con aviso claro.
- **Fallback dentro de C:** si el usuario no concede el permiso, degradar a Plan A automáticamente.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Hoy, con lo probado, archivos SAF sueltos | **A** |
| Batches grandes, R8 estricto, se acepta library novo (tras probarlo) | **B** (pikear a jaudiotagger-kt detrás de una interfaz `TagStore`) |
| Build F-Droid, usuario con "todos los archivos", batch masivo | **C** |

### Riesgos / margen de error
- **A:** copy-back de archivos grandes (RAM/disco temporal, batería); `DocumentFile`/SAF puede fallar en providers de terceros (algunos no soportan "rw" bien); MediaScanner a veces tarda en reflejar cambios (re-escanear o notificar).
- **B:** library de 0 stars y porting reciente (aunque testado); si aparece un bug de writer en un formato exótico, no hay comunidad que arregle → mantener jaudiotagger 2.3.15 como fallback de emergencia; JitPack build de un KMP multiplataforma puede ser lento/flaggy en CI.
- **C:** el permiso asusta y Play lo penaliza; en Android 13 el diálogo de "all files access" se concede una vez (persiste), pero la UX debe explicarlo.

**Decisión transversal recomendada:** definir una interfaz `TagStore` (read/write por path y por URI) con implementaciones `JaudiotaggerFileStore` (A/C) y, cuando se validé, `JaudiotaggerKtStore` (B). Así el plan B no bloquea nada y se puede activar por preferencia.

---

## E2/E3 — Scrobbling nativo Last.fm / ListenBrainz

### Plan A (primario, ya en el mapa): ambos destinos, cola Room + WorkManager
- **ListenBrainz** ([API docs](https://listenbrainz.readthedocs.io/en/latest/users/api/), verificado 21-dic): root `https://api.listenbrainz.org` (solo HTTPS); `POST /1/submit-listens` con `Authorization: Token <user-token>` (token del usuario desde listenbrainz.org/settings); `listen_type=single|playing|import`; `listened_at` epoch seg. **1 req/s** con headers `X-RateLimit-Limit/Remaining/Reset-In` (honrarlos; 429 si se excede); **User-Agent obligatorio** `RetroMusicPlayer/x.y (contacto)` (sin él pueden bloquear). Gratis, abierto, con stats públicas (`/1/stats/user/{u}/artists?range=month`) → alimenta D6.
- **Last.fm** ([ToS](https://www.last.fm/api/tos) + [scrobbling](https://www.last.fm/api/scrobbling), verificado en base 20-dic): `auth.getMobileSession` (usuario+password+api_key+api_sig MD5) → `session.key` en Keystore; `POST http://ws.audioscrobbler.com/2.0/` `method=track.scrobble` (artist, track, timestamp, api_sig). **Scrobbling gratis**; el resto de la API (lecturas) requiere **Pro** y es no comercial. Regla de scrobble: >50% reproducido o >4 min. `track.updateNowPlaying` separado. Límites: 2 req/s promedio/5 min, 50.000/mes.
- **Cola offline:** Room `scrobble_queue` + WorkManager con backoff + `ScrobbleRepository.shouldScrobble` (ya bloquea `in_vault` — E5). Errores 29 (Last.fm rate) / 429 (LB) → reencolar con jitter.
- **Por qué es el más eficiente:** ambos son gratis, sin app intermedia, y cubren los dos públicos (Last.fm = red social existente; ListenBrainz = abierto + stats). El código es HTTP puro (OkHttp + firma MD5 para Last.fm), sin dependencias nativas.

### Plan B: Libre.fm (tercer destino, compatible y auto-hostable)
- **Qué es:** [libre.fm](https://libre.fm/) — scrobbler libre desde 2009, **411.505 usuarios / 395 M listens** (verificado 21-dic), open source, hosted en UK, **API GNU FM compatible con Last.fm** (mismo formato de request/firma, endpoint `https://libre.fm/2.0/`), registro vía waitlist, y **se puede auto-hostear** (GNU FM) — el destino "privacy-first" por excelencia.
- **Por qué es buena Plan B:** para el usuario que no quiere Last.fm (Meta) ni ListenBrainz (MetaBrainz), Libre.fm es la única opción libre con comunidad real; como su API es Last.fm-compatible, **cuesta casi cero**: se reutiliza la firma api_sig y la cola del Plan A, solo cambia el endpoint y el session. También sirve de destino doble (scoblear a los tres a la vez).
- **Contras:** comunidad chica; infraestructura de una persona (Matt Lee) + donaciones; waitlist de registro.

### Plan C: posponer nativo — Pano Scrobbler + export
- No escribir código de scrobbling: mantener **E1** (broadcasts `com.android.music.*` que Pano Scrobbler, GPL-3.0, ya consume — [repo](https://github.com/kawaiiDango/pano-scrobbler)) y añadir **export CSV/JSONL** del historial de reproducciones para importarlo manualmente en cualquier servicio.
- **Por qué:** cero red, cero tokens, cero ToS; el usuario que ya usa Pano Scrobbler no pierde nada; la cola nativa queda diseñada (tabla Room) pero sin activar.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Usuario mainstream con cuenta Last.fm | **A** (Last.fm + LB juntos, opt-in por destino) |
| Usuario privacy-first / libre | A (ListenBrainz) + **B** (Libre.fm) |
| MVP sin red | **C** |

### Riesgos / margen de error
- **A (Last.fm):** la password del usuario pasa por `getMobileSession` (nunca loguear; guardar solo session key); ToS estrictos (no comercial; error 29 por rate); si Last.fm cierra el scrobble gratis (riesgo de política, no técnico), quedaría LB. **A (ListenBrainz):** token personal en texto (Keystore); 1 req/s → batches lentos (una cola por segundo); menos usuarios = menos "social".
- **B:** waitlist (fricción de registro); disponibilidad dependiente de un maintainer; API poco documentada públicamente (wiki de developers).
- **C:** no hay now-playing ni stats sociales; el export manual es trabajo del usuario.

---

## F2/F3 — Baúl privado: cifrado at-rest + reproducción privada

### Contexto verificado en el repo
Ya existe: `VaultRepository` (addToVault), `VaultItemEntity/Dao`, `VaultStore`/`VaultPickerFragment` (acceso oculto), `VaultDataSource` + `VaultPlaybackOrigin` (diseño de playback privado), `ScrobbleRepository.shouldScrobble` bloquea `in_vault`. Los archivos viven en `filesDir/vault`.

### Plan A (primario, fase 1): Jetpack Security Crypto 1.1.0 + hardening de FBE
- **Library verificada:** `androidx.security:security-crypto` **1.1.0 estable** (última release 30-jul-2025, [Google Maven](https://dl.google.com/dl/android/maven2/androidx/security/security-crypto/maven-metadata.xml)) → `MasterKey` (Android Keystore, StrongBox donde haya) + `EncryptedFile` (AES-256-GCM) para cada archivo del vault y `EncryptedSharedPreferences` para el índice sensible.
- **Por qué encima de FBE:** en Android 13 el `/data` ya está cifrado con FBE (archivo en reposo cifrado con clave derivada de la credencial del usuario) y `filesDir` está en sandbox (otras apps no lo leen). Jetpack Security agrega **cifrado a nivel de archivo** (defensa en profundidad contra: backup cloud, root con device desbloqueado, claves de FBE comprometidas por credencial débil) con ~30 líneas de código y sin NDK.
- **Hardening obligatorio (parte del Plan A, gratis):**
  - `android:allowBackup="false"` o `fullBackupContent`/`dataExtractionRules` excluyendo `filesDir/vault` (si no, el vault se va al backup de Google — la fuga real más común);
  - nombres de archivo aleatorios (UUID) en vez del original; sin entradas en MediaStore;
  - carátulas del vault nunca en disco plano ni en cache compartida (memoria o cache cifrado);
  - F3: `VaultDataSource` + `VaultPlaybackOrigin` → metadata genérica en notificación/MediaSession/lockscreen ("Pista 1", sin artwork), widgets/recents limpios, scrobble bloqueado (E5).

### Plan B: Tink (cifrado por archivo con control total) o SQLCipher CE (DB cifrada)
- **Tink:** `com.google.crypto.tink:tink-android:1.24.0` (verificado en Maven Central, actualizado 16-oct-2026; [docs](https://developers.google.com/tink)) → `Aead` AES-256-GCM con keys respaldadas por Keystore (`AeadKeyManager`). Da control fino (nonce management, key rotation, AAD por archivo con el UUID) a cambio de más código que Jetpack Security. Buena Plan B si se quiere cifrado *autogestionado* (p. ej. passphrase del usuario → Argon2id → key, sin Keystore, para el caso "vault con su propia contraseña").
- **SQLCipher Community Edition:** `net.zetetic:sqlcipher-android:4.22.0` (publicado 15-dic-2026, [repo BSD-3](https://github.com/sqlcipher/sqlcipher)) → si el baúl migra de "archivos sueltos + índice Room" a **DB dedicada cifrada** (los datos del vault —rutas, metadatos, timestamps— en una SQLite AES-256 con `SupportFactory`), el índice también queda cifrado, no solo los archivos. Overhead 5-15%. Trae `.so` precompilados (compatibles con "no compilar NDK").
- **Por qué es buena Plan B:** cubre lo que Jetpack Security no: cifrado con passphrase propia (sin depender de Keystore/credencial) y cifrado del *índice* completo.

### Plan C: posponer cifrado explícito — FBE + diseño documentado
- No agregar librerías de cifrado todavía. Documentar el modelo de amenazas honesto: FBE de Android 13 + sandbox de app cuben el at-rest básico; las fugas reales a cerrar son **backup** (allowBackup=false), **metadata leakage** (F3 genérico) y **device desbloqueado con root** (fuera de alcance de cualquier cifrado de app si el atacante tiene la clave en memoria). Entregar F3 (playback limpio) ya, y el cifrado explícito (A o B) como fase 2 con el diseño listo.
- **Por qué:** F3 (no filtrar metadata) aporta más privacidad percibida por esfuerzo que F2 (cifrado extra sobre FBE); y evita sumar 1-2 MB de `.so`/dex antes de tiempo.

### Criterio de decisión
| Situación | Elección |
|---|---|
| Fase 1 (ahora), amenaza = backup/otras apps | **A** (security-crypto 1.1.0 + hardening) |
| Fase 2, usuario quiere passphrase propia o índice DB cifrado | **B** (Tink y/o SQLCipher CE) |
| Querer F3 ya y medir valor antes de cifrar | **C** |

### Riesgos / margen de error
- **A:** Keystore sin StrongBox en gama media (Poco X4 Pro no tiene StrongBox certificado → keys en TrustZone/software, aceptable pero degradado); si el usuario olvida la passphrase de un vault cifrado con key derivada de ella → pérdida irreversible (diseñar recovery); `EncryptedFile` no cifruta nombres de archivo (por eso UUID + índice).
- **B:** Tink = más superficie de código propio (bugs de nonce = catástrofe); SQLCipher agrega `.so` (~1-2 MB por ABI) y una migración de DB no trivial (formato 4.x no abre 1-3.x).
- **C:** un atacante con root + device desbloqueado lee el vault en claro; hay que decírselo al usuario en la UI (honestidad).
- **Transversal F3:** cualquier fuga de metadata (notificación, MediaSession, recents, widget, "historial de recientes" del sistema) rompe la promesa del baúl → testes con `VaultPlaybackOrigin` en cada cambio del servicio; el scrobble ya está bloqueado por `shouldScrobble`.

---

## Fuentes (verificadas 21-dic-2026 salvo donde se indique)

- fpcalc-android: https://github.com/QuickLyric/fpcalc-android · JitPack: https://jitpack.io/#QuickLyric/fpcalc-android (versiones 1.0.0/1.0.1/1.0.2/1.0.2b)
- AcoustID Web Service: https://acoustid.org/webservice (user key obligatoria 1-ene-2027, headers, 3 req/s, gzip)
- AudD pricing (2026-10-07): https://audd.io/pricing · docs: https://docs.audd.io/
- ACRCloud: https://www.acrcloud.com/music-recognition (base 20-dic-2026)
- tensorflow-lite-task-audio (última 0.4.4, 2023-07-12): https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-task-audio/
- LiteRT (sucesor de TFLite, `com.google.ai.edge.litert:litert:2.3.0`): https://ai.google.dev/edge/litert
- MediaPipe Tasks Android setup (`com.google.mediapipe:tasks-audio`, minSdk 28): https://ai.google.dev/edge/mediapipe/solutions/setup_android
- YAMNet MediaPipe (4.13 MB, Apache-2.0, 521 clases): https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet · oficial: https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite
- PANNs CNN14 LiteRT (162 MB fp16, CC-BY-4.0 pesos): https://huggingface.co/litert-community/PANNs-CNN14-AudioSet-LiteRT
- AudioPlaybackCaptureConfiguration (API 29+): https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration
- Media3 (no existe media3-metadata-editor; 1.12.0-beta01): https://dl.google.com/dl/android/maven2/androidx/media3/group-index.xml
- jaudiotagger fork Adonai/Kaned1as (2.3.15 en el repo): https://github.com/Kaned1as/jaudiotagger
- jaudiotagger-kt (Anrimian, 3.0.2-kt, FileDescriptorIo): https://github.com/Anrimian/jaudiotagger-kt
- MusicBrainz API + rate limiting: https://musicbrainz.org/doc/MusicBrainz_API · https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting (base 20-dic)
- Deezer API (verificado vivo 21-dic): https://api.deezer.com/search · https://developers.deezer.com/api
- Discogs guidelines (auth obligatoria 1-dic-2026): https://www.discogs.com/developers/guidelines (base 20-dic)
- TheAudioDB free: https://www.theaudiodb.com/free_music_api
- Last.fm ToS/scrobbling (scrobble gratis; lecturas Pro): https://www.last.fm/api/tos · https://www.last.fm/api/scrobbling (base 20-dic)
- ListenBrainz API (Token, 1 req/s, User-Agent): https://listenbrainz.readthedocs.io/en/latest/users/api/
- Libre.fm (activo, GNU FM, auto-hostable): https://libre.fm/
- Pano Scrobbler (referencia GPL): https://github.com/kawaiiDango/pano-scrobbler
- Jetpack Security Crypto 1.1.0: https://dl.google.com/dl/android/maven2/androidx/security/security-crypto/maven-metadata.xml · https://developer.android.com/topic/security/data
- Tink Android 1.24.0: https://developers.google.com/tink (Maven Central `com.google.crypto.tink:tink-android`)
- SQLCipher CE (BSD-3, `net.zetetic:sqlcipher-android:4.22.0`): https://github.com/sqlcipher/sqlcipher · https://www.zetetic.net/sqlcipher/
- Spotify dev mode feb-2026 (Premium + 5 usuarios — descartado): https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide (base 20-dic)
