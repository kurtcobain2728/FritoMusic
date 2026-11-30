package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class HiddenItem(
    val path: String,
    val name: String,
    val isFolder: Boolean,
    val realPath: String = "",
    val dateHidden: Long = System.currentTimeMillis()
)

/**
 * Gestor local para ocultar y restaurar carpetas y canciones en la pantalla de Inicio.
 * Utiliza SharedPreferences y JSON nativo para persistencia liviana y confiable.
 */
object HiddenItemsManager {
    private const val PREFS_NAME = "frito_hidden_items"
    private const val KEY_ITEMS = "saved_hidden_items"
    private val EMULATED_USER_REGEX = Regex("""^/storage/emulated/\d+""")
    private val SD_ROOT_PREFIX_REGEX = Regex("""^/storage/([^/]+)""")

    @Volatile
    private var prefs: SharedPreferences? = null
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _hiddenItems = MutableStateFlow<List<HiddenItem>>(emptyList())
    val hiddenItems: StateFlow<List<HiddenItem>> = _hiddenItems.asStateFlow()

    private val hiddenFolderPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val hiddenAudioPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadHiddenItems()
    }

    private fun loadHiddenItems() {
        val jsonStr = prefs?.getString(KEY_ITEMS, null) ?: return
        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<HiddenItem>()
            hiddenFolderPaths.clear()
            hiddenAudioPaths.clear()

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val path = obj.optString("path")
                val name = obj.optString("name")
                val isFolder = obj.optBoolean("isFolder", false)
                val realPath = obj.optString("realPath", "")
                val dateHidden = obj.optLong("dateHidden", System.currentTimeMillis())

                if (path.isNotBlank()) {
                    val item = HiddenItem(
                        path = path,
                        name = name,
                        isFolder = isFolder,
                        realPath = realPath,
                        dateHidden = dateHidden
                    )
                    list.add(item)
                    if (isFolder) {
                        hiddenFolderPaths.add(path.trimEnd('/'))
                        if (realPath.isNotBlank()) hiddenFolderPaths.add(realPath.trimEnd('/'))
                    } else {
                        hiddenAudioPaths.add(path)
                        if (realPath.isNotBlank()) hiddenAudioPaths.add(realPath)
                    }
                }
            }
            _hiddenItems.value = list
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveHiddenItems(snapshot: List<HiddenItem>) {
        val sp = prefs ?: return
        saveScope.launch {
            try {
                val jsonArray = JSONArray()
                snapshot.forEach { item ->
                    val obj = JSONObject().apply {
                        put("path", item.path)
                        put("name", item.name)
                        put("isFolder", item.isFolder)
                        put("realPath", item.realPath)
                        put("dateHidden", item.dateHidden)
                    }
                    jsonArray.put(obj)
                }
                sp.edit().putString(KEY_ITEMS, jsonArray.toString()).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    internal fun toRelativeDisplayPath(absolutePath: String): String {
        return when {
            absolutePath.startsWith("/storage/emulated/") ->
                absolutePath.replaceFirst(EMULATED_USER_REGEX, "")
            absolutePath.startsWith("/storage/") ->
                absolutePath.replaceFirst(SD_ROOT_PREFIX_REGEX, "/Tarjeta SD")
            else -> absolutePath
        }
    }

    internal fun matchesFolderBoundary(candidatePath: String, hiddenFolderPath: String): Boolean {
        val cleanHidden = hiddenFolderPath.trimEnd('/')
        if (cleanHidden.isBlank()) return false
        return candidatePath == cleanHidden || candidatePath.startsWith("$cleanHidden/")
    }

    fun isFolderHidden(path: String, realPath: String = ""): Boolean {
        if (path.isBlank() && realPath.isBlank()) return false
        val cleanPath = path.trimEnd('/')
        val cleanReal = realPath.trimEnd('/')
        if ((cleanPath.isNotBlank() && hiddenFolderPaths.contains(cleanPath)) ||
            (cleanReal.isNotBlank() && hiddenFolderPaths.contains(cleanReal))
        ) {
            return true
        }
        return hiddenFolderPaths.any { hiddenPath ->
            (cleanPath.isNotBlank() && matchesFolderBoundary(cleanPath, hiddenPath)) ||
                (cleanReal.isNotBlank() && matchesFolderBoundary(cleanReal, hiddenPath))
        }
    }

    fun isAudioHidden(path: String): Boolean {
        if (path.isBlank()) return false
        if (hiddenAudioPaths.contains(path)) return true
        val relativePath = toRelativeDisplayPath(path)
        return hiddenFolderPaths.any { folderPath ->
            matchesFolderBoundary(path, folderPath) ||
                (relativePath != path && matchesFolderBoundary(relativePath, folderPath))
        }
    }

    @Synchronized
    fun hideFolder(path: String, name: String, realPath: String = "") {
        if (path.isBlank() && realPath.isBlank()) return
        val current = _hiddenItems.value.toMutableList()
        val key = path.ifBlank { realPath }
        if (current.none { it.path == key }) {
            current.add(0, HiddenItem(path = key, name = name, isFolder = true, realPath = realPath))
            hiddenFolderPaths.add(key.trimEnd('/'))
            if (realPath.isNotBlank()) hiddenFolderPaths.add(realPath.trimEnd('/'))
            _hiddenItems.value = current
            saveHiddenItems(current)
        }
    }

    @Synchronized
    fun hideAudio(path: String, name: String) {
        if (path.isBlank()) return
        val current = _hiddenItems.value.toMutableList()
        if (current.none { it.path == path }) {
            current.add(0, HiddenItem(path = path, name = name, isFolder = false))
            hiddenAudioPaths.add(path)
            _hiddenItems.value = current
            saveHiddenItems(current)
        }
    }

    @Synchronized
    fun hideMultiple(
        folders: List<Triple<String, String, String>>, // (path, name, realPath)
        audios: List<Pair<String, String>>             // (path, name)
    ) {
        val current = _hiddenItems.value.toMutableList()
        var changed = false
        folders.forEach { (path, name, realPath) ->
            val key = path.ifBlank { realPath }
            if (key.isNotBlank() && current.none { it.path == key }) {
                current.add(0, HiddenItem(path = key, name = name, isFolder = true, realPath = realPath))
                hiddenFolderPaths.add(key.trimEnd('/'))
                if (realPath.isNotBlank()) hiddenFolderPaths.add(realPath.trimEnd('/'))
                changed = true
            }
        }
        audios.forEach { (path, name) ->
            if (path.isNotBlank() && current.none { it.path == path }) {
                current.add(0, HiddenItem(path = path, name = name, isFolder = false))
                hiddenAudioPaths.add(path)
                changed = true
            }
        }
        if (changed) {
            _hiddenItems.value = current
            saveHiddenItems(current)
        }
    }

    @Synchronized
    fun unhideItem(path: String) {
        val current = _hiddenItems.value.toMutableList()
        val item = current.find { it.path == path }
        val removed = current.removeAll { it.path == path }
        if (removed) {
            hiddenFolderPaths.remove(path.trimEnd('/'))
            hiddenAudioPaths.remove(path)
            if (item != null && item.realPath.isNotBlank()) {
                hiddenFolderPaths.remove(item.realPath.trimEnd('/'))
                hiddenAudioPaths.remove(item.realPath)
            }
            _hiddenItems.value = current
            saveHiddenItems(current)
        }
    }

    @Synchronized
    fun unhideAll() {
        _hiddenItems.value = emptyList()
        hiddenFolderPaths.clear()
        hiddenAudioPaths.clear()
        val sp = prefs ?: return
        saveScope.launch {
            sp.edit().remove(KEY_ITEMS).apply()
        }
    }
}
