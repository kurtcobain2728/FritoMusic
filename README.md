<div align="center">

<img src="docs/images/banner_hero.jpg" alt="FritoMusic Hero Banner" width="100%" />

# FritoMusic

**Reproductor musical híbrido Offline & Streaming para Android, construido con Kotlin, Jetpack Compose y Media3 ExoPlayer.**

[![Version](https://img.shields.io/badge/Version-v1.0.0-1DB954?style=for-the-badge)](https://github.com/kurtcobain2728/FritoMusic/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.10-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Media3](https://img.shields.io/badge/Media3%20ExoPlayer-1.2.1-1DB954?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/media/media3)
[![Room](https://img.shields.io/badge/Room-2.7.2-00ACC1?style=for-the-badge&logo=sqlite&logoColor=white)](https://developer.android.com/training/data-storage/room)
[![Min SDK](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--34)-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com/)

</div>

---

## Acerca del Proyecto

**FritoMusic** combina un reproductor local audiófilo con una experiencia completa de streaming en la nube en una sola interfaz **Glassmorphism**. Funciona **100% offline sin necesidad de iniciar sesión** sobre tus archivos locales y, si conectas una cuenta de streaming, sincroniza catálogo, historial, playlists, explorador por géneros/estados de ánimo y descargas de alta fidelidad con aislamiento estricto por cuenta.

---

## Funciones Destacables

### 1. Reproductor Inteligente, "Mejor Parte" & Letras Bilingües (Imagen + Video MP4)

<div align="center">
  <img src="docs/images/showcase_player_lyrics.jpg" alt="Reproductor Acústico, Mejor Parte y Letras Bilingües" width="100%" />
</div>

- **Botón `Mejor Parte` (Offline y Online)**: Motor híbrido (`BestPartDetector`) que localiza automáticamente el estribillo o clímax de la canción:
  - En pistas con letra sincronizada (`.lrc` / catálogo), detecta bloques repetidos y coincidencias con el título para aterrizar justo al inicio del coro.
  - En pistas locales sin letra, analiza en segundo plano el perfil energético o RMS PCM real vía `MediaExtractor` y `MediaCodec` para encontrar el *drop* principal.
- **Letra en Vivo sobre el Título**: Línea sincronizada en tiempo real (en su idioma original) con barrido progresivo de palabras arriba del título y acceso directo a la vista de letras.
- **Letras Bilingües & Exportación a Galería**:
  - Traducción integrada con caché para visualizar idioma original y traducción simultáneamente.
  - Selección directa de hasta **7 líneas** sobre la letra en reproducción para exportar como **Tarjeta de Imagen HD (`1080×1350`)** o **Video MP4 karaoke (`720×1280` H.264 + AAC)** con el audio real del fragmento seleccionado (`MediaCodec` + `MediaMuxer`), con guardado directo a galería y envío inmediato a redes o mensajería.
- **Audio DSP & Herramientas de Reproducción**:
  - **Sobrevolumen Real 150% y 200%**: Procesador DSP PCM integrado directamente en el `AudioSink` de ExoPlayer (`VolumeBoostAudioProcessor`, compatible con `PCM_16BIT` y `PCM_FLOAT`) con limitador analógico suave (`tanh`) para evitar *clipping* digital en cualquier dispositivo Android, acompañado de `LoudnessEnhancer`.
  - **Ecualizador hardware multibanda** con presets personalizados.
  - **Velocidad y Tono independientes** (*Slowed + Reverb feel*, *Normal*, *Nightcore*).
  - **Crossfade** entre pistas, **Video Canvas** full-bleed opcional, **Barra Waveform acústica de 62 bandas**, **Temporizador de apagado**, **Editor de etiquetas ID3/FLAC** y **Auto-reconexión inteligente** si se corta la red en streaming.

---

### 2. Frito Theme Engine v2 (7 Temas Oficiales + `.fritotheme`)

<div align="center">
  <img src="docs/images/showcase_themes.jpg" alt="Frito Theme Engine v2 Showcase" width="100%" />
</div>

- **7 temas nativos estilizados** con renderizado GPU y geometría personalizada:
  - **Vaporwave Sunset** • **Frutiger Aero** • **Cyberpunk HUD** • **Pixel Art 16-Bit** • **Walkman 80s** • **Vaporwave 98** • **Liquid Glass**.
- **Modos Clásicos & Fondo Personalizado**: *Oscuro*, *Claro*, *Color predominante* (extraído mediante AndroidX Palette del fondo de pantalla) y *Automático* por horario, más blur nativo y soporte de **Theme Studio** para crear, importar y compartir paquetes portables **`.fritotheme`** (ZIP + JSON).

---

### 3. Stream, Explorar, Multi-Cuenta Aislada & FritoMusic IA

<div align="center">
  <img src="docs/images/showcase_stream_ai.jpg" alt="Explorar Géneros y FritoMusic IA" width="100%" />
</div>

- **Apartado Explorar**: Catálogo visual por géneros y estados de ánimo (*Calma, Concentración, Dormir, Ejercicio, Energía, Fiesta, Gaming, Romance* y más) con listas de reproducción reproducibles y descargables directamente.
- **Selector Multi-Cuenta con Aislamiento Total**: Inicia sesión con múltiples cuentas y alterna entre ellas desde el selector flotante en Stream. Cada cuenta mantiene completamente aislados su historial (*"Vuelve a escuchar"*), búsquedas recientes, artistas favoritos, suscripciones, *Me Gusta* y playlists online dentro de una bóveda cifrada.
- **FritoMusic IA (BYOK — Trae tu propia API)**:
  - Conecta de forma cifrada tu propia clave API de **Google Gemini**, **OpenRouter**, **OpenCode / Zen**, **OpenAI**, **Anthropic Claude**, **DeepSeek**, **Groq** o cualquier endpoint compatible con *Chat Completions*.
  - Incluye prueba de conexión en vivo, selección de modelo, contador de tokens y una sección condicional en Stream (se muestra únicamente si hay clave configurada y el usuario activa las recomendaciones) con caché de 24 horas por cuenta.
- **Gestor de Descargas, Migrador y Recap**:
  - Descargas offline en segundo plano con **WorkManager** (Opus, AAC 320 kbps y FLAC) con deduplicación en Room y metadatos/portadas embebidas.
  - **Migrador de Playlists** desde enlaces públicos (*Spotify, Apple Music, Deezer, YouTube, SoundCloud, Tidal*).
  - **Recap Musical** con estadísticas locales de escucha y **Widget** en pantalla de inicio.

---

## Arquitectura y Stack Tecnológico

| Capa | Tecnologías y Librerías |
| :--- | :--- |
| **Lenguaje y UI** | **Kotlin `2.3.10`**, **Jetpack Compose** (BOM `2024.02.00`), **Material 3**, Edge-to-Edge |
| **Motor de Audio y Video** | **Media3 ExoPlayer / MediaSession `1.2.1`**, `DefaultAudioSink` + `VolumeBoostAudioProcessor` DSP, `Equalizer`, `LoudnessEnhancer`, `MediaCodec` + `MediaExtractor` + `MediaMuxer` |
| **Red y Streaming** | Módulo `:innertube`, **Ktor `3.4.0`** (`OkHttp` engine + Content Negotiation), **NewPipeExtractor `v0.25.2`**, **OkHttp** |
| **Persistencia y Cifrado** | **Room `2.7.2`** (KSP `2.3.10`), **SharedPreferences**, **Android Keystore (`AES-256-GCM`)** para cookies y claves API |
| **Imágenes y Paletas** | **Coil `2.5.0`**, **AndroidX Palette `1.0.0`** |
| **Tareas en Segundo Plano** | **WorkManager `2.9.0`**, **Kotlin Coroutines & StateFlow** |
| **Serialización y Pruebas** | **kotlinx.serialization `1.7.3`**, **JUnit 4 (`4.13.2`)**, Compose UI Test |

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(Home / Library / Stream / Player / FritoAI)"] --> VM["ViewModels\n(PlayerVM / StreamVM / ThemeVM / OnlineLibraryVM)"]
    VM --> Service["MusicService (Media3)\nExoPlayer + Crossfade + VolumeBoostDSP"]
    VM --> Data["Repositorios & Seguridad\nRoom DB • Keystore AES-256-GCM • Multi-Cuenta"]
    VM --> Net["Red & Extracción\n:innertube • Ktor 3.4 • NewPipe • OkHttp"]
    VM --> MediaTools["Motores Multimedia\nBestPartDetector • LyricVideoExporter • AudioTagWriter"]
    Data --> Worker["WorkManager\nOnlineMusicDownloadWorker"]
```

---

## Estructura del Proyecto

```text
FritoMusic/
├── app/
│   └── src/
│       ├── main/java/com/frito/music/
│       │   ├── audio/          # EqualizerManager, VolumeBoostAudioProcessor (DSP 150%/200%)
│       │   ├── data/
│       │   │   ├── ai/         # FritoAiManager (Gemini, OpenCode, OpenRouter, OpenAI, Claude...)
│       │   │   ├── db/         # Room DAO y entidades offline/online
│       │   │   ├── network/yt/ # YouTubeRepository, StreamClientUtils, clientes HTTP
│       │   │   ├── preferences/# SecurePrefsHelper (AES-256-GCM), StreamQuality, Crossfade
│       │   │   └── repository/ # Multi-cuenta, Historial, Letras, Artistas, Playlists
│       │   ├── downloader/     # OnlineMusicDownloadWorker, AudioTagWriter, OnlineQualityResolver
│       │   ├── service/        # MusicService (MediaSession + AudioSink DSP + Crossfade)
│       │   ├── ui/
│       │   │   ├── components/ # MiniPlayer, BottomNavBar, SyncedLyricsView, AccountSwitcher
│       │   │   ├── screens/    # Home, Library, Stream, Explore, FritoAiScreen, ThemeStudio, Player
│       │   │   └── theme/      # AppTheme, FritoThemeEngine v2, visuales y fuentes
│       │   ├── utils/          # BestPartDetector, LyricCardShareHelper, LyricVideoExporter
│       │   └── widget/         # FritoMusicWidgetProvider
│       └── test/java/          # Pruebas unitarias JVM (BestPart, DSP, Parser IA, Cookies, Temas...)
├── innertube/                  # Módulo Kotlin separado para catálogo, navegación y feeds
└── docs/images/                # Recursos visuales del README
```

---

## Compilación y Pruebas

Requisitos: **Android Studio / JDK 17** y Android SDK (`compileSdk = 34`, `minSdk = 26`, `targetSdk = 34`).

```powershell
# Compilar versión Debug e instalar en dispositivo
.\gradlew.bat :app:assembleDebug

# Ejecutar pruebas unitarias JVM
.\gradlew.bat :app:testDebugUnitTest

# Generar App Bundle (.aab) para Google Play Store
.\gradlew.bat :app:bundleRelease

# Generar APK Release firmado (requiere signing.properties o usa firma debug por defecto)
.\gradlew.bat :app:assembleRelease
```

---

## Privacidad, Seguridad y Aviso Legal

- **Uso 100% offline opcional**: No es obligatorio iniciar sesión ni conectar ninguna clave API para reproducir música local, usar el ecualizador, temas personalizados ni el detector *Mejor Parte*.
- **Cifrado en el dispositivo**: Las cookies de sesión multi-cuenta y las claves API de *FritoMusic IA* se cifran localmente usando **Android Keystore (`AES/GCM/NoPadding`)** y nunca se envían a servidores intermedios del desarrollador.
- **Exclusiones de backup**: Los archivos sensibles de sesión quedan excluidos mediante `backup_rules.xml` y `data_extraction_rules.xml`.
- **Responsabilidad de uso**: Los desarrolladores no se hacen responsables por el uso que los usuarios le den a la aplicación ni a las plataformas o servicios externos conectados por cuenta propia.
