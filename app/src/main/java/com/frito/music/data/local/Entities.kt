package com.frito.music.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "local_playlist_tracks",
    primaryKeys = ["playlistId", "audioPath"],
    foreignKeys = [
        ForeignKey(
            entity = LocalPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId")]
)
data class LocalPlaylistTrackEntity(
    val playlistId: String,
    val audioPath: String,
    val position: Int
)

@Entity(tableName = "online_playlists_cache")
data class OnlinePlaylistCacheEntity(
    @PrimaryKey val id: String,
    val title: String,
    val authorName: String?,
    val songCountText: String?,
    val thumbnail: String?,
    val isEditable: Boolean,
    val isMigrated: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "online_playlist_tracks_cache",
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [
        ForeignKey(
            entity = OnlinePlaylistCacheEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("videoId")]
)
data class OnlinePlaylistTrackCacheEntity(
    val playlistId: String,
    val position: Int,
    val videoId: String,
    val title: String,
    val artistNames: String,
    val albumName: String?,
    val albumId: String?,
    val durationSec: Int?,
    val thumbnail: String,
    val setVideoId: String?
)

@Entity(
    tableName = "downloaded_tracks",
    indices = [Index("normalizedKey"), Index("filePath")]
)
data class DownloadedTrackEntity(
    @PrimaryKey val videoId: String,
    val filePath: String,
    val title: String,
    val artist: String,
    val album: String?,
    val normalizedKey: String,
    val quality: String,
    val downloadedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "artist_artwork_cache")
data class ArtistArtworkCacheEntity(
    @PrimaryKey val normalizedName: String,
    val displayName: String,
    val imageUrl: String?,
    val browseId: String?,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val cacheKey: String,
    val title: String,
    val artist: String,
    val lyricsText: String,
    val isSynced: Boolean,
    val updatedAt: Long = System.currentTimeMillis()
)
