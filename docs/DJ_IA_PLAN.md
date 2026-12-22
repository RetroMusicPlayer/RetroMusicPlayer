# DJ IA — plan de implementación (RetroMusicPlayer + TagFlow)

**Fecha:** 21-dic-2026 · **Estado:** 🚧 base implementada (inventario vivo en `FEATURE_INVENTORY.md` → «J. DJ IA»)
**Implementado 21-dic-2026:** motor determinista Plan C (`DjIaEngine`), adaptador LLM local Plan A/B (`LlmDjAdapter`), gestor del Pack descargable (`LlmPackManager` + Ajustes → DJ IA), clasificador YAMNet (`AudioTagService` + `AudioModelDownloader` con botón «Analizar audio con IA» en el editor), tabla Room `dj_audio_features` (migración 26→27). **Pendiente:** UI de sesiones/curaduría, controles en vivo, radar de salud, BPM/loudness (cálculo), voz/STT.
**Rector:** `PROJECT_RULES.md` (Reglas 2, 5, 6, 7, 8, 9, 10 y 11). Este documento **no modifica** `PROJECT_RULES.md`, Gradle, Kotlin ni XML.
**Ruta de implementación:** `docs/IMPLEMENTATION_MAP.md`. **Antecedentes:** `docs/PLAN_BC_FUNCIONES_DIFICILES.md` (investigación verificada 21-dic-2026).

> **Nota de nomenclatura:** `FEATURE_INVENTORY.md` ya contiene una sección «J. Nuevas funciones (estadísticas Wrapped + baúl privado)» con IDs `J1`–`J8`. DJ IA se registra como «J. DJ IA» con IDs `DJ-*` para no colisionar ni romper las referencias ya existentes en otros documentos.

---

## Resumen ejecutivo

DJ IA es un copiloto de escucha **local**: arma sesiones con intención (subida de energía, cierre tranquilo, throwbacks, deep cuts), explica por qué mezcla lo que mezcla y puede «hablar» sin sonar robótico. offline-first, sin muros de pago, sin anuncios y sin telemetría.

Tres decisiones rectoras (**corregidas 21-dic-2026 según la dirección del usuario: el LLM es la idea principal, no el determinista**):

1. **El LLM local descargable es el Plan A y el eje de DJ IA.** Es el cerebro que analiza letras, nombra sesiones con intención y explica por qué mezcla lo que mezcla. Se descarga como «Pack DJ-LLM» a `context.filesDir/models/`, se carga de forma *lazy* solo cuando se pide análisis de letras, nombre de sesión o explicación de mix, y se libera de memoria al terminar o al pasar a segundo plano. **El modelo NUNCA va quemado en el APK.**
2. **El Plan C determinista es el fallback, no el objetivo.** Room, escaneo, tags, reglas, diccionarios y estadísticas de audio viven dentro del APK y funcionan desde el día 1, pero solo como red de seguridad: entran en acción cuando el Pack no está descargado, hay poca RAM (<2500 MB físicos) o falla la inicialización nativa. Cascada real: **A (1.5B) → B (0.5B Q4_K_M, JSON estricto) → C (determinista)**, sin interrumpir la escucha.
3. **La voz es opcional y silenciosa por defecto.** Se empieza por stingers en caché, subtítulos y silencio (A/D/E); TTS neuronal solo si compila limpio y no retrasa la build; la API de nube queda desactivada, con key del usuario en Preferencias y jamás hardcodeada.

**Hardware objetivo (según especificación):** 8 GB de RAM **física**; los +8 GB de swap son **solo red de seguridad del sistema operativo, no RAM real de cómputo** — el dimensionamiento se hace contra los 8 GB físicos. ~50 GB de almacenamiento libre, de los cuales se reserva holgura para el pack (~1 GB en Plan A, ~400 MB en Plan B). En dispositivos con menos RAM el gestor debe degradar automáticamente a Plan B/C (Regla 7: no romper lo que ya funciona).

**Consecuencia práctica del orden (corregida):** el **Gestor de Pack DJ-LLM y el adaptador LLM son la prioridad**; el núcleo determinista se construye apenas antes/ex simultaneous como respaldo, no como meta. Orden efectivo: (1) contrato de datos + motor determinista mínimo que garantiza que nada se rompe, (2) **Gestor de Descarga + adaptador LLM (Plan A/B) — eje del trabajo**, (3) voz A/D/E. El determinista NO se presenta al usuario como «el DJ IA»: es el modo silencioso automático cuando el pack no está instalado.

---

## Tabla resumen de planes (A / B / C)

Leyenda: A = solución ambiciosa · B = alternativa intermedia · C = mínimo garantizado dentro del APK. «Recomendación» es la decisión propuesta, no un estado de implementación.

| Función | Plan A | Plan B | Plan C | Recomendación |
|---|---|---|---|---|
| **Pack LLM** (DJ-LLM) | GGUF Qwen2.5-1.5B-Instruct o Gemma 3 1B-it, Q4_K_M (~1 GB), llama.cpp/JNI o MediaPipe LLM Inference | 0.5B Q4_K_M (~400 MB), prompts ultracortos con JSON estricto | Motor determinista embebido (reglas, plantillas, `.lrc`/`.txt`, diccionarios + estadísticas) | **A principal; B fallback de RAM/init; C solo red de seguridad (no la meta)** |
| **A1** Crossfade | Media3/ExoPlayer doble instancia + rampa adaptativa por silencios | `AudioProcessor` custom con *skip silence* | `fadeOut`/`fadeIn` básico | **C ya; A como upgrade; B si no se quiere doble instancia** |
| **A2** BPM / key / loudness | DSP local ligero en background, persistido en Room al escanear | Estimar solo primeros/centrales 30–45 s | Leer BPM/ReplayGain de tags ID3/Vorbis o estimar energía por densidad/pico | **C al escanear; A en segundo plano; B para bibliotecas grandes** |
| **A3** Álbumes continuos | Detección de Live/DJ set/conceptual y desactivar crossfade dentro del álbum | Regla por bandera de álbum en Room | Regla fija por álbum (`album` + `disc`) | **C (regla simple); A refina con heurística de álbum continuo** |
| **A4** Silencios e intro/outro | Detección por umbrales + marcadores persistentes Room | Marcadores automáticos configurables por umbral | Umbral fijo razonable, sin UI avanzada | **C con umbrales por defecto; A/B añaden ajuste y marcadores editables** |
| **B1** Sesiones por bloques | LLM nombra y justifica cada bloque | Plantillas con pesos por energía/mood | Bloques fijos (energía arriba, cierre tranquilo, throwbacks, deep cuts) | **C ya; B/GPT opcional para nombres y orden** |
| **B2** Smart Mixes | Similitud audio + tags + letras | Ponderado género/BPM/año/idioma/mood | Filtros duros por género/década/BPM/idioma | **C ya; B es el punto dulce; A solo con pack instalado** |
| **B3** Recomendaciones offline | Vectores audio+tags+letras con coseno en Room | Scoring ponderado género/BPM/año/artista | Aleatorio inteligente anti-fatiga | **B como núcleo; C como fallback; A opt-in** |
| **B4** Anti-fatiga | Modelo de repetición con decaimiento temporal | Reglas no repetir artista/álbum seguido + balancear duración | Ventana deslizante simple | **B (reglas); C siempre activo como red de seguridad** |
| **B5** Controles en vivo | Interpretar lenguaje natural con LLM local | Botones «Más energía», «Baja el ritmo», «Cambia de vibra», «Siguiente bloque» | Los mismos cuatro botones con efectos deterministas | **C/B (botones); A solo para frases libres** |
| **B6** Curaduría temporal | LLM arma sesión exacta con narrativa | Planificador por duración y momento del día | «45 min para correr» por corte de duración | **B/C ya; A para explicación opcional** |
| **C1** Clasificador local | ONNX/TFLite liviano (MediaPipe Tasks Audio + YAMNet) | LLM local descargado (título + artista + letra) | Heurística offline con tags + BPM + diccionario | **C ya; A (MediaPipe, no `tflite-task-audio`); B solo con pack** |
| **C2** Versiones/duplicados | Clustering por similitud de audio | Reglas sobre título + duración + bitrate | Live/Acoustic/Remix por regex, duplicados por bitrate | **C ya; B refinement; A si se reutiliza la huella C1 del mapa** |
| **D1** Perfil de gustos | Pesos aprendidos localmente | Reproducciones + favoritos + horarios + rachas, skips con penalización suave | Contadores Room simples | **B sobre `play_events` (J1/J2 ya hechos)** |
| **D2** Radar de salud | Informe con-score y priorización | Lista por categorías (portada, letra, bitrate, nombres, dañados) | Escaneo determinista que solo reporta | **C/B; jamás borrar archivos (Regla 9)** |
| **D3** Sesión de rescate | Sesión generada automáticamente | Cola guiada mientras el usuario corrige el radar | Cola manual ordenada por severidad | **B/C; sin bloquear la reproducción normal** |
| **D4** Modo Cápsula | ZIP con JSON + diffs generados por LLM | ZIP/JSON local con Antes vs Después | Export/import JSON local | **C/B; sin red, sin nube** |
| **Voz** (DJ-V) | TTS neuronal local Piper/Kokoro ONNX cuantizado | ElevenLabs opcional (key del usuario, desactivada) | Stingers en caché + subtítulos + silencio | **A/D/E primero; B solo si compila limpio; C nube desactivada** |
| **STT** | STT offline integrado | Push-to-talk manual | Campo de texto rápido | **Push-to-talk o texto; nunca escucha continua** |

---

## Hallazgos críticos que condicionan el diseño

Traídos de `docs/PLAN_BC_FUNCIONES_DIFICILES.md` (verificados 21-dic-2026) y cruzados con el inventario; se anotan acá para que DJ IA no repita un error ya investigado.

