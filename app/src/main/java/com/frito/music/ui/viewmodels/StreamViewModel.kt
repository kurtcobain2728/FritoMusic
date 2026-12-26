package com.frito.music.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.frito.music.data.models.HomeShelf
import com.frito.music.data.models.StreamableTrack
import com.frito.music.data.models.TasteProfile
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.repository.FavoriteArtistsManager
import com.frito.music.data.repository.StreamHistoryManager
import com.frito.music.data.repository.SubscriptionsManager
import com.music.innertube.models.Album
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem
import com.music.innertube.pages.AlbumPage
import com.music.innertube.pages.ArtistPage
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HomePage
import com.music.innertube.pages.PlaylistPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Filtro estricto para asegurar que un elemento es una pista de música real y no un
 * video general de YouTube (podcast, entrevista, vlog, gameplay, reacción, etc.)
 */
fun SongItem.isRealMusicTrack(): Boolean {
    // 1. Excluir contenido marcado por YouTube como Video de Usuario (UGC: vlogs, gameplays, memes)
    if (musicVideoType == "MUSIC_VIDEO_TYPE_UGC") return false

    // 2. Duración típica de canciones: entre 30 segundos y 12 minutos (720s)
    //    Elimina shorts/memes (<30s) y podcasts, mixes largos o gameplays (>12m), conservando duración desconocida (0)
    val dur = duration
    if (dur != null && dur > 0 && (dur < 30 || dur > 720)) return false

    // 3. Debe tener al menos un artista con nombre válido
    if (artists.isEmpty() || artists.all { it.name.trim().isBlank() }) return false

    // 4. Palabras clave en el título que delatan que es un video general y no una canción
    val lowerTitle = title.lowercase()
    val nonMusicKeywords = listOf(
        "podcast", "episodio", "episode", "gameplay", "walkthrough",
        "reacción", "reaction", "tutorial", "unboxing", "review",
        "detrás de cámaras", "behind the scenes", "entrevista", "interview",
        "making of", "vlog", "documental", "documentary", "compilación",
        "compilation", "funny moments", "capítulo", "chapter", "tiktok"
    )
    if (nonMusicKeywords.any { lowerTitle.contains(it) }) return false

    // 5. Nombres de canal/artistas que no son musicales
    val lowerArtists = artists.joinToString(" ") { it.name.lowercase() }
    val nonMusicArtistKeywords = listOf("podcast", "gaming", "channel", "canal", "noticias", "news", "clips")
    if (nonMusicArtistKeywords.any { lowerArtists.contains(it) }) return false

    return true
}

class StreamViewModel : ViewModel() {
    
    private val _searchResults = MutableStateFlow<List<StreamableTrack>?>(null)
    val searchResults: StateFlow<List<StreamableTrack>?> = _searchResults.asStateFlow()
    
    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()
    
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * Convierte errores crudos de YouTube (HTML de "Sorry...", 403, etc.) en
     * mensajes entendibles para el usuario.
     */
    private fun friendlyError(raw: String?, fallback: String): String {
        val m = raw.orEmpty()
        return when {
            m.contains("Sorry...", ignoreCase = true) ||
                (m.contains("403") && m.contains("html", ignoreCase = true)) ->
                "YouTube bloqueó temporalmente las búsquedas. Probá de nuevo en unos minutos."
            m.contains("<html", ignoreCase = true) ->
                "YouTube devolvió una respuesta inesperada. Probá de nuevo en unos minutos."
            m.isBlank() -> fallback
            else -> m
        }
    }

    // Error exclusivo de reproducción (resolución de URL). Separado de
    // errorMessage para que un fallo al reproducir no "sangre" a las pantallas
    // de detalle que muestran errores de carga.
    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()
    
    private val _currentLyrics = MutableStateFlow<String?>(null)
    val currentLyrics: StateFlow<String?> = _currentLyrics.asStateFlow()
    
    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    private val _artistResults = MutableStateFlow<List<ArtistItem>?>(null)
    val artistResults: StateFlow<List<ArtistItem>?> = _artistResults.asStateFlow()

    private val _playlistResults = MutableStateFlow<List<PlaylistItem>?>(null)
    val playlistResults: StateFlow<List<PlaylistItem>?> = _playlistResults.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions: StateFlow<List<String>> = _searchSuggestions.asStateFlow()

    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private var suggestionJob: Job? = null

    private val artistPagesCache = mutableMapOf<String, ArtistPage>()
    private val albumPagesCache = mutableMapOf<String, AlbumPage>()
    private val playlistPagesCache = mutableMapOf<String, PlaylistPage>()

    private val _selectedArtist = MutableStateFlow<ArtistPage?>(null)
    val selectedArtist: StateFlow<ArtistPage?> = _selectedArtist.asStateFlow()

    private val _isLoadingArtist = MutableStateFlow(false)
    val isLoadingArtist: StateFlow<Boolean> = _isLoadingArtist.asStateFlow()

    private val _selectedAlbum = MutableStateFlow<AlbumPage?>(null)
    val selectedAlbum: StateFlow<AlbumPage?> = _selectedAlbum.asStateFlow()

    private val _isLoadingAlbum = MutableStateFlow(false)
    val isLoadingAlbum: StateFlow<Boolean> = _isLoadingAlbum.asStateFlow()

    private val _homePage = MutableStateFlow<HomePage?>(null)
    val homePage: StateFlow<HomePage?> = _homePage.asStateFlow()

    private val _explorePage = MutableStateFlow<ExplorePage?>(null)
    val explorePage: StateFlow<ExplorePage?> = _explorePage.asStateFlow()

    private val _homeShelves = MutableStateFlow<List<HomeShelf>>(emptyList())
    val homeShelves: StateFlow<List<HomeShelf>> = _homeShelves.asStateFlow()

    private val _tasteProfile = MutableStateFlow<TasteProfile?>(null)
    val tasteProfile: StateFlow<TasteProfile?> = _tasteProfile.asStateFlow()

    private var lastHomeContentTime = 0L
    private val HOME_CACHE_TTL_MS = 3 * 60 * 1000L // 3 minutos para refrescos oportunos
    private val recommendationSemaphore = Semaphore(3)

    private val _isLoadingHome = MutableStateFlow(false)
    val isLoadingHome: StateFlow<Boolean> = _isLoadingHome.asStateFlow()

    // Historial personal (requiere sesión): alimenta la sección
    // "Escuchado recientemente" del home de Stream.
    private val _recentlyPlayed = MutableStateFlow<List<SongItem>>(emptyList())
    val recentlyPlayed: StateFlow<List<SongItem>> = _recentlyPlayed.asStateFlow()

    private val _isLoadingHistory = MutableStateFlow(false)
    val isLoadingHistory: StateFlow<Boolean> = _isLoadingHistory.asStateFlow()

    private val _userPlaylists = MutableStateFlow<List<PlaylistItem>>(emptyList())
    val userPlaylists: StateFlow<List<PlaylistItem>> = _userPlaylists.asStateFlow()

    private val _featuredPlaylists = MutableStateFlow<List<PlaylistItem>>(emptyList())
    val featuredPlaylists: StateFlow<List<PlaylistItem>> = _featuredPlaylists.asStateFlow()

    private val _isLoadingFeatured = MutableStateFlow(false)
    val isLoadingFeatured: StateFlow<Boolean> = _isLoadingFeatured.asStateFlow()

    // Canales suscritos de Artistas (respaldados localmente en SubscriptionsManager y sincronizados con YouTube)
    val subscribedChannelIds: StateFlow<Set<String>> = SubscriptionsManager.subscribedChannelIds
    val subscribedArtists: StateFlow<List<ArtistItem>> = SubscriptionsManager.subscribedArtists

    private val _isLoadingSubscribed = MutableStateFlow(false)
    val isLoadingSubscribed: StateFlow<Boolean> = _isLoadingSubscribed.asStateFlow()

    // Recomendaciones musicales con IA (solo activas si el usuario ingresó su clave API y marcó el check)
    private val _aiRecommendations = MutableStateFlow<com.frito.music.data.ai.AiRecommendationBundle?>(null)
    val aiRecommendations: StateFlow<com.frito.music.data.ai.AiRecommendationBundle?> = _aiRecommendations.asStateFlow()

    private val _isLoadingAiRecommendations = MutableStateFlow(false)
    val isLoadingAiRecommendations: StateFlow<Boolean> = _isLoadingAiRecommendations.asStateFlow()

    private val _aiRecommendationsError = MutableStateFlow<String?>(null)
    val aiRecommendationsError: StateFlow<String?> = _aiRecommendationsError.asStateFlow()

    private var aiRecommendationsJob: Job? = null

    private val _selectedPlaylistSongs = MutableStateFlow<PlaylistPage?>(null)
    val selectedPlaylistSongs: StateFlow<PlaylistPage?> = _selectedPlaylistSongs.asStateFlow()

    private val _isLoadingPlaylists = MutableStateFlow(false)
    val isLoadingPlaylists: StateFlow<Boolean> = _isLoadingPlaylists.asStateFlow()

