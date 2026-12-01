package com.frito.music.data.repository

import android.content.Context
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.local.LocalPlaylistEntity
import com.frito.music.data.local.LocalPlaylistTrackEntity
import com.frito.music.data.models.Playlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Repositorio reactivo de playlists locales respaldado por Room Database.
 * Mantiene compatibilidad total con la API síncrona existente (StateFlow + create/add/delete)
 * añadiendo soporte para renombrar, quitar pistas, reordenar y crear listas en lote.
 */
class PlaylistRepository(context: Context) {
    private val db = FritoDatabase.getInstance(context.applicationContext)
    private val dao = db.localPlaylistDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    init {
        scope.launch {
            combine(dao.observePlaylists(), dao.observeAllTracks()) { headers, tracks ->
                val tracksByPlaylist = tracks.groupBy { it.playlistId }
                headers.map { header ->
                    val paths = tracksByPlaylist[header.id]
                        ?.sortedBy { it.position }
                        ?.map { it.audioPath }
                        .orEmpty()
                    Playlist(
                        id = header.id,
                        name = header.name,
                        audioPaths = paths
                    )
                }
            }.collect { combined ->
                _playlists.value = combined
            }
        }
    }

    fun createPlaylist(name: String): Playlist {
        val cleanName = name.trim().ifBlank { "Mi Lista" }
        val newPlaylist = Playlist(UUID.randomUUID().toString(), cleanName, emptyList())
        _playlists.value = _playlists.value + newPlaylist
        scope.launch {
            dao.upsertPlaylist(
                LocalPlaylistEntity(
                    id = newPlaylist.id,
                    name = newPlaylist.name,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
        return newPlaylist
    }

    fun getOrCreatePlaylistByName(name: String): Playlist {
        val cleanName = name.trim().ifBlank { "Descargas" }
        val existing = _playlists.value.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
        return existing ?: createPlaylist(cleanName)
    }

    fun addToPlaylist(playlistId: String, audioPath: String) {
        if (audioPath.isBlank()) return
        val current = _playlists.value.toMutableList()
        val index = current.indexOfFirst { it.id == playlistId }
        if (index != -1 && !current[index].audioPaths.contains(audioPath)) {
            current[index] = current[index].copy(audioPaths = current[index].audioPaths + audioPath)
            _playlists.value = current
        }
        scope.launch {
            val nextPos = dao.getMaxPosition(playlistId) + 1
            dao.insertTrack(
                LocalPlaylistTrackEntity(
                    playlistId = playlistId,
                    audioPath = audioPath,
                    position = nextPos
                )
            )
        }
    }

    fun addMultipleToPlaylist(playlistId: String, audioPaths: List<String>) {
        val cleanPaths = audioPaths.filter { it.isNotBlank() }.distinct()
        if (cleanPaths.isEmpty()) return
        scope.launch {
            val existing = dao.getTrackPaths(playlistId).toSet()
            var nextPos = dao.getMaxPosition(playlistId) + 1
            val toInsert = cleanPaths
                .filterNot { existing.contains(it) }
                .map { path ->
                    LocalPlaylistTrackEntity(
                        playlistId = playlistId,
                        audioPath = path,
                        position = nextPos++
                    )
                }
            if (toInsert.isNotEmpty()) {
                dao.insertTracks(toInsert)
            }
        }
    }

    fun removeFromPlaylist(playlistId: String, audioPath: String) {
        scope.launch {
            dao.removeTrack(playlistId, audioPath)
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        scope.launch {
            dao.renamePlaylist(playlistId, clean)
        }
    }

    fun deletePlaylist(playlistId: String) {
        _playlists.value = _playlists.value.filterNot { it.id == playlistId }
        scope.launch {
            dao.deletePlaylist(playlistId)
        }
    }
}