| Hallazgo | Consecuencia para DJ IA | Acción |
|---|---|---|
| **MediaPipe Tasks Audio (`com.google.mediapipe:tasks-audio`) es la ruta mantenida**; `tensorflow-lite-task-audio:0.4.4` está estancado desde **12-jul-2023**. MediaPipe calcula el log-mel internamente, modelo YAMNet oficial 4,13 MB, ~12 ms en Pixel 6 CPU. | El bloque C1 (clasificador local) no debe arrancar con la librería vieja. Además `tasks-audio` exige **minSdk 28** mientras el APK de referencia declara **minSdk 24** (inventario I6). | Usar MediaPipe desde el día 1; para minSdk < 28 degradar al Plan C heurístico. No aumentar `minSdk` sin justificación (Regla 7). |
| **AcoustID exigirá `user key` desde 1-ene-2027** (error 21 `user_key_required`), con headers `Acoustid-App-Key`/`Acoustid-User-Key` preferidos sobre parámetros de URL. | Si DJ IA reutiliza la huella/identificación (C2 o A3 con álbumes Live), el onboarding de keys del DJ IA debe contemplar la key del usuario **antes** del 1-ene-2027, no como ocurrencia posterior. | Campo opcional «AcoustID user key» en Preferencias, guardado fuera de logs; si falta, seguir con metadata local y C2 determinista. Nunca hardcodear. |
| **PANNs CNN14 LiteRT (162 MB fp16) no apto por defecto.** Requiere GPU delegate (XNNPACK rechaza fp16), log-mel en host y pesos CC-BY-4.0 con atribución. | No entra en el pack por defecto aunque haya 50 GB libres: inflaría la descarga y excluiría dispositivos sin GPU usable. | Quedaría como módulo «premium» opt-in, fuera del roadmap inicial de DJ IA; no confundir con el pack LLM. |
| **El LLM no se quema en el APK** (restricción del usuario, consistente con Regla 7 y con el APK de ~19,5 MB). | `assets/` queda para recursos pequeños; el modelo va a `filesDir/models/` con verificación y borrado. | Gestor de Pack con estados explícitos, checksum y confirmación de borrado. |
| **`dev.ffmpegkit-maintained:llama-android:0.1.1` VERIFICADO 21-dic-2026** (Maven Central: metadata/POM/AAR todos 200; AAR de 2,06 MB con `jni/arm64-v8a/{libllama,libllama_jni,libggml,libggml-base,libggml-cpu,libc++_shared}.so`; manifiesto `minSdkVersion="24"`; MIT; llama.cpp `b9878`; API pública `Llama.loadModel/complete/embed/releaseModel` + `LlamaConfig(contextSize, threads)`). | **Ventaja clave sobre MediaPipe**: no exige minSdk 28, así que **no necesita `overrideLibrary`** ni subir el mínimo del APK. La versión gratuita es **CPU/NEON sin Vulkan** y **solo `arm64-v8a`**. | Ya integrado en `app/build.gradle.kts` y usado por `LlmDjAdapter`. Consecuencias: (a) en `armeabi-v7a` no hay motor → cae a determinista por `UnsatisfiedLinkError` ya capturado; (b) sin streaming ni Vulkan (funciones Pro, descartadas: sin muros de pago); (c) MIT exige atribución → anotar en créditos/About; (d) regla del autor: RAM libre ≈ tamaño del modelo +20 %. |
| **Checksums de los GGUF verificados contra HuggingFace 21-dic-2026** (`X-Linked-Size` y `X-Linked-ETag` coinciden con las constantes de `LlmPackConfig`: Qwen2.5-1.5B 1117320736 B, Gemma-3-1B 806058496 B, Qwen2.5-0.5B 491400032 B). El repo oficial de Gemma está gated (401); se usa el espejo `bartowski`. | La descarga es anónima (sin token) y la validación es offline: se compara el SHA-256 calculado contra la constante del APK, no contra una descarga extra. | `LlmPackManager` escribe a `.part` y solo renombra si tamaño y checksum coinciden; borrado con confirmación. |
| **Swap no es RAM de cómputo.** | Un GGUF de ~1 GB más DSP más doble ExoPlayer pueden competir por memoria real aunque el sistema «tenga swap». | Carga *lazy*, liberación al terminar/background, fallback 0.5B → Plan C y una sola instancia activa de inferencia. |

---

## 1. Arquitectura del LLM local y Gestor de Pack DJ-LLM

### 1.1 Principios de arquitectura