    // Artistas paginados para "Ver todo" (Artistas para ti con scroll infinito)
    private val _paginatedArtists = MutableStateFlow<List<ArtistItem>>(emptyList())
    val paginatedArtists: StateFlow<List<ArtistItem>> = _paginatedArtists.asStateFlow()

    private val _isLoadingMoreArtists = MutableStateFlow(false)
    val isLoadingMoreArtists: StateFlow<Boolean> = _isLoadingMoreArtists.asStateFlow()

    private val _isRefreshingArtists = MutableStateFlow(false)
    val isRefreshingArtists: StateFlow<Boolean> = _isRefreshingArtists.asStateFlow()

    private val artistDiscoveryQueue = ArrayDeque<String>()
    private val seenArtistIds = mutableSetOf<String>()

    // Álbumes paginados para "Ver más" (Álbumes y singles nuevos con scroll infinito)
    private val _paginatedAlbums = MutableStateFlow<List<AlbumItem>>(emptyList())
    val paginatedAlbums: StateFlow<List<AlbumItem>> = _paginatedAlbums.asStateFlow()
    private val _isLoadingMoreAlbums = MutableStateFlow(false)
    val isLoadingMoreAlbums: StateFlow<Boolean> = _isLoadingMoreAlbums.asStateFlow()
    private var albumDiscoveryIndex = 0

    // Videos paginados para "Ver más" (Vídeos musicales nuevos con scroll infinito)
    private val _paginatedVideos = MutableStateFlow<List<SongItem>>(emptyList())
    val paginatedVideos: StateFlow<List<SongItem>> = _paginatedVideos.asStateFlow()
    private val _isLoadingMoreVideos = MutableStateFlow(false)
    val isLoadingMoreVideos: StateFlow<Boolean> = _isLoadingMoreVideos.asStateFlow()
    private var videoDiscoveryIndex = 0

    // Videos oficiales del Artista para "Ver más" (Videografía con scroll infinito)
    private val _artistFullVideos = MutableStateFlow<List<SongItem>>(emptyList())
    val artistFullVideos: StateFlow<List<SongItem>> = _artistFullVideos.asStateFlow()
    private val _isLoadingArtistVideos = MutableStateFlow(false)
    val isLoadingArtistVideos: StateFlow<Boolean> = _isLoadingArtistVideos.asStateFlow()
    private var currentArtistVideoBatch = 0
    private var currentLoadedArtistName = ""

    private var searchJob: Job? = null
    private var prefetchJob: Job? = null

    init {
        viewModelScope.launch {
            StreamHistoryManager.recentSongs.collect { localRecent ->
                if (localRecent.isNotEmpty() || _recentlyPlayed.value.isNotEmpty()) {
                    val remoteOnly = _recentlyPlayed.value.filter { remote ->
                        localRecent.none { it.id == remote.id }
                    }
                    val merged = (localRecent + remoteOnly).distinctBy { it.id }.take(25)
                    _recentlyPlayed.value = merged
                    updateRecentlyPlayedShelf(merged)
                }
            }
        }
    }

    private fun updateRecentlyPlayedShelf(items: List<SongItem>) {
        if (items.isEmpty()) return
        val currentShelves = _homeShelves.value.toMutableList()
        val shelfIndex = currentShelves.indexOfFirst { it.id == "recently_played" }
        val newShelf = HomeShelf(
            id = "recently_played",
            title = "Vuelve a escuchar",
            items = items.take(25)
        )
        if (shelfIndex >= 0) {
            currentShelves[shelfIndex] = newShelf
        } else {
            currentShelves.add(0, newShelf)
        }
        _homeShelves.value = currentShelves
    }

