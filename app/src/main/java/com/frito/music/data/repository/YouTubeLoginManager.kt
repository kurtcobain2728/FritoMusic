package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.frito.music.data.preferences.SecurePrefsHelper
import com.music.innertube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class YouTubeAccountProfile(
    val id: String,
    val name: String,
    val email: String,
    val handle: String,
    val avatarUrl: String,
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String
)

object YouTubeLoginManager {
    private const val PREFS_NAME = "youtube_login"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_VISITOR_DATA = "visitor_data"
    private const val KEY_DATA_SYNC_ID = "data_sync_id"
    private const val KEY_ACCOUNT_NAME = "account_name"
    private const val KEY_ACCOUNT_EMAIL = "account_email"
    private const val KEY_ACCOUNT_HANDLE = "account_handle"
    private const val KEY_ACCOUNT_AVATAR = "account_avatar"
    private const val KEY_ACCOUNTS_VAULT = "saved_accounts_vault_v2"
    private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id_v2"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountsLock = Any()
    @Volatile
    private var fetchAccountJob: Job? = null

    private val _accountAvatar = MutableStateFlow("")
    val accountAvatar: StateFlow<String> = _accountAvatar.asStateFlow()

    private val _accountName = MutableStateFlow("")
    val accountName: StateFlow<String> = _accountName.asStateFlow()

    private val _accountEmail = MutableStateFlow("")
    val accountEmail: StateFlow<String> = _accountEmail.asStateFlow()

    private val _accountHandle = MutableStateFlow("")
    val accountHandle: StateFlow<String> = _accountHandle.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _savedAccounts = MutableStateFlow<List<YouTubeAccountProfile>>(emptyList())
    val savedAccounts: StateFlow<List<YouTubeAccountProfile>> = _savedAccounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext
        val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        val loadedVault = loadAccountsVault(sp)
        val storedActiveId = sp.getString(KEY_ACTIVE_ACCOUNT_ID, null)

        if (loadedVault.isNotEmpty()) {
            _savedAccounts.value = loadedVault
            val active = loadedVault.firstOrNull { it.id == storedActiveId } ?: loadedVault.first()
            applyActiveProfileToMemory(active)
            if (storedActiveId != active.id) {
                sp.edit().putString(KEY_ACTIVE_ACCOUNT_ID, active.id).apply()
            }
        } else {
            // Migración transparente desde sesión única previa (no desloguea a usuarios existentes)
            val legacyCookie = SecurePrefsHelper.getSecret(sp, KEY_COOKIE).orEmpty()
            val legacyVisitor = SecurePrefsHelper.getSecret(sp, KEY_VISITOR_DATA).orEmpty()
            val legacySync = SecurePrefsHelper.getSecret(sp, KEY_DATA_SYNC_ID).orEmpty()
            val legacyName = sp.getString(KEY_ACCOUNT_NAME, "").orEmpty()
            val legacyEmail = SecurePrefsHelper.getSecret(sp, KEY_ACCOUNT_EMAIL).orEmpty()
            val legacyHandle = sp.getString(KEY_ACCOUNT_HANDLE, "").orEmpty()
            val legacyAvatar = sp.getString(KEY_ACCOUNT_AVATAR, "").orEmpty()

            if (legacyCookie.isNotBlank()) {
                val migratedId = computeAccountId(legacyEmail, legacyHandle, legacySync, legacyCookie)
                val migrated = YouTubeAccountProfile(
                    id = migratedId,
                    name = legacyName,
                    email = legacyEmail,
                    handle = legacyHandle,
                    avatarUrl = legacyAvatar,
                    cookie = legacyCookie,
                    visitorData = legacyVisitor,
                    dataSyncId = legacySync
                )
                _savedAccounts.value = listOf(migrated)
                persistAccountsVault(sp, listOf(migrated), migratedId)
                applyActiveProfileToMemory(migrated)
            } else {
                _accountAvatar.value = ""
                _accountName.value = ""
                _accountEmail.value = ""
                _accountHandle.value = ""
                _activeAccountId.value = null
                _isLoggedIn.value = false
            }
        }
    }

    /**
     * Clave estable y segura para aislar el almacenamiento local (historial, suscripciones,
     * artistas favoritos, búsquedas) de la cuenta activa sin mezclar datos entre cuentas.
     */
    fun getActiveAccountStorageKey(): String {
        val activeId = _activeAccountId.value?.takeIf { it.isNotBlank() } ?: return "guest"
        return storageKeyForAccountId(activeId)
    }

    fun storageKeyForAccountId(accountId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(accountId.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val hex = digest.take(10).joinToString("") { "%02x".format(it) }
        return "acct_$hex"
    }

    private fun computeAccountId(email: String, handle: String, dataSyncId: String, cookie: String): String {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        if (cleanEmail.isNotBlank()) return "email:$cleanEmail"
        val cleanHandle = handle.trim().lowercase(Locale.ROOT)
        if (cleanHandle.isNotBlank()) return "handle:$cleanHandle"
        val cleanSync = dataSyncId.trim()
        if (cleanSync.isNotBlank()) return "sync:$cleanSync"
        val sapisid = Regex("SAPISID=([^;]+)").find(cookie)?.groupValues?.getOrNull(1).orEmpty()
        val seed = sapisid.ifBlank { cookie.take(96) }
        return "sess:${storageKeyForAccountId(seed)}"
    }

    private fun loadAccountsVault(sp: SharedPreferences): List<YouTubeAccountProfile> {
        val raw = SecurePrefsHelper.getSecret(sp, KEY_ACCOUNTS_VAULT) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<YouTubeAccountProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val cookie = obj.optString("cookie")
                if (id.isNotBlank() && cookie.isNotBlank()) {
                    list.add(
                        YouTubeAccountProfile(
                            id = id,
                            name = obj.optString("name", ""),
                            email = obj.optString("email", ""),
                            handle = obj.optString("handle", ""),
                            avatarUrl = obj.optString("avatarUrl", ""),
                            cookie = cookie,
                            visitorData = obj.optString("visitorData", ""),
                            dataSyncId = obj.optString("dataSyncId", "")
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun persistAccountsVault(
        sp: SharedPreferences,
        accounts: List<YouTubeAccountProfile>,
        activeId: String?
    ) {
        val arr = JSONArray()
        accounts.forEach { acc ->
            val obj = JSONObject().apply {
                put("id", acc.id)
                put("name", acc.name)
                put("email", acc.email)
                put("handle", acc.handle)
                put("avatarUrl", acc.avatarUrl)
                put("cookie", acc.cookie)
                put("visitorData", acc.visitorData)
                put("dataSyncId", acc.dataSyncId)
            }
            arr.put(obj)
        }
        SecurePrefsHelper.putSecret(sp, KEY_ACCOUNTS_VAULT, arr.toString())
        sp.edit().apply {
            if (activeId != null) putString(KEY_ACTIVE_ACCOUNT_ID, activeId)
            else remove(KEY_ACTIVE_ACCOUNT_ID)
            apply()
        }
    }

    private fun mirrorActiveToLegacyKeys(sp: SharedPreferences, profile: YouTubeAccountProfile?) {
        if (profile == null) {
            sp.edit().apply {
                remove(KEY_COOKIE)
                remove(KEY_VISITOR_DATA)
                remove(KEY_DATA_SYNC_ID)
                remove(KEY_ACCOUNT_NAME)
                remove(KEY_ACCOUNT_EMAIL)
                remove(KEY_ACCOUNT_HANDLE)
                remove(KEY_ACCOUNT_AVATAR)
                apply()
            }
        } else {
            SecurePrefsHelper.putSecret(sp, KEY_COOKIE, profile.cookie)
            SecurePrefsHelper.putSecret(sp, KEY_VISITOR_DATA, profile.visitorData)
            SecurePrefsHelper.putSecret(sp, KEY_DATA_SYNC_ID, profile.dataSyncId)
            SecurePrefsHelper.putSecret(sp, KEY_ACCOUNT_EMAIL, profile.email)
            sp.edit().apply {
                putString(KEY_ACCOUNT_NAME, profile.name)
                putString(KEY_ACCOUNT_HANDLE, profile.handle)
                putString(KEY_ACCOUNT_AVATAR, profile.avatarUrl)
                apply()
            }
        }
    }

    private fun applyActiveProfileToMemory(profile: YouTubeAccountProfile?) {
        _activeAccountId.value = profile?.id
        _accountName.value = profile?.name.orEmpty()
        _accountEmail.value = profile?.email.orEmpty()
        _accountHandle.value = profile?.handle.orEmpty()
        _accountAvatar.value = profile?.avatarUrl.orEmpty()
        _isLoggedIn.value = !profile?.cookie.isNullOrBlank()
    }

    private fun applyActiveProfileToInnerTube(profile: YouTubeAccountProfile?) {
        if (profile != null && profile.cookie.isNotBlank()) {
            YouTube.cookie = profile.cookie
            YouTube.visitorData = profile.visitorData.ifBlank { null }
            YouTube.dataSyncId = profile.dataSyncId.ifBlank { null }
        } else {
            YouTube.cookie = null
            YouTube.visitorData = null
            YouTube.dataSyncId = null
        }
    }

    private fun notifyPerAccountManagersReload() {
        StreamHistoryManager.reloadForActiveAccount()
        FavoriteArtistsManager.reloadForActiveAccount()
        SubscriptionsManager.reloadForActiveAccount()
    }

    fun isLoggedIn(): Boolean = _isLoggedIn.value

    fun getCookie(): String? {
        val active = _savedAccounts.value.firstOrNull { it.id == _activeAccountId.value }
        if (active != null && active.cookie.isNotBlank()) return active.cookie
        val sp = prefs ?: return null
        return SecurePrefsHelper.getSecret(sp, KEY_COOKIE)
    }

    fun getVisitorData(): String {
        val active = _savedAccounts.value.firstOrNull { it.id == _activeAccountId.value }
        if (active != null) return active.visitorData
        val sp = prefs ?: return ""
        return SecurePrefsHelper.getSecret(sp, KEY_VISITOR_DATA) ?: ""
    }

    fun getDataSyncId(): String {
        val active = _savedAccounts.value.firstOrNull { it.id == _activeAccountId.value }
        if (active != null) return active.dataSyncId
        val sp = prefs ?: return ""
        return SecurePrefsHelper.getSecret(sp, KEY_DATA_SYNC_ID) ?: ""
    }

    fun getAccountName(): String = _accountName.value
    fun getAccountEmail(): String = _accountEmail.value
    fun getAccountHandle(): String = _accountHandle.value
    fun getAccountAvatar(): String = _accountAvatar.value

    /**
     * Limpia únicamente las cookies del WebView para que Google pida iniciar sesión con
     * otra cuenta nueva, sin borrar ni cerrar ninguna de las cuentas ya guardadas en el vault.
     */
    fun prepareWebViewForNewAccount() {
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
    }

    /**
     * Registra o actualiza una cuenta en el vault encriptado y la activa de forma atómica,
     * aislando inmediatamente el historial, favoritos y suscripciones de esa cuenta.
     */
    fun upsertAndActivateAccount(
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        name: String = "",
        email: String = "",
        handle: String = "",
        avatarUrl: String = ""
    ) {
        val sp = prefs ?: return
        val newId = computeAccountId(email, handle, dataSyncId, cookie)
        val activatedProfile = synchronized(accountsLock) {
            val currentList = _savedAccounts.value.toMutableList()
            val existingIdx = currentList.indexOfFirst { existing ->
                existing.id == newId ||
                    (email.isNotBlank() && existing.email.equals(email, ignoreCase = true)) ||
                    (handle.isNotBlank() && existing.handle.equals(handle, ignoreCase = true))
            }
            val merged = if (existingIdx >= 0) {
                val old = currentList[existingIdx]
                old.copy(
                    id = newId,
                    name = name.ifBlank { old.name },
                    email = email.ifBlank { old.email },
                    handle = handle.ifBlank { old.handle },
                    avatarUrl = avatarUrl.ifBlank { old.avatarUrl },
                    cookie = cookie,
                    visitorData = visitorData.ifBlank { old.visitorData },
                    dataSyncId = dataSyncId.ifBlank { old.dataSyncId }
                ).also { currentList[existingIdx] = it }
            } else {
                YouTubeAccountProfile(
                    id = newId,
                    name = name,
                    email = email,
                    handle = handle,
                    avatarUrl = avatarUrl,
                    cookie = cookie,
                    visitorData = visitorData,
                    dataSyncId = dataSyncId
                ).also { currentList.add(0, it) }
            }
            val finalList = currentList.toList()
            _savedAccounts.value = finalList
            persistAccountsVault(sp, finalList, merged.id)
            mirrorActiveToLegacyKeys(sp, merged)
            applyActiveProfileToMemory(merged)
            merged
        }
        applyActiveProfileToInnerTube(activatedProfile)
        notifyPerAccountManagersReload()
    }

    /**
     * Cambia instantáneamente a otra cuenta guardada en el vault, recargando sus credenciales
     * en InnerTube y aislando por completo su historial, artistas favoritos y suscripciones.
     */
    fun switchAccount(targetAccountId: String): Boolean {
        val sp = prefs ?: return false
        fetchAccountJob?.cancel()
        fetchAccountJob = null

        val target = synchronized(accountsLock) {
            val found = _savedAccounts.value.firstOrNull { it.id == targetAccountId } ?: return false
            persistAccountsVault(sp, _savedAccounts.value, found.id)
            mirrorActiveToLegacyKeys(sp, found)
            applyActiveProfileToMemory(found)
            found
        }
        applyActiveProfileToInnerTube(target)
        notifyPerAccountManagersReload()
        fetchAccountInfo()
        return true
    }

    /**
     * Elimina una cuenta específica del vault y limpia sus datos locales aislados.
     * Si era la cuenta activa, cambia automáticamente a la siguiente cuenta guardada (o cierra sesión).
     */
    fun removeAccount(targetAccountId: String) {
        val sp = prefs ?: return
        fetchAccountJob?.cancel()
        fetchAccountJob = null

        val removedStorageKey = storageKeyForAccountId(targetAccountId)
        StreamHistoryManager.clearForAccountKey(removedStorageKey)
        FavoriteArtistsManager.clearForAccountKey(removedStorageKey)
        SubscriptionsManager.clearForAccountKey(removedStorageKey)

        val nextActive: YouTubeAccountProfile? = synchronized(accountsLock) {
            val remaining = _savedAccounts.value.filterNot { it.id == targetAccountId }
            val wasActive = _activeAccountId.value == targetAccountId
            val next = if (wasActive) remaining.firstOrNull() else remaining.firstOrNull { it.id == _activeAccountId.value }
            _savedAccounts.value = remaining
            persistAccountsVault(sp, remaining, next?.id)
            mirrorActiveToLegacyKeys(sp, next)
            applyActiveProfileToMemory(next)
            next
        }
        applyActiveProfileToInnerTube(nextActive)
        notifyPerAccountManagersReload()
        if (nextActive != null) {
            fetchAccountInfo()
        } else {
            prepareWebViewForNewAccount()
        }
    }

    fun saveLogin(cookie: String, visitorData: String, dataSyncId: String) {
        upsertAndActivateAccount(
            cookie = cookie,
            visitorData = visitorData,
            dataSyncId = dataSyncId
        )
    }

    fun saveVisitorData(visitorData: String) {
        val sp = prefs ?: return
        SecurePrefsHelper.putSecret(sp, KEY_VISITOR_DATA, visitorData)
        val activeId = _activeAccountId.value ?: return
        synchronized(accountsLock) {
            val updated = _savedAccounts.value.map {
                if (it.id == activeId) it.copy(visitorData = visitorData) else it
            }
            _savedAccounts.value = updated
            persistAccountsVault(sp, updated, activeId)
        }
    }

    fun saveDataSyncId(dataSyncId: String) {
        val sp = prefs ?: return
        SecurePrefsHelper.putSecret(sp, KEY_DATA_SYNC_ID, dataSyncId)
        val activeId = _activeAccountId.value ?: return
        synchronized(accountsLock) {
            val updated = _savedAccounts.value.map {
                if (it.id == activeId) it.copy(dataSyncId = dataSyncId) else it
            }
            _savedAccounts.value = updated
            persistAccountsVault(sp, updated, activeId)
        }
    }

    fun saveAccountInfo(name: String, email: String, handle: String, avatarUrl: String = "") {
        val sp = prefs ?: return
        val activeId = _activeAccountId.value
        val activeProfile = _savedAccounts.value.firstOrNull { it.id == activeId }
        if (activeProfile != null) {
            // Re-indexar la cuenta con su email/handle real y fusionar si ya existía en el vault
            val realId = computeAccountId(email, handle, activeProfile.dataSyncId, activeProfile.cookie)
            val updatedProfile = synchronized(accountsLock) {
                val list = _savedAccounts.value.toMutableList()
                list.removeAll { it.id == activeProfile.id || it.id == realId }
                val merged = activeProfile.copy(
                    id = realId,
                    name = name.ifBlank { activeProfile.name },
                    email = email.ifBlank { activeProfile.email },
                    handle = handle.ifBlank { activeProfile.handle },
                    avatarUrl = avatarUrl.ifBlank { activeProfile.avatarUrl }
                )
                list.add(0, merged)
                val finalList = list.toList()
                _savedAccounts.value = finalList
                persistAccountsVault(sp, finalList, merged.id)
                mirrorActiveToLegacyKeys(sp, merged)
                applyActiveProfileToMemory(merged)
                merged
            }
            if (activeProfile.id != updatedProfile.id) {
                // Migrar historial/suscripciones si se creó temporalmente con id de sesión
                notifyPerAccountManagersReload()
            }
        } else {
            sp.edit().apply {
                putString(KEY_ACCOUNT_NAME, name)
                putString(KEY_ACCOUNT_HANDLE, handle)
                putString(KEY_ACCOUNT_AVATAR, avatarUrl)
                apply()
            }
            SecurePrefsHelper.putSecret(sp, KEY_ACCOUNT_EMAIL, email)
            _accountName.value = name
            _accountEmail.value = email
            _accountHandle.value = handle
            _accountAvatar.value = avatarUrl
        }
    }

    fun loadLoginToYouTube() {
        val active = _savedAccounts.value.firstOrNull { it.id == _activeAccountId.value }
        if (active != null && active.cookie.isNotBlank()) {
            applyActiveProfileToInnerTube(active)
            _isLoggedIn.value = true
            fetchAccountInfo()
        } else {
            val cookie = getCookie()
            if (!cookie.isNullOrEmpty()) {
                YouTube.cookie = cookie
                YouTube.visitorData = getVisitorData().ifBlank { null }
                YouTube.dataSyncId = getDataSyncId().ifBlank { null }
                _isLoggedIn.value = true
                fetchAccountInfo()
            } else {
                _isLoggedIn.value = false
            }
        }
    }

    fun fetchAccountInfo() {
        if (!isLoggedIn()) return
        val expectedAccountId = _activeAccountId.value
        fetchAccountJob?.cancel()
        fetchAccountJob = scope.launch {
            YouTube.accountInfo().onSuccess { accountInfo ->
                if (!isLoggedIn() || _activeAccountId.value != expectedAccountId) return@onSuccess
                saveAccountInfo(
                    name = accountInfo.name,
                    email = accountInfo.email ?: "",
                    handle = accountInfo.channelHandle ?: "",
                    avatarUrl = accountInfo.thumbnailUrl ?: ""
                )
            }.onFailure { error ->
                android.util.Log.e("YouTubeLoginManager", "Failed to fetch account info", error)
            }
        }
    }

    fun logout() {
        val currentId = _activeAccountId.value
        if (currentId != null) {
            removeAccount(currentId)
            return
        }
        fetchAccountJob?.cancel()
        fetchAccountJob = null
        prefs?.let { sp ->
            mirrorActiveToLegacyKeys(sp, null)
            persistAccountsVault(sp, emptyList(), null)
        }
        applyActiveProfileToMemory(null)
        applyActiveProfileToInnerTube(null)
        notifyPerAccountManagersReload()
        prepareWebViewForNewAccount()
    }

    fun hasSeenTutorial(): Boolean {
        return prefs?.getBoolean("has_seen_stream_tutorial", false) ?: false
    }

    fun setTutorialSeen() {
        prefs?.edit()?.putBoolean("has_seen_stream_tutorial", true)?.apply()
    }
}
