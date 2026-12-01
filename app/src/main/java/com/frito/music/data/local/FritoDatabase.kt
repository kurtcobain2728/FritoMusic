package com.frito.music.data.local

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray

@Database(
    entities = [
        LocalPlaylistEntity::class,
        LocalPlaylistTrackEntity::class,
        OnlinePlaylistCacheEntity::class,
        OnlinePlaylistTrackCacheEntity::class,
        DownloadedTrackEntity::class,
        ArtistArtworkCacheEntity::class,
        LyricsCacheEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class FritoDatabase : RoomDatabase() {
    abstract fun localPlaylistDao(): LocalPlaylistDao
    abstract fun onlinePlaylistCacheDao(): OnlinePlaylistCacheDao
    abstract fun downloadedTrackDao(): DownloadedTrackDao
    abstract fun artistArtworkDao(): ArtistArtworkDao
    abstract fun lyricsCacheDao(): LyricsCacheDao

    companion object {
        private const val TAG = "FritoDatabase"
        private const val DB_NAME = "frito_music.db"
        private const val MIGRATION_PREFS = "frito_room_migration"
        private const val KEY_MIGRATED_V1 = "migrated_legacy_prefs_v1"

        @Volatile
        private var INSTANCE: FritoDatabase? = null

        private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun getInstance(context: Context): FritoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FritoDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { db ->
                        INSTANCE = db
                        initScope.launch {
                            migrateLegacyPrefsIfNeeded(context.applicationContext, db)
                        }
                    }
            }
        }

        private suspend fun migrateLegacyPrefsIfNeeded(context: Context, db: FritoDatabase) {
            val migPrefs = context.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE)
            if (migPrefs.getBoolean(KEY_MIGRATED_V1, false)) return

            try {
                // 1. Migrar playlists locales desde SharedPreferences("frito_playlists")
                val localSp = context.getSharedPreferences("frito_playlists", Context.MODE_PRIVATE)
                val localJson = localSp.getString("playlists_data", null)
                if (!localJson.isNullOrBlank()) {
                    val arr = JSONArray(localJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name", "Playlist")
                        val pathsArr = obj.optJSONArray("audioPaths") ?: JSONArray()
                        val paths = buildList {
                            for (j in 0 until pathsArr.length()) {
                                val p = pathsArr.optString(j)
                                if (p.isNotBlank()) add(p)
                            }
                        }
                        db.localPlaylistDao().replacePlaylistWithTracks(
                            LocalPlaylistEntity(id = id, name = name, createdAt = System.currentTimeMillis() + i),
                            paths
                        )
                    }
                }

                // 2. Migrar playlists migradas desde SharedPreferences("frito_migrated_playlists_prefs")
                val onlineSp = context.getSharedPreferences("frito_migrated_playlists_prefs", Context.MODE_PRIVATE)
                val onlineJson = onlineSp.getString("saved_migrated_playlists", null)
                if (!onlineJson.isNullOrBlank()) {
                    val arr = JSONArray(onlineJson)
                    val entities = mutableListOf<OnlinePlaylistCacheEntity>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        entities.add(
                            OnlinePlaylistCacheEntity(
                                id = id.removePrefix("VL"),
                                title = obj.optString("title", "Lista"),
                                authorName = obj.optString("author", "Tú"),
                                songCountText = obj.optString("songCount").takeIf { it.isNotBlank() },
                                thumbnail = obj.optString("thumbnail").takeIf { it.isNotBlank() },
                                isEditable = true,
                                isMigrated = true,
                                updatedAt = System.currentTimeMillis() - i
                            )
                        )
                    }
                    if (entities.isNotEmpty()) {
                        db.onlinePlaylistCacheDao().upsertPlaylists(entities)
                    }
                }

                migPrefs.edit().putBoolean(KEY_MIGRATED_V1, true).apply()
                Log.i(TAG, "Migración inicial de playlists de SharedPreferences -> Room completada")
            } catch (e: Exception) {
                Log.w(TAG, "Aviso durante migración a Room: ${e.message}")
            }
        }
    }
}
