package com.frito.music.data.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.data.preferences.SecurePrefsHelper
import com.frito.music.data.repository.YouTubeLoginManager
import com.music.innertube.models.Album
import com.music.innertube.models.Artist
import com.music.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class AiProvider(
    val id: String,
    val displayName: String,
    val defaultEndpoint: String,
    val defaultModel: String,
    val suggestedModels: List<String>,
    val description: String,
    val supportsCustomEndpoint: Boolean = false
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.5-flash",
        suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash", "gemini-2.5-pro"),
        description = "API directa de Google AI Studio (AIza...)"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultEndpoint = "https://openrouter.ai/api/v1/chat/completions",
        defaultModel = "openrouter/free",
        suggestedModels = listOf("openrouter/free", "google/gemini-2.0-flash-exp:free", "openai/gpt-4o-mini", "deepseek/deepseek-chat"),
        description = "Multi-modelo con una sola clave (incluye modelos gratuitos)"
    ),
    OPENCODE(
        id = "opencode",
        displayName = "OpenCode / Zen",
        defaultEndpoint = "https://opencode.ai/zen/v1/chat/completions",
        defaultModel = "big-pickle",
        suggestedModels = listOf("big-pickle", "gpt-5-nano", "gemini-2.5-flash", "claude-3-5-haiku"),
        description = "Usa tu clave de suscripción de OpenCode Zen",
        supportsCustomEndpoint = true
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI (ChatGPT)",
        defaultEndpoint = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4o-mini",
        suggestedModels = listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4.1-nano"),
        description = "Tu clave API de OpenAI (sk-...)"
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Anthropic Claude",
        defaultEndpoint = "https://api.anthropic.com/v1/messages",
        defaultModel = "claude-3-5-haiku-latest",
        suggestedModels = listOf("claude-3-5-haiku-latest", "claude-sonnet-4-20250514"),
        description = "Tu clave API de Anthropic (sk-ant-...)"
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        defaultEndpoint = "https://api.deepseek.com/v1/chat/completions",
        defaultModel = "deepseek-chat",
        suggestedModels = listOf("deepseek-chat", "deepseek-reasoner"),
        description = "Tu clave API de DeepSeek"
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultEndpoint = "https://api.groq.com/openai/v1/chat/completions",
        defaultModel = "llama-3.3-70b-versatile",
        suggestedModels = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant"),
        description = "Inferencia ultrarrápida con tu clave Groq"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Personalizado (OpenAI API)",
        defaultEndpoint = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4o-mini",
        suggestedModels = listOf("gpt-4o-mini"),
        description = "Cualquier proveedor o proxy compatible con Chat Completions",
        supportsCustomEndpoint = true
    );

    companion object {
        fun fromId(id: String?): AiProvider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class FritoAiConfig(
    val provider: AiProvider = AiProvider.GEMINI,
    val apiKey: String = "",
    val model: String = AiProvider.GEMINI.defaultModel,
    val customEndpoint: String = "",
    val recommendationsEnabled: Boolean = false,
    val tasteMixEnabled: Boolean = true,
    val totalTokensUsed: Long = 0L
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()
    val isRecommendationsActive: Boolean get() = hasApiKey && recommendationsEnabled

    fun effectiveEndpoint(): String {
        val custom = customEndpoint.trim()
        return if (provider.supportsCustomEndpoint && custom.isNotBlank()) custom else provider.defaultEndpoint
    }

    fun maskedApiKey(): String {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) return "Sin configurar"
        if (trimmed.length <= 8) return "••••••••"
        return "${trimmed.take(4)}••••••••${trimmed.takeLast(4)}"
    }
}

data class AiRawSuggestion(
    val title: String,
    val artist: String,
    val reason: String
)

data class AiParsedResponse(
    val headline: String,
    val suggestions: List<AiRawSuggestion>
)

data class AiRecommendedSong(
    val song: SongItem,
    val reason: String
)

data class AiRecommendationBundle(
    val headline: String,
    val generatedAtMs: Long,
    val providerName: String,
    val modelName: String,
    val items: List<AiRecommendedSong>
)

data class AiConnectionTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val tokensUsed: Long = 0L
)

/**
 * Gestor central de FritoMusic IA (BYOK — Bring Your Own Key):
 * - Cifra la clave API con Android Keystore (SecurePrefsHelper).
 * - Soporta Gemini, OpenRouter, OpenCode/Zen, OpenAI, Claude, DeepSeek, Groq y endpoints personalizados.
 * - Genera recomendaciones musicales reales basadas en el historial y gustos de la cuenta activa,
 *   resolviendo cada sugerencia a canciones reproducibles en Stream.
 * - Caché diaria aislada por cuenta para no desperdiciar tokens del usuario.
 */
