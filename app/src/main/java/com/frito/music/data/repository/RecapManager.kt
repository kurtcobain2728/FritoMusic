package com.frito.music.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class RecapPeriod {
    DAILY,
    MONTHLY,
    ANNUAL
}

data class PlayRecord(
    val title: String,
    val artist: String,
    val album: String = "",
    val albumUri: String? = null,
    val durationMs: Long = 180000L,
    val timestamp: Long = System.currentTimeMillis()
)

data class TopSongStat(
    val title: String,
    val artist: String,
    val albumUri: String?,
    val playCount: Int,
    val minutesPlayed: Long
)

data class TopArtistStat(
    val name: String,
    val playCount: Int,
    val minutesPlayed: Long,
    val percentage: Int,
    val artworkUri: String? = null
)

data class TopAlbumStat(
    val name: String,
    val artist: String,
    val albumUri: String?,
    val playCount: Int,
    val minutesPlayed: Long
)

data class RecapSummary(
    val period: RecapPeriod,
    val totalMinutes: Long,
    val totalPlays: Int,
    val uniqueTracksCount: Int,
    val topSongs: List<TopSongStat>,
    val topArtists: List<TopArtistStat>,
    val topArtistName: String,
    val topAlbums: List<TopAlbumStat> = emptyList(),
    val peakHour: Int = -1,
    val generatedAtMs: Long = System.currentTimeMillis(),
    val periodLabel: String = ""
)

data class RecapEligibility(
    val period: RecapPeriod,
    val canGenerate: Boolean,
    val daysRemaining: Int,
    val elapsedDays: Int,
    val requiredDays: Int,
    val nextAvailableDateText: String?,
    val playsInPeriod: Int,
    val statusHeadline: String,
    val statusDetail: String,
    val hasSavedSnapshot: Boolean
)

object RecapManager {
    private const val PREFS_NAME = "frito_music_recap"
    private const val KEY_PLAY_HISTORY = "playback_events"
    private const val KEY_INSTALL_TIME = "app_install_time_ms"
    private const val KEY_LAST_GEN_DAILY = "last_gen_daily_ms"
    private const val KEY_LAST_GEN_MONTHLY = "last_gen_monthly_ms"
    private const val KEY_LAST_GEN_ANNUAL = "last_gen_annual_ms"
    private const val KEY_SAVED_SUMMARY_DAILY = "saved_summary_daily"
    private const val KEY_SAVED_SUMMARY_MONTHLY = "saved_summary_monthly"
    private const val KEY_SAVED_SUMMARY_ANNUAL = "saved_summary_annual"

    private const val MAX_SAVED_EVENTS = 15_000
    private const val RETENTION_MS = 400L * 24L * 60L * 60L * 1000L

    private val DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val MONTH_ABBRS = arrayOf(
        "ENE", "FEB", "MAR", "ABR", "MAY", "JUN",
        "JUL", "AGO", "SEP", "OCT", "NOV", "DIC"
    )
    private val UNKNOWN_ALBUMS = setOf(
        "álbum desconocido",
        "album desconocido",
        "unknown",
        "<unknown>",
        "unknown album"
    )

    @Volatile
    private var prefs: SharedPreferences? = null
    @Volatile
    private var installTimeMs: Long = System.currentTimeMillis()

    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()

    private val _events = MutableStateFlow<List<PlayRecord>>(emptyList())
    val events: StateFlow<List<PlayRecord>> = _events.asStateFlow()

