package com.frito.music.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.local.LocalPlaylistEntity
import com.frito.music.data.preferences.AppBehaviorPreferences
import com.frito.music.data.preferences.VideoCanvasMode
import com.frito.music.data.preferences.VideoCanvasQuality
import com.frito.music.ui.theme.FritoThemeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Respaldo y restauración local (.json) de playlists de Room, favoritos locales,
 * tema personalizado y preferencias de FritoMusic.
 */
object BackupManager {

    suspend fun exportBackupAndShare(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val db = FritoDatabase.getInstance(context)
            val playlists = db.localPlaylistDao().getAllPlaylists()
            val playlistsArr = JSONArray()
            for (pl in playlists) {
                val paths = db.localPlaylistDao().getTrackPaths(pl.id)
                playlistsArr.put(
                    JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name)
                        put("createdAt", pl.createdAt)
                        put("tracks", JSONArray(paths))
                    }
                )
            }

            val favSp = context.applicationContext.getSharedPreferences("frito_favorites", Context.MODE_PRIVATE)
            val favorites = favSp.getStringSet("favorite_paths", emptySet()).orEmpty()

            val root = JSONObject().apply {
                put("backupVersion", 1)
                put("exportedAt", System.currentTimeMillis())
                put("localPlaylists", playlistsArr)
                put("favorites", JSONArray(favorites.toList()))
                put("customThemeJson", FritoThemeEngine.exportToJson(FritoThemeEngine.activeSpec.value))
                put("autoplayEnabled", AppBehaviorPreferences.isAutoplayEnabled(context))
                put("autoResumeStream", AppBehaviorPreferences.isAutoResumeStreamOnReconnect(context))
                put("preloadFullWifi", AppBehaviorPreferences.isPreloadFullTrackOnWifi(context))
                put("videoCanvasMode", AppBehaviorPreferences.getVideoCanvasMode(context).key)
                put("videoCanvasQuality", AppBehaviorPreferences.getVideoCanvasQuality(context).key)
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val dir = File(context.cacheDir, "backups").apply { mkdirs() }
            val outFile = File(dir, "FritoMusic-Backup-$stamp.json")
            outFile.writeText(root.toString(2))

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Respaldo FritoMusic ($stamp)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Guardar / Compartir respaldo FritoMusic").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun importBackupFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: throw IllegalArgumentException("No se pudo leer el archivo de respaldo")
            val root = JSONObject(raw)
            val db = FritoDatabase.getInstance(context)

            var restoredPlaylists = 0
            val plArr = root.optJSONArray("localPlaylists")
            if (plArr != null) {
                for (i in 0 until plArr.length()) {
                    val obj = plArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name", "Playlist")
                    val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    val tracksArr = obj.optJSONArray("tracks") ?: JSONArray()
                    val paths = buildList {
                        for (j in 0 until tracksArr.length()) {
                            val p = tracksArr.optString(j)
                            if (p.isNotBlank()) add(p)
                        }
                    }
                    db.localPlaylistDao().replacePlaylistWithTracks(
                        LocalPlaylistEntity(id = id, name = name, createdAt = createdAt),
                        paths
                    )
                    restoredPlaylists++
                }
            }

            var restoredFavs = 0
            val favArr = root.optJSONArray("favorites")
            if (favArr != null) {
                val favSp = context.applicationContext.getSharedPreferences("frito_favorites", Context.MODE_PRIVATE)
                val merged = favSp.getStringSet("favorite_paths", emptySet()).orEmpty().toMutableSet()
                for (i in 0 until favArr.length()) {
                    val p = favArr.optString(i)
                    if (p.isNotBlank()) {
                        merged.add(p)
                        restoredFavs++
                    }
                }
                favSp.edit().putStringSet("favorite_paths", merged).apply()
            }

            val themeJson = root.optString("customThemeJson")
            if (themeJson.isNotBlank()) {
                FritoThemeEngine.importFromJson(themeJson).onSuccess { spec ->
                    if (spec.enabled) FritoThemeEngine.applySpec(context, spec)
                }
            }

            if (root.has("autoplayEnabled")) {
                AppBehaviorPreferences.setAutoplayEnabled(context, root.optBoolean("autoplayEnabled", true))
            }
            if (root.has("autoResumeStream")) {
                AppBehaviorPreferences.setAutoResumeStreamOnReconnect(context, root.optBoolean("autoResumeStream", false))
            }
            if (root.has("preloadFullWifi")) {
                AppBehaviorPreferences.setPreloadFullTrackOnWifi(context, root.optBoolean("preloadFullWifi", true))
            }
            root.optString("videoCanvasMode").takeIf { it.isNotBlank() }?.let {
                AppBehaviorPreferences.setVideoCanvasMode(context, VideoCanvasMode.fromKey(it))
            }
            root.optString("videoCanvasQuality").takeIf { it.isNotBlank() }?.let {
                AppBehaviorPreferences.setVideoCanvasQuality(context, VideoCanvasQuality.fromKey(it))
            }

            "Respaldo restaurado: $restoredPlaylists playlist(s) y $restoredFavs favorito(s)"
        }
    }
}
