package com.frito.music.data.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.frito.music.BuildConfig
import com.frito.music.data.network.yt.PlaybackHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class UpdateInfo(
    val isUpdateAvailable: Boolean,
    val isUpToDate: Boolean,
    val currentVersion: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long
)

object AppUpdateManager {

    private const val GITHUB_OWNER = "kurtcobain2728"
    private const val GITHUB_REPO = "FritoMusic"
    private const val API_LATEST = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    private const val API_ALL_RELEASES = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases"
    private val ALLOWED_APK_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    fun getAppVersion(context: Context): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                ).versionName ?: BuildConfig.VERSION_NAME
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: BuildConfig.VERSION_NAME
            }
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    fun getAppVersionCode(context: Context): Long {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (_: Exception) {
            BuildConfig.VERSION_CODE.toLong()
        }
    }

    /**
     * Compara dos versiones semánticas (por ej. "1.1.0" vs "1.0.0" o "v2.0" vs "1.5").
     * Devuelve true si remoteVersion es mayor que currentVersion.
     */
    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val cleanRemote = remoteVersion.trim().removePrefix("v").removePrefix("V").split("-")[0]
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V").split("-")[0]

        val remoteParts = cleanRemote.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = cleanCurrent.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun isAllowedDownloadUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https") return false
        val host = parsed.host.lowercase(Locale.US)
        return ALLOWED_APK_HOSTS.any { allowed -> host == allowed || host.endsWith(".$allowed") }
    }

    suspend fun checkUpdate(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        val currentVersion = getAppVersion(context)
        val client = PlaybackHttpClient.client

        val request = Request.Builder()
            .url(API_LATEST)
            .header("Accept", "application/vnd.github.v3+json")
            .header("User-Agent", "FritoMusic-Android-App")
            .build()

        try {
            var releaseObj: JSONObject? = null
            var noReleasesPublished = false

            client.newCall(request).execute().use { response ->
                val jsonString = response.body.string()
                if (response.isSuccessful && jsonString.isNotBlank()) {
                    releaseObj = JSONObject(jsonString)
                } else if (response.code == 404) {
                    val listRequest = Request.Builder()
                        .url(API_ALL_RELEASES)
                        .header("Accept", "application/vnd.github.v3+json")
                        .header("User-Agent", "FritoMusic-Android-App")
                        .build()
                    client.newCall(listRequest).execute().use { listResp ->
                        if (!listResp.isSuccessful) {
                            return@withContext Result.failure(
                                Exception("Error de GitHub HTTP ${listResp.code}")
                            )
                        }
                        val listJson = listResp.body.string()
                        if (listJson.isNotBlank()) {
                            val arr = JSONArray(listJson)
                            for (i in 0 until arr.length()) {
                                val candidate = arr.getJSONObject(i)
                                if (!candidate.optBoolean("draft", false) &&
                                    !candidate.optBoolean("prerelease", false)
                                ) {
                                    releaseObj = candidate
                                    break
                                }
                            }
                            if (releaseObj == null) {
                                noReleasesPublished = true
                            }
                        } else {
                            noReleasesPublished = true
                        }
                    }
                } else {
                    return@withContext Result.failure(
                        Exception("Error al consultar GitHub (HTTP ${response.code})")
                    )
                }
            }

            if (releaseObj == null && noReleasesPublished) {
                return@withContext Result.success(
                    UpdateInfo(
                        isUpdateAvailable = false,
                        isUpToDate = true,
                        currentVersion = currentVersion,
                        latestVersion = currentVersion,
                        releaseTitle = "Versión actual",
                        releaseNotes = "No se encontraron nuevas versiones publicadas en GitHub.",
                        apkUrl = null,
                        apkName = null,
                        apkSizeBytes = 0L
                    )
                )
            }

            val release = releaseObj ?: return@withContext Result.failure(
                Exception("Respuesta vacía de GitHub")
            )

            val tagName = release.optString("tag_name", "").trim()
            val cleanTagName = tagName.removePrefix("v").removePrefix("V")
            val releaseName = release.optString("name", tagName)
            val releaseNotes = release.optString("body", "Sin notas de versión disponibles.")

            val assets = release.optJSONArray("assets")
            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "")
                    if ((name.endsWith(".apk", ignoreCase = true) || url.endsWith(".apk", ignoreCase = true)) &&
                        isAllowedDownloadUrl(url)
                    ) {
                        apkUrl = url
                        apkName = File(name).name.ifBlank { "FritoMusic-v$cleanTagName.apk" }
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            val isNewer = isNewerVersion(cleanTagName, currentVersion)
            val hasApk = !apkUrl.isNullOrEmpty()

            Result.success(
                UpdateInfo(
                    isUpdateAvailable = isNewer && hasApk,
                    isUpToDate = !isNewer,
                    currentVersion = currentVersion,
                    latestVersion = cleanTagName.ifBlank { currentVersion },
                    releaseTitle = releaseName,
                    releaseNotes = releaseNotes,
                    apkUrl = apkUrl,
                    apkName = apkName ?: "FritoMusic-v$cleanTagName.apk",
                    apkSizeBytes = apkSize
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("AppUpdateManager", "Error al verificar actualización", e)
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        targetFileName: String,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isAllowedDownloadUrl(downloadUrl)) {
            return@withContext Result.failure(SecurityException("URL de actualización no permitida"))
        }

        val client = PlaybackHttpClient.client
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "FritoMusic-Android-App")
            .build()

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val outputFile = File(updatesDir, "fritomusic-update.apk")
        if (outputFile.exists()) {
            outputFile.delete()
        }

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP error ${response.code} al descargar APK"))
                }

                val body = response.body
                val totalBytes = body.contentLength()

                body.byteStream().use { input ->
                    FileOutputStream(outputFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var totalRead = 0L
                        var lastProgressDispatchMs = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            totalRead += bytesRead
                            val now = System.currentTimeMillis()
                            if (now - lastProgressDispatchMs >= 100L) {
                                lastProgressDispatchMs = now
                                val progress = if (totalBytes > 0) totalRead.toFloat() / totalBytes else 0f
                                withContext(Dispatchers.Main) {
                                    onProgress(progress, totalRead, totalBytes)
                                }
                            }
                        }
                        output.flush()
                        val finalProgress = if (totalBytes > 0) 1f else 0f
                        withContext(Dispatchers.Main) {
                            onProgress(finalProgress, totalRead, totalBytes)
                        }
                    }
                }
            }

            Result.success(outputFile)
        } catch (e: CancellationException) {
            outputFile.delete()
            throw e
        } catch (e: Exception) {
            outputFile.delete()
            android.util.Log.e("AppUpdateManager", "Error descargando APK", e)
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File) {
        if (!apkFile.exists()) {
            Toast.makeText(context, "El archivo de actualización no fue encontrado", Toast.LENGTH_SHORT).show()
            return
        }

        // Verificar que el APK corresponde a este mismo applicationId antes de invocar el instalador
        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull()

        if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
            apkFile.delete()
            Toast.makeText(
                context,
                "El paquete APK descargado no es válido para esta aplicación",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                try {
                    val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                    Toast.makeText(
                        context,
                        "Habilita el permiso para instalar la actualización",
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: Exception) {
                    android.util.Log.w("AppUpdateManager", "No se pudo abrir ajustes de fuentes desconocidas", e)
                }
                return
            }
        }

        try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                apkFile
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            android.util.Log.e("AppUpdateManager", "Error al iniciar instalador", e)
            Toast.makeText(context, "No se pudo iniciar el instalador: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return ""
        val mb = bytes.toDouble() / (1024 * 1024)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