- APK ligero: **ningún GGUF en `assets/`**; solo el código del Gestor y del adaptador de inferencia.
- Ubicación: `context.filesDir/models/`, privada de la app, nunca en almacenamiento compartido.
- **Carga *lazy* bajo demanda**: análisis de letras, generación de nombres de sesión y explicaciones de mix. La reproducción y el crossfade **nunca** esperan al modelo.
- **Liberación**: descargar el modelo de memoria al terminar la inferencia y al pasar a segundo plano; mantener solo la configuración y el resultado cacheado.
- **Fallback en cascada**: Plan A → Plan B (poca RAM o fallo de init nativa) → Plan C (siempre disponible). El fallback debe ser invisible para el usuario: la sesión ya venía armada por el núcleo determinista.
- Sin red durante el análisis: el modelo se descarga una vez con consentimiento; las letras y el perfil no salen del teléfono.

### 1.2 Gestor de Pack DJ-LLM (Preferencias → DJ IA)

Botón principal **«Descargar / Actualizar Pack DJ-LLM»** con barra de progreso; botón secundario **«Eliminar pack y liberar espacio»**.

| Estado | Qué muestra | Qué hace |
|---|---|---|
| No instalado | Tamaño estimado y nota «no necesario para escuchar» | Habilita descarga |
| Descargando | Barra de progreso (bytes/bytes) + cancelar | Escribe a archivo temporal dentro de `filesDir/models/` |
| Verificando | «Comprobando tamaño y checksum» | Compara tamaño y SHA-256 contra el manifiesto publicado; descarta el temporal si no coincide |
| Listo | Versión, tamaño, fecha; «Actualizar» disponible | Registra versión activa en Room/Preferences |
| Actualizando | Progreso + versión anterior conservada | No borra el pack anterior hasta validar el nuevo (reversibilidad) |
| Error | Motivo (checksum, espacio, init nativa) + «Reintentar» | Deja el Plan C funcionando; nunca deja la app en estado inconsistent |
| Eliminado | «Espacio liberado: X MB» | Confirmación explícita antes de borrar (Regla 9); solo borra el pack, nunca biblioteca del usuario |

Reglas del gestor: (a) comprobar espacio libre antes de empezar; (b) el pack parcial se descarta sin dejar basura; (c) la clave de checksum viene del manifiesto, no del propio archivo descargado; (d) el botón de eliminar pide confirmación y muestra cuánto se libera; (e) si la init nativa falla, avisa y ofrece el pack 0.5B sin culpar al usuario.

### 1.3 Plan A — LLM local descargable

- Motor: **llama.cpp vía JNI** o **MediaPipe LLM Inference** (elegir el que integre limpio con el CI; el repo no compila NDK local — `IMPLEMENTATION_MAP` I2).
- Modelos candidatos: **Qwen2.5-1.5B-Instruct GGUF Q4_K_M (~1 GB)** o **Gemma 3 1B-it Q4_K_M**.
- Usos: análisis de letras, nombres de sesiones y explicaciones de mix (por qué sigue esa pista, qué bloque viene).
- SALIDA: texto libre corto; siempre con abstracción de proveedor para poder cambiar de modelo sin tocar la UI.
- Carga bajo demanda y liberación en `onPause`/fin de trabajo, según 1.1.

### 1.4 Plan B — 0.5B con JSON estricto

- Modelo **0.5B Q4_K_M (~400 MB)**.
- **Prompts ultracortos** y **JSON estricto**: solo `mood`, `tema` de letras y `título` de playlist. Sin explicaciones largas, sin markdown.
- Validación del JSON en el adaptador: si no parsea o el campo falta, se descarta y se usa el valor del Plan C. Nunca mostrar texto del modelo sin validar.
- Es el destino automático del fallback por RAM o por fallo de init nativa.

### 1.5 Plan C — motor determinista dentro del APK (día 1)

- Reglas y plantillas para nombres de sesión y transiciones.
- Análisis de palabras clave de `.lrc` / `.txt` (ya hay base: `LyricUtil`, letras embebidas B1/B2, 928/1270 con letra y 383 con SYLT en el caso Music2).
- Transiciones con **diccionarios locales + estadísticas de audio** (BPM, energía, densidad/pico).
- Debe producir valor completo **sin pack descargado**: es la red de seguridad de todo DJ IA, no un «modo degradado» temporal.

### 1.6 Matriz de decisión — LLM

| Situación | Elección |
|---|---|
| Pack descargado, RAM holgada, init nativa OK, se pide explicación rica | **A** (1.5B Q4_K_M) |
| Poca RAM, init nativa falló, o solo hacen falta mood/tema/título | **B** (0.5B, JSON estricto) |
| Sin pack, sin red, o respuesta inválida/tardía | **C** (determinista, dentro del APK) |
| Dispositivo con menos RAM que el objetivo | **B/C** por defecto; el usuario puede forzar A bajo su responsabilidad |

---

## 2. Inventario DJ IA con planes A/B/C

Los estados por ID (veredicto de la auditoría 21-dic-2026) están en `FEATURE_INVENTORY.md` → «J. DJ IA» y en `docs/AUDIT_FEATURES.md`. Hay base implementada y cableada: motor determinista `DjIaEngine`, pack LLM descargable + `LlmDjAdapter`, clasificador YAMNet con modelo descargable y tabla Room `dj_audio_features` (vacía). El resto sigue 💡/🚧. Las matrices A/B/C de abajo se conservan como diseño.

