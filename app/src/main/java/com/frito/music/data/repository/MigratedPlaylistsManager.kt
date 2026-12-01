package com.frito.music.data.repository

import android.content.Context
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.local.OnlinePlaylistCacheEntity
import com.frito.music.data.local.OnlinePlaylistTrackCacheEntity
import com.music.innertube.models.Album
import com.music.innertube.models.Artist
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.pages.PlaylistPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gestor persistente respaldado por Room Database para playlists migradas y caché offline-first
 * de playlists online de YouTube Music.
 */
object MigratedPlaylistsManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedMigrated: List<PlaylistItem> = emptyList()

    @Volatile
    private var cachedAllOnline: List<PlaylistItem> = emptyList()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val dao = FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao()
        scope.launch {
            dao.observeAllPlaylists().collect { entities ->
                val allItems = entities.map { it.toPlaylistItem() }
                val migratedItems = entities.filter { it.isMigrated }.map { it.toPlaylistItem() }
                synchronized(lock) {
                    cachedAllOnline = allItems
                    cachedMigrated = migratedItems
                }
            }
        }
    }

    fun getAll(): List<PlaylistItem> = synchronized(lock) { cachedMigrated }

    fun getCachedOnlinePlaylists(): List<PlaylistItem> = synchronized(lock) { cachedAllOnline }

    fun save(item: PlaylistItem) {
        val cleanId = item.id.removePrefix("VL")
        synchronized(lock) {
            val next = cachedMigrated.filterNot { it.id.removePrefix("VL") == cleanId }.toMutableList()
            next.add(0, item.copy(id = cleanId))
            cachedMigrated = next
        }
        val ctx = appContext ?: return
        scope.launch {
            FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao().upsertPlaylist(
                OnlinePlaylistCacheEntity(
                    id = cleanId,
                    title = item.title,
                    authorName = item.author?.name ?: "Tú",
                    songCountText = item.songCountText,
                    thumbnail = item.thumbnail,
                    isEditable = item.isEditable,
                    isMigrated = true,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun cacheOnlinePlaylists(items: List<PlaylistItem>) {
        val ctx = appContext ?: return
        scope.launch {
            val dao = FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao()
            val existingMigratedIds = dao.getMigratedPlaylists().map { it.id }.toSet()
            val now = System.currentTimeMillis()
            val entities = items.mapIndexed { idx, item ->
                val cleanId = item.id.removePrefix("VL")
                OnlinePlaylistCacheEntity(
                    id = cleanId,
                    title = item.title,
                    authorName = item.author?.name,
                    songCountText = item.songCountText,
                    thumbnail = item.thumbnail,
                    isEditable = item.isEditable,
                    isMigrated = existingMigratedIds.contains(cleanId),
                    updatedAt = now - idx
                )
            }
            if (entities.isNotEmpty()) {
                dao.upsertPlaylists(entities)
            }
        }
    }

    fun cachePlaylistPage(page: PlaylistPage) {
        val ctx = appContext ?: return
        val cleanId = page.playlist.id.removePrefix("VL")
        scope.launch {
            val dao = FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao()
            val existing = dao.getPlaylistById(cleanId)
            val header = OnlinePlaylistCacheEntity(
                id = cleanId,
                title = page.playlist.title,
                authorName = page.playlist.author?.name ?: existing?.authorName,
                songCountText = page.playlist.songCountText ?: "${page.songs.size} canciones",
                thumbnail = page.playlist.thumbnail ?: existing?.thumbnail,
                isEditable = page.playlist.isEditable || (existing?.isEditable == true),
                isMigrated = existing?.isMigrated == true,
                updatedAt = System.currentTimeMillis()
            )
            val tracks = page.songs.mapIndexed { index, song ->
                OnlinePlaylistTrackCacheEntity(
                    playlistId = cleanId,
                    position = index,
                    videoId = song.id,
                    title = song.title,
                    artistNames = song.artists.joinToString(", ") { it.name },
                    albumName = song.album?.name,
                    albumId = song.album?.id,
                    durationSec = song.duration,
                    thumbnail = song.thumbnail,
                    setVideoId = song.setVideoId
                )
            }
            dao.replacePlaylistTracks(header, tracks)
        }
    }

    suspend fun getCachedPlaylistPage(playlistId: String): PlaylistPage? = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext null
        val cleanId = playlistId.removePrefix("VL")
        val dao = FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao()
        val header = dao.getPlaylistById(cleanId) ?: return@withContext null
        val tracks = dao.getTracksForPlaylist(cleanId)
        if (tracks.isEmpty()) return@withContext null
        PlaylistPage(
            playlist = header.toPlaylistItem(),
            songs = tracks.map { t ->
                SongItem(
                    id = t.videoId,
                    title = t.title,
                    artists = t.artistNames.split(",").mapNotNull { name ->
                        name.trim().takeIf { it.isNotEmpty() }?.let { Artist(name = it, id = null) }
                    },
                    album = t.albumName?.let { Album(name = it, id = t.albumId ?: "") },
                    duration = t.durationSec,
                    thumbnail = t.thumbnail,
                    endpoint = WatchEndpoint(videoId = t.videoId, playlistId = cleanId),
                    setVideoId = t.setVideoId
                )
            },
            songsContinuation = null,
            continuation = null
        )
    }

    fun delete(playlistId: String) {
        val cleanTarget = playlistId.removePrefix("VL")
        synchronized(lock) {
            cachedMigrated = cachedMigrated.filterNot { it.id == playlistId || it.id.removePrefix("VL") == cleanTarget }
            cachedAllOnline = cachedAllOnline.filterNot { it.id == playlistId || it.id.removePrefix("VL") == cleanTarget }
        }
        val ctx = appContext ?: return
        scope.launch {
            FritoDatabase.getInstance(ctx).onlinePlaylistCacheDao().deletePlaylist(cleanTarget)
        }
    }

    private fun OnlinePlaylistCacheEntity.toPlaylistItem(): PlaylistItem = PlaylistItem(
        id = id,
        title = title,
        author = authorName?.let { Artist(name = it, id = null) },
        songCountText = songCountText,
        thumbnail = thumbnail,
        playEndpoint = WatchEndpoint(playlistId = id),
        shuffleEndpoint = WatchEndpoint(playlistId = id),
        radioEndpoint = null,
        isEditable = isEditable
    )
}