    /**
     * Prefetch cancelable: si llega una búsqueda nueva, se cancela el prefetch
     * anterior (antes se acumulaban hasta 9 player-requests y arriesgaba 429).
     */
    fun prefetchStreamUrls(videoIds: List<String>) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            videoIds.take(3).forEach { id ->
                if (!isActive) return@launch
                runCatching { YouTubeRepository.getStreamUrl(id) }
            }
        }
    }

    private fun searchHistoryKey(): String =
        "queries_${com.frito.music.data.repository.YouTubeLoginManager.getActiveAccountStorageKey()}"

    fun loadSearchHistory(context: android.content.Context) {
        val sp = context.applicationContext.getSharedPreferences("frito_stream_search_history", android.content.Context.MODE_PRIVATE)
        val scopedKey = searchHistoryKey()
        val raw = sp.getString(scopedKey, null) ?: run {
            if (!sp.getBoolean("legacy_migrated_v2", false)) {
                val legacy = sp.getString("queries", "").orEmpty()
                if (legacy.isNotBlank()) {
                    sp.edit().putString(scopedKey, legacy).putBoolean("legacy_migrated_v2", true).apply()
                }
                legacy
            } else ""
        }
        _searchHistory.value = raw.split("\n").map { it.trim() }.filter { it.isNotBlank() }.take(12)
    }

    fun recordSearchQuery(context: android.content.Context, query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updated = (listOf(clean) + _searchHistory.value.filterNot { it.equals(clean, ignoreCase = true) }).take(12)
        _searchHistory.value = updated
        context.applicationContext.getSharedPreferences("frito_stream_search_history", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(searchHistoryKey(), updated.joinToString("\n"))
            .apply()
    }

    fun removeSearchHistoryItem(context: android.content.Context, query: String) {
        val updated = _searchHistory.value.filterNot { it == query }
        _searchHistory.value = updated
        context.applicationContext.getSharedPreferences("frito_stream_search_history", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(searchHistoryKey(), updated.joinToString("\n"))
            .apply()
    }

    /**
     * Limpia de inmediato todo el estado en memoria (home, historial, cachés, búsquedas y listas)
     * al cambiar entre cuentas para garantizar aislamiento 100% sin mezclar datos.
     */
    fun resetAndReloadForAccountSwitch(context: android.content.Context) {
        searchJob?.cancel()
        suggestionJob?.cancel()
        prefetchJob?.cancel()
        lastHomeContentTime = 0L

        _homeShelves.value = emptyList()
        _homePage.value = null
        _explorePage.value = null
        _recentlyPlayed.value = StreamHistoryManager.recentSongs.value
        _tasteProfile.value = null
        _userPlaylists.value = emptyList()
        _featuredPlaylists.value = emptyList()
        _selectedPlaylistSongs.value = null
        _searchResults.value = null
        _artistResults.value = null
        _playlistResults.value = null
        _searchQuery.value = ""
        _searchSuggestions.value = emptyList()
        _errorMessage.value = null
        _paginatedArtists.value = emptyList()
        _paginatedAlbums.value = emptyList()
        _paginatedVideos.value = emptyList()
        artistPagesCache.clear()
        albumPagesCache.clear()
        playlistPagesCache.clear()
        seenArtistIds.clear()
        artistDiscoveryQueue.clear()

        loadSearchHistory(context)
        aiRecommendationsJob?.cancel()
        _aiRecommendations.value = null
        _aiRecommendationsError.value = null
        _isLoadingAiRecommendations.value = false

        if (com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.value) {
            loadHomeContent(forceRefresh = true)
            loadAiRecommendationsIfEnabled(context, forceRefresh = false)
        }
    }

    /**
     * Carga o genera recomendaciones personalizadas mediante FritoMusic IA (BYOK).
     * Respeta el aislamiento multi-cuenta y usa caché de 24h para cuidar los tokens del usuario.
     */
    fun loadAiRecommendationsIfEnabled(context: android.content.Context, forceRefresh: Boolean = false) {
        com.frito.music.data.ai.FritoAiManager.init(context)
        val cfg = com.frito.music.data.ai.FritoAiManager.config.value
        if (!cfg.isRecommendationsActive) {
            aiRecommendationsJob?.cancel()
            _aiRecommendations.value = null
            _aiRecommendationsError.value = null
            _isLoadingAiRecommendations.value = false
            return
        }

        if (!forceRefresh) {
            val cached = com.frito.music.data.ai.FritoAiManager.loadCachedRecommendations(context, allowExpired = false)
            if (cached != null) {
                _aiRecommendations.value = cached
                _aiRecommendationsError.value = null
                return
            }
        }

        if (_isLoadingAiRecommendations.value && !forceRefresh) return

        aiRecommendationsJob?.cancel()
        aiRecommendationsJob = viewModelScope.launch {
            _isLoadingAiRecommendations.value = true
            _aiRecommendationsError.value = null

            val recent = (_recentlyPlayed.value + StreamHistoryManager.recentSongs.value).distinctBy { it.id }
            val favArtists = (FavoriteArtistsManager.favoriteArtists.value.map { it.title } +
                SubscriptionsManager.subscribedArtists.value.map { it.title }).distinct()
            val extraSeeds = _homeShelves.value
                .flatMap { it.items }
                .filterIsInstance<SongItem>()
                .take(10)

            val result = com.frito.music.data.ai.FritoAiManager.generateRecommendations(
                context = context,
                recentSongs = recent,
                favoriteArtists = favArtists,
                extraSeedSongs = extraSeeds
            )

            result.fold(
                onSuccess = { bundle ->
                    _aiRecommendations.value = bundle
                    _aiRecommendationsError.value = null
                },
                onFailure = { err ->
                    _aiRecommendationsError.value = err.message ?: "Error generando recomendaciones con IA"
                }
            )
            _isLoadingAiRecommendations.value = false
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        suggestionJob?.cancel()
        _searchQuery.value = query
        _errorMessage.value = null

        if (query.length < 2) {
            _searchResults.value = null
            _artistResults.value = null
            _playlistResults.value = null
            _searchSuggestions.value = emptyList()
            return
        }

        // Sugerencias de búsqueda en vivo de YouTube Music (respuesta ultrarrápida)
        suggestionJob = viewModelScope.launch(Dispatchers.IO) {
            delay(180)
            val suggs = runCatching {
                com.music.innertube.YouTube.searchSuggestions(query).getOrNull()?.queries.orEmpty()
            }.getOrDefault(emptyList())
            _searchSuggestions.value = suggs.take(6)
        }

        searchJob = viewModelScope.launch {
            delay(500) // Debounce
            _isSearching.value = true
            _errorMessage.value = null

            // Canciones, artistas y playlists EN PARALELO
            coroutineScope {
                val songsDeferred = async(Dispatchers.IO) {
                    YouTubeRepository.search(query)
                }
                val artistsDeferred = async(Dispatchers.IO) {
                    YouTubeRepository.searchArtists(query)
                }
                val playlistsDeferred = async(Dispatchers.IO) {
                    YouTubeRepository.searchPlaylists(query)
                }

                val searchResult = songsDeferred.await()
                searchResult
                    .onSuccess { results ->
                        _searchResults.value = results
                        prefetchStreamUrls(results.map { it.videoId })
                    }
                    .onFailure { error ->
                        if (error !is kotlinx.coroutines.CancellationException) {
                            _errorMessage.value = friendlyError(error.message, "Error searching")
                        }
                        _searchResults.value = null
                    }

                val artistResult = artistsDeferred.await()
                artistResult
                    .onSuccess { artists ->
                        _artistResults.value = artists
                    }
                    .onFailure { _artistResults.value = null }

                val playlistResult = playlistsDeferred.await()
                playlistResult
                    .onSuccess { playlists ->
                        _playlistResults.value = playlists
                    }
                    .onFailure { _playlistResults.value = null }
            }

            _isSearching.value = false
        }
    }

    /**
     * Núcleo de reproducción: resuelve SOLO la URL del track inicial (arranque
     * rápido) y encola la lista completa; las URLs restantes se resuelven
     * perezosamente desde PlayerViewModel cuando ExoPlayer llega a cada una.
     */
    private fun startPlayback(
        tracks: List<StreamableTrack>,
        startIndex: Int,
        playerViewModel: PlayerViewModel
    ) {
        if (tracks.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, tracks.lastIndex)
        val startTrack = tracks[safeStart]
        
        // Registrar de inmediato en el historial de Stream para que Vuelve a escuchar se actualice al instante
        recordPlayedSong(startTrack.toSongItem())

        playerViewModel.setPreparingAudio(startTrack.toAudioFile(""), startTrack.videoId)

        viewModelScope.launch {
            // Resolución con cadena completa: YouTube validado → alternativas
            // (JioSaavn/Qobuz) para canciones bloqueadas por bot-detection
            val streamUrl = withContext(Dispatchers.IO) {
                playerViewModel.resolveStreamWithFallback(
                    videoId = startTrack.videoId,
                    title = startTrack.title,
                    artist = startTrack.artist
                )
            }
            if (!streamUrl.isNullOrEmpty()) {
                // Solo el track inicial trae URL; el resto queda pendiente ("")
                val audios = tracks.mapIndexed { i, t ->
                    t.toAudioFile(if (i == safeStart) streamUrl else "")
                }
                playerViewModel.playStreamQueue(
                    audios = audios,
                    startIndex = safeStart,
                    videoIds = tracks.map { it.videoId }
                ) { videoId ->
                    val queueTrack = tracks.firstOrNull { it.videoId == videoId }
                    playerViewModel.resolveStreamWithFallback(
                        videoId = videoId,
                        title = queueTrack?.title ?: "",
                        artist = queueTrack?.artist ?: ""
                    )
                }
                loadLyrics(startTrack.videoId)
            } else {
                _playbackError.value = if (com.frito.music.data.network.yt.YouTubeRepository.lastFailureWasBotCheck) {
                    "YouTube pidió verificar tu sesión. Cerrá sesión de YouTube en Más y volvé a iniciarla"
                } else {
                    "No se pudo reproducir desde ninguna fuente"
                }
                playerViewModel.clearPreparingAudio()
            }
        }
    }

    private fun SongItem.toStreamableTrack(): StreamableTrack {
        YouTubeRepository.registerVideoType(id, musicVideoType)
        return StreamableTrack(
            videoId = id,
            title = title,
            artist = artists.joinToString(", ") { it.name },
            album = album?.name,
            durationMs = duration?.times(1000L) ?: 0L,
            thumbnailUrl = thumbnail
        )
    }

    private fun StreamableTrack.toSongItem() = SongItem(
        id = videoId,
        title = title,
        artists = listOf(Artist(name = artist, id = null)),
        album = album?.let { Album(name = it, id = "") },
        duration = (durationMs / 1000).toInt(),
        thumbnail = thumbnailUrl,
        endpoint = null
    )

    private fun createSeedArtist(id: String, name: String) = ArtistItem(
        id = id,
        title = name,
        thumbnail = null,
        channelId = null,
        playEndpoint = null,
        shuffleEndpoint = null,
        radioEndpoint = null
    )

    fun recordPlayedSong(song: SongItem) {
        if (song.id.isBlank()) return
        val normalizedSong = if (song.artists.isEmpty() || song.artists.all { it.name.isBlank() }) {
            song.copy(artists = listOf(Artist(name = "Stream", id = null)))
        } else {
            song
        }
        StreamHistoryManager.recordSong(normalizedSong)
        val current = _recentlyPlayed.value.toMutableList()
        current.removeAll { it.id == normalizedSong.id }
        current.add(0, normalizedSong)
        val updated = current.take(25)
        _recentlyPlayed.value = updated
        updateRecentlyPlayedShelf(updated)

        if (com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.value && normalizedSong.id.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    YouTubeRepository.registerPlayback(normalizedSong.id)
                    android.util.Log.d("StreamViewModel", "Reproducción registrada en historial remoto de YouTube para ${normalizedSong.id}")
                } catch (e: Exception) {
                    android.util.Log.w("StreamViewModel", "Aviso al registrar playback en YouTube: ${e.message}")
                }
            }
        }
    }

    fun playTrack(
        track: StreamableTrack,
        playerViewModel: PlayerViewModel,
        queue: List<StreamableTrack>? = null
    ) {
        val list = queue ?: listOf(track)
        val index = queue
            ?.indexOfFirst { it.videoId == track.videoId }
            ?.takeIf { it >= 0 } ?: 0
        startPlayback(list, index, playerViewModel)
    }

    fun playArtistSong(
        song: SongItem,
        playerViewModel: PlayerViewModel,
        queueSongs: List<SongItem>? = null
    ) {
        val list = queueSongs?.map { it.toStreamableTrack() } ?: listOf(song.toStreamableTrack())
        val index = queueSongs
            ?.indexOfFirst { it.id == song.id }
            ?.takeIf { it >= 0 } ?: 0
        startPlayback(list, index, playerViewModel)
    }

    fun playAlbumSong(
        song: SongItem,
        playerViewModel: PlayerViewModel,
        queueSongs: List<SongItem>? = null
    ) {
        val list = queueSongs?.map { it.toStreamableTrack() } ?: listOf(song.toStreamableTrack())
        val index = queueSongs
            ?.indexOfFirst { it.id == song.id }
            ?.takeIf { it >= 0 } ?: 0
        startPlayback(list, index, playerViewModel)
    }

    fun clearPlaybackError() {
        _playbackError.value = null
    }
    
    private fun loadLyrics(videoId: String) {
        viewModelScope.launch {
            _isLoadingLyrics.value = true
            _currentLyrics.value = null
            
            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getLyrics(videoId)
            }
            result
                .onSuccess { lyrics ->
                    _currentLyrics.value = lyrics
                }
            
            _isLoadingLyrics.value = false
        }
    }
    
    fun loadArtistDetails(browseId: String, forceRefresh: Boolean = false) {
        if (!forceRefresh) {
            val cached = artistPagesCache[browseId]
            if (cached != null) {
                _selectedArtist.value = cached
                _isLoadingArtist.value = false
                return
            }
        }

        viewModelScope.launch {
            _isLoadingArtist.value = true
            _errorMessage.value = null

            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getArtistDetails(browseId)
            }
            result
                .onSuccess { artistPage ->
                    artistPagesCache[browseId] = artistPage
                    _selectedArtist.value = artistPage
                    val songIds = artistPage.sections.flatMap { it.items }.filterIsInstance<SongItem>().map { it.id }
                    prefetchStreamUrls(songIds)
                }
                .onFailure { error ->
                    if (error !is kotlinx.coroutines.CancellationException) {
                        _errorMessage.value = error.message ?: "Error loading artist"
                    }
                }

            _isLoadingArtist.value = false
        }
    }

    fun clearSelectedArtist() {
        _selectedArtist.value = null
    }

    suspend fun getArtistVideos(artistName: String): List<SongItem> {
        return withContext(Dispatchers.IO) {
            YouTubeRepository.getArtistVideos(artistName).getOrDefault(emptyList())
        }
    }

    fun loadAlbumDetails(browseId: String, forceRefresh: Boolean = false) {
        if (!forceRefresh) {
            val cached = albumPagesCache[browseId]
            if (cached != null) {
                _selectedAlbum.value = cached
                _isLoadingAlbum.value = false
                return
            }
        }

        viewModelScope.launch {
            _isLoadingAlbum.value = true
            _errorMessage.value = null

            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getAlbumDetails(browseId)
            }
            result
                .onSuccess { albumPage ->
                    albumPagesCache[browseId] = albumPage
                    _selectedAlbum.value = albumPage
                    prefetchStreamUrls(albumPage.songs.map { it.id })
                }
                .onFailure { error ->
                    if (error !is kotlinx.coroutines.CancellationException) {
                        _errorMessage.value = error.message ?: "Error loading album"
                    }
                }

            _isLoadingAlbum.value = false
        }
    }

    fun clearSelectedAlbum() {
        _selectedAlbum.value = null
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchQuery.value = ""
        _searchResults.value = null
        _artistResults.value = null
        _playlistResults.value = null
        _errorMessage.value = null
    }

    private var homeJob: Job? = null

    fun loadHomeContent(forceRefresh: Boolean = false) {
        val now = System.currentTimeMillis()
        // Si no es refresco forzado y ya tenemos recomendaciones completas (> 1 shelf) y están recientes (<3 min), saltar
        if (!forceRefresh && _homeShelves.value.size > 1 && (now - lastHomeContentTime < HOME_CACHE_TTL_MS)) {
            return
        }

        // Si ya hay una carga en progreso y no se está forzando refresco, dejar que continúe
        if (!forceRefresh && homeJob?.isActive == true) {
            return
        }

        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            _isLoadingHome.value = true
            _errorMessage.value = null

            try {
                // 1. Carga simultánea y paralela de las 4 fuentes base principales
                val homeDeferred = async(Dispatchers.IO) { YouTubeRepository.getHome() }
                val historyDeferred = async(Dispatchers.IO) { YouTubeRepository.getMusicHistory() }
                val likedDeferred = async(Dispatchers.IO) { YouTubeRepository.getLikedSongs() }
                val exploreDeferred = async(Dispatchers.IO) { YouTubeRepository.getExplore() }

                val home = homeDeferred.await().getOrNull()
                val remoteHistorySongs = historyDeferred.await().getOrDefault(emptyList())
                    .filter { it.isRealMusicTrack() }
                val localHistorySongs = StreamHistoryManager.recentSongs.value
                val historySongs = (localHistorySongs + remoteHistorySongs)
                    .distinctBy { it.id }

                val likedSongs = likedDeferred.await().getOrDefault(emptyList())
                    .filter { it.isRealMusicTrack() }
                val explore = exploreDeferred.await().getOrNull()

                _homePage.value = home
                _explorePage.value = explore
                _recentlyPlayed.value = historySongs

                // 2. Construir perfil de gustos (TasteProfile)
                val favoriteArtists = FavoriteArtistsManager.favoriteArtists.value
                val favoriteArtistIds = favoriteArtists.map { it.id }.filter { it.isNotBlank() }.toSet()
                val favoriteArtistNames = favoriteArtists.map { it.title.trim().lowercase() }.filter { it.isNotBlank() }.toSet()

                val likedArtistIds = (favoriteArtistIds + likedSongs.flatMap { it.artists }
                    .mapNotNull { it.id }
                    .filter { it.isNotBlank() }).toSet()
                val likedAlbumIds = likedSongs.mapNotNull { it.album?.id }
                    .filter { it.isNotBlank() }
                    .toSet()
                val recentSongIds = historySongs.map { it.id }

                val profile = TasteProfile(
                    likedSongs = likedSongs,
                    likedArtistIds = likedArtistIds,
                    likedAlbumIds = likedAlbumIds,
                    recentSongIds = recentSongIds
                )
                _tasteProfile.value = profile

                // Ponderar afinidad de artistas favoritos, historial reciente y likes
                val artistScoreMap = mutableMapOf<String, Int>()
                val artistIdMap = mutableMapOf<String, String>()

                favoriteArtists.forEach { fav ->
                    val name = fav.title.trim().lowercase()
                    if (name.isNotBlank()) {
                        artistScoreMap[name] = (artistScoreMap[name] ?: 0) + 6
                        if (fav.id.isNotBlank()) artistIdMap[name] = fav.id
                    }
                }

                val allRecentHistory = (historySongs + StreamHistoryManager.recentSongs.value).distinctBy { it.id }
                allRecentHistory.forEach { song ->
                    song.artists.forEach { a ->
                        val name = a.name.trim().lowercase()
                        if (name.isNotBlank() && !name.contains("various") && !name.contains("varios")) {
                            artistScoreMap[name] = (artistScoreMap[name] ?: 0) + 2
                            if (!a.id.isNullOrBlank() && !artistIdMap.containsKey(name)) {
                                artistIdMap[name] = a.id!!
                            }
                        }
                    }
                }

                likedSongs.forEach { song ->
                    song.artists.forEach { a ->
                        val name = a.name.trim().lowercase()
                        if (name.isNotBlank() && !name.contains("various") && !name.contains("varios")) {
                            artistScoreMap[name] = (artistScoreMap[name] ?: 0) + 3
                            if (!a.id.isNullOrBlank() && !artistIdMap.containsKey(name)) {
                                artistIdMap[name] = a.id!!
                            }
                        }
                    }
                }

                val topPreferredArtists = artistScoreMap.entries
                    .sortedByDescending { it.value }
                    .map { it.key }
                    .filter { it.isNotBlank() }

                // ── B1. "Vuelve a escuchar" (historial reciente sin videos no musicales)
                val recentlyPlayedShelf = if (historySongs.isNotEmpty()) {
                    HomeShelf(
                        id = "recently_played",
                        title = "Vuelve a escuchar",
                        items = historySongs.take(20)
                    )
                } else null

                // ── B2. "Recomendaciones para ti"
                // Tomamos canciones recomendadas directamente del Home de YouTube Music (pre-calculadas por Google)
                // y opcionalmente 1 sola radio si necesitamos complementar.
                val homeRecommendedSongs = home?.sections
                    ?.flatMap { it.items }
                    ?.filterIsInstance<SongItem>()
                    ?.filter { it.isRealMusicTrack() }
                    ?.filterNot { profile.knownVideoIds.contains(it.id) }
                    ?.distinctBy { it.id }
                    .orEmpty()

                val seedSong = (historySongs.firstOrNull() ?: likedSongs.firstOrNull())
                val radioSongs = if (homeRecommendedSongs.size < 15 && seedSong != null) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            YouTubeRepository.getSongRadio(seedSong.id).getOrNull().orEmpty()
                        }.getOrDefault(emptyList())
                            .filter { it.isRealMusicTrack() }
                            .filterNot { profile.knownVideoIds.contains(it.id) }
                    }
                } else emptyList()

                val finalRecommendations = (homeRecommendedSongs + radioSongs)
                    .distinctBy { it.id }
                    .shuffled()
                    .take(20)

                val recommendationsShelf = if (finalRecommendations.isNotEmpty()) {
                    HomeShelf(
                        id = "recommendations",
                        title = "Recomendaciones para ti",
                        items = finalRecommendations
                    )
                } else null

                // ── B3. "Artistas para ti"
                // Extraer semillas de favoritos, historial de reproducción y likes
                val favArtistSeeds = favoriteArtists.filter { it.id.isNotBlank() }
                val historyArtistNames = historySongs.flatMap { it.artists }
                    .map { it.name }
                    .filter { it.isNotBlank() }
                val likedArtistNames = likedSongs.flatMap { it.artists }
                    .map { it.name }
                    .filter { it.isNotBlank() }

                val seedArtistIds = (favArtistSeeds.map { it.id } +
                    historySongs.flatMap { it.artists }.mapNotNull { it.id } +
                    likedSongs.flatMap { it.artists }.mapNotNull { it.id })
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(4)

                val seedArtistNames = (favArtistSeeds.map { it.title } + historyArtistNames + likedArtistNames)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(4)

                // 1. Obtener artistas relacionados de YouTube Music (traen thumbnail garantizado)
                val relatedArtists: List<ArtistItem> = if (seedArtistIds.isNotEmpty()) {
                    coroutineScope {
                        seedArtistIds.map { id ->
                            async(Dispatchers.IO) {
                                runCatching {
                                    YouTubeRepository.getRelatedArtists(id).getOrNull().orEmpty()
                                }.getOrDefault(emptyList())
                            }
                        }.map { it.await() }.flatten()
                    }
                } else emptyList()

                // 2. Si relatedArtists tiene pocos elementos, buscar artistas relacionados usando los nombres de artistas favoritos/historial
                val searchedArtists: List<ArtistItem> = if (relatedArtists.size < 12 && seedArtistNames.isNotEmpty()) {
                    coroutineScope {
                        seedArtistNames.take(4).map { name ->
                            async(Dispatchers.IO) {
                                runCatching {
                                    val resolvedId = artistIdMap[name.lowercase()] ?: findArtistIdByName(name)
                                    if (!resolvedId.isNullOrBlank()) {
                                        YouTubeRepository.getRelatedArtists(resolvedId).getOrNull().orEmpty()
                                    } else {
                                        YouTubeRepository.searchArtists("$name similar").getOrNull().orEmpty()
                                    }
                                }.getOrDefault(emptyList())
                            }
                        }.map { it.await() }.flatten()
                    }
                } else emptyList()

                // 3. Artistas directos de las secciones de Home (traen thumbnail garantizado)
                val directHomeArtists: List<ArtistItem> = home?.sections
                    ?.flatMap { it.items }
                    ?.filterIsInstance<ArtistItem>()
                    .orEmpty()

                // 4. Incorporar artistas de la lista paginada en background
                val paginatedFallback: List<ArtistItem> = _paginatedArtists.value

                // 5. Consolidar ÚNICAMENTE artistas con thumbnail válido (NUNCA null o vacío)
                val candidateArtists: List<ArtistItem> = (relatedArtists + searchedArtists + directHomeArtists + paginatedFallback)
                    .filter { !it.thumbnail.isNullOrBlank() }
                    .filterNot { favoriteArtistIds.contains(it.id) || favoriteArtistNames.contains(it.title.trim().lowercase()) }
                    .distinctBy { it.id }

                val finalArtists = if (candidateArtists.isNotEmpty()) {
                    candidateArtists.shuffled().take(20)
                } else {
                    withContext(Dispatchers.IO) {
                        YouTubeRepository.searchArtists("artistas recomendados").getOrDefault(emptyList())
                            .filter { !it.thumbnail.isNullOrBlank() }
                            .filterNot { favoriteArtistIds.contains(it.id) }
                            .take(15)
                    }
                }

                val popularArtistsShelf = if (finalArtists.isNotEmpty()) {
                    HomeShelf(
                        id = "popular_artists",
                        title = "Artistas para ti",
                        items = finalArtists
                    )
                } else null

                // ── B3. "Álbumes y singles nuevos" (Personalizado según gustos)
                val homeNewReleases = home?.sections?.find {
                    val t = it.title.lowercase()
                    (t.contains("álbum") || t.contains("album") || t.contains("single") || t.contains("sencillo") || t.contains("lanzamiento") || t.contains("release") || t.contains("novedad")) &&
                        it.items.any { item -> item is AlbumItem }
                }?.items?.filterIsInstance<AlbumItem>().orEmpty()

                val exploreNewReleases = explore?.newReleaseAlbums.orEmpty()
                val generalNewReleases = (homeNewReleases + exploreNewReleases).distinctBy { it.browseId }

                // Obtener álbumes nuevos de los artistas preferidos del usuario
                val personalizedAlbums = if (topPreferredArtists.isNotEmpty()) {
                    YouTubeRepository.getPersonalizedAlbums(topPreferredArtists, artistIdMap).getOrDefault(emptyList())
                } else emptyList()

                // Si hay álbumes en generalNewReleases que coincidan con algún artista preferido, priorizarlos
                val matchingGeneralReleases = generalNewReleases.filter { album ->
                    val albumArtists = album.artists.orEmpty().map { it.name.trim().lowercase() }
                    albumArtists.any { topPreferredArtists.contains(it) }
                }
                val otherGeneralReleases = generalNewReleases.filterNot { album ->
                    matchingGeneralReleases.any { it.browseId == album.browseId }
                }

                val allNewReleases = (personalizedAlbums + matchingGeneralReleases + otherGeneralReleases)
                    .distinctBy { it.browseId }
                    .take(20)

                _paginatedAlbums.value = allNewReleases

                val newReleasesShelf = if (allNewReleases.isNotEmpty()) {
                    HomeShelf(
                        id = "new_releases_albums",
                        title = "Álbumes y singles nuevos",
                        items = allNewReleases
                    )
                } else null

                // ── B4. "Vídeos musicales nuevos" (Personalizado según gustos)
                val homeNewVideos = home?.sections?.find {
                    val t = it.title.lowercase()
                    (t.contains("video") || t.contains("vídeo")) && it.items.any { item -> item is SongItem }
                }?.items?.filterIsInstance<SongItem>().orEmpty()

                val personalizedVideos = if (topPreferredArtists.isNotEmpty()) {
                    YouTubeRepository.getPersonalizedVideos(topPreferredArtists).getOrDefault(emptyList())
                } else emptyList()

                val matchingHomeVideos = homeNewVideos.filter { song ->
                    val songArtists = song.artists.map { it.name.trim().lowercase() }
                    songArtists.any { topPreferredArtists.contains(it) }
                }
                val otherHomeVideos = homeNewVideos.filterNot { song ->
                    matchingHomeVideos.any { it.id == song.id }
                }

                val combinedVideos = (personalizedVideos + matchingHomeVideos + otherHomeVideos).distinctBy { it.id }

                val finalNewVideos = if (combinedVideos.isNotEmpty()) {
                    combinedVideos.forEach { YouTubeRepository.registerVideoType(it.id, "MUSIC_VIDEO_TYPE_OMV") }
                    combinedVideos.take(20)
                } else {
                    withContext(Dispatchers.IO) {
                        YouTubeRepository.getNewMusicVideos().getOrDefault(emptyList())
                    }
                }

                _paginatedVideos.value = finalNewVideos

                val newVideosShelf = if (finalNewVideos.isNotEmpty()) {
                    HomeShelf(
                        id = "new_music_videos",
                        title = "Vídeos musicales nuevos",
                        items = finalNewVideos
                    )
                } else null

                // ── Secciones adicionales del home de YouTube Music (con filtro estricto isRealMusicTrack)
                val additionalShelves = home?.sections?.mapNotNull { section ->
                    val validItems = section.items.mapNotNull { item ->
                        when (item) {
                            is SongItem -> if (item.isRealMusicTrack()) item else null
                            is AlbumItem -> item
                            is ArtistItem -> if (!favoriteArtistIds.contains(item.id)) item else null
                            else -> null
                        }
                    }
                    val lowerTitle = section.title.lowercase()
                    if (validItems.isNotEmpty() &&
                        !lowerTitle.contains("vuelve a escuchar") &&
                        !lowerTitle.contains("escuchado recientemente") &&
                        !lowerTitle.contains("quick picks") &&
                        !lowerTitle.contains("artistas para ti") &&
                        !lowerTitle.contains("recomendaciones") &&
                        !lowerTitle.contains("álbumes y sencillos") &&
                        !lowerTitle.contains("albumes y sencillos") &&
                        !lowerTitle.contains("álbumes y singles") &&
                        !lowerTitle.contains("albumes y singles") &&
                        !lowerTitle.contains("albums & singles") &&
                        !lowerTitle.contains("vídeos musicales") &&
                        !lowerTitle.contains("videos musicales") &&
                        !lowerTitle.contains("music videos")) {
                        HomeShelf(
                            id = "yt_section_${section.title.hashCode()}",
                            title = section.title,
                            items = validItems
                        )
                    } else null
                }.orEmpty()

                // Consolidar estantes según el orden estricto de YouTube Music:
                // 1. Vuelve a escuchar
                // 2. Recomendaciones para ti
                // 3. Álbumes y singles nuevos
                // 4. Vídeos musicales nuevos
                // 5. Artistas para ti
                // + Secciones curadas adicionales
                val allShelves = listOfNotNull(
                    recentlyPlayedShelf,
                    recommendationsShelf,
                    newReleasesShelf,
                    newVideosShelf,
                    popularArtistsShelf
                ) + additionalShelves

                _homeShelves.value = allShelves
                lastHomeContentTime = System.currentTimeMillis()

                // Prefetch de URLs de reproducción de las canciones iniciales para reproducción instantánea
                val prefetchSongIds = (finalRecommendations.take(3) + historySongs.take(3)).map { it.id }.distinct()
                if (prefetchSongIds.isNotEmpty()) {
                    prefetchStreamUrls(prefetchSongIds)
                }

                // Inicializar artistas paginados en background para "Ver todo"
                if (_paginatedArtists.value.isEmpty() || forceRefresh) {
                    initPaginatedArtists(forceRefresh = forceRefresh)
                }

            } catch (e: kotlinx.coroutines.CancellationException) {
                // Si la corutina se cancela por refresco o navegación, no es un error para el usuario
                throw e
            } catch (e: Exception) {
                _errorMessage.value = e.message ?: "Error al cargar contenido de Stream"
            } finally {
                _isLoadingHome.value = false
            }
        }
    }

    /**
     * Inicializa la lista paginada de "Artistas para ti" con artistas semilla y recomendaciones sin límite.
     */
    fun initPaginatedArtists(forceRefresh: Boolean = false) {
        if (!forceRefresh && _paginatedArtists.value.isNotEmpty()) return

        viewModelScope.launch {
            _isRefreshingArtists.value = true
            val favs = FavoriteArtistsManager.favoriteArtists.value
            val favIds = favs.map { it.id }.filter { it.isNotBlank() }.toSet()
            val historySeeds = _recentlyPlayed.value.flatMap { it.artists }.mapNotNull { it.id }.filter { it.isNotBlank() }
            val likedSeeds = _tasteProfile.value?.likedSongs?.flatMap { it.artists }?.mapNotNull { it.id }?.filter { it.isNotBlank() }.orEmpty()
            val exploreSeeds = _explorePage.value?.newReleaseAlbums?.flatMap { it.artists.orEmpty() }?.mapNotNull { it.id }.orEmpty()
            val homeSeeds = _homePage.value?.sections?.flatMap { it.items }?.filterIsInstance<ArtistItem>()?.map { it.id }.orEmpty()

            synchronized(artistDiscoveryQueue) {
                artistDiscoveryQueue.clear()
                seenArtistIds.clear()
                seenArtistIds.addAll(favIds) // Artistas favoritos no deben duplicarse aquí

                val seeds = (favs.map { it.id } + historySeeds + likedSeeds + exploreSeeds + homeSeeds)
                    .distinct()
                    .filter { it.isNotBlank() }
                artistDiscoveryQueue.addAll(seeds.shuffled())
            }

            val initialList = mutableListOf<ArtistItem>()
            var attempts = 0
            while (initialList.size < 18 && attempts < 6) {
                attempts++
                val seed = synchronized(artistDiscoveryQueue) {
                    if (artistDiscoveryQueue.isNotEmpty()) artistDiscoveryQueue.removeFirst() else null
                } ?: break

                val related = withContext(Dispatchers.IO) {
                    recommendationSemaphore.withPermit {
                        YouTubeRepository.getRelatedArtists(seed).getOrDefault(emptyList())
                    }
                }
                related.forEach { artist ->
                    val isFav = FavoriteArtistsManager.isFavorite(artist.id)
                    if (!isFav && !seenArtistIds.contains(artist.id) && !artist.thumbnail.isNullOrBlank()) {
                        seenArtistIds.add(artist.id)
                        initialList.add(artist)
                        synchronized(artistDiscoveryQueue) {
                            artistDiscoveryQueue.addLast(artist.id)
                        }
                    }
                }
            }

            _paginatedArtists.value = initialList
            _isRefreshingArtists.value = false
        }
    }

    /**
     * Carga más artistas similares de manera infinita a medida que el usuario hace scroll hacia abajo.
     */
    fun loadMoreArtists() {
        if (_isLoadingMoreArtists.value || _isRefreshingArtists.value) return

        viewModelScope.launch {
            _isLoadingMoreArtists.value = true

            val newArtists = mutableListOf<ArtistItem>()
            var attempts = 0
            while (newArtists.size < 12 && attempts < 5) {
                attempts++
                val seed = synchronized(artistDiscoveryQueue) {
                    if (artistDiscoveryQueue.isNotEmpty()) artistDiscoveryQueue.removeFirst() else null
                }

                if (seed != null) {
                    val related = withContext(Dispatchers.IO) {
                        recommendationSemaphore.withPermit {
                            YouTubeRepository.getRelatedArtists(seed).getOrDefault(emptyList())
                        }
                    }
                    related.forEach { artist ->
                        val isFav = FavoriteArtistsManager.isFavorite(artist.id)
                        if (!isFav && !seenArtistIds.contains(artist.id) && !artist.thumbnail.isNullOrBlank()) {
                            seenArtistIds.add(artist.id)
                            newArtists.add(artist)
                            synchronized(artistDiscoveryQueue) {
                                artistDiscoveryQueue.addLast(artist.id)
                            }
                        }
                    }
                } else {
                    // Si se agota la cola, buscar artistas similares usando nombres de los artistas ya descubiertos
                    val lastKnown = _paginatedArtists.value.takeLast(3).map { it.title }
                    for (query in lastKnown) {
                        val searchResults = withContext(Dispatchers.IO) {
                            YouTubeRepository.searchArtists(query).getOrDefault(emptyList())
                        }
                        searchResults.forEach { artist ->
                            val isFav = FavoriteArtistsManager.isFavorite(artist.id)
                            if (!isFav && !seenArtistIds.contains(artist.id) && !artist.thumbnail.isNullOrBlank()) {
                                seenArtistIds.add(artist.id)
                                newArtists.add(artist)
                                synchronized(artistDiscoveryQueue) {
                                    artistDiscoveryQueue.addLast(artist.id)
                                }
                            }
                        }
                    }
                    break
                }
            }

            if (newArtists.isNotEmpty()) {
                _paginatedArtists.value = _paginatedArtists.value + newArtists
            }
            _isLoadingMoreArtists.value = false
        }
    }

    /**
     * Refresca la lista de artistas recomendados paginados.
     */
    fun refreshRecommendedArtists() {
        initPaginatedArtists(forceRefresh = true)
    }

    /**
     * Carga más álbumes y singles para la pantalla de "Ver más".
     */
    fun loadMoreAlbums() {
        if (_isLoadingMoreAlbums.value) return
        viewModelScope.launch {
            _isLoadingMoreAlbums.value = true
            try {
                val current = _paginatedAlbums.value
                val preferred = FavoriteArtistsManager.favoriteArtists.value.map { it.title }
                val targetArtist = preferred.getOrNull(albumDiscoveryIndex % (preferred.size.coerceAtLeast(1)))
                albumDiscoveryIndex++

                val query = if (!targetArtist.isNullOrBlank()) "$targetArtist new album" else "new release album"
                val newItems: List<AlbumItem> = YouTubeRepository.searchAlbums(query).getOrDefault(emptyList())
                val updated = (current + newItems).distinctBy { it.browseId }
                _paginatedAlbums.value = updated
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isLoadingMoreAlbums.value = false
            }
        }
    }

    /**
     * Carga más videoclips para la pantalla de "Ver más" de videos musicales.
     */
    fun loadMoreVideos() {
        if (_isLoadingMoreVideos.value) return
        viewModelScope.launch {
            _isLoadingMoreVideos.value = true
            try {
                val current = _paginatedVideos.value
                val preferred = FavoriteArtistsManager.favoriteArtists.value.map { it.title }
                val targetArtist = preferred.getOrNull(videoDiscoveryIndex % (preferred.size.coerceAtLeast(1)))
                videoDiscoveryIndex++

                val query = if (!targetArtist.isNullOrBlank()) "$targetArtist official music video" else "estrenos videos musicales oficiales"
                val newItems: List<SongItem> = YouTubeRepository.searchMusicVideos(query).getOrDefault(emptyList())
                val updated = (current + newItems).distinctBy { it.id }
                _paginatedVideos.value = updated
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isLoadingMoreVideos.value = false
            }
        }
    }

    /**
     * Carga la videografía completa del artista en lotes continuos (scroll infinito).
     */
    fun loadArtistVideosPage(artistName: String, isInitial: Boolean = false) {
        if (_isLoadingArtistVideos.value) return
        if (isInitial || currentLoadedArtistName != artistName) {
            currentLoadedArtistName = artistName
            currentArtistVideoBatch = 0
            _artistFullVideos.value = emptyList()
        }

        val queries = listOf(
            "$artistName official music video",
            "$artistName vevo",
            "$artistName live performance",
            "$artistName full concert",
            "$artistName live session",
            "$artistName acoustic live",
            "$artistName official video"
        )

        if (currentArtistVideoBatch >= queries.size) return

        viewModelScope.launch {
            _isLoadingArtistVideos.value = true
            try {
                val query = queries[currentArtistVideoBatch]
                currentArtistVideoBatch++

                val newVideos: List<SongItem> = YouTubeRepository.searchMusicVideos(query).getOrDefault(emptyList())
                val current = _artistFullVideos.value
                _artistFullVideos.value = (current + newVideos).distinctBy { it.id }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isLoadingArtistVideos.value = false
            }
        }
    }


    fun loadUserPlaylists() {
        viewModelScope.launch {
            _isLoadingPlaylists.value = true
            _errorMessage.value = null

            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getUserPlaylists()
            }
            result
                .onSuccess { playlists ->
                    _userPlaylists.value = playlists
                }
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "Error loading playlists"
                }

            _isLoadingPlaylists.value = false
        }
    }

    fun loadFeaturedPlaylists(forceRefresh: Boolean = false) {
        if (!forceRefresh && _featuredPlaylists.value.isNotEmpty()) return
        viewModelScope.launch {
            _isLoadingFeatured.value = true
            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getFeaturedPlaylists()
            }
            result.onSuccess {
                _featuredPlaylists.value = it
            }
            _isLoadingFeatured.value = false
        }
    }

    fun injectCreatedPlaylist(item: PlaylistItem) {
        _userPlaylists.value = (listOf(item) + _userPlaylists.value).distinctBy { it.id }
    }

    suspend fun deleteUserPlaylist(playlistId: String): Boolean {
        return withContext(Dispatchers.IO) {
            val cleanId = playlistId.removePrefix("VL")
            com.frito.music.data.repository.MigratedPlaylistsManager.delete(cleanId)
            val result = YouTubeRepository.deletePlaylist(cleanId)
            if (result.isSuccess) {
                _userPlaylists.value = _userPlaylists.value.filterNot { it.id == cleanId || it.id == playlistId }
                true
            } else {
                false
            }
        }
    }

    fun loadSubscribedArtists(forceRefresh: Boolean = false) {
        if (!forceRefresh && SubscriptionsManager.subscribedArtists.value.isNotEmpty()) return
        viewModelScope.launch {
            _isLoadingSubscribed.value = true
            SubscriptionsManager.syncWithYouTube()
            _isLoadingSubscribed.value = false
        }
    }

    fun isSubscribed(artistId: String, channelId: String? = null): Boolean {
        return SubscriptionsManager.isSubscribed(artistId, channelId)
    }

    fun toggleSubscribeArtist(artist: ArtistItem): Boolean {
        return SubscriptionsManager.toggleSubscription(artist)
    }

    fun toggleSubscribeArtist(channelId: String, artistName: String): Boolean {
        val dummy = ArtistItem(
            id = channelId,
            title = artistName,
            thumbnail = null,
            channelId = channelId,
            shuffleEndpoint = null,
            radioEndpoint = null
        )
        return SubscriptionsManager.toggleSubscription(dummy)
    }

    fun loadPlaylistSongs(playlistId: String, forceRefresh: Boolean = false) {
        if (!forceRefresh) {
            val cached = playlistPagesCache[playlistId]
            if (cached != null) {
                _selectedPlaylistSongs.value = cached
                _isLoadingPlaylists.value = false
                return
            }
        }

        viewModelScope.launch {
            _isLoadingPlaylists.value = true
            _errorMessage.value = null

            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getPlaylistSongs(playlistId)
            }
            result
                .onSuccess { playlistPage ->
                    playlistPagesCache[playlistId] = playlistPage
                    _selectedPlaylistSongs.value = playlistPage
                    // Prefetch de las primeras canciones de la playlist
                    prefetchStreamUrls(playlistPage.songs.map { it.id })
                }
                .onFailure { error ->
                    _errorMessage.value = error.message ?: "Error loading playlist songs"
                }

            _isLoadingPlaylists.value = false
        }
    }

    fun clearSelectedPlaylist() {
        _selectedPlaylistSongs.value = null
    }

    fun createYouTubePlaylist(title: String, initialVideoId: String? = null) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.createYouTubePlaylist(title)
            }
            result
                .onSuccess { newPlaylistId ->
                    if (!initialVideoId.isNullOrBlank() && newPlaylistId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            YouTubeRepository.addToPlaylist(newPlaylistId, initialVideoId)
                        }
                    }
                    loadUserPlaylists()
                }
                .onFailure { _errorMessage.value = it.message }
        }
    }

    fun addToYouTubePlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.addToPlaylist(playlistId, videoId)
            }
            result
                .onFailure { _errorMessage.value = it.message }
        }
    }

    suspend fun findArtistIdByName(artistName: String): String? {
        val cleanName = artistName
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\s*vevo\\b"), "")
            .trim()
        if (cleanName.isBlank()) return null
        return withContext(Dispatchers.IO) {
            val result = com.music.innertube.YouTube.search(cleanName, com.music.innertube.YouTube.SearchFilter.FILTER_ARTIST)
            result.getOrNull()?.items?.filterIsInstance<ArtistItem>()?.firstOrNull()?.id
        }
    }

    suspend fun getRelatedArtists(artistName: String, currentArtistId: String): List<ArtistItem> {
        val cleanName = artistName
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\s*vevo\\b"), "")
            .trim()
        if (cleanName.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val result = com.music.innertube.YouTube.search(cleanName, com.music.innertube.YouTube.SearchFilter.FILTER_ARTIST)
                result.getOrNull()?.items?.filterIsInstance<ArtistItem>()
                    ?.filter { it.id != currentArtistId && !it.thumbnail.isNullOrBlank() }
                    ?.take(15) ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    // ════════════════════════════════════════════════════════════════════════
    // EXPLORAR: ESTADOS DE ÁNIMO, MOMENTOS Y GÉNEROS MUSICALES (YOUTUBE MUSIC)
    // ════════════════════════════════════════════════════════════════════════

    data class ExploreCategoryCard(
        val id: String,
        val title: String,
        val sectionTitle: String,
        val accentColorHex: Long,
        val browseId: String? = null,
        val params: String? = null,
        val fallbackSubShelves: List<Pair<String, String>> = emptyList(),
        val coverImageUrl: String? = null,
        val coverSubtitle: String? = null
    )

    data class ExploreCategoryShelf(
        val title: String,
        val items: List<YTItem>
    )

    private val _exploreCategories = MutableStateFlow<List<ExploreCategoryCard>>(emptyList())
    val exploreCategories: StateFlow<List<ExploreCategoryCard>> = _exploreCategories.asStateFlow()

    private val _isLoadingExploreCategories = MutableStateFlow(false)
    val isLoadingExploreCategories: StateFlow<Boolean> = _isLoadingExploreCategories.asStateFlow()

    private val _selectedExploreCategory = MutableStateFlow<ExploreCategoryCard?>(null)
    val selectedExploreCategory: StateFlow<ExploreCategoryCard?> = _selectedExploreCategory.asStateFlow()

    private val _exploreCategoryShelves = MutableStateFlow<List<ExploreCategoryShelf>>(emptyList())
    val exploreCategoryShelves: StateFlow<List<ExploreCategoryShelf>> = _exploreCategoryShelves.asStateFlow()

    private val _isLoadingExploreCategoryDetail = MutableStateFlow(false)
    val isLoadingExploreCategoryDetail: StateFlow<Boolean> = _isLoadingExploreCategoryDetail.asStateFlow()

    private val exploreCategoryShelvesCache = mutableMapOf<String, List<ExploreCategoryShelf>>()
    private val exploreCoverCache = mutableMapOf<String, Pair<String, String>>() // id -> (thumbUrl, subtitle)
    private var exploreHydrationJob: Job? = null
    private var exploreDetailJob: Job? = null

    fun loadExploreCategories(forceRefresh: Boolean = false) {
        if (!forceRefresh && _exploreCategories.value.isNotEmpty()) return
        viewModelScope.launch {
            _isLoadingExploreCategories.value = true
            val paletteFallback = listOf(
                0xFF6B8DD6L, 0xFF8C8C8CL, 0xFF6C3CE9L, 0xFFB85A2AL,
                0xFFD4B844L, 0xFFA463F2L, 0xFF4A4E5AL, 0xFF1E78D6L,
                0xFF158A3CL, 0xFFC41E22L, 0xFFE11D74L, 0xFF0D9488L,
                0xFFEA580CL, 0xFF4F46E5L, 0xFF9333EAL, 0xFF0284C7L
            )

            val remoteSections = withContext(Dispatchers.IO) {
                YouTubeRepository.getMoodsAndGenres().getOrNull().orEmpty()
            }

            val builtCards: List<ExploreCategoryCard> = if (remoteSections.isNotEmpty()) {
                var colorIdx = 0
                remoteSections.flatMap { section ->
                    section.items.map { item ->
                        val fallbackColor = paletteFallback[colorIdx % paletteFallback.size]
                        colorIdx++
                        val rawColor = item.stripeColor
                        val effectiveColor = if (rawColor != 0L) (rawColor or 0xFF000000L) else fallbackColor
                        val id = "${item.endpoint.browseId}_${item.endpoint.params.orEmpty()}_${item.title}"
                        val cachedCover = exploreCoverCache[id]
                        ExploreCategoryCard(
                            id = id,
                            title = item.title,
                            sectionTitle = section.title,
                            accentColorHex = effectiveColor,
                            browseId = item.endpoint.browseId,
                            params = item.endpoint.params,
                            coverImageUrl = cachedCover?.first,
                            coverSubtitle = cachedCover?.second
                        )
                    }
                }.distinctBy { it.title.lowercase() }
            } else {
                buildCuratedFallbackCategories().map { card ->
                    val cachedCover = exploreCoverCache[card.id]
                    if (cachedCover != null) card.copy(coverImageUrl = cachedCover.first, coverSubtitle = cachedCover.second)
                    else card
                }
            }

            _exploreCategories.value = builtCards
            _isLoadingExploreCategories.value = false

            // Hidratar portadas reales de fondo para que cada tarjeta luzca visualmente como Apple Music
            hydrateExploreCardCovers(builtCards)
        }
    }

    private fun hydrateExploreCardCovers(cards: List<ExploreCategoryCard>) {
        exploreHydrationJob?.cancel()
        exploreHydrationJob = viewModelScope.launch(Dispatchers.IO) {
            val sem = Semaphore(3)
            coroutineScope {
                cards.take(24).forEach { card ->
                    if (!card.coverImageUrl.isNullOrBlank()) return@forEach
                    launch {
                        sem.withPermit {
                            val firstPlaylist = YouTubeRepository.searchFeaturedPlaylists("${card.title} playlist")
                                .getOrNull()
                                ?.firstOrNull { !it.thumbnail.isNullOrBlank() }
                            val thumb = firstPlaylist?.thumbnail
                            if (!thumb.isNullOrBlank()) {
                                val sub = firstPlaylist.title.take(26)
                                exploreCoverCache[card.id] = thumb to sub
                                _exploreCategories.value = _exploreCategories.value.map { current ->
                                    if (current.id == card.id) {
                                        current.copy(coverImageUrl = thumb, coverSubtitle = sub)
                                    } else current
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun openExploreCategory(category: ExploreCategoryCard) {
        _selectedExploreCategory.value = category
        val cached = exploreCategoryShelvesCache[category.id]
        if (!cached.isNullOrEmpty()) {
            _exploreCategoryShelves.value = cached
            _isLoadingExploreCategoryDetail.value = false
            return
        }
        exploreDetailJob?.cancel()
        exploreDetailJob = viewModelScope.launch {
            _isLoadingExploreCategoryDetail.value = true
            _exploreCategoryShelves.value = emptyList()

            val resolvedShelves = withContext(Dispatchers.IO) {
                val collected = mutableListOf<ExploreCategoryShelf>()

                // 1. Intentar el browse oficial de YouTube Music para esa categoría
                if (!category.browseId.isNullOrBlank()) {
                    val browseRes = YouTubeRepository.browseCategory(category.browseId, category.params).getOrNull()
                    browseRes?.items?.forEach { section ->
                        // Priorizar playlists reales (y conservar álbumes/canciones si la sección los trae)
                        val validItems = section.items.filter { item ->
                            item is PlaylistItem || item is AlbumItem || item is SongItem
                        }.distinctBy { it.id }
                        if (validItems.isNotEmpty()) {
                            collected.add(
                                ExploreCategoryShelf(
                                    title = section.title?.takeIf { it.isNotBlank() } ?: "Listas de ${category.title}",
                                    items = validItems
                                )
                            )
                        }
                    }
                }

                // 2. Enriquecer o respaldar con sub-estantes curados de playlists reales si hay menos de 2 estantes
                if (collected.size < 2) {
                    val subQueries = category.fallbackSubShelves.ifEmpty {
                        listOf(
                            "Playlists destacadas" to "${category.title} hits playlist",
                            "Ambiente y vibra" to "${category.title} chill lofi playlist",
                            "Imprescindibles" to "best ${category.title} mix playlist"
                        )
                    }
                    coroutineScope {
                        val deferreds = subQueries.map { (shelfName, query) ->
                            async {
                                val playlists = YouTubeRepository.searchFeaturedPlaylists(query)
                                    .getOrNull().orEmpty().take(12)
                                if (playlists.isNotEmpty()) {
                                    ExploreCategoryShelf(title = shelfName, items = playlists)
                                } else null
                            }
                        }
                        deferreds.mapNotNull { it.await() }.forEach { shelf ->
                            if (collected.none { it.title.equals(shelf.title, ignoreCase = true) }) {
                                collected.add(shelf)
                            }
                        }
                    }
                }
                collected
            }

            if (resolvedShelves.isNotEmpty()) {
                exploreCategoryShelvesCache[category.id] = resolvedShelves
                // Aprovechar la primera portada real para enriquecer también la tarjeta en la cuadrícula Explorar
                val heroPlaylist = resolvedShelves.firstOrNull()?.items?.firstOrNull { !it.thumbnail.isNullOrBlank() }
                if (heroPlaylist != null && !heroPlaylist.thumbnail.isNullOrBlank()) {
                    exploreCoverCache[category.id] = heroPlaylist.thumbnail!! to heroPlaylist.title.take(26)
                    _exploreCategories.value = _exploreCategories.value.map { c ->
                        if (c.id == category.id && c.coverImageUrl.isNullOrBlank()) {
                            c.copy(coverImageUrl = heroPlaylist.thumbnail, coverSubtitle = heroPlaylist.title.take(26))
                        } else c
                    }
                }
            }
            _exploreCategoryShelves.value = resolvedShelves
            _isLoadingExploreCategoryDetail.value = false
        }
    }

    private fun buildCuratedFallbackCategories(): List<ExploreCategoryCard> = listOf(
        ExploreCategoryCard(
            id = "curated_calma",
            title = "Calma",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFF6B8DD6L,
            fallbackSubShelves = listOf(
                "Para relajarse" to "relaxing chill acoustic playlist",
                "Cafetería y paz" to "coffee shop chill playlist",
                "Atardecer tranquilo" to "calm evening acoustic playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_concentracion",
            title = "Concentración",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFF7D8590L,
            fallbackSubShelves = listOf(
                "Flotando" to "lofi beats deep chill study playlist",
                "Música clásica" to "classical music for focus studying playlist",
                "Canciones tranquilas" to "ambient instrumental focus work playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_dormir",
            title = "Dormir",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFF6C3CE9L,
            fallbackSubShelves = listOf(
                "Sueño profundo" to "deep sleep ambient music playlist",
                "Piano nocturno" to "soft piano for sleeping playlist",
                "Lluvia y descanso" to "calm rain sounds sleep music playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_ejercicio",
            title = "Ejercicio",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFFB85A2AL,
            fallbackSubShelves = listOf(
                "Modo Bestia" to "workout gym hip hop phonk motivation playlist",
                "Cardio & Running" to "running workout high energy pop edm playlist",
                "Entrenamiento pesado" to "rock metal gym workout playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_energia",
            title = "Energía",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFFD4B844L,
            fallbackSubShelves = listOf(
                "Buen humor" to "feel good upbeat pop hits playlist",
                "Subidón electrónico" to "electronic dance upbeat energy playlist",
                "Clásicos con fuerza" to "energetic rock hits playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_fiesta",
            title = "Fiesta",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFFA463F2L,
            fallbackSubShelves = listOf(
                "Fiesta Latina" to "reggaeton fiesta latina perreo playlist",
                "Club & Dance" to "party dance club hits playlist",
                "Clásicos de rumba" to "fiesta clasicos latinos salsa merengue playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_gaming",
            title = "Gaming",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFF4B5563L,
            fallbackSubShelves = listOf(
                "Gaming Hits" to "gaming music edm phonk trap playlist",
                "Synthwave & Cyber" to "cyberpunk synthwave gaming playlist",
                "Bandas sonoras épicas" to "epic video game soundtracks playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_romance",
            title = "Romance",
            sectionTitle = "Estados de ánimo y momentos",
            accentColorHex = 0xFFC41E22L,
            fallbackSubShelves = listOf(
                "Baladas románticas" to "romantic ballads love songs español playlist",
                "Noche íntima R&B" to "romantic r&b slow jams playlist",
                "Acústico de amor" to "acoustic love songs playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_pop",
            title = "Pop",
            sectionTitle = "Géneros",
            accentColorHex = 0xFFE11D74L,
            fallbackSubShelves = listOf(
                "Éxitos Pop" to "top pop hits playlist",
                "Pop en Español" to "pop latino exitos playlist",
                "Indie Pop" to "indie pop chill hits playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_rock_metal",
            title = "Rock & Metal",
            sectionTitle = "Géneros",
            accentColorHex = 0xFF991B1BL,
            fallbackSubShelves = listOf(
                "Rock Alternativo" to "alternative rock 2000s hits playlist",
                "Metal & Heavy" to "modern metalcore heavy metal hits playlist",
                "Rock en Español" to "rock en español clasicos playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_hiphop",
            title = "Hip-Hop & Trap",
            sectionTitle = "Géneros",
            accentColorHex = 0xFFEA580CL,
            fallbackSubShelves = listOf(
                "Hip-Hop Global" to "hip hop rap hits playlist",
                "Trap Latino" to "trap latino exitos playlist",
                "Old School 90s" to "90s hip hop classics playlist"
            )
        ),
        ExploreCategoryCard(
            id = "curated_electronica",
            title = "Electrónica",
            sectionTitle = "Géneros",
            accentColorHex = 0xFF0284C7L,
            fallbackSubShelves = listOf(
                "House & Techno" to "deep house melodic techno playlist",
                "EDM Festival" to "edm festival hits playlist",
                "Vaporwave & Synth" to "synthwave retrowave playlist"
            )
        )
    )
}