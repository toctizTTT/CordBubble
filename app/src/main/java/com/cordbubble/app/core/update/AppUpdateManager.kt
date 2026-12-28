package com.cordbubble.app.core.update

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.cordbubble.app.BuildConfig
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.ui.SettingsActivity
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object AppUpdateManager {

    const val EXTRA_AUTO_PROMPT_UPDATE = "extra_auto_prompt_update"

    private const val RELEASES_LATEST_API =
        "https://api.github.com/repos/toctizTTT/CordBubble/releases/latest"
    private const val USER_AGENT = "FloatCord-Android"
    private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 6
    private const val UPDATE_DIR_NAME = "updates"
    private const val UPDATE_NOTIFICATION_ID = 2002

    private val VERSION_CODE_REGEX = Regex("""versionCode\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val VERSION_NAME_REGEX = Regex("""versionName\s*:\s*([^\s]+)""", RegexOption.IGNORE_CASE)

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isChecking = AtomicBoolean(false)
    private val isDownloading = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val downloadUrl: String,
        val assetName: String,
        val sizeBytes: Long,
        val releaseNotes: String,
        val htmlUrl: String
    ) {
        fun toJson(): String = JSONObject().apply {
            put("versionCode", versionCode)
            put("versionName", versionName)
            put("downloadUrl", downloadUrl)
            put("assetName", assetName)
            put("sizeBytes", sizeBytes)
            put("releaseNotes", releaseNotes)
            put("htmlUrl", htmlUrl)
        }.toString()

        companion object {
            fun fromJson(raw: String?): UpdateInfo? {
                if (raw.isNullOrBlank()) return null
                return try {
                    val obj = JSONObject(raw)
                    val code = obj.optInt("versionCode", 0)
                    val name = obj.optString("versionName", "")
                    val url = obj.optString("downloadUrl", "")
                    if (code <= 0 || name.isBlank() || !url.startsWith("https://github.com/")) {
                        null
                    } else {
                        UpdateInfo(
                            versionCode = code,
                            versionName = name,
                            downloadUrl = url,
                            assetName = obj.optString("assetName", "FloatCord-v$name.apk"),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            releaseNotes = obj.optString("releaseNotes", ""),
                            htmlUrl = obj.optString("htmlUrl", "")
                        )
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    sealed class CheckResult {
        data class UpdateAvailable(val info: UpdateInfo) : CheckResult()
        data class UpToDate(val currentVersionName: String, val remoteVersionName: String?) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    fun getCachedUpdate(): UpdateInfo? {
        val info = UpdateInfo.fromJson(AppPrefs.cachedUpdateJson) ?: return null
        return if (info.versionCode > BuildConfig.VERSION_CODE) info else {
            AppPrefs.cachedUpdateJson = null
            null
        }
    }

    fun isDownloadActive(): Boolean = isDownloading.get()

    fun cancelDownload() {
        cancelRequested.set(true)
    }

    fun checkForUpdates(
        context: Context,
        force: Boolean,
        callback: (CheckResult) -> Unit
    ) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        if (!force && (now - AppPrefs.lastUpdateCheckTime) < AUTO_CHECK_INTERVAL_MS) {
            val cached = getCachedUpdate()
            if (cached != null) {
                mainHandler.post { callback(CheckResult.UpdateAvailable(cached)) }
            }
            return
        }

        if (!isChecking.compareAndSet(false, true)) {
            return
        }

        executor.execute {
            try {
                val result = fetchLatestRelease(appContext, isBackgroundCheck = !force)
                mainHandler.post { callback(result) }
            } finally {
                isChecking.set(false)
            }
        }
    }

    private fun fetchLatestRelease(appContext: Context, isBackgroundCheck: Boolean): CheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(RELEASES_LATEST_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                AppPrefs.lastUpdateCheckTime = System.currentTimeMillis()
                return CheckResult.UpToDate(BuildConfig.VERSION_NAME, null)
            }
            if (code == 403 || code == 429) {
                return CheckResult.Error(appContext.getString(R.string.update_err_rate_limit))
            }
            if (code !in 200..299) {
                return CheckResult.Error(appContext.getString(R.string.update_err_network))
            }

            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(bodyText)
            val tagName = json.optString("tag_name", "").trim()
            val releaseBody = json.optString("body", "")
            val htmlUrl = json.optString("html_url", "")

            val remoteVersionCode = VERSION_CODE_REGEX.find(releaseBody)
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val remoteVersionName = VERSION_NAME_REGEX.find(releaseBody)
                ?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: tagName.removePrefix("v").removePrefix("V").ifBlank { "?" }

            val assets = json.optJSONArray("assets")
            var chosenUrl = ""
            var chosenName = ""
            var chosenSize = 0L
            var chosenPriority = Int.MAX_VALUE

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "")
                    val size = asset.optLong("size", 0L)
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    if (!url.startsWith("https://github.com/")) continue

                    val priority = when {
                        name.startsWith("FloatCord-v", ignoreCase = true) -> 0
                        name.startsWith("CordBubble-v", ignoreCase = true) -> 1
                        name.equals("CordBubble-debug.apk", ignoreCase = true) -> 2
                        else -> 3
                    }
                    if (priority < chosenPriority) {
                        chosenPriority = priority
                        chosenUrl = url
                        chosenName = name
                        chosenSize = size
                    }
                }
            }

            AppPrefs.lastUpdateCheckTime = System.currentTimeMillis()

            if (remoteVersionCode > BuildConfig.VERSION_CODE && chosenUrl.startsWith("https://github.com/")) {
                val info = UpdateInfo(
                    versionCode = remoteVersionCode,
                    versionName = remoteVersionName,
                    downloadUrl = chosenUrl,
                    assetName = chosenName,
                    sizeBytes = chosenSize,
                    releaseNotes = extractShortNotes(releaseBody),
                    htmlUrl = htmlUrl
                )
                AppPrefs.cachedUpdateJson = info.toJson()
                if (isBackgroundCheck && remoteVersionCode != AppPrefs.lastNotifiedUpdateVersionCode) {
                    AppPrefs.lastNotifiedUpdateVersionCode = remoteVersionCode
                    postUpdateNotification(appContext, info)
                }
                CheckResult.UpdateAvailable(info)
            } else {
                AppPrefs.cachedUpdateJson = null
                CheckResult.UpToDate(BuildConfig.VERSION_NAME, remoteVersionName)
            }
        } catch (_: Exception) {
            CheckResult.Error(appContext.getString(R.string.update_err_network))
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
        onComplete: (File) -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit
    ) {
        if (!info.downloadUrl.startsWith("https://github.com/")) {
            mainHandler.post { onError(context.getString(R.string.update_err_invalid_url)) }
            return
        }
        if (!isDownloading.compareAndSet(false, true)) {
            return
        }
        cancelRequested.set(false)
        val appContext = context.applicationContext

        executor.execute {
            var conn: HttpURLConnection? = null
            var targetFile: File? = null
            try {
                val updateDir = File(appContext.cacheDir, UPDATE_DIR_NAME).apply {
                    if (!exists()) mkdirs()
                }
                // Remove any previous downloaded APK before starting fresh
                updateDir.listFiles()?.forEach { old ->
                    try {
                        if (old.isFile) old.delete()
                    } catch (_: Exception) {
                    }
                }

                val safeVersion = info.versionName
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .trim('_')
                    .ifBlank { info.versionCode.toString() }
                val fileName = "FloatCord-v$safeVersion.apk"
                targetFile = File(updateDir, fileName)

                conn = openHttpsWithRedirects(info.downloadUrl)
                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    throw IllegalStateException("HTTP $responseCode")
                }

                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: info.sizeBytes
                var downloaded = 0L
                var lastReportedPct = -1
                var lastReportMs = 0L
                val buffer = ByteArray(32 * 1024)

                BufferedInputStream(conn.inputStream).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            if (cancelRequested.get()) {
                                throw InterruptedException("cancelled")
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            val pct = if (contentLength > 0L) {
                                ((downloaded * 100L) / contentLength).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            if (pct != lastReportedPct && (pct == 100 || now - lastReportMs >= 100L)) {
                                lastReportedPct = pct
                                lastReportMs = now
                                val dlSnap = downloaded
                                mainHandler.post { onProgress(pct, dlSnap, contentLength) }
                            }
                        }
                        output.flush()
                    }
                }

                if (cancelRequested.get()) {
                    targetFile.delete()
                    mainHandler.post { onCancelled() }
                    return@execute
                }

                if (!targetFile.exists() || targetFile.length() <= 0L) {
                    throw IllegalStateException("Empty file")
                }
                if (info.sizeBytes > 0L && targetFile.length() != info.sizeBytes) {
                    targetFile.delete()
                    throw IllegalStateException("Size mismatch")
                }

                val readyFile = targetFile
                mainHandler.post { onComplete(readyFile) }
            } catch (_: InterruptedException) {
                targetFile?.delete()
                mainHandler.post { onCancelled() }
            } catch (_: Exception) {
                targetFile?.delete()
                mainHandler.post { onError(appContext.getString(R.string.update_err_download)) }
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
                isDownloading.set(false)
            }
        }
    }

    private fun isAllowedRedirectHost(urlStr: String): Boolean {
        val host = try {
            Uri.parse(urlStr).host.orEmpty().lowercase()
        } catch (_: Exception) {
            return false
        }
        return host == "github.com" ||
            host.endsWith(".github.com") ||
            host.endsWith(".githubusercontent.com")
    }

    private fun openHttpsWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            if (!currentUrl.startsWith("https://")) {
                throw SecurityException("Non-HTTPS redirect blocked")
            }
            if (!isAllowedRedirectHost(currentUrl)) {
                throw SecurityException("Disallowed redirect host blocked")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            val status = conn.responseCode
            if (status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 ||
                status == 308
            ) {
                val location = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (location.isBlank()) throw IllegalStateException("Missing redirect location")
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    /**
     * Launches the system APK installer using FileProvider. If the user hasn't allowed
     * installing unknown apps from CordBubble yet, guides them straight to the toggle screen.
     */
    fun installApk(activity: Activity, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AlertDialog.Builder(activity)
                .setTitle(R.string.update_perm_title)
                .setMessage(R.string.update_perm_desc)
                .setPositiveButton(R.string.update_perm_open_settings) { _, _ ->
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${activity.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        activity.startActivity(intent)
                    } catch (_: Exception) {
                        val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            activity.startActivity(fallback)
                        } catch (_: Exception) {
                        }
                    }
                }
                .setNegativeButton(R.string.btn_cancel, null)
                .show()
            return false
        }

        return try {
            val authority = "${activity.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(activity, authority, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getExistingDownloadedApk(context: Context, info: UpdateInfo): File? {
        val safeVersion = info.versionName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { info.versionCode.toString() }
        val file = File(File(context.cacheDir, UPDATE_DIR_NAME), "FloatCord-v$safeVersion.apk")
        return if (file.exists() && file.length() > 0L && (info.sizeBytes <= 0L || file.length() == info.sizeBytes)) {
            file
        } else {
            null
        }
    }

    private fun extractShortNotes(body: String): String {
        val lines = body.lines()
            .map { it.trim() }
            .filter {
                it.isNotBlank() &&
                    !it.startsWith("##") &&
                    !it.startsWith("versionCode", ignoreCase = true) &&
                    !it.startsWith("versionName", ignoreCase = true) &&
                    !it.startsWith("commit:", ignoreCase = true)
            }
            .take(3)
        return lines.joinToString("\n").take(220)
    }

    private fun postUpdateNotification(context: Context, info: UpdateInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(context, SettingsActivity::class.java).apply {
            putExtra(EXTRA_AUTO_PROMPT_UPDATE, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CordBubbleApp.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notif_bubble)
            .setContentTitle(context.getString(R.string.update_banner_title, info.versionName))
            .setContentText(context.getString(R.string.update_banner_desc))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .build()
        try {
            manager.notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
        }
    }
}
