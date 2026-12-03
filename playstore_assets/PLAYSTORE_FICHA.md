# Kit de Publicación — FritoMusic (Google Play Console)

Todo el material visual generado en esta carpeta ([playstore_assets](file:///c:/Users/kurtc/Documents/FritoMusic/playstore_assets)) cumple con las medidas oficiales de Google Play Store.

---

## 1. Archivos de Imagen Generados

| Archivo | Dimensiones | Peso aprox. | Uso recomendado |
| :--- | :---: | :---: | :--- |
| `icon_playstore_512x512.png` | **512 × 512 px** | ~237 KB | **Subir a Google Play Console** *(PNG 32-bit, fondo completo sin esquinas redondeadas; Play Store aplica el recorte automáticamente)* |
| `feature_graphic_1024x500.png` | **1024 × 500 px** | ~117 KB | **Gráfico destacado (Feature Graphic)** obligatorio en Google Play Console |
| `icon_hi_res_1024x1024.png` | **1024 × 1024 px** | ~1023 KB | Kit de prensa, redes, GitHub o AppGallery |
| `icon_rounded_preview_512x512.png` | **512 × 512 px** | ~231 KB | Vista previa con esquinas redondeadas para web/redes *(no subir a Play Console)* |
| `icon_adaptive_foreground_432x432.png` | **432 × 432 px** | ~127 KB | Capa `foreground` transparente de ícono adaptativo (`#111423` de fondo) |
| `icon_web_192x192.png` / `icon_small_96x96.png` | **192×192 / 96×96 px** | ~35 / 10 KB | Favicons, web y miniaturas |

---

## 2. Ficha de Google Play Store (Español — `es-419` / `es-ES`)

### Nombre de la aplicación *(máx. 30 caracteres)*
- **Opción recomendada (26 chars):** `FritoMusic: Audio y Letras`
- **Opción alternativa (30 chars):** `FritoMusic - Reproductor Hi-Fi`
- **Minimalista (10 chars):** `FritoMusic`

### Descripción breve *(máx. 80 caracteres — 78 chars exactos)*
```text
Reproductor de música con letras en vivo, temas Studio, ecualizador y offline.
```

### Descripción completa *(máx. 4,000 caracteres)*
```text
🎧 FritoMusic es un reproductor de música moderno para Android diseñado con Jetpack Compose y Material 3 que combina tu biblioteca de audio local con streaming inteligente, letras sincronizadas y personalización visual de nivel estudio.

✨ LO MÁS DESTACADO

• Reproductor Acústico Avanzado
Disfruta tu música en MP3, FLAC, M4A, AAC, OPUS, OGG o WAV con barra de onda interactiva (waveform), modo Mejor Parte, control de velocidad/tono, Crossfade real con transición suave y temporizador inteligente.

• Letras Sincronizadas en Vivo y Traducción Bilingüe
Sigue cada verso en tiempo real en formato LRC y traduce letras automáticamente con proveedores de IA configurables. Selecciona hasta 7 líneas de tu canción favorita para exportarlas como imagen estilizada o clip MP4 con audio sincronizado para compartir en tus estados o redes.

• Frito Theme Engine v2 + Estudio de Temas
Personaliza cada detalle de la interfaz con 7 temas nativos inspirados en estéticas icónicas: Vaporwave Sunset, Frutiger Aero, Cyberpunk HUD, Walkman 80s, Vaporwave 98, Liquid Glass y Pixel Art 16-Bit. También puedes crear, importar y compartir paquetes de temas (.fritotheme / .json).

• Biblioteca Local y Carpetas Inteligentes
Explora tu colección por carpetas, álbumes, artistas o playlists locales con carátulas automáticas, ocultación de elementos, renombrado personalizado y respaldo/restauración de datos.

• Ecualizador Nativo y Boost de Volumen
Ajusta cada frecuencia con ecualizador de bandas integrado y refuerzo de ganancia de hasta 200% mediante procesamiento de audio en tiempo real.

• Modo Offline y Gestión de Descargas
Escucha tus archivos guardados sin conexión en cualquier lugar, con etiquetado de metadatos y carátula incrustada, widget de escritorio interactivo y reproducción continua en segundo plano sin interrupciones.

• Privacidad Primero
Tu biblioteca, preferencias y claves personales se almacenan de forma local y cifrada en tu dispositivo.

Descarga FritoMusic y lleva tu música con estilo, fluidez y control total.
```

### Notas de la versión `1.0.0` *(máx. 500 caracteres)*
```text
🎵 Lanzamiento inicial de FritoMusic:
• Reproductor híbrido Material 3 con waveform interactivo y Crossfade real.
• Letras sincronizadas en vivo, traducción bilingüe y exportador a imagen o clip MP4.
• Frito Theme Engine v2 con 7 temas nativos y Estudio de Temas (.fritotheme).
• Ecualizador nativo, Boost de audio 200%, soporte FLAC/OPUS/AAC/MP3 y widget de escritorio.
```

---

## 3. Ficha en Inglés (`en-US` — opcional pero recomendada para alcance global)

### App Name *(<= 30 chars)*
`FritoMusic: Player & Lyrics` *(27 chars)*

### Short Description *(<= 80 chars — 78 chars exactos)*
```text
Modern music player with live lyrics, Studio themes, equalizer & offline mode.
```

### Full Description
```text
🎧 FritoMusic is a modern Android music player built with Jetpack Compose and Material 3, bringing together your local audio collection, real-time synced lyrics, DSP audio controls, and full visual customization.

✨ KEY FEATURES

• Advanced Acoustic Player
Play MP3, FLAC, M4A, AAC, OPUS, OGG, and WAV files with an interactive waveform scrub bar, Best Part detector, playback speed controls, real overlapping Crossfade, and a smart sleep timer.

• Live Synced Lyrics & Shareable Clips
Follow every line in real time with LRC lyric sync and optional AI bilingual translation. Pick up to 7 lines to export custom lyric cards or MP4 video clips with synced audio.

• Frito Theme Engine v2 & Theme Studio
Transform your player with 7 built-in themes—Vaporwave Sunset, Frutiger Aero, Cyberpunk HUD, Walkman 80s, Vaporwave 98, Liquid Glass, and Pixel Art 16-Bit—or import custom .fritotheme packs.

• Built-In Equalizer & 200% Volume Boost
Shape your sound with a multi-band equalizer and real-time audio boost processing.

• Smart Local Library & Desktop Widget
Browse by folders, albums, artists, and local playlists with offline resilience, backup/restore support, and a home screen playback widget.
```

---

## 4. Metadatos y Configuración en Play Console

- **Versión configurada para el AAB:** `versionName = "1.0.0"` (`v1.0.0`), `versionCode = 1` *(centralizada en `gradle.properties`; recuerda incrementar `APP_VERSION_CODE` en +1 cada vez que subas una nueva compilación a Play Console)*.
- **Categoría:** `Música y audio` (`Music & Audio`)
- **Etiquetas sugeridas (hasta 5):** `Reproductor de música`, `Música sin conexión`, `Reproductor de audio`, `Ecualizador`, `Letras`
- **Clasificación de contenido (IARC):** `Para todo público` / `PEGI 3` *(solo marca que el usuario puede reproducir/buscar contenido multimedia externo si aplica)*
- **Audiencia objetivo:** `13+` o `18+` *(evita marcar niños menores de 13 años para no activar la política estricta de Families)*
- **Especificaciones para tus Capturas y Video:**
  - **Capturas de teléfono:** entre `2` y `8` imágenes PNG/JPG, proporción `9:16`, mínimo `1080 × 1920 px` recomendados (sin notificaciones basura ni hora con íconos raros arriba si quieres que luzcan limpias).
  - **Video promocional:** YouTube URL pública o oculta (*Unlisted*), preferiblemente 16:9 o vertical; puedes subir ahí el [FritoMusic_Promo.mp4](file:///c:/Users/kurtc/Documents/FritoMusic/docs/promo/FritoMusic_Promo.mp4) si quieres mostrar el formato vertical o recortado/enmarcado.

---

## 5. Seguridad de Datos (Data Safety) y Política de Privacidad

1. **URL de Política de Privacidad:** Obligatoria en Play Console.
   - **URL publicada (GitHub Pages):** `https://kurtcobain2728.github.io/FritoMusic/privacy-policy.html`
   - El código fuente de la página es [privacy-policy.html](file:///c:/Users/kurtc/Documents/FritoMusic/privacy-policy.html) (español + inglés).
   - **Resumen honesto de datos:** FritoMusic funciona de forma local en el dispositivo; solo realiza conexiones a servidores externos cuando el usuario reproduce/busca música online, consulta letras/carátulas, o introduce su propia clave API de IA (almacenada localmente con cifrado `EncryptedSharedPreferences`). No vende ni comparte datos personales con terceros para publicidad.
2. **En Data Safety de Play Console:**
   - Si no usas Firebase Analytics ni AdMob ni cuentas propias de servidor FritoMusic, declara que la app **no recopila datos de usuario en servidores propios del desarrollador** (solo procesamiento efímero en funciones de red iniciadas por el usuario).

---

## 6. ⚠️ Alertas Técnicas Antes de Subir el `.aab` (Detectadas en el Proyecto)

Revisa estos 4 puntos en [AndroidManifest.xml](file:///c:/Users/kurtc/Documents/FritoMusic/app/src/main/AndroidManifest.xml) y [build.gradle.kts](file:///c:/Users/kurtc/Documents/FritoMusic/app/build.gradle.kts) porque Google Play suele rechazar el envío automático si están presentes sin declaración especial:

1. **`REQUEST_INSTALL_PACKAGES`** ([AndroidManifest.xml L20](file:///c:/Users/kurtc/Documents/FritoMusic/app/src/main/AndroidManifest.xml#L20)):
   - Google Play **prohíbe** apps que descargan/instalan actualizaciones APK fuera de Play Store (auto-updater interno). Para la versión de Play Store conviene quitar ese permiso y desactivar el actualizador in-app (o compilar con un flavor `playstore`).
2. **`MANAGE_EXTERNAL_STORAGE`** ([AndroidManifest.xml L14](file:///c:/Users/kurtc/Documents/FritoMusic/app/src/main/AndroidManifest.xml#L14)):
   - Play Store rechaza casi cualquier app de música que pida Acceso a Todos los Archivos. Con `READ_MEDIA_AUDIO` (Android 13+) y `READ_EXTERNAL_STORAGE` / `MediaStore` ya cubres lectura y escritura de música.
3. **`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`** ([AndroidManifest.xml L8](file:///c:/Users/kurtc/Documents/FritoMusic/app/src/main/AndroidManifest.xml#L8)):
   - En Play Console te pedirán formulario de justificación; si no quieres demoras en revisión, evalúa retirarlo en el build de Play Store.
4. **`targetSdk = 34`** ([build.gradle.kts L25](file:///c:/Users/kurtc/Documents/FritoMusic/app/build.gradle.kts#L25)):
   - Verifica en Play Console si actualmente exige **`targetSdk = 35`** (Android 15) o superior para apps nuevas antes de subir el `.aab`.
5. **Política de contenido / YouTube:**
   - Recuerda nunca usar las palabras *"descargar videos/música de YouTube"* ni logotipos de terceros en tu ficha de Play Store, capturas o título, ya que Google Play suspende apps clientes de YouTube por políticas de marca y descarga.