### 2.A Motor de audio y cabina (DJ-A1 … DJ-A4)

| ID | Subfunción | A | B | C | Recomendación |
|---|---|---|---|---|---|
| DJ-A1 | Crossfade fijo/adaptativo por silencios | Media3/ExoPlayer doble instancia + rampa | `AudioProcessor` custom con *skip silence* | `fadeOut`/`fadeIn` básico | **C ya; A como upgrade; B evita doble instancia** |
| DJ-A2 | BPM, key y loudness (LUFS/ReplayGain) | DSP local ligero en background → Room al escanear | Estimar solo primeros/centrales 30–45 s | Tags ID3/Vorbis o energía por densidad/pico | **C al escanear; A en background; B para bibliotecas grandes** |
| DJ-A3 | Regla de álbumes continuos (Live/DJ set/conceptual) | Detectar álbum continuo y desactivar crossfade dentro del álbum | Flag de álbum en Room | Regla fija por `album` + `disc` | **C ya; A afina la detección** |
| DJ-A4 | Recorte de silencios y marcadores intro/outro | Umbrales + marcadores editables persistentes | Umbrales automáticos configurables | Umbral fijo sin UI avanzada | **C con valores por defecto; A/B añaden control** |

**Detalles**

- **DJ-A1:** la doble instancia es la única forma de solapar realmente dos pistas; por eso el Plan A se prueba aparte, con margen de RAM (no confiar en swap). El Plan B (`AudioProcessor` con *skip silence*) mantiene una sola instancia y es la alternativa cuando doble ExoPlayer complique la notificación/MediaSession. El Plan C es un fade de volumen simple, ya suficiente para el día 1 y compatible con la UI actual.
- **DJ-A2:** persistir BPM/key/LUFS en Room durante el escaneo evita recalcular en cada reproducción. El Plan B muestrea 30–45 s (inicio o centro) para no leer archivos completos; el Plan C se conforma con lo que ya traen los tags (BPM/ReplayGain) o una estimación burda de energía.
- **DJ-A3:** la regla es simple y de alto valor: **no crossfadear dentro de un álbum continuo** (Live, DJ set, conceptual), porque corta transiciones ya diseñadas. El Plan C la implementa con álbum/disco; el Plan A añade heurística sobre títulos (`Live`, `Mix`, `Part`) y duración.
- **DJ-A4:** umbrales para recortar silencios y marcar intro/outro. Ningún plan debe borrar audio: los marcadores son metadata no destructiva (Regla 9).

**Matriz de decisión — cabina**

| Situación | Elección |
|---|---|
| Día 1 / sin pack / equipos modestos | **C** (fade simple + regla de álbum + tags) |
| Se quiere solape real y hay RAM | **A** (doble instancia) |
| Se quiere limpieza de silencios sin doble instancia | **B** (`AudioProcessor`) |
| Biblioteca de 1270 pistas a escanear | **B** en A2 (ventana 30–45 s), cachear en Room |

### 2.B Curaduría y listas estilo Spotify DJ (DJ-B1 … DJ-B6)

| ID | Subfunción | A | B | C | Recomendación |
|---|---|---|---|---|---|
| DJ-B1 | Sesiones por bloques | LLM nombra/justifica bloques | Plantillas ponderadas por energía/mood | Bloques fijos: energía arriba, cierre tranquilo, throwbacks, deep cuts | **C ya; A para nombres** |
| DJ-B2 | Smart Mixes por género/década/BPM/idioma/mood (gym, madrugada, enfoque, fiesta) | Similitud audio+tags+letras | Ponderado género/BPM/año/idioma/mood | Filtros duros | **C ya; B punto dulce; A opt-in** |
| DJ-B3 | Recomendaciones offline por similitud | Vectores audio+tags+letras, coseno en Room | Scoring ponderado género/BPM/año/artista | Aleatorio inteligente anti-fatiga | **B núcleo; C fallback; A con pack** |
| DJ-B4 | Reglas anti-fatiga | Modelo de repetición con decaimiento | No repetir artista/álbum seguido + balancear duración | Ventana deslizante simple | **B + C siempre activo** |
| DJ-B5 | Controles en vivo | Lenguaje natural con LLM local | Botones: «Más energía», «Baja el ritmo», «Cambia de vibra», «Siguiente bloque» | Los mismos botones, efectos deterministas | **C/B; A solo para texto libre** |
| DJ-B6 | Curaduría temporal | LLM arma sesión con narrativa | Planificador por duración y momento del día | «45 min para correr» por corte de duración | **B/C ya; A para explicación** |

**Detalles**

