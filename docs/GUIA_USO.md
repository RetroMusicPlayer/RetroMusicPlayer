# Guía de uso — funciones nuevas (RetroMusicPlayer fork)

**Actualizada:** 21-dic-2026. Esta guía describe cómo se llega a cada función en la app real,
con las entradas exactas (menú, gesto o pantalla) y las limitaciones honestas de cada una.

> Convención: lo que está marcado con ⚠️ tiene una limitación conocida que conviene leer
> antes de depender de esa función.

---

## 1. Estadísticas (Wrapped)

**Entrada:** menú ⋮ (arriba a la derecha) → **Estadísticas**.

- Se abre con las tarjetas de resumen: minutos, canciones, artistas, días activos y porcentaje
  de saltos, más el top de canciones y artistas.
- **Período:** arriba hay cuatro botones — *Hoy*, *Semana*, *Mes*, *Año*. "Hoy" es el día de
  hoy local (desde la medianoche), no las últimas 24 horas.
- **Exportar:**
  - el botón flotante (▶/compartir) genera la **tarjeta como imagen PNG**;
  - el menú ⋮ de esa pantalla tiene **Exportar CSV** (una fila por reproducción, con género,
    duración, si se completó y si se saltó) y **Exportar JSON** (resumen + tops + eventos).
  - Lo exportado respeta el modo en el que estés viendo: en modo público **no** se incluyen
    las canciones del baúl.

### Modo privado (tres toques)

**Gesto:** tres toques seguidos (en menos de ~1,2 s) sobre la **esquina superior derecha**.

- Alterna entre ver todo (incluye el baúl) y ver solo lo público.
- El único aviso de que estás en modo privado es un punto sutil; **no hay botón visible**.
- Sirve para que nadie que te prestel el teléfono vea lo que escuchaste en privado.
- ⚠️ Si se te olvida que lo activaste, vas a ver números que no cuadran con lo público.

⚠️ El gesto es discreto a propósito: si se te olvida que activaste el modo privado, vas a ver
números que no cuadran con lo público. Mirá el punto indicador.

---

## 2. Baúl privado

**Entrada:** **mantené apretado** (long-press) sobre la misma esquina superior derecha de la
pantalla de Estadísticas. No aparece en ningún menú.

- **Agregar:** tocá *Elegir carpeta* (toma una carpeta completa y todo lo que haya adentro,
  hasta 8 niveles de profundidad) o *Elegir archivos*. Los archivos se **copian** al
  almacenamiento privado de la app (`filesDir/vault/`); el original queda donde estaba.
- **Reproducir:** la lista aparece debajo. **Tocar** un ítem lo reproduce. *Reproducir todo*
  y *Aleatorio* arman la cola con todo el baúl.
- **Quitar:** mantené apretado un ítem y confirmá. Borra la copia privada; **tus originales
  no se tocan**.

### Qué es privado y qué no

| Sí | Todavía no |
|---|---|
| Las canciones del baúl no aparecen en Canciones/Álbumes/Artistas | ⚠️ La notificación, la pantalla de bloqueo y Android Auto **sí muestran** título y artista mientras suena una canción del baúl |
| No se indexan en MediaStore (otras apps no las ven) | ⚠️ El archivo **no está cifrado** en disco; vive en la carpeta privada de la app |
| Las estadísticas del baúl se separan de las públicas | ⚠️ El scrobbling **no** las envía, salvo que actives el opt-in aparte |
| Ningún scrobbler externo recibe sus datos (no se emite el broadcast público) | |

---

## 3. Editor de canciones (tags, metadatos, letras, portadas)

**Entrada:** abrís una canción → editor de tags (el mismo de siempre).

Arriba hay cuatro acciones:

1. **Identificar** (ícono de lupa) — huella acústica: Chromaprint → AcoustID → MusicBrainz.
   La primera vez te pide tu **App key** y **User key** de AcoustID (se guardan en el
   dispositivo, nunca se comparten). A partir de ahí te muestra la coincidencia y podés
   *Aplicar a los campos*.
   ⚠️ AcoustID va a exigir la user key de forma obligatoria desde el 1-ene-2027; por eso el
   campo existe desde ahora.
