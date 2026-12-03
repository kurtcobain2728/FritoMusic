package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.music.innertube.models.ArtistItem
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
 * Gestor local para almacenar y consultar artistas favoritos del usuario.
 * Utiliza SharedPreferences y JSON nativo (org.json) para persistencia rápida y ligera.
 */
object FavoriteArtistsManager {
    private const val PREFS_NAME = "frito_favorite_artists"
    private const val KEY_ARTISTS = "saved_favorite_artists"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()

    private val _favoriteArtists = MutableStateFlow<List<ArtistItem>>(emptyList())
    val favoriteArtists: StateFlow<List<ArtistItem>> = _favoriteArtists.asStateFlow()

    private fun currentKey(): String = "${KEY_ARTISTS}_${YouTubeLoginManager.getActiveAccountStorageKey()}"

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadFavorites()
    }

    fun reloadForActiveAccount() {
        if (prefs == null) return
        loadFavorites()
    }

    fun clearForAccountKey(accountKey: String) {
        prefs?.edit()?.remove("${KEY_ARTISTS}_$accountKey")?.apply()
    }

    private fun loadFavorites() {
        val sp = prefs ?: return
        val scopedKey = currentKey()
        var jsonStr = sp.getString(scopedKey, null)
        if (jsonStr == null && !sp.getBoolean("legacy_migrated_v2", false)) {
            val legacy = sp.getString(KEY_ARTISTS, null)
            if (!legacy.isNullOrBlank()) {
                sp.edit().putString(scopedKey, legacy).putBoolean("legacy_migrated_v2", true).apply()
                jsonStr = legacy
            }
        }
        if (jsonStr.isNullOrBlank()) {
            synchronized(lock) { _favoriteArtists.value = emptyList() }
            return
        }
        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<ArtistItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.optString("id")
                val title = obj.optString("title")
                val thumbnail = obj.optString("thumbnail", "").takeIf { it.isNotBlank() && it != "null" }
                if (id.isNotBlank()) {
                    list.add(
                        ArtistItem(
                            id = id,
                            title = title,
                            thumbnail = thumbnail,
                            shuffleEndpoint = null,
                            radioEndpoint = null
                        )
                    )
                }
            }
            synchronized(lock) {
                _favoriteArtists.value = list
            }
        } catch (e: Exception) {
            e.printStackTrace()
            synchronized(lock) { _favoriteArtists.value = emptyList() }
        }
    }

    private fun saveFavorites(snapshot: List<ArtistItem>) {
        val sp = prefs ?: return
        val targetKey = currentKey()
        saveScope.launch {
            try {
                val jsonArray = JSONArray()
                snapshot.forEach { artist ->
                    val obj = JSONObject()
                    obj.put("id", artist.id)
                    obj.put("title", artist.title)
                    artist.thumbnail?.let { obj.put("thumbnail", it) }
                    jsonArray.put(obj)
                }
                sp.edit().putString(targetKey, jsonArray.toString()).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun isFavorite(artistId: String): Boolean {
        if (artistId.isBlank()) return false
        return _favoriteArtists.value.any { it.id == artistId }
    }

    fun toggleFavorite(artist: ArtistItem) {
        if (artist.id.isBlank()) return
        val snapshot = synchronized(lock) {
            val current = _favoriteArtists.value.toMutableList()
            val index = current.indexOfFirst { it.id == artist.id }
            if (index >= 0) {
                current.removeAt(index)
            } else {
                current.add(0, artist)
            }
            val next = current.toList()
            _favoriteArtists.value = next
            next
        }
        saveFavorites(snapshot)
    }

    fun removeFavorite(artistId: String) {
        if (artistId.isBlank()) return
        val snapshot = synchronized(lock) {
            val current = _favoriteArtists.value.toMutableList()
            if (current.removeAll { it.id == artistId }) {
                val next = current.toList()
                _favoriteArtists.value = next
                next
            } else null
        }
        if (snapshot != null) {
            saveFavorites(snapshot)
        }
    }
}
