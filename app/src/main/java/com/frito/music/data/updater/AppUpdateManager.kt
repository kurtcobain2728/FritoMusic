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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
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

    /**
     * Consulta Google Play para saber si hay una version nueva publicada de esta app.
     * La fuente es la ficha de Play Store (no GitHub): requiere que la app este instalada
     * desde Play Store. La descarga e instalacion las maneja Play.
     */
    suspend fun checkUpdate(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        val currentVersion = getAppVersion(context)

        try {
            val manager = com.google.android.play.core.appupdate.AppUpdateManagerFactory.create(context)
            val info = suspendCancellableCoroutine<com.google.android.play.core.appupdate.AppUpdateInfo> { cont ->
                manager.appUpdateInfo
                    .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
                    .addOnFailureListener { err -> if (cont.isActive) cont.resumeWithException(err) }
            }

            val availableCode = info.availableVersionCode().toLong()
            val isAvailable = info.updateAvailability() ==
                com.google.android.play.core.install.model.UpdateAvailability.UPDATE_AVAILABLE &&
                availableCode > BuildConfig.VERSION_CODE

            Result.success(
                UpdateInfo(
                    isUpdateAvailable = isAvailable,
                    isUpToDate = !isAvailable,
                    currentVersion = currentVersion,
                    latestVersion = if (isAvailable) availableCode.toString() else currentVersion,
                    releaseTitle = "",
                    releaseNotes = "",
                    apkUrl = null,
                    apkName = null,
                    apkSizeBytes = 0L
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("AppUpdateManager", "Error al consultar Play Store", e)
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

    /**
     * Abre la ficha de la app en Google Play. Las actualizaciones se entregan por Play Store:
     * la app ya no descarga ni instala APK por su cuenta.
     */
    fun openStorePage(context: Context) {
        val packageName = context.packageName
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(marketIntent) }
            .onFailure { runCatching { context.startActivity(webIntent) } }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return ""
        val mb = bytes.toDouble() / (1024 * 1024)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