2. **Buscar metadatos** (menú ⋮) — una sola pasada que busca en **MusicBrainz**, baja la
   **letra** de **LRCLIB** y valida una **portada** (Cover Art Archive → Deezer → iTunes).
   Al aplicar rellena título, artista, álbum, género, año, **la letra** y **carga la portada**.
   ⚠️ Respeta los límites de las APIs (MusicBrainz ~1 búsqueda por segundo): si editás muchos
   archivos seguidos, va a ir pausado a propósito para que no te baneeen.
3. **Analizar con DJ IA** (menú ⋮) — análisis de la letra y el título con el modelo local.
   Si no instalaste el pack, avisa que está en modo determinista (más burdo) y cómo mejorarlo.
   ⚠️ El botón "usar como género" aplica el *tema* detectado (2 palabras), que es aproximado.
4. **Analizar audio con IA** (menú ⋮) — clasificación del audio real con YAMNet: género,
   ambiente, instrumentos y escena. Necesita el modelo descargado (ver punto 4).

---

## 4. DJ IA (Ajustes → DJ IA)

**Entrada:** Ajustes → **DJ IA**.

Acá hay dos descargas de modelos. Ninguna va dentro del APK: se descargan a la carpeta
privada de la app y las podés borrar para liberar espacio.

### Pack DJ-LLM (~1 GB)

Es el "cerebro" del DJ: analiza letras con un modelo de lenguaje y nombrar sesiones.

- **Descargar / Actualizar Pack DJ-LLM** baja un Qwen2.5-1.5B cuantizado, verifica tamaño y
  **SHA-256**, y recién entonces lo instala.
- Se **carga en el momento** en que hace falta (no está en memoria todo el tiempo) y se libera
  al terminar o al irte a segundo plano.
- Si la memoria disponible es insuficiente, el DJ **no intenta** cargar el modelo y cae al modo
  determinista automáticamente.

### Modelo de clasificación de audio (~4 MB)

Es el que usa *Analizar audio con IA* del editor de canciones. Es el modelo oficial de Google
(YAMNet) y se verifica con hash.

⚠️ En Android 7 y anterior esta sección **no aparece**: MediaPipe necesita Android 9 o
superior, y bajar 4 MB de un modelo que no se puede usar sería desperdiciar espacio.

### Privacidad

Ninguno de estos análisis sube nada a la nube. Todo ocurre en el dispositivo.

---

## 5. Scrobbling (Ajustes → Scrobbling)

**Entrada:** Ajustes → **Scrobbling**.

Envía lo que escuchaste a ListenBrainz, a Last.fm, o a ambos. Cada destino se activa aparte.

### ListenBrainz (gratis, abierto)

1. Entrá a `listenbrainz.org/settings`, copiá tu **user token**.
2. Activá el interruptor y pegá el token.

### Last.fm (scrobblear es gratis)

1. Creá una aplicación en `last.fm/api/account/create` y anotá la **API key** y el **API secret**.
2. Cargá ambos en la pantalla.
3. Tocá **Iniciar sesión** y poné tu usuario y contraseña. La contraseña se usa **una sola vez**
   para obtener la *session key* y **no se guarda en ningún lado**.

⚠️ Las **lecturas** de la API de Last.fm (tu perfil, tus datos) requieren cuenta Pro. El
scrobbling —escribir lo que escuchaste— es gratis y es lo único que usa esta app.

### Cola offline y baúl

- Si no hay red, los scrobbles **se guardan** y se reintentan solos (con espera creciente).
  La cantidad que está esperando se muestra en *Scrobbles en cola*.
- **Las canciones del baúl NO se scrobblean.** Para enviarlas igual hay que activar
  *Scrobblear también el baúl*, y eso te va a pedir confirmación: las publica en tu perfil
  público. Es la excepción, no la regla.

---

## 6. Cosas que todavía no están

Para que no los busques:

- Campos avanzados en el editor de tags: ReplayGain, BPM y comentario (el editor por lotes sí tiene preview y deshacer, y limpieza de títulos basura).
- Deshacer en el editor de una sola canción (por ahora el deshacer está en el editor por lotes).
- Letras sincronizadas en el frame ID3 **SYLT** embebido (sí funcionan los archivos `.lrc` y la letra con timestamps dentro del tag de letra).
- Ecualizador interno (hoy delega en el panel del sistema).
- Backup/exportación del baúl privado (si desinstalás la app, se pierde).
- Cifrado del baúl en reposo (los archivos viven en la carpeta privada de la app, sin cifrar).