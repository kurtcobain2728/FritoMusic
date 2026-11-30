package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FavoritesRepository(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("frito_favorites", Context.MODE_PRIVATE)
    private val lock = Any()

    // Maintain a stateflow of favorite paths
    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    init {
        _favorites.value = prefs.getStringSet("favorite_paths", emptySet())?.toSet() ?: emptySet()
    }

    fun toggleFavorite(path: String) {
        if (path.isBlank()) return
        val immutable = synchronized(lock) {
            val current = _favorites.value.toMutableSet()
            if (current.contains(path)) {
                current.remove(path)
            } else {
                current.add(path)
            }
            val copy = current.toSet()
            _favorites.value = copy
            copy
        }
        prefs.edit().putStringSet("favorite_paths", HashSet(immutable)).apply()
    }

    fun isFavorite(path: String): Boolean {
        return _favorites.value.contains(path)
    }
}
