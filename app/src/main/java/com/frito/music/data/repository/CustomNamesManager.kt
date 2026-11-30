package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Gestor para persistir títulos de canciones y nombres de carpetas personalizados por el usuario.
 * Garantiza que los nombres renombrados no se pierdan ni se sobreescriban con los tags ID3 del audio.
 */
object CustomNamesManager {
    private const val PREFS_NAME = "frito_custom_names"
    private const val KEY_AUDIO_TITLES = "custom_audio_titles"
    private const val KEY_AUDIO_ARTISTS = "custom_audio_artists"
    private const val KEY_AUDIO_ALBUMS = "custom_audio_albums"
    private const val KEY_FOLDER_NAMES = "custom_folder_names"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val audioTitlesMap = ConcurrentHashMap<String, String>()
    private val audioArtistsMap = ConcurrentHashMap<String, String>()
    private val audioAlbumsMap = ConcurrentHashMap<String, String>()
    private val folderNamesMap = ConcurrentHashMap<String, String>()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        load()
    }

    private fun loadMap(prefs: SharedPreferences, key: String, targetMap: ConcurrentHashMap<String, String>) {
        targetMap.clear()
        val jsonStr = prefs.getString(key, null)
        if (!jsonStr.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(jsonStr)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    targetMap[k] = json.getString(k)
                }
            }
        }
    }

    private fun load() {
        val p = prefs ?: return
        loadMap(p, KEY_AUDIO_TITLES, audioTitlesMap)
        loadMap(p, KEY_AUDIO_ARTISTS, audioArtistsMap)
        loadMap(p, KEY_AUDIO_ALBUMS, audioAlbumsMap)
        loadMap(p, KEY_FOLDER_NAMES, folderNamesMap)
    }

    private fun save() {
        val p = prefs ?: return
        val titlesSnapshot = HashMap(audioTitlesMap)
        val artistsSnapshot = HashMap(audioArtistsMap)
        val albumsSnapshot = HashMap(audioAlbumsMap)
        val foldersSnapshot = HashMap(folderNamesMap)
        _version.update { it + 1 }

        saveScope.launch {
            runCatching {
                fun mapToJson(map: Map<String, String>): String {
                    val obj = JSONObject()
                    map.forEach { (k, v) -> obj.put(k, v) }
                    return obj.toString()
                }

                p.edit()
                    .putString(KEY_AUDIO_TITLES, mapToJson(titlesSnapshot))
                    .putString(KEY_AUDIO_ARTISTS, mapToJson(artistsSnapshot))
                    .putString(KEY_AUDIO_ALBUMS, mapToJson(albumsSnapshot))
                    .putString(KEY_FOLDER_NAMES, mapToJson(foldersSnapshot))
                    .apply()
            }
        }
    }

    fun setCustomAudioTitle(oldPath: String, newPath: String, newTitle: String) {
        migrateAudioPath(oldPath, newPath, newTitle)
    }

    fun migrateAudioPath(oldPath: String, newPath: String, newTitle: String) {
        if (oldPath != newPath) {
            audioTitlesMap.remove(oldPath)
            audioArtistsMap.remove(oldPath)?.let { audioArtistsMap[newPath] = it }
            audioAlbumsMap.remove(oldPath)?.let { audioAlbumsMap[newPath] = it }
        }
        audioTitlesMap[newPath] = newTitle
        save()
    }

    fun setCustomAudioMetadata(path: String, title: String?, artist: String?, album: String?) {
        if (path.isBlank()) return
        if (!title.isNullOrBlank()) audioTitlesMap[path] = title.trim()
        if (!artist.isNullOrBlank()) audioArtistsMap[path] = artist.trim()
        if (!album.isNullOrBlank()) audioAlbumsMap[path] = album.trim()
        save()
    }

    fun getCustomAudioTitle(path: String): String? = audioTitlesMap[path]
    fun getCustomAudioArtist(path: String): String? = audioArtistsMap[path]
    fun getCustomAudioAlbum(path: String): String? = audioAlbumsMap[path]

    fun setCustomFolderName(oldPath: String, newPath: String, newName: String) {
        if (oldPath != newPath) {
            folderNamesMap.remove(oldPath)
        }
        folderNamesMap[newPath] = newName
        save()
    }

    fun getCustomFolderName(path: String): String? = folderNamesMap[path]
}