object FritoAiManager {
    private const val TAG = "FritoAiManager"
    private const val PREFS_NAME = "frito_music_ai_prefs"
    private const val KEY_PROVIDER = "ai_provider"
    private const val KEY_API_KEY = "ai_api_key_secret"
    private const val KEY_MODEL = "ai_model"
    private const val KEY_CUSTOM_ENDPOINT = "ai_custom_endpoint"
    private const val KEY_RECS_ENABLED = "ai_recs_enabled"
    private const val KEY_TASTE_MIX = "ai_taste_mix_enabled"
    private const val KEY_TOKENS_USED = "ai_tokens_used"
    private const val KEY_CACHE_PREFIX = "ai_recs_cache_"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L // 24 horas

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _config = MutableStateFlow(FritoAiConfig())
    val config: StateFlow<FritoAiConfig> = _config.asStateFlow()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        reloadConfig(sp)
    }

    private fun ensurePrefs(context: Context): SharedPreferences {
        prefs?.let { return it }
        init(context)
        return prefs!!
    }

    private fun reloadConfig(sp: SharedPreferences) {
        val provider = AiProvider.fromId(sp.getString(KEY_PROVIDER, AiProvider.GEMINI.id))
        val apiKey = SecurePrefsHelper.getSecret(sp, KEY_API_KEY).orEmpty().trim()
        val model = sp.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: provider.defaultModel
        val customEndpoint = sp.getString(KEY_CUSTOM_ENDPOINT, "").orEmpty()
        val recsEnabled = apiKey.isNotBlank() && sp.getBoolean(KEY_RECS_ENABLED, false)
        val tasteMix = sp.getBoolean(KEY_TASTE_MIX, true)
        val tokens = sp.getLong(KEY_TOKENS_USED, 0L).coerceAtLeast(0L)

        _config.value = FritoAiConfig(
            provider = provider,
            apiKey = apiKey,
            model = model,
            customEndpoint = customEndpoint,
            recommendationsEnabled = recsEnabled,
            tasteMixEnabled = tasteMix,
            totalTokensUsed = tokens
        )
    }

    fun setProvider(context: Context, provider: AiProvider) {
        val sp = ensurePrefs(context)
        val cur = _config.value
        val nextModel = if (cur.provider == provider && cur.model.isNotBlank()) cur.model else provider.defaultModel
        val nextEndpoint = if (provider.supportsCustomEndpoint) {
            cur.customEndpoint.ifBlank { provider.defaultEndpoint }
        } else {
            ""
        }
        sp.edit()
            .putString(KEY_PROVIDER, provider.id)
            .putString(KEY_MODEL, nextModel)
            .putString(KEY_CUSTOM_ENDPOINT, nextEndpoint)
            .apply()
        _config.value = cur.copy(
            provider = provider,
            model = nextModel,
            customEndpoint = nextEndpoint
        )
    }

    fun setApiKey(context: Context, rawKey: String) {
        val sp = ensurePrefs(context)
        val clean = rawKey.trim()
        if (clean.isEmpty()) {
            SecurePrefsHelper.putSecret(sp, KEY_API_KEY, null)
            sp.edit().putBoolean(KEY_RECS_ENABLED, false).apply()
            _config.value = _config.value.copy(apiKey = "", recommendationsEnabled = false)
        } else {
            SecurePrefsHelper.putSecret(sp, KEY_API_KEY, clean)
            _config.value = _config.value.copy(apiKey = clean)
        }
    }

    fun setModel(context: Context, model: String) {
        val sp = ensurePrefs(context)
        val clean = model.trim().ifBlank { _config.value.provider.defaultModel }
        sp.edit().putString(KEY_MODEL, clean).apply()
        _config.value = _config.value.copy(model = clean)
    }

    fun setCustomEndpoint(context: Context, endpoint: String) {
        val sp = ensurePrefs(context)
        val clean = endpoint.trim()
        sp.edit().putString(KEY_CUSTOM_ENDPOINT, clean).apply()
        _config.value = _config.value.copy(customEndpoint = clean)
    }

    /**
     * Activa o desactiva las recomendaciones con IA en Stream.
     * Devuelve false si el usuario intenta activarlas sin haber ingresado una clave API primero.
     */
    fun setRecommendationsEnabled(context: Context, enabled: Boolean): Boolean {
        val sp = ensurePrefs(context)
        val cur = _config.value
        if (enabled && cur.apiKey.isBlank()) {
            return false
        }
        sp.edit().putBoolean(KEY_RECS_ENABLED, enabled).apply()
        _config.value = cur.copy(recommendationsEnabled = enabled)
        return true
    }

    fun setTasteMixEnabled(context: Context, enabled: Boolean): Boolean {
        val sp = ensurePrefs(context)
        val cur = _config.value
        if (enabled && cur.apiKey.isBlank()) {
            return false
        }
        sp.edit().putBoolean(KEY_TASTE_MIX, enabled).apply()
        _config.value = cur.copy(tasteMixEnabled = enabled)
        return true
    }

    fun resetTokenCounter(context: Context) {
        val sp = ensurePrefs(context)
        sp.edit().putLong(KEY_TOKENS_USED, 0L).apply()
        _config.value = _config.value.copy(totalTokensUsed = 0L)
    }

    private fun recordTokensUsed(context: Context, tokens: Long) {
        if (tokens <= 0L) return
        val sp = ensurePrefs(context)
        val updated = _config.value.totalTokensUsed + tokens
        sp.edit().putLong(KEY_TOKENS_USED, updated).apply()
        _config.value = _config.value.copy(totalTokensUsed = updated)
    }

    fun loadCachedRecommendations(context: Context, allowExpired: Boolean = false): AiRecommendationBundle? {
        val sp = ensurePrefs(context)
        val accountKey = YouTubeLoginManager.getActiveAccountStorageKey()
        val raw = sp.getString("$KEY_CACHE_PREFIX$accountKey", null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val generatedAt = root.optLong("generatedAtMs", 0L)
            if (!allowExpired && System.currentTimeMillis() - generatedAt > CACHE_TTL_MS) {
                return null
            }
            val headline = root.optString("headline", "Recomendaciones de FritoMusic IA")
            val providerName = root.optString("providerName", _config.value.provider.displayName)
            val modelName = root.optString("modelName", _config.value.model)
            val arr = root.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<AiRecommendedSong>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val title = obj.optString("title")
                val artist = obj.optString("artist")
                val thumbnail = obj.optString("thumbnail")
                val duration = obj.optInt("duration", 0)
                val album = obj.optString("album", "").takeIf { it.isNotBlank() }
                val reason = obj.optString("reason", "")
                if (id.isNotBlank() && title.isNotBlank()) {
                    list.add(
                        AiRecommendedSong(
                            song = SongItem(
                                id = id,
                                title = title,
                                artists = listOf(Artist(name = artist, id = null)),
                                album = album?.let { Album(name = it, id = "") },
                                duration = duration.takeIf { it > 0 },
                                thumbnail = thumbnail,
                                endpoint = null
                            ),
                            reason = reason
                        )
                    )
                }
            }
            if (list.isEmpty()) null else AiRecommendationBundle(headline, generatedAt, providerName, modelName, list)
        }.getOrNull()
    }

    private fun saveCachedRecommendations(context: Context, bundle: AiRecommendationBundle) {
        val sp = ensurePrefs(context)
        val accountKey = YouTubeLoginManager.getActiveAccountStorageKey()
        runCatching {
            val root = JSONObject().apply {
                put("headline", bundle.headline)
                put("generatedAtMs", bundle.generatedAtMs)
                put("providerName", bundle.providerName)
                put("modelName", bundle.modelName)
                val arr = JSONArray()
                bundle.items.forEach { rec ->
                    arr.put(JSONObject().apply {
                        put("id", rec.song.id)
                        put("title", rec.song.title)
                        put("artist", rec.song.artists.joinToString(", ") { it.name })
                        put("thumbnail", rec.song.thumbnail)
                        put("duration", rec.song.duration ?: 0)
                        put("album", rec.song.album?.name.orEmpty())
                        put("reason", rec.reason)
                    })
                }
                put("items", arr)
            }
            sp.edit().putString("$KEY_CACHE_PREFIX$accountKey", root.toString()).apply()
        }
    }

    /**
     * Prueba la conexión real contra el proveedor, modelo y clave API configurados.
     */
    suspend fun testConnection(context: Context): AiConnectionTestResult = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (cfg.apiKey.isBlank()) {
            return@withContext AiConnectionTestResult(
                success = false,
                message = "Primero ingresa una clave API."
            )
        }
        val start = System.currentTimeMillis()
        val callResult = executePrompt(
            config = cfg,
            systemPrompt = "Responde únicamente con OK.",
            userPrompt = "Ping de verificación de conexión.",
            maxTokens = 16
        )
        val elapsed = System.currentTimeMillis() - start
        callResult.fold(
            onSuccess = { (reply, tokens) ->
                recordTokensUsed(context, tokens)
                AiConnectionTestResult(
                    success = true,
                    message = "Conexión exitosa con ${cfg.provider.displayName} (${elapsed} ms)${if (reply.isNotBlank()) "" else ""}",
                    latencyMs = elapsed,
                    tokensUsed = tokens
                )
            },
            onFailure = { err ->
                AiConnectionTestResult(
                    success = false,
                    message = err.message ?: "No se pudo conectar con el proveedor de IA.",
                    latencyMs = elapsed
                )
            }
        )
    }

    /**
     * Genera recomendaciones musicales reales usando la API del usuario y las resuelve
     * a canciones reproducibles en FritoMusic.
     */
    suspend fun generateRecommendations(
        context: Context,
        recentSongs: List<SongItem>,
        favoriteArtists: List<String>,
        extraSeedSongs: List<SongItem> = emptyList()
    ): Result<AiRecommendationBundle> = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isRecommendationsActive) {
            return@withContext Result.failure(IllegalStateException("Las recomendaciones con IA no están activas."))
        }

        val recentSummary = (recentSongs + extraSeedSongs)
            .distinctBy { it.id }
            .take(14)
            .map { s ->
                val artist = s.artists.joinToString(", ") { it.name }.ifBlank { "Desconocido" }
                "${s.title} - $artist"
            }

        val favArtistList = favoriteArtists
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(10)

        val tasteHint = buildString {
            if (recentSummary.isNotEmpty()) {
                appendLine("Canciones escuchadas recientemente:")
                recentSummary.forEach { appendLine("- $it") }
            }
            if (cfg.tasteMixEnabled && favArtistList.isNotEmpty()) {
                appendLine("Artistas favoritos del usuario: ${favArtistList.joinToString(", ")}")
            }
            if (recentSummary.isEmpty() && favArtistList.isEmpty()) {
                appendLine("El usuario aún no tiene historial reciente; sugiere una mezcla variada y actual de éxitos internacionales, pop, rock alternativo, urbano latino y electrónica.")
            }
        }

        val systemPrompt = """
            Eres el curador musical experto de FritoMusic IA.
            Devuelve EXCLUSIVAMENTE un objeto JSON válido (sin markdown ni texto extra) con este formato exacto:
            {"headline":"Título corto y atractivo en español (máx 45 caracteres)","songs":[{"title":"Nombre exacto de la canción","artist":"Artista principal","reason":"Motivo breve en español (máx 38 caracteres)"}]}
            Reglas:
            - Devuelve exactamente 12 canciones reales, existentes y populares o joyas ocultas afines al gusto del usuario.
            - NO repitas ninguna canción que aparezca en el historial reciente.
            - Varía los artistas (máximo 2 canciones por artista).
        """.trimIndent()

        val userPrompt = "Analiza este perfil musical y crea la lista personalizada de hoy:\n$tasteHint"

        val llmResult = executePrompt(
            config = cfg,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            maxTokens = 900
        )

        val (rawText, tokens) = llmResult.getOrElse { return@withContext Result.failure(it) }
        recordTokensUsed(context, tokens)

        val parsed = parseRecommendationsJson(rawText)
            ?: return@withContext Result.failure(IllegalStateException("La IA devolvió un formato inesperado. Intenta con otro modelo o regenera."))

        // Resolver en paralelo (máx 4 concurrentes) a canciones reproducibles en el catálogo
        val recentIds = recentSongs.map { it.id }.toSet()
        val semaphore = Semaphore(4)
        val resolved = coroutineScope {
            parsed.suggestions.take(14).map { suggestion ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        runCatching {
                            val query = "${suggestion.title} ${suggestion.artist}".trim()
                            val found = com.music.innertube.YouTube
                                .search(query, com.music.innertube.YouTube.SearchFilter.FILTER_SONG)
                                .getOrNull()
                                ?.items
                                ?.filterIsInstance<SongItem>()
                                .orEmpty()
                            val pick = found.firstOrNull { !recentIds.contains(it.id) } ?: found.firstOrNull()
                            pick?.let { song ->
                                AiRecommendedSong(
                                    song = song,
                                    reason = suggestion.reason.ifBlank { "Recomendado por IA" }
                                )
                            }
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull().distinctBy { it.song.id }
        }

        if (resolved.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No se pudieron localizar canciones reproducibles para las sugerencias de la IA."))
        }

        val bundle = AiRecommendationBundle(
            headline = parsed.headline.ifBlank { "Curado para ti por IA" },
            generatedAtMs = System.currentTimeMillis(),
            providerName = cfg.provider.displayName,
            modelName = cfg.model,
            items = resolved
        )
        saveCachedRecommendations(context, bundle)
        Result.success(bundle)
    }

    private fun executePrompt(
        config: FritoAiConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): Result<Pair<String, Long>> {
        return runCatching {
            when (config.provider) {
                AiProvider.GEMINI -> callGemini(config, systemPrompt, userPrompt, maxTokens)
                AiProvider.ANTHROPIC -> callAnthropic(config, systemPrompt, userPrompt, maxTokens)
                else -> callOpenAiCompatible(config, systemPrompt, userPrompt, maxTokens)
            }
        }.onFailure { e ->
            Log.w(TAG, "Error consultando ${config.provider.displayName}: ${e.message}")
        }
    }

    private fun callGemini(
        config: FritoAiConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): Pair<String, Long> {
        val cleanModel = config.model.trim().removePrefix("models/")
        val url = "${config.provider.defaultEndpoint}/models/$cleanModel:generateContent?key=${config.apiKey}"

        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.7)
                put("maxOutputTokens", maxTokens)
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = extractApiErrorMessage(raw) ?: "Error HTTP ${resp.code} de Gemini"
                throw IllegalStateException(errMsg)
            }
            val json = JSONObject(raw)
            val text = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
            val tokens = json.optJSONObject("usageMetadata")?.optLong("totalTokenCount", 0L) ?: 0L
            return text to tokens
        }
    }

    private fun callAnthropic(
        config: FritoAiConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): Pair<String, Long> {
        val bodyJson = JSONObject().apply {
            put("model", config.model.trim())
            put("max_tokens", maxTokens)
            put("system", systemPrompt)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            }))
        }

        val req = Request.Builder()
            .url(config.provider.defaultEndpoint)
            .addHeader("x-api-key", config.apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = extractApiErrorMessage(raw) ?: "Error HTTP ${resp.code} de Anthropic"
                throw IllegalStateException(errMsg)
            }
            val json = JSONObject(raw)
            val text = json.optJSONArray("content")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
            val usage = json.optJSONObject("usage")
            val tokens = (usage?.optLong("input_tokens", 0L) ?: 0L) + (usage?.optLong("output_tokens", 0L) ?: 0L)
            return text to tokens
        }
    }

    private fun callOpenAiCompatible(
        config: FritoAiConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): Pair<String, Long> {
        val rawEndpoint = config.effectiveEndpoint()
        val endpoint = if (rawEndpoint.endsWith("/chat/completions") || rawEndpoint.endsWith("/responses")) {
            rawEndpoint
        } else {
            "${rawEndpoint.trimEnd('/')}/chat/completions"
        }

        val bodyJson = JSONObject().apply {
            put("model", config.model.trim())
            put("temperature", 0.7)
            put("max_tokens", maxTokens)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            })
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))

        if (config.provider == AiProvider.OPENROUTER) {
            reqBuilder.addHeader("HTTP-Referer", "https://fritomusic.app")
            reqBuilder.addHeader("X-Title", "FritoMusic")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = extractApiErrorMessage(raw) ?: "Error HTTP ${resp.code} de ${config.provider.displayName}"
                throw IllegalStateException(errMsg)
            }
            val json = JSONObject(raw)
            val text = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            val tokens = json.optJSONObject("usage")?.optLong("total_tokens", 0L) ?: 0L
            return text to tokens
        }
    }

    private fun extractApiErrorMessage(raw: String): String? {
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Extrae de forma tolerante el JSON de recomendaciones incluso si el modelo
     * lo envuelve en bloques markdown (```json ... ```) o texto introductorio.
     */
    fun parseRecommendationsJson(rawText: String): AiParsedResponse? {
        if (rawText.isBlank()) return null
        val cleaned = rawText
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        if (firstBrace < 0 || lastBrace <= firstBrace) return null
        val jsonCandidate = cleaned.substring(firstBrace, lastBrace + 1)

        return runCatching {
            val root = Json.parseToJsonElement(jsonCandidate).jsonObject
            val headline = root["headline"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Curado para ti por IA"
            val arr = (root["songs"] ?: root["recommendations"])?.jsonArray ?: return null
            val list = mutableListOf<AiRawSuggestion>()
            for (elem in arr) {
                val item = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val title = item["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val artist = item["artist"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val reason = item["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isNotBlank() && artist.isNotBlank()) {
                    list.add(AiRawSuggestion(title = title, artist = artist, reason = reason))
                }
            }
            if (list.isEmpty()) null else AiParsedResponse(headline = headline, suggestions = list)
        }.getOrNull()
    }
}