    private val _eligibilityVersion = MutableStateFlow(0)
    val eligibilityVersion: StateFlow<Int> = _eligibilityVersion.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        val now = System.currentTimeMillis()
        val pkgInstallTime = runCatching {
            val pm = appCtx.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(appCtx.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appCtx.packageName, 0)
            }
            info.firstInstallTime.takeIf { it > 0L } ?: 0L
        }.getOrDefault(0L)

        val savedInstall = sp.getLong(KEY_INSTALL_TIME, 0L)
        val resolvedInstall = when {
            savedInstall > 0L && pkgInstallTime > 0L -> minOf(savedInstall, pkgInstallTime)
            pkgInstallTime > 0L -> pkgInstallTime
            savedInstall > 0L -> savedInstall
            else -> now
        }
        installTimeMs = resolvedInstall
        if (resolvedInstall != savedInstall) {
            sp.edit().putLong(KEY_INSTALL_TIME, resolvedInstall).apply()
        }

        loadEvents()
    }

    private fun loadEvents() {
        val jsonStr = prefs?.getString(KEY_PLAY_HISTORY, null)
        if (jsonStr.isNullOrBlank()) return
        try {
            val arr = JSONArray(jsonStr)
            val cutoff = System.currentTimeMillis() - RETENTION_MS
            val list = mutableListOf<PlayRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val ts = obj.optLong("timestamp", System.currentTimeMillis())
                if (ts >= cutoff) {
                    list.add(
                        PlayRecord(
                            title = obj.optString("title"),
                            artist = obj.optString("artist"),
                            album = obj.optString("album", ""),
                            albumUri = obj.optString("albumUri", "").takeIf { it.isNotBlank() },
                            durationMs = obj.optLong("durationMs", 180000L),
                            timestamp = ts
                        )
                    )
                }
            }
            synchronized(lock) {
                _events.value = list
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveEvents(snapshot: List<PlayRecord>) {
        val sp = prefs ?: return
        saveScope.launch {
            try {
                val cutoff = System.currentTimeMillis() - RETENTION_MS
                val arr = JSONArray()
                snapshot.asSequence()
                    .filter { it.timestamp >= cutoff }
                    .take(MAX_SAVED_EVENTS)
                    .forEach { rec ->
                        val obj = JSONObject()
                        obj.put("title", rec.title)
                        obj.put("artist", rec.artist)
                        obj.put("album", rec.album)
                        obj.put("albumUri", rec.albumUri.orEmpty())
                        obj.put("durationMs", rec.durationMs)
                        obj.put("timestamp", rec.timestamp)
                        arr.put(obj)
                    }
                sp.edit().putString(KEY_PLAY_HISTORY, arr.toString()).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun recordPlayback(
        title: String,
        artist: String,
        album: String = "",
        albumUri: String? = null,
        durationMs: Long = 180000L
    ) {
        if (title.isBlank()) return
        val record = PlayRecord(
            title = title.trim(),
            artist = artist.trim().ifBlank { "Desconocido" },
            album = album.trim(),
            albumUri = albumUri,
            durationMs = if (durationMs > 0) durationMs else 180000L,
            timestamp = System.currentTimeMillis()
        )
        val snapshot = synchronized(lock) {
            val current = _events.value.toMutableList()
            current.add(0, record)
            val next = if (current.size > MAX_SAVED_EVENTS) {
                current.take(MAX_SAVED_EVENTS)
            } else {
                current.toList()
            }
            _events.value = next
            next
        }
        saveEvents(snapshot)
    }

    private fun periodCutoffMs(
        period: RecapPeriod,
        nowMs: Long,
        zoneId: ZoneId
    ): Long = when (period) {
        RecapPeriod.DAILY -> Instant.ofEpochMilli(nowMs)
            .atZone(zoneId)
            .toLocalDate()
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        RecapPeriod.MONTHLY -> nowMs - (30L * 24L * 60L * 60L * 1000L)
        RecapPeriod.ANNUAL -> nowMs - (365L * 24L * 60L * 60L * 1000L)
    }

    fun getSummary(
        period: RecapPeriod,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapSummary {
        val cutoff = periodCutoffMs(period, nowMs, zoneId)
        val relevant = _events.value.filter { it.timestamp in cutoff..nowMs }

        val totalPlays = relevant.size
        val rawMinutes = relevant.sumOf { it.durationMs } / 60000L
        val totalMinutes = if (totalPlays > 0) rawMinutes.coerceAtLeast(1L) else 0L

        // Top Canciones
        val songGroups = relevant.groupBy {
            "${it.title.lowercase(Locale.ROOT)}::${it.artist.lowercase(Locale.ROOT)}"
        }
        val topSongs = songGroups.map { (_, records) ->
            val first = records.first()
            val art = records.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri
            val mins = (records.sumOf { it.durationMs } / 60000L).coerceAtLeast(1L)
            TopSongStat(
                title = first.title,
                artist = first.artist,
                albumUri = art,
                playCount = records.size,
                minutesPlayed = mins
            )
        }.sortedWith(
            compareByDescending<TopSongStat> { it.playCount }
                .thenByDescending { it.minutesPlayed }
        ).take(5)

        // Top Artistas
        val artistGroups = relevant.groupBy { rec ->
            ArtistArtworkRepository.extractPrimaryArtistName(rec.artist)
                .ifBlank { "Desconocido" }
                .lowercase(Locale.ROOT)
        }
        val topArtists = artistGroups.map { (_, records) ->
            val displayName = ArtistArtworkRepository.extractPrimaryArtistName(records.first().artist)
                .ifBlank { "Desconocido" }
            val count = records.size
            val pct = if (totalPlays > 0) ((count.toFloat() / totalPlays) * 100).toInt().coerceAtLeast(1) else 0
            val mins = (records.sumOf { it.durationMs } / 60000L).coerceAtLeast(1L)
            val art = records.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri
            TopArtistStat(
                name = displayName,
                playCount = count,
                minutesPlayed = mins,
                percentage = pct,
                artworkUri = art
            )
        }.sortedWith(
            compareByDescending<TopArtistStat> { it.playCount }
                .thenByDescending { it.minutesPlayed }
        ).take(5)

        // Top Álbumes (filtrando valores vacíos o desconocidos)
        val albumGroups = relevant
            .filter { rec ->
                val clean = rec.album.trim()
                clean.isNotBlank() && clean.lowercase(Locale.ROOT) !in UNKNOWN_ALBUMS
            }
            .groupBy { rec ->
                val cleanArtist = ArtistArtworkRepository.extractPrimaryArtistName(rec.artist)
                    .lowercase(Locale.ROOT)
                "${rec.album.trim().lowercase(Locale.ROOT)}::$cleanArtist"
            }
        val topAlbums = albumGroups.map { (_, records) ->
            val first = records.first()
            val art = records.firstOrNull { !it.albumUri.isNullOrBlank() }?.albumUri
            val mins = (records.sumOf { it.durationMs } / 60000L).coerceAtLeast(1L)
            TopAlbumStat(
                name = first.album.trim(),
                artist = ArtistArtworkRepository.extractPrimaryArtistName(first.artist)
                    .ifBlank { first.artist },
                albumUri = art,
                playCount = records.size,
                minutesPlayed = mins
            )
        }.sortedWith(
            compareByDescending<TopAlbumStat> { it.playCount }
                .thenByDescending { it.minutesPlayed }
        ).take(5)

        val peakHour = relevant
            .groupingBy { Instant.ofEpochMilli(it.timestamp).atZone(zoneId).hour }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: -1

        val zdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val monthAbbr = MONTH_ABBRS[(zdt.monthValue - 1).coerceIn(0, 11)]
        val periodLabel = when (period) {
            RecapPeriod.DAILY -> "${zdt.dayOfMonth.toString().padStart(2, '0')} $monthAbbr ${zdt.year}"
            RecapPeriod.MONTHLY -> "$monthAbbr ${zdt.year}"
            RecapPeriod.ANNUAL -> "${zdt.year}"
        }

        val topArtistName = topArtists.firstOrNull()?.name ?: "Ninguno aún"

        return RecapSummary(
            period = period,
            totalMinutes = totalMinutes,
            totalPlays = totalPlays,
            uniqueTracksCount = songGroups.size,
            topSongs = topSongs,
            topArtists = topArtists,
            topArtistName = topArtistName,
            topAlbums = topAlbums,
            peakHour = peakHour,
            generatedAtMs = nowMs,
            periodLabel = periodLabel
        )
    }

    private fun lastGenKeyFor(period: RecapPeriod): String = when (period) {
        RecapPeriod.DAILY -> KEY_LAST_GEN_DAILY
        RecapPeriod.MONTHLY -> KEY_LAST_GEN_MONTHLY
        RecapPeriod.ANNUAL -> KEY_LAST_GEN_ANNUAL
    }

    private fun savedSummaryKeyFor(period: RecapPeriod): String = when (period) {
        RecapPeriod.DAILY -> KEY_SAVED_SUMMARY_DAILY
        RecapPeriod.MONTHLY -> KEY_SAVED_SUMMARY_MONTHLY
        RecapPeriod.ANNUAL -> KEY_SAVED_SUMMARY_ANNUAL
    }

    fun getEligibility(
        period: RecapPeriod,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapEligibility {
        val sp = prefs
        val lastGenMs = sp?.getLong(lastGenKeyFor(period), 0L) ?: 0L
        val hasSaved = !sp?.getString(savedSummaryKeyFor(period), null).isNullOrBlank()
        val cutoff = periodCutoffMs(period, nowMs, zoneId)
        val playsInPeriod = _events.value.count { it.timestamp in cutoff..nowMs }
        return computeEligibility(
            period = period,
            nowMs = nowMs,
            installTimeMs = installTimeMs,
            lastGeneratedMs = lastGenMs,
            playsInPeriod = playsInPeriod,
            hasSavedSnapshot = hasSaved,
            zoneId = zoneId
        )
    }

    internal fun computeEligibility(
        period: RecapPeriod,
        nowMs: Long,
        installTimeMs: Long,
        lastGeneratedMs: Long,
        playsInPeriod: Int,
        hasSavedSnapshot: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapEligibility {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val installDate = Instant.ofEpochMilli(installTimeMs.coerceAtMost(nowMs)).atZone(zoneId).toLocalDate()

        if (period == RecapPeriod.DAILY) {
            val requiredDays = 1
            val generatedToday = lastGeneratedMs > 0L &&
                Instant.ofEpochMilli(lastGeneratedMs).atZone(zoneId).toLocalDate() >= today
            return when {
                generatedToday -> {
                    val nextDate = today.plusDays(1)
                    val nextDateText = nextDate.format(DATE_FMT)
                    RecapEligibility(
                        period = period,
                        canGenerate = false,
                        daysRemaining = 1,
                        elapsedDays = 0,
                        requiredDays = requiredDays,
                        nextAvailableDateText = nextDateText,
                        playsInPeriod = playsInPeriod,
                        statusHeadline = "Falta 1 día",
                        statusDetail = "Ya generaste tu Recap de hoy • Próximo el $nextDateText",
                        hasSavedSnapshot = hasSavedSnapshot
                    )
                }
                playsInPeriod < 1 -> {
                    RecapEligibility(
                        period = period,
                        canGenerate = false,
                        daysRemaining = 0,
                        elapsedDays = 1,
                        requiredDays = requiredDays,
                        nextAvailableDateText = null,
                        playsInPeriod = 0,
                        statusHeadline = "Escucha 1 canción hoy",
                        statusDetail = "Reproduce al menos 1 canción hoy para desbloquear tu Recap Diario",
                        hasSavedSnapshot = hasSavedSnapshot
                    )
                }
                else -> {
                    RecapEligibility(
                        period = period,
                        canGenerate = true,
                        daysRemaining = 0,
                        elapsedDays = 1,
                        requiredDays = requiredDays,
                        nextAvailableDateText = today.format(DATE_FMT),
                        playsInPeriod = playsInPeriod,
                        statusHeadline = "¡Disponible ahora!",
                        statusDetail = "$playsInPeriod reproducciones registradas hoy • Listo para generar",
                        hasSavedSnapshot = hasSavedSnapshot
                    )
                }
            }
        }

        val requiredDays = if (period == RecapPeriod.MONTHLY) 30 else 365
        val anchorDate = if (lastGeneratedMs > 0L) {
            Instant.ofEpochMilli(lastGeneratedMs).atZone(zoneId).toLocalDate()
        } else {
            installDate
        }
        val unlockDate = anchorDate.plusDays(requiredDays.toLong())
        val unlockDateText = unlockDate.format(DATE_FMT)
        val daysRemaining = ChronoUnit.DAYS.between(today, unlockDate).coerceAtLeast(0L).toInt()
        val elapsedDays = (requiredDays - daysRemaining).coerceIn(0, requiredDays)
        val periodName = if (period == RecapPeriod.MONTHLY) "Mensual" else "Anual"
        val milestoneName = if (period == RecapPeriod.MONTHLY) "1 mes" else "1 año"

        return when {
            daysRemaining > 0 -> {
                val headline = if (daysRemaining == 1) "Falta 1 día" else "Faltan $daysRemaining días"
                val detail = if (lastGeneratedMs > 0L) {
                    "Próximo Recap $periodName disponible el $unlockDateText"
                } else {
                    "Se desbloquea el $unlockDateText al cumplir $milestoneName con la app"
                }
                RecapEligibility(
                    period = period,
                    canGenerate = false,
                    daysRemaining = daysRemaining,
                    elapsedDays = elapsedDays,
                    requiredDays = requiredDays,
                    nextAvailableDateText = unlockDateText,
                    playsInPeriod = playsInPeriod,
                    statusHeadline = headline,
                    statusDetail = detail,
                    hasSavedSnapshot = hasSavedSnapshot
                )
            }
            playsInPeriod < 1 -> {
                RecapEligibility(
                    period = period,
                    canGenerate = false,
                    daysRemaining = 0,
                    elapsedDays = requiredDays,
                    requiredDays = requiredDays,
                    nextAvailableDateText = null,
                    playsInPeriod = 0,
                    statusHeadline = "Sin reproducciones aún",
                    statusDetail = "Escucha al menos 1 canción para generar tu Recap $periodName",
                    hasSavedSnapshot = hasSavedSnapshot
                )
            }
            else -> {
                RecapEligibility(
                    period = period,
                    canGenerate = true,
                    daysRemaining = 0,
                    elapsedDays = requiredDays,
                    requiredDays = requiredDays,
                    nextAvailableDateText = today.format(DATE_FMT),
                    playsInPeriod = playsInPeriod,
                    statusHeadline = "¡Disponible hoy!",
                    statusDetail = "$playsInPeriod reproducciones listas para tu presentación $periodName",
                    hasSavedSnapshot = hasSavedSnapshot
                )
            }
        }
    }

    @Synchronized
    fun generateAndLockRecap(
        period: RecapPeriod,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapSummary? {
        val eligibility = getEligibility(period, nowMs, zoneId)
        if (!eligibility.canGenerate) return null
        val summary = getSummary(period, nowMs, zoneId)
        prefs?.edit()
            ?.putLong(lastGenKeyFor(period), nowMs)
            ?.putString(savedSummaryKeyFor(period), serializeSummary(summary))
            ?.apply()
        _eligibilityVersion.value = _eligibilityVersion.value + 1
        return summary
    }

    fun getLastSavedSummary(period: RecapPeriod): RecapSummary? {
        val raw = prefs?.getString(savedSummaryKeyFor(period), null) ?: return null
        return deserializeSummary(raw)
    }

    private fun serializeSummary(summary: RecapSummary): String {
        val root = JSONObject()
        root.put("period", summary.period.name)
        root.put("totalMinutes", summary.totalMinutes)
        root.put("totalPlays", summary.totalPlays)
        root.put("uniqueTracksCount", summary.uniqueTracksCount)
        root.put("topArtistName", summary.topArtistName)
        root.put("peakHour", summary.peakHour)
        root.put("generatedAtMs", summary.generatedAtMs)
        root.put("periodLabel", summary.periodLabel)

        val songsArr = JSONArray()
        summary.topSongs.forEach { s ->
            songsArr.put(
                JSONObject().apply {
                    put("title", s.title)
                    put("artist", s.artist)
                    put("albumUri", s.albumUri.orEmpty())
                    put("playCount", s.playCount)
                    put("minutesPlayed", s.minutesPlayed)
                }
            )
        }
        root.put("topSongs", songsArr)

        val artistsArr = JSONArray()
        summary.topArtists.forEach { a ->
            artistsArr.put(
                JSONObject().apply {
                    put("name", a.name)
                    put("playCount", a.playCount)
                    put("minutesPlayed", a.minutesPlayed)
                    put("percentage", a.percentage)
                    put("artworkUri", a.artworkUri.orEmpty())
                }
            )
        }
        root.put("topArtists", artistsArr)

        val albumsArr = JSONArray()
        summary.topAlbums.forEach { al ->
            albumsArr.put(
                JSONObject().apply {
                    put("name", al.name)
                    put("artist", al.artist)
                    put("albumUri", al.albumUri.orEmpty())
                    put("playCount", al.playCount)
                    put("minutesPlayed", al.minutesPlayed)
                }
            )
        }
        root.put("topAlbums", albumsArr)
        return root.toString()
    }

    private fun deserializeSummary(raw: String): RecapSummary? = runCatching {
        val root = JSONObject(raw)
        val period = RecapPeriod.valueOf(root.optString("period", RecapPeriod.DAILY.name))

        val songsArr = root.optJSONArray("topSongs") ?: JSONArray()
        val songs = buildList {
            for (i in 0 until songsArr.length()) {
                val o = songsArr.getJSONObject(i)
                add(
                    TopSongStat(
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        albumUri = o.optString("albumUri").takeIf { it.isNotBlank() },
                        playCount = o.optInt("playCount", 0),
                        minutesPlayed = o.optLong("minutesPlayed", 0L)
                    )
                )
            }
        }

        val artistsArr = root.optJSONArray("topArtists") ?: JSONArray()
        val artists = buildList {
            for (i in 0 until artistsArr.length()) {
                val o = artistsArr.getJSONObject(i)
                add(
                    TopArtistStat(
                        name = o.optString("name"),
                        playCount = o.optInt("playCount", 0),
                        minutesPlayed = o.optLong("minutesPlayed", 0L),
                        percentage = o.optInt("percentage", 0),
                        artworkUri = o.optString("artworkUri").takeIf { it.isNotBlank() }
                    )
                )
            }
        }

        val albumsArr = root.optJSONArray("topAlbums") ?: JSONArray()
        val albums = buildList {
            for (i in 0 until albumsArr.length()) {
                val o = albumsArr.getJSONObject(i)
                add(
                    TopAlbumStat(
                        name = o.optString("name"),
                        artist = o.optString("artist"),
                        albumUri = o.optString("albumUri").takeIf { it.isNotBlank() },
                        playCount = o.optInt("playCount", 0),
                        minutesPlayed = o.optLong("minutesPlayed", 0L)
                    )
                )
            }
        }

        RecapSummary(
            period = period,
            totalMinutes = root.optLong("totalMinutes", 0L),
            totalPlays = root.optInt("totalPlays", 0),
            uniqueTracksCount = root.optInt("uniqueTracksCount", 0),
            topSongs = songs,
            topArtists = artists,
            topArtistName = root.optString("topArtistName", "Ninguno aún"),
            topAlbums = albums,
            peakHour = root.optInt("peakHour", -1),
            generatedAtMs = root.optLong("generatedAtMs", System.currentTimeMillis()),
            periodLabel = root.optString("periodLabel", "")
        )
    }.getOrNull()
}