- **DJ-B1:** los cuatro bloques son la columna vertebral. Cada bloque lleva una meta de energía y una dur objetivo; el LLM solo decora con un nombre (`Subida`, `Bajada`, `Throwbacks`, `Deep cuts`).
- **DJ-B2:** los cinco ejes son género, década, BPM, idioma y mood; los perfiles concretos son **gym, madrugada, enfoque, fiesta**. Con tags incompletos (caso Music2: 869 año/pista de 1270) el scoring debe tolerar campos vacíos sin excluir pistas.
- **DJ-B3:** los vectores del Plan A se guardan en Room y se comparan por coseno; el Plan B usa scoring ponderado y es suficiente; el Plan C garantiza variedad aunque no haya metadata.
- **DJ-B4:** anti-fatiga = no repetir artista/álbum seguido, espaciar repeticiones y balancear duraciones. Se aplica **después** del scoring, como filtro final, para que no se pueda desactivar por error.
- **DJ-B5:** los cuatro controles en vivo deben funcionar sin modelo; si hay pack, el control de texto libre se añade como extra, nunca como reemplazo de los botones.
- **DJ-B6:** la duración exacta (ej. **45 min para correr**) se resuelve por acumulación de duraciones con pegado al final; el momento del día ajusta el perfil de energía.

**Matriz de decisión — curaduría**

| Situación | Elección |
|---|---|
| Sin pack / offline / metadata incompleta | **C** (bloques fijos + filtros duros + anti-fatiga) |
| Metadata razonable, miles de pistas | **B** (scoring ponderado) |
| Pack LLM instalado y se quiere narrativa | **A** (nombres, explicaciones, texto libre) |
| Usuario pide sesión de duración exacta | **B/C** planificador por duración |

### 2.C Análisis de géneros y letras (DJ-C1 … DJ-C2)

| ID | Subfunción | A | B | C | Recomendación |
|---|---|---|---|---|---|
| DJ-C1 | Clasificador local | Modelo ONNX/TFLite liviano (**MediaPipe Tasks Audio + YAMNet**, no `tflite-task-audio`) | LLM local descargado (título + artista + letra) | Heurística offline con tags + BPM + diccionario | **C ya; A con MediaPipe; B solo con pack** |
| DJ-C2 | Detector de versiones/duplicados | Clustering por similitud de audio (reutiliza huella del mapa C1/C4) | Reglas título + duración + bitrate | Live/Acoustic/Remix por regex, duplicados por distinto bitrate | **C ya; B refinement; A opcional** |

**Detalles**

- **DJ-C1:** YAMNet da **clases de AudioSet (521)**, no géneros musicales: el mapeo AudioSet → género/mood es una tabla manual con margen de error y debe marcarse como «beta». Las letras se analizan con el Plan C (diccionario + palabras clave de `.lrc`/`.txt`) o con el pack (B). MediaPipe exige minSdk 28 (ver hallazgos).
- **DJ-C2:** detectar versiones (Live/Acoustic/Remix) y duplicados con distinto bitrate. Regla 9: los duplicados van a cuarentena/informe, **nunca a borrado automático**. Reutilizar C1/C4 del mapa (Chromaprint + Hamming) si ya están cableados.

**Matriz de decisión — análisis**

| Situación | Elección |
|---|---|
| Día 1, sin modelo | **C** (tags + BPM + diccionario) |
| Clasificación de audio local, APK chico | **A** (MediaPipe + YAMNet, minSdk 28) |
| Letras con matices, pack instalado | **B** (LLM 0.5B/1.5B con JSON estricto) |
| Duplicados "con distintos tags de bitrate" | **C/B**; **A** solo si hay huella ya calculada |

### 2.D Perfil, radar de salud y respaldo (DJ-D1 … DJ-D4)

| ID | Subfunción | A | B | C | Recomendación |
|---|---|---|---|---|---|
| DJ-D1 | Perfil local Room | Pesos aprendidos localmente | Reproducciones, skips rápidos con penalización suave, favoritos, horarios, rachas | Contadores simples | **B sobre `play_events` (J1/J2 hechos)** |
| DJ-D2 | Radar de salud de biblioteca | Score global priorizado | Categorías: sin portada HD, sin `.lrc`/`.txt`, bitrate bajo, nombres sucios (`%20`, `[320K]`), archivos dañados | Escaneo determinista que solo reporta | **C/B; solo lectura, nunca borrar** |
| DJ-D3 | Sesión de rescate | Generada automáticamente | Cola guiada mientras el usuario corrige el radar | Cola manual por severidad | **B/C; no bloquear la música** |
| DJ-D4 | Modo Cápsula | ZIP con JSON y diffs explicados | ZIP/JSON local con historial **Antes vs Después**, playlists DJ, reglas de renombrado, perfil de gustos | JSON local mínimo | **C/B; sin nube** |

**Detalles**

- **DJ-D1:** usar `play_events` (J1) y `StatsRepository` (J3) ya existentes. El skip rápido penaliza **suavemente** (no descarta al artista por un skip). Todo con flag `in_vault` coherente con la Regla 8: el perfil público nunca incluye el baúl salvo el modo privado de tres toques (J5).
- **DJ-D2:** el radar **reporta**, no corrige solo. Las categorías son exactamente: sin portada HD, sin `.lrc`/`.txt`, bitrate bajo, nombres sucios (`%20`, `[320K]`) y archivos dañados. Base real: 1126/1270 con portada, 841 ≥1000 px, 928 con letra, 383 con SYLT.
- **DJ-D3:** mientras el usuario arregla el radar, una sesión de rescate mantiene la experiencia útil; se alimenta del mismo scoring, pero sin exigir que se complete el arreglo.
- **DJ-D4:** exportar/importar **ZIP/JSON local**: historial Antes vs Después, playlists DJ, reglas de renombrado y perfil de gustos. Es el análogo local del backup del baúl (F6) pero sin cifrar por defecto y sin red; si el usuario incluye datos del baúl, aplicar Regla 8.

**Matriz de decisión — perfil y respaldo**

| Situación | Elección |
|---|---|
| Perfil | **B** (Room + penalización suave) |
| Radar | **B/C** con reporte solitario; ninguna escritura automática |
| Rescate | **B** (cola guiada) |
| Cápsula | **B** (ZIP/JSON con Antes vs Después); **C** si se quiere el mínimo |

---

## 3. Módulo de voz

### 3.1 Regla estricta (no negociable)

> **Prohibida la voz robótica por defecto.** Si la voz suena robótica **o tarda**, aplicar **silencio total** y, como máximo, un **subtítulo discreto opcional**. El selector arranca en **Apagado** (Plan E). Ninguna opción de voz puede activarse automáticamente ni durante la primera ejecución.

### 3.2 Alternativas (A–E)

| Alternativa | Descripción | Latencia | Robótico | Red | Recomendación |
|---|---|---|---|---|---|
| **A** | *Stingers* / locuciones cortas **pregrabadas en caché local** | 0 | 0 % | No | **Primera opción cuando se quiera audio** |
| **B** | TTS neuronal local ligero **Piper/Kokoro cuantizado ONNX** | Baja (según equipo) | Bajo | No | **Solo si compila limpio y no retrasa la build** |
| **C** | **ElevenLabs API opcional y DESACTIVADA por defecto**; solo con **API Key del usuario en Preferencias**, cachear audio, **nunca hardcodear** | Depende de red | Bajo | Sí | **Fuera del camino por defecto**; opt-in explícito |
| **D** | Subtítulos / tarjeta **«Nota del DJ»** en cápsula esmerilada estilo iOS, **sin audio** | 0 | N/A | No | **Activa por defecto en lugar de voz** |
| **E** | **Silencio puro** con *ducking* preparado; selector en **Apagado por defecto** | 0 | N/A | No | **Estado inicial del módulo** |

### 3.3 STT opcional

- **Push-to-talk manual** para «más energía», «cambia de vibra» y «siguiente bloque». **Nunca escucha continua**.
- Si no hay **STT offline confiable**, usar un **campo de texto rápido** con esas tres frases como sugerencias. El campo de texto es la implementación por defecto; el micrófono es un extra condicionado a que funcione sin red.
- Los tres comandos ya existen como botones (DJ-B5), así que STT es un atajo, no una dependencia.

### 3.4 Matriz de decisión — voz

| Situación | Elección |
|---|---|
| Estado inicial / no se configuró nada | **E** (silencio) + **D** (Nota del DJ opcional) |
| Se quiere audio sin riesgo | **A** (stingers cacheados) |
| Dispositivo con RAM y build limpia | **B** (Piper/Kokoro), siempre con fallback a E |
| Usuario aporta key y acepta red | **C** (ElevenLabs), desactivado por defecto, audio cacheado |
| STT | Push-to-talk manual o campo de texto; nunca escucha continua |

---

## 4. Orden de ejecución y roadmap

Criterio obligatorio: **núcleo en APK → LLM → voz**. Cada fase tiene un *gate*; no se arranca la siguiente si el gate no pasa (Regla 10).

| Orden | Fase | Alcance concreto | Entregable verificable | Gate para continuar |
|---|---|---|---|---|
| 0 | **Núcleo 100 % en APK** | Room, escaneo, tags, **Before vs After**, crossfade, loudness, Smart Mixes, Radar, Cápsula (DJ-A1–A4, B1–B6, C2, D1–D4) | Plan C funcionando sin pack ni red; sesión de 45 min; radar que no borra | Reproducción y UI existentes sin regresión (Regla 7) |
| 1 | **Gestor de descarga del LLM** | Preferencias → DJ IA, Pack DJ-LLM, progreso, tamaño/checksum, borrado con confirmación; integración A/B con fallback | Pack instalable y removable; Plan C sigue siendo el camino por defecto | Fallback demostrado: sin pack, con pack corrupto y con init fallida → la música sigue |
| 2 | **Análisis asistido por LLM** | Nombres de sesión, explicaciones de mix, mood/tema de letras (JSON estricto en 0.5B) | Salidas validadas; latencia medida en RAM física, no swap | Ninguna salida sin validar llega a la UI |
| 3 | **Voz** | Empezar por **A/D/E**; probar **B** solo si no retrasa la build; **C** desactivado con key del usuario | Silencio por defecto; stingers cacheados; subtítulo opcional | Cero voz robótica y cero activación automática |
| 4 | **STT opcional** | Push-to-talk manual o campo de texto para los tres comandos | Comandos funcionan sin escucha continua | Sin permiso de micrófono permanente |

