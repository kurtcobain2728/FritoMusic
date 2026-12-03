package com.frito.music.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.repository.SubscriptionsManager
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MigrationUiState(
    val url: String = "",
    val isAnalyzing: Boolean = false,
    val isMigrating: Boolean = false,
    val parsedPlaylist: com.frito.music.service.MigratedPlaylist? = null,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val currentSongProgress: String = "",
    val errorMessage: String? = null,
    val createdPlaylistId: String? = null,
    val showSuccessDialog: Boolean = false
)

class OnlineLibraryViewModel : ViewModel() {

    private val _likedSongs = MutableStateFlow<List<SongItem>>(emptyList())
    val likedSongs: StateFlow<List<SongItem>> = _likedSongs.asStateFlow()

    private val _likedSongIds = MutableStateFlow<Set<String>>(emptySet())
    val likedSongIds: StateFlow<Set<String>> = _likedSongIds.asStateFlow()

    private val _isLoadingLiked = MutableStateFlow(false)
    val isLoadingLiked: StateFlow<Boolean> = _isLoadingLiked.asStateFlow()

    private val _onlineError = MutableStateFlow<String?>(null)
    val onlineError: StateFlow<String?> = _onlineError.asStateFlow()

    fun loadLikedSongs() {
        viewModelScope.launch {
            _isLoadingLiked.value = true
            _onlineError.value = null
            val result = withContext(Dispatchers.IO) { YouTubeRepository.getLikedSongs() }
            result
                .onSuccess { songs ->
                    _likedSongs.value = songs
                    _likedSongIds.value = songs.map { it.id }.toSet()
                }
                .onFailure { e ->
                    _onlineError.value = e.message ?: "No se pudieron cargar tus canciones"
                }
            _isLoadingLiked.value = false
        }
    }

