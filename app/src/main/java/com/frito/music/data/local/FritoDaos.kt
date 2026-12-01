package com.frito.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalPlaylistDao {
    @Query("SELECT * FROM local_playlists ORDER BY createdAt ASC")
    fun observePlaylists(): Flow<List<LocalPlaylistEntity>>

    @Query("SELECT * FROM local_playlists ORDER BY createdAt ASC")
    suspend fun getAllPlaylists(): List<LocalPlaylistEntity>

    @Query("SELECT * FROM local_playlist_tracks ORDER BY playlistId, position ASC")
    fun observeAllTracks(): Flow<List<LocalPlaylistTrackEntity>>

    @Query("SELECT audioPath FROM local_playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getTrackPaths(playlistId: String): List<String>

    @Query("SELECT COALESCE(MAX(position), -1) FROM local_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: LocalPlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrack(track: LocalPlaylistTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<LocalPlaylistTrackEntity>)

    @Query("DELETE FROM local_playlist_tracks WHERE playlistId = :playlistId AND audioPath = :audioPath")
    suspend fun removeTrack(playlistId: String, audioPath: String)

    @Query("DELETE FROM local_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: String)

    @Query("DELETE FROM local_playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("UPDATE local_playlists SET name = :newName WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: String, newName: String)

    @Transaction
    suspend fun replacePlaylistWithTracks(playlist: LocalPlaylistEntity, paths: List<String>) {
        upsertPlaylist(playlist)
        clearPlaylistTracks(playlist.id)
        val entities = paths.distinct().mapIndexed { idx, p ->
            LocalPlaylistTrackEntity(playlistId = playlist.id, audioPath = p, position = idx)
        }
        if (entities.isNotEmpty()) insertTracks(entities)
    }
}

@Dao
interface OnlinePlaylistCacheDao {
    @Query("SELECT * FROM online_playlists_cache ORDER BY isMigrated DESC, updatedAt DESC")
    fun observeAllPlaylists(): Flow<List<OnlinePlaylistCacheEntity>>

    @Query("SELECT * FROM online_playlists_cache ORDER BY isMigrated DESC, updatedAt DESC")
    suspend fun getAllPlaylists(): List<OnlinePlaylistCacheEntity>

    @Query("SELECT * FROM online_playlists_cache WHERE isMigrated = 1 ORDER BY updatedAt DESC")
    suspend fun getMigratedPlaylists(): List<OnlinePlaylistCacheEntity>

    @Query("SELECT * FROM online_playlists_cache WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): OnlinePlaylistCacheEntity?

    @Query("SELECT * FROM online_playlist_tracks_cache WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getTracksForPlaylist(playlistId: String): List<OnlinePlaylistTrackCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylists(playlists: List<OnlinePlaylistCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: OnlinePlaylistCacheEntity)

    @Query("DELETE FROM online_playlists_cache WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("DELETE FROM online_playlist_tracks_cache WHERE playlistId = :playlistId")
    suspend fun deleteTracksForPlaylist(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<OnlinePlaylistTrackCacheEntity>)

    @Transaction
    suspend fun replacePlaylistTracks(
        playlist: OnlinePlaylistCacheEntity,
        tracks: List<OnlinePlaylistTrackCacheEntity>
    ) {
        upsertPlaylist(playlist)
        deleteTracksForPlaylist(playlist.id)
        if (tracks.isNotEmpty()) insertTracks(tracks)
    }
}

@Dao
interface DownloadedTrackDao {
    @Query("SELECT * FROM downloaded_tracks WHERE videoId = :videoId LIMIT 1")
    suspend fun findByVideoId(videoId: String): DownloadedTrackEntity?

    @Query("SELECT * FROM downloaded_tracks WHERE normalizedKey = :key LIMIT 1")
    suspend fun findByNormalizedKey(key: String): DownloadedTrackEntity?

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    suspend fun getAll(): List<DownloadedTrackEntity>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<DownloadedTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE videoId = :videoId")
    suspend fun deleteByVideoId(videoId: String)
}

@Dao
interface ArtistArtworkDao {
    @Query("SELECT * FROM artist_artwork_cache")
    fun observeAll(): Flow<List<ArtistArtworkCacheEntity>>

    @Query("SELECT * FROM artist_artwork_cache")
    suspend fun getAll(): List<ArtistArtworkCacheEntity>

    @Query("SELECT * FROM artist_artwork_cache WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun get(normalizedName: String): ArtistArtworkCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ArtistArtworkCacheEntity)
}

@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun get(cacheKey: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache")
    suspend fun clearAll()
}