**Nota sobre el orden:** el Gestor de Descarga se construye **después** del núcleo, pero el Plan C ya existía desde la fase 0; por eso «Gestor con Plan C funcionando desde el día 1» significa que el día 1 es la fase 0 y el gestor se monta encima sin cambiar el comportamiento base.

---

## 5. Riesgos y mitigaciones

| Riesgo | Impacto | Mitigación |
|---|---|---|
| Doble ExoPlayer para crossfade (A1) | Presión de RAM real, notificación/MediaSession duplicada | Probar en rama aparte; Plan B con `AudioProcessor`; Plan C por defecto |
| LLM ~1 GB + DSP + reproducción | Caídas por memoria aunque haya swap | Carga *lazy*, liberación en background, fallback 0.5B → C; swap no se cuenta como RAM |
| Descarga corrupta / checksum fallido | Instalación rota | Temporal + verificación tamaño/SHA-256; conservar versión anterior; rollback |
| Init nativa falla (JNI/MediaPipe) | Funciones de IA muertas | Fallback automático a B y luego C; mensaje honesto, sin reintentos infinitos |
| `tasks-audio` exige minSdk 28 vs APK minSdk 24 | No se puede clasificar audio en el APK actual | Degradar C1 a heurística en <28; no subir `minSdk` sin decisión explícita |
| AcoustID sin user key desde 1-ene-2027 | Error 21 en identificación reutilizada | Onboarding de key en Preferencias antes de esa fecha; headers, nunca en logs; fallback local |
| PANNs 162 MB | Descarga grande, dispositivos sin GPU | Fuera del pack por defecto; módulo opt-in futuro |
| Mood estimado | Expectativa falsa de «emoción real» | Marcar como beta; heurística sobre tags + tempo (hallazgo del plan B/C) |
| Voz robótica / lenta | Mala experiencia | Regla estricta: silencio + subtítulo; selector Apagado; B solo si compila limpio |
| Nube (ElevenLabs) con key | Privacidad/costo | Desactivada, opt-in, audio cacheado, key del usuario nunca en código |
| Radar de salud «arregla» archivos | Pérdida de biblioteca (Regla 9) | Solo reporta; correcciones pasan por preview/undo (A1/A7) |
| Perfil con baúl | Fuga de privacidad (Regla 8) | Flag `in_vault` y vista pública por defecto; tres toques para modo privado |

---

## 6. Criterios de verificación y definición de «hecho» (Regla 10)

- Sin pack instalado: sesión completa, crossfade, Smart Mix, radar y Cápsula funcionan (Plan C puro).
- Con pack corrupto: verificación falla, pack se descarta, Plan C sigue activo, se puede reintentar.
- Con init nativa fallida: fallback a 0.5B y luego a C sin crash ni pantalla en blanco.
- Memoria: medir pico con el pack cargado; la liberación al pasar a segundo plano debe ser observable.
- Voz: con el selector en Apagado no se reproduce ningún audio; con stingers no hay síntesis; si B se activa, comparar contra silencio antes de aceptarlo.
- Datos: migraciones Room reales y reversibles; Cápsula export/import con Antes vs Después; nada se borra sin confirmación.
- Red: Modo avión durante todo el flujo del núcleo; la descarga del pack es el único momento de red (y es opt-in).
- No regresión: estética, temas (26 estilos), bottom nav de 5 ítems y MediaSession intactos.

---

## 7. Fuentes y consistencia

- `FEATURE_INVENTORY.md` → sección «J. DJ IA» (inventario de estado) y sección J anterior (Wrapped/baúl, `J1`–`J8`).
- `docs/IMPLEMENTATION_MAP.md` → filas del roadmap para núcleo DJ IA, Gestor LLM y voz; hallazgos críticos.
- `docs/PLAN_BC_FUNCIONES_DIFICILES.md` → MediaPipe vs `tflite-task-audio`, AcoustID 2027, PANNs 162 MB, minSdk 28, YAMNet/AudioSet, licencias.
- `PROJECT_RULES.md` → Reglas 2/5/6/7/8/9/10/11 (alternativas, inventario vivo, diseño previo, no romper, privacidad, no borrar, verificación, continuidad).
- Caso de prueba Music2: 1270 audios (1126 con portada, 841 ≥1000 px, 928 con letra, 383 con SYLT) — base para el radar DJ-D2.