    /** Cambio optimista: actualiza localmente y luego llama a la API. */
    fun likeSong(videoId: String, liked: Boolean) {
        val current = _likedSongIds.value.toMutableSet()
        if (liked) current.add(videoId) else current.remove(videoId)
        _likedSongIds.value = current
        // Mantener la lista coherente: si se quita el like, recordar para revertir si falla
        val removedIndex = if (!liked) _likedSongs.value.indexOfFirst { it.id == videoId } else -1
        val removedSong = if (removedIndex >= 0) _likedSongs.value[removedIndex] else null
        if (removedSong != null) {
            _likedSongs.value = _likedSongs.value.filterNot { it.id == videoId }
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.music.innertube.YouTube.likeVideo(videoId, liked)
            }
            result.onFailure {
                // revertir optimista
                val rev = _likedSongIds.value.toMutableSet()
                if (liked) rev.remove(videoId) else rev.add(videoId)
                _likedSongIds.value = rev
                if (removedSong != null && _likedSongs.value.none { it.id == videoId }) {
                    val restored = _likedSongs.value.toMutableList()
                    restored.add(removedIndex.coerceIn(0, restored.size), removedSong)
                    _likedSongs.value = restored
                }
                _onlineError.value = "No se pudo actualizar en la biblioteca online"
            }
        }
    }

    fun clearOnlineError() { _onlineError.value = null }

    /**
     * Limpia inmediatamente el caché de listas y likes al cambiar de cuenta y recarga
     * los datos reales de la nueva cuenta sin mezclar nada.
     */
    fun resetAndReloadForAccountSwitch() {
        _likedSongs.value = emptyList()
        _likedSongIds.value = emptySet()
        _onlinePlaylists.value = emptyList()
        _playlistSongs.value = null
        _onlineError.value = null
        com.frito.music.data.repository.MigratedPlaylistsManager.cacheOnlinePlaylists(emptyList())
        if (com.frito.music.data.repository.YouTubeLoginManager.isLoggedIn.value) {
            loadOnlinePlaylists()
            loadLikedSongs()
        }
    }

    private val _onlinePlaylists = MutableStateFlow<List<com.music.innertube.models.PlaylistItem>>(emptyList())
    val onlinePlaylists: StateFlow<List<com.music.innertube.models.PlaylistItem>> = _onlinePlaylists.asStateFlow()

    private val _playlistSongs = MutableStateFlow<com.music.innertube.pages.PlaylistPage?>(null)
    val playlistSongs: StateFlow<com.music.innertube.pages.PlaylistPage?> = _playlistSongs.asStateFlow()

    private val _isLoadingPlaylists = MutableStateFlow(false)
    val isLoadingPlaylists: StateFlow<Boolean> = _isLoadingPlaylists.asStateFlow()

    fun loadOnlinePlaylists() {
        // Carga instantánea offline-first desde Room mientras refresca en segundo plano desde YouTube
        val cached = com.frito.music.data.repository.MigratedPlaylistsManager.getCachedOnlinePlaylists()
        if (cached.isNotEmpty() && _onlinePlaylists.value.isEmpty()) {
            _onlinePlaylists.value = cached
        }
        viewModelScope.launch {
            _isLoadingPlaylists.value = _onlinePlaylists.value.isEmpty()
            val result = withContext(Dispatchers.IO) { YouTubeRepository.getLikedPlaylists() }
            result.onSuccess { list ->
                _onlinePlaylists.value = list
                com.frito.music.data.repository.MigratedPlaylistsManager.cacheOnlinePlaylists(list)
            }.onFailure {
                if (_onlinePlaylists.value.isEmpty()) {
                    _onlineError.value = it.message ?: "No se pudieron cargar tus listas"
                }
            }
            _isLoadingPlaylists.value = false
        }
    }

    fun injectCreatedPlaylist(item: com.music.innertube.models.PlaylistItem) {
        _onlinePlaylists.value = (listOf(item) + _onlinePlaylists.value).distinctBy { it.id }
    }

    fun loadPlaylistSongs(playlistId: String) {
        viewModelScope.launch {
            _onlineError.value = null
            // Mostrar caché instantánea de Room si ya se había abierto antes
            val cachedPage = com.frito.music.data.repository.MigratedPlaylistsManager.getCachedPlaylistPage(playlistId)
            _playlistSongs.value = cachedPage

            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.getPlaylistSongs(playlistId)
            }
            result.onSuccess { page ->
                _playlistSongs.value = page
                com.frito.music.data.repository.MigratedPlaylistsManager.cachePlaylistPage(page)
            }.onFailure {
                if (_playlistSongs.value == null) {
                    _onlineError.value = it.message ?: "No se pudo abrir la lista"
                }
            }
        }
    }

    fun clearPlaylistSongs() { _playlistSongs.value = null }

    fun createOnlinePlaylist(title: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                YouTubeRepository.createYouTubePlaylist(title)
            }
            result.onSuccess { loadOnlinePlaylists() }
                .onFailure { _onlineError.value = it.message ?: "No se pudo crear la lista" }
        }
    }

    fun deleteOnlinePlaylist(playlistId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val cleanId = playlistId.removePrefix("VL")
                com.frito.music.data.repository.MigratedPlaylistsManager.delete(cleanId)
                com.music.innertube.YouTube.deletePlaylist(cleanId)
            }
            result.onSuccess { loadOnlinePlaylists() }
                .onFailure { _onlineError.value = it.message ?: "No se pudo borrar la lista" }
        }
    }

    fun addToOnlinePlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.music.innertube.YouTube.addToPlaylist(playlistId, videoId)
            }
            result.onFailure { _onlineError.value = it.message ?: "No se pudo añadir la canción" }
        }
    }

    fun removeFromOnlinePlaylist(playlistId: String, videoId: String, setVideoId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.music.innertube.YouTube.removeFromPlaylist(playlistId, videoId, setVideoId)
            }
            result.onSuccess { loadPlaylistSongs(playlistId) }
                .onFailure { _onlineError.value = it.message ?: "No se pudo quitar la canción" }
        }
    }

    // Canales suscritos de Artistas (respaldados en SubscriptionsManager)
    val subscribedChannelIds: StateFlow<Set<String>> = SubscriptionsManager.subscribedChannelIds
    val subscribedArtists: StateFlow<List<ArtistItem>> = SubscriptionsManager.subscribedArtists

    private val _isLoadingSubscribed = MutableStateFlow(false)
    val isLoadingSubscribed: StateFlow<Boolean> = _isLoadingSubscribed.asStateFlow()

    fun loadSubscribedArtists(forceRefresh: Boolean = false) {
        if (!forceRefresh && SubscriptionsManager.subscribedArtists.value.isNotEmpty()) return
        viewModelScope.launch {
            _isLoadingSubscribed.value = true
            SubscriptionsManager.syncWithYouTube()
            _isLoadingSubscribed.value = false
        }
    }

    fun isSubscribed(channelId: String): Boolean = SubscriptionsManager.isSubscribed(channelId)

    fun toggleSubscribeArtist(channelId: String, artistName: String, onComplete: ((Boolean) -> Unit)? = null) {
        val dummy = ArtistItem(
            id = channelId,
            title = artistName,
            thumbnail = null,
            channelId = channelId,
            shuffleEndpoint = null,
            radioEndpoint = null
        )
        val newState = SubscriptionsManager.toggleSubscription(dummy)
        onComplete?.invoke(newState)
    }

    // ── Estado persistente de Migración de Playlists (sobrevive rotación / salir de la pantalla) ──
    private val _migrationState = MutableStateFlow(MigrationUiState())
    val migrationState: StateFlow<MigrationUiState> = _migrationState.asStateFlow()

    fun updateMigrationUrl(newUrl: String) {
        _migrationState.value = _migrationState.value.copy(
            url = newUrl,
            errorMessage = null
        )
    }

    fun clearMigrationInput() {
        _migrationState.value = MigrationUiState()
    }

    fun dismissMigrationSuccess() {
        _migrationState.value = _migrationState.value.copy(showSuccessDialog = false)
    }

    fun analyzeMigrationUrl() {
        val current = _migrationState.value
        if (current.url.isBlank() || current.isAnalyzing || current.isMigrating) return

        _migrationState.value = current.copy(
            isAnalyzing = true,
            errorMessage = null,
            parsedPlaylist = null,
            createdPlaylistId = null
        )
        viewModelScope.launch {
            try {
                val result = com.frito.music.service.PlaylistMigratorService.parsePlaylistUrl(current.url)
                _migrationState.value = _migrationState.value.copy(
                    isAnalyzing = false,
                    parsedPlaylist = result
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _migrationState.value = _migrationState.value.copy(
                    isAnalyzing = false,
                    errorMessage = e.message ?: "Error al analizar el enlace de la lista."
                )
            }
        }
    }

    fun startPlaylistMigration(streamViewModel: StreamViewModel?) {
        val current = _migrationState.value
        val playlist = current.parsedPlaylist ?: return
        if (current.isMigrating) return

        _migrationState.value = current.copy(
            isMigrating = true,
            errorMessage = null,
            progressCurrent = 0,
            progressTotal = playlist.tracks.size,
            currentSongProgress = "Buscando canciones en el catálogo..."
        )
        viewModelScope.launch {
            try {
                com.frito.music.service.PlaylistMigratorService.resolveTracksWithYouTube(playlist) { cur, tot, song ->
                    _migrationState.value = _migrationState.value.copy(
                        progressCurrent = cur,
                        progressTotal = tot,
                        currentSongProgress = song
                    )
                }

                _migrationState.value = _migrationState.value.copy(
                    currentSongProgress = "Guardando canciones en lotes en tu cuenta..."
                )
                val createdId = com.frito.music.service.PlaylistMigratorService.syncToYouTubeAccount(
                    playlist = playlist
                ) { synced, total ->
                    _migrationState.value = _migrationState.value.copy(
                        progressCurrent = synced,
                        progressTotal = total,
                        currentSongProgress = "Guardando en tu cuenta ($synced/$total)..."
                    )
                }

                val cover = playlist.coverUrl?.takeIf { it.isNotBlank() }
                    ?: playlist.tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                    ?: "https://i.ytimg.com/vi/${playlist.tracks.firstOrNull { it.resolvedVideoId != null }?.resolvedVideoId}/hqdefault.jpg"

                val newPlaylistItem = com.music.innertube.models.PlaylistItem(
                    id = createdId,
                    title = playlist.title,
                    author = com.music.innertube.models.Artist(name = "Tú", id = null),
                    songCountText = "${playlist.tracks.count { it.resolvedVideoId != null }} canciones",
                    thumbnail = cover,
                    playEndpoint = com.music.innertube.models.WatchEndpoint(playlistId = createdId),
                    shuffleEndpoint = com.music.innertube.models.WatchEndpoint(playlistId = createdId),
                    radioEndpoint = null,
                    isEditable = true
                )
                injectCreatedPlaylist(newPlaylistItem)
                streamViewModel?.injectCreatedPlaylist(newPlaylistItem)
                loadOnlinePlaylists()
                loadLikedSongs()
                streamViewModel?.loadUserPlaylists()

                _migrationState.value = _migrationState.value.copy(
                    isMigrating = false,
                    createdPlaylistId = createdId,
                    showSuccessDialog = true
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _migrationState.value = _migrationState.value.copy(
                    isMigrating = false,
                    errorMessage = e.message ?: "Error al migrar la lista de reproducción."
                )
            }
        }
    }
}