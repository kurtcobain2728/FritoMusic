package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.music.innertube.models.Album
import com.music.innertube.models.Artist
import com.music.innertube.models.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gestor local para almacenar el historial de reproducción de Stream (para "Vuelve a escuchar")
 * de manera instantánea y persistente, garantizando actualización inmediata al reproducir.
 */
object StreamHistoryManager {
    private const val PREFS_NAME = "frito_stream_history"
    private const val KEY_HISTORY = "recent_stream_songs"
    private const val MAX_HISTORY_ITEMS = 30

    @Volatile
    private var prefs: SharedPreferences? = null
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()

    private val _recentSongs = MutableStateFlow<List<SongItem>>(emptyList())
    val recentSongs: StateFlow<List<SongItem>> = _recentSongs.asStateFlow()

    private fun currentKey(): String = "${KEY_HISTORY}_${YouTubeLoginManager.getActiveAccountStorageKey()}"

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadHistory()
    }

    /**
     * Recarga el historial aislado de la cuenta actualmente activa (sin mezclar con otras cuentas).
     */
    fun reloadForActiveAccount() {
        if (prefs == null) return
        loadHistory()
    }

    fun clearForAccountKey(accountKey: String) {
        prefs?.edit()?.remove("${KEY_HISTORY}_$accountKey")?.apply()
    }

    private fun loadHistory() {
        val sp = prefs ?: return
        val scopedKey = currentKey()
        var jsonStr = sp.getString(scopedKey, null)
        // Migración única para el usuario que ya tenía historial antes de multi-cuenta
        if (jsonStr == null && !sp.getBoolean("legacy_migrated_v2", false)) {
            val legacy = sp.getString(KEY_HISTORY, null)
            if (!legacy.isNullOrBlank()) {
                sp.edit().putString(scopedKey, legacy).putBoolean("legacy_migrated_v2", true).apply()
                jsonStr = legacy
            }
        }
        if (jsonStr.isNullOrBlank()) {
            synchronized(lock) { _recentSongs.value = emptyList() }
            return
        }
        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<SongItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.optString("id")
                val title = obj.optString("title")
                val thumbnail = obj.optString("thumbnail", "")
                val duration = obj.optInt("duration", 0)
                val artistName = obj.optString("artist", "")
                val artistId = obj.optString("artistId", "").takeIf { it.isNotBlank() }
                val albumName = obj.optString("album", "").takeIf { it.isNotBlank() }
                val albumId = obj.optString("albumId", "").takeIf { it.isNotBlank() }

                if (id.isNotBlank() && title.isNotBlank()) {
                    list.add(
                        SongItem(
                            id = id,
                            title = title,
                            artists = listOf(Artist(name = artistName, id = artistId)),
                            album = albumName?.let { Album(name = it, id = albumId ?: "") },
                            duration = duration,
                            thumbnail = thumbnail,
                            endpoint = null
                        )
                    )
                }
            }
            synchronized(lock) {
                _recentSongs.value = list
            }
        } catch (e: Exception) {
            e.printStackTrace()
            synchronized(lock) { _recentSongs.value = emptyList() }
        }
    }

    private fun saveHistory(snapshot: List<SongItem>) {
        val sp = prefs ?: return
        val targetKey = currentKey()
        saveScope.launch {
            try {
                val jsonArray = JSONArray()
                snapshot.take(MAX_HISTORY_ITEMS).forEach { song ->
                    val obj = JSONObject()
                    obj.put("id", song.id)
                    obj.put("title", song.title)
                    obj.put("thumbnail", song.thumbnail)
                    obj.put("duration", song.duration ?: 0)
                    val firstArtist = song.artists.firstOrNull()
                    obj.put("artist", firstArtist?.name.orEmpty())
                    obj.put("artistId", firstArtist?.id.orEmpty())
                    obj.put("album", song.album?.name.orEmpty())
                    obj.put("albumId", song.album?.id.orEmpty())
                    jsonArray.put(obj)
                }
                sp.edit().putString(targetKey, jsonArray.toString()).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun recordSong(song: SongItem) {
        if (song.id.isBlank()) return
        val snapshot = synchronized(lock) {
            val current = _recentSongs.value.toMutableList()
            current.removeAll { it.id == song.id }
            current.add(0, song)
            val next = if (current.size > MAX_HISTORY_ITEMS) {
                current.take(MAX_HISTORY_ITEMS)
            } else {
                current.toList()
            }
            _recentSongs.value = next
            next
        }
        saveHistory(snapshot)
    }
}
