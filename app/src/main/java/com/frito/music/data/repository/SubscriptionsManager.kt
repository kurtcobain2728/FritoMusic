package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.frito.music.data.network.yt.YouTubeRepository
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
 * Gestor local y de sincronización para artistas/canales a los que el usuario se ha suscrito.
 * Persiste localmente en SharedPreferences (funciona 100% sin necesidad de cuenta de Google)
 * y sincroniza en segundo plano con YouTube Music si el usuario ha iniciado sesión.
 */
object SubscriptionsManager {
    private const val PREFS_NAME = "frito_subscriptions"
    private const val KEY_SUBSCRIPTIONS = "saved_subscriptions"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val stateLock = Any()

    private val _subscribedArtists = MutableStateFlow<List<ArtistItem>>(emptyList())
    val subscribedArtists: StateFlow<List<ArtistItem>> = _subscribedArtists.asStateFlow()

    private val _subscribedChannelIds = MutableStateFlow<Set<String>>(emptySet())
    val subscribedChannelIds: StateFlow<Set<String>> = _subscribedChannelIds.asStateFlow()

    private fun currentKey(): String = "${KEY_SUBSCRIPTIONS}_${YouTubeLoginManager.getActiveAccountStorageKey()}"

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadSubscriptions()
        if (YouTubeLoginManager.isLoggedIn.value) {
            scope.launch {
                syncWithYouTube()
            }
        }
    }

    fun reloadForActiveAccount() {
        if (prefs == null) return
        loadSubscriptions()
        if (YouTubeLoginManager.isLoggedIn.value) {
            scope.launch {
                syncWithYouTube()
            }
        }
    }

    fun clearForAccountKey(accountKey: String) {
        prefs?.edit()?.remove("${KEY_SUBSCRIPTIONS}_$accountKey")?.apply()
    }

    private fun loadSubscriptions() {
        val sp = prefs ?: return
        val scopedKey = currentKey()
        var jsonStr = sp.getString(scopedKey, null)
        if (jsonStr == null && !sp.getBoolean("legacy_migrated_v2", false)) {
            val legacy = sp.getString(KEY_SUBSCRIPTIONS, null)
            if (!legacy.isNullOrBlank()) {
                sp.edit().putString(scopedKey, legacy).putBoolean("legacy_migrated_v2", true).apply()
                jsonStr = legacy
            }
        }
        if (jsonStr.isNullOrBlank()) {
            synchronized(stateLock) {
                _subscribedArtists.value = emptyList()
                _subscribedChannelIds.value = emptySet()
            }
            return
        }
        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<ArtistItem>()
            val ids = mutableSetOf<String>()

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.optString("id")
                val title = obj.optString("title")
                val thumbnail = obj.optString("thumbnail", "").takeIf { it.isNotBlank() && it != "null" }
                val channelId = obj.optString("channelId", "").takeIf { it.isNotBlank() && it != "null" }

                if (id.isNotBlank() || !channelId.isNullOrBlank()) {
                    val finalId = if (id.isNotBlank()) id else channelId!!
                    val artist = ArtistItem(
                        id = finalId,
                        title = title,
                        thumbnail = thumbnail,
                        channelId = channelId ?: finalId,
                        shuffleEndpoint = null,
                        radioEndpoint = null
                    )
                    list.add(artist)
                    ids.add(finalId)
                    if (!channelId.isNullOrBlank()) {
                        ids.add(channelId)
                    }
                }
            }
            synchronized(stateLock) {
                _subscribedArtists.value = list
                _subscribedChannelIds.value = ids
            }
        } catch (e: Exception) {
            e.printStackTrace()
            synchronized(stateLock) {
                _subscribedArtists.value = emptyList()
                _subscribedChannelIds.value = emptySet()
            }
        }
    }

    private fun saveSubscriptions(snapshot: List<ArtistItem>) {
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
                    artist.channelId?.let { obj.put("channelId", it) }
                    jsonArray.put(obj)
                }
                sp.edit().putString(targetKey, jsonArray.toString()).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun buildIdsSet(list: List<ArtistItem>): Set<String> {
        val ids = mutableSetOf<String>()
        list.forEach { artist ->
            if (artist.id.isNotBlank()) ids.add(artist.id)
            if (!artist.channelId.isNullOrBlank()) ids.add(artist.channelId!!)
        }
        return ids
    }

    fun isSubscribed(artistId: String?, channelId: String? = null): Boolean {
        val ids = _subscribedChannelIds.value
        if (!artistId.isNullOrBlank() && ids.contains(artistId)) return true
        if (!channelId.isNullOrBlank() && ids.contains(channelId)) return true
        return false
    }

    fun toggleSubscription(artist: ArtistItem): Boolean {
        if (artist.id.isBlank() && artist.channelId.isNullOrBlank()) return false

        val isNowSubscribed: Boolean
        val snapshot: List<ArtistItem>
        synchronized(stateLock) {
            val current = _subscribedArtists.value.toMutableList()
            val targetId = artist.id
            val targetChannelId = artist.channelId

            val existingIndex = current.indexOfFirst { local ->
                (targetId.isNotBlank() && (local.id == targetId || local.channelId == targetId)) ||
                    (!targetChannelId.isNullOrBlank() && (local.id == targetChannelId || local.channelId == targetChannelId))
            }

            isNowSubscribed = if (existingIndex >= 0) {
                current.removeAt(existingIndex)
                false
            } else {
                val toAdd = if (artist.channelId.isNullOrBlank()) {
                    artist.copy(channelId = artist.id)
                } else {
                    artist
                }
                current.add(0, toAdd)
                true
            }

            snapshot = current.toList()
            _subscribedArtists.value = snapshot
            _subscribedChannelIds.value = buildIdsSet(snapshot)
        }
        saveSubscriptions(snapshot)

        if (YouTubeLoginManager.isLoggedIn.value) {
            scope.launch {
                try {
                    val rawTarget = artist.channelId?.takeIf { it.isNotBlank() } ?: artist.id
                    val validChannelId = if (rawTarget.startsWith("UC")) {
                        rawTarget
                    } else {
                        val resolved = runCatching {
                            com.music.innertube.YouTube.artist(artist.id).getOrNull()?.artist?.channelId
                        }.getOrNull()?.takeIf { it.startsWith("UC") }
                        resolved ?: rawTarget
                    }

                    if (validChannelId.isNotBlank()) {
                        if (isNowSubscribed) {
                            YouTubeRepository.subscribeChannel(validChannelId)
                            android.util.Log.d("SubscriptionsManager", "Suscrito exitosamente a canal $validChannelId")
                        } else {
                            YouTubeRepository.unsubscribeChannel(validChannelId)
                            android.util.Log.d("SubscriptionsManager", "Desuscrito exitosamente de canal $validChannelId")
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.w("SubscriptionsManager", "Aviso en sync de suscripción: ${e.message}")
                }
            }
        }

        return isNowSubscribed
    }

    fun removeSubscription(artistId: String) {
        if (artistId.isBlank()) return
        var storedChannelId: String? = null
        val snapshot: List<ArtistItem>?
        synchronized(stateLock) {
            val current = _subscribedArtists.value.toMutableList()
            val match = current.firstOrNull { local ->
                local.id == artistId || local.channelId == artistId
            }
            storedChannelId = match?.channelId?.takeIf { it.isNotBlank() }
            val removed = current.removeAll { local ->
                local.id == artistId || local.channelId == artistId
            }
            snapshot = if (removed) {
                val next = current.toList()
                _subscribedArtists.value = next
                _subscribedChannelIds.value = buildIdsSet(next)
                next
            } else null
        }
        if (snapshot != null) {
            saveSubscriptions(snapshot)

            if (YouTubeLoginManager.isLoggedIn.value) {
                scope.launch {
                    try {
                        val candidateId = storedChannelId ?: artistId
                        val validChannelId = if (candidateId.startsWith("UC")) {
                            candidateId
                        } else {
                            runCatching {
                                com.music.innertube.YouTube.artist(artistId).getOrNull()?.artist?.channelId
                            }.getOrNull()?.takeIf { it.startsWith("UC") } ?: candidateId
                        }
                        YouTubeRepository.unsubscribeChannel(validChannelId)
                    } catch (e: Exception) {
                        android.util.Log.w("SubscriptionsManager", "Error desuscribiendo artista $artistId: ${e.message}")
                    }
                }
            }
        }
    }

    suspend fun syncWithYouTube() {
        if (!YouTubeLoginManager.isLoggedIn.value) return
        try {
            val result = YouTubeRepository.getSubscribedArtists()
            result.onSuccess { remoteArtists ->
                android.util.Log.d("SubscriptionsManager", "Sincronizados ${remoteArtists.size} artistas remotos desde YouTube")
                if (remoteArtists.isNotEmpty()) {
                    val snapshotToSave: List<ArtistItem>? = synchronized(stateLock) {
                        val current = _subscribedArtists.value.toMutableList()
                        var changed = false
                        remoteArtists.forEach { remote ->
                            val exists = current.any { local ->
                                local.id == remote.id ||
                                    (!local.channelId.isNullOrBlank() && local.channelId == remote.channelId) ||
                                    (!local.channelId.isNullOrBlank() && local.channelId == remote.id) ||
                                    (!remote.channelId.isNullOrBlank() && local.id == remote.channelId)
                            }
                            if (!exists) {
                                current.add(remote)
                                changed = true
                            }
                        }
                        if (changed) {
                            val next = current.toList()
                            _subscribedArtists.value = next
                            _subscribedChannelIds.value = buildIdsSet(next)
                            next
                        } else null
                    }
                    if (snapshotToSave != null) {
                        saveSubscriptions(snapshotToSave)
                    }
                }
            }.onFailure {
                android.util.Log.w("SubscriptionsManager", "Error al sincronizar artistas remotos: ${it.message}")
            }
        } catch (e: Exception) {
            android.util.Log.w("SubscriptionsManager", "Excepción al sincronizar artistas: ${e.message}")
        }
    }
}
