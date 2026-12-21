# Reglas del proyecto — RetroMusicPlayer + TagFlow

**Fecha:** 20-dic-2026
**Base de código:** `/public/projects/RetroMusicPlayer` (GPLv3, rama `dev`, commit `41af88d`).
**Plantilla de referencia:** APK de **Automatic Tag Editor** (descompilado/ofuscado; localización pendiente).
**Caso de prueba real:** `/public/projects/TagFlow/Music2` (1270 audios).
**Objetivo:** añadir funciones de tag editor avanzado, identificación de audio (huella + IA), estadísticas tipo Wrapped, baúl privado y scrobbling, **sin modificar la estética ni las funciones existentes** salvo que sea imprescindible para evitar duplicación.

---

## 1. Reglas del proyecto

### Regla 1 — Revisar el APK de Automatic Tag Editor antes de cada paso
Antes de diseñar o implementar cualquier función, consultar el APK original (descompilado en la medida de lo posible) como plantilla funcional. Aunque esté ofuscado, sirve para:
- Ver flujos de UI y estados.
- Identificar campos de metadatos y formatos soportados.
- Detectar funciones que no habíamos considerado.
- Comparar comportamiento esperado.

Si el APK no está localizado, la primera tarea de cualquier paso es buscarlo/descompilarlo o documentar por qué no se puede.

### Regla 2 — Siempre existe una alternativa
Para cada función que no se haya logrado al 100%, investigar a fondo la **mejor herramienta alternativa open source o gratuita** antes de rendirse. Aplica también a funciones que ya funcionan: documentar un plan B y un plan C.
- Priorizar APIs públicas y bibliotecas mantenidas.
- Verificar límites, autenticación, licencias y costos.
- Registrar la alternativa en `FEATURE_INVENTORY.md`.

### Regla 3 — Reconocimiento de audio con IA, no solo huellas
Además de las huellas (Chromaprint/AcoustID), investigar y evaluar modelos de IA que reconozcan audio:
- Modelos locales: PANNs, YAMNet, MERT, CLAP, Essentia/EffNet.
- APIs: ACRCloud, AudD, ShazamIO (solo experimental).
- Objetivo: identificar canciones mal etiquetadas (ej. artista equivocado), completar metadatos, género/mood/emociones y portadas cuando la huella no alcance.
- La IA debe ser **opt-in** y respetar privacidad; el reproductor es local.

### Regla 4 — Descompilar e investigar el APK al máximo
- Descompilar el APK con las mejores herramientas disponibles (apktool, jadx, unzip, androguard).
- Extraer `AndroidManifest.xml`, recursos, strings, layouts y smali.
- Complementar con investigación web sobre Automatic Tag Editor: funcionalidades, capturas, reseñas, cambios de versión, permisos.
- Documentar hallazgos en `docs/APK_NOTES.md` (o similar) y actualizar el inventario.

### Regla 5 — Inventario vivo de funcionalidades
Mantener `FEATURE_INVENTORY.md` como fuente única de verdad. Toda idea, función o requisito que surja debe registrarse ahí con:
- ID, nombre, descripción, estado (idea/diseño/en curso/hecho/bloqueado).
- Herramienta principal, alternativas, riesgos.
- Dueño/rama si aplica.
Ninguna función se pierde por cambio de rumbo.

### Regla 6 — Diseñar el máximo potencial antes de implementar
Antes de codificar, definir el alcance completo de la función: casos de uso, datos, UI, rendimiento, privacidad, exportación, integración y pruebas. Evitar parches que obliguen a rediseñar después. Documentar el diseño en `docs/`.

### Regla 7 — Solo añadir; no romper lo existente
- No modificar la estética, temas, animaciones ni funciones actuales de RetroMusicPlayer.
- Añadir pantallas, menús, servicios y preferencias nuevas.
- Si hay que tocar algo existente, hacerlo de forma mínima, justificada y con prueba de no regresión.
- Respetar `AGENTS.md` del repo: wrapper de Gradle, Java 21, flavors `normal`/`fdroid`, Koin, Room con migraciones reales, sin Compose salvo pedido explícito.

### Regla 8 — Privacidad del baúl y estadísticas separadas
- Los archivos del baúl **no deben aparecer** en otras apps ni en el gestor de archivos del sistema.
- La reproducción desde el baúl no debe filtrar título/artista/portada en notificaciones, lockscreen, MediaSession ni scrobbling externo.
- Estadísticas: vista pública por defecto (sin baúl); vista privada con baúl solo tras tres toques en la zona designada.
- Todo evento de reproducción debe llevar flag `in_vault`.

### Regla 9 — Nada se borra sin confirmación
- Duplicados y archivos conflictivos van a cuarentena/backup, no a borrado directo.
- Operaciones destructivas requieren confirmación explícita y backup previo.
- Respetar el trabajo ya hecho en Music2.

### Regla 10 — Verificar antes de declarar "hecho"
- Compilar (local o CI) y correr lint cuando se toque código.
- Para cambios de datos, migración Room probada y reversible.
- Para funciones de red, probar rate limits, timeouts y modo offline.
- Documentar comandos, exit codes y riesgos.

### Regla 11 — Continuidad sin pausa (no frenar a preguntar)
- **Continuar siempre con lo que falte, sin detenerte a preguntar**, siguiendo el orden por importancia o por complejidad.
- Las dudas se resuelven con la mejor decisión justificada y se anotan en el inventario/mapa; **no bloquean el avance**.
- Único matiz (convive con la Regla 9): se consulta recién ante una acción destructiva/irreversible o un riesgo de seguridad real (credenciales, borrado de datos del usuario). El resto se decide y se ejecuta.

---

### Regla 12 — Nada se queda a medias ni como "esqueletos"

Una función se considera **terminada** solo cuando el usuario puede usarla de punta a punta, no
cuando existe el código que la hace posible. Está prohibido dejar:

- un repositorio/servicio escrito **sin el botón o la pantalla que lo dispara**;
- un modelo o dataset con la lógica de carga pero **sin el descargador** que lo trae al dispositivo;
- una entidad de Room o un `DataSource` **sin la ruta de UI** que los usa;
- un `TODO`/placeholder que el usuario vea o pueda chocar con él.

Antes de dar una tanda por cerrada, revisar la columna "Estado" de `FEATURE_INVENTORY.md`: si algo
pasó de 💡/📐 a "código escrito", **hay que llegar a ✅ cableado** en la misma tanda o anotar
explícitamente el bloque restante como la siguiente tarea obligatoria, no como opción.

Motivo: en la tanda del 21-dic-2026 quedaron A4/B3/A5 (motor de metadatos/letras/portadas) y C2
(clasificador YAMNet) escritos pero sin botón ni descargador de modelo, o sea inutilizables por el
usuario. Se corrigió cableando A4/B3/A5 y agregando el descargador de C2.

## 2. Reglas técnicas heredadas del repo (`AGENTS.md`)

- Usar el Gradle wrapper (`./gradlew`), nunca un Gradle global.
- JDK 21 obligatorio (`sourceCompatibility`/`jvmTarget` 21).
- `normal` = Play/Cast/billing; `fdroid` = stubs. No referenciar clases `normal` desde `main`.
- `App.kt` para startup; `MainModule.kt` es el mapa de DI (Koin).
- Cambios de esquema Room: migración real registrada en `addMigrations(...)` y versión incrementada.
- Nada de Compose salvo pedido explícito.
- No agregar streaming/descarga: es un reproductor local.
- Correr I/O en `Dispatchers.IO`.

---

## 3. Estado de herramientas del entorno

- **Compilación local bloqueada** por `aapt2` x86-64 sin binario aarch64, JDK 21 ausente y Platform 36 ausente. Alternativa robusta: **GitHub Actions** (el repo ya trae workflow con JDK 21 y `./gradlew app:assemble`).
- Se puede editar código y validar sintaxis/estilo, pero el build debe hacerse en CI o en una máquina x86-64.
- RAM disponible ~3.3 GB; builds locales con `-Xmx2g --no-daemon --max-workers=2` si se intenta.

---

## 4. Documentos relacionados

- `ANALYSIS.md` — análisis del repo RetroMusicPlayer (módulos, features, puntos de inserción, riesgos).
- `FEATURE_INVENTORY.md` — inventario vivo de funcionalidades.
- `research/alternatives.md` — alternativas open source/APIs por función.
- `research/wrapped-scrobbler.md` — diseño de estadísticas/Wrapped y scrobbling (pendiente).
- `research/vault-private-storage.md` — viabilidad del baúl privado (pendiente).
- `docs/APK_NOTES.md` — hallazgos del APK Automatic Tag Editor (pendiente).
