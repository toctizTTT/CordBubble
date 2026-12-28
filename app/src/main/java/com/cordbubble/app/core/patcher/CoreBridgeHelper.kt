package com.cordbubble.app.core.patcher

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleStyleConfig
import com.cordbubble.app.config.DiscordUiConfig
import com.cordbubble.app.config.RamMode
import com.cordbubble.app.config.TabBarMode
import com.cordbubble.app.core.prefs.PinnedChannel
import com.cordbubble.app.core.prefs.PinnedChannelStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Pure Kotlin helper backing Phase 2 Native <-> WebView bridges:
 * - ClearURLs & FixMediaLinks
 * - Material You dynamic accent resolution (API 31+)
 * - InlineTranslate (CSP-safe public HTTP GET, zero tokens sent)
 * - DownloadManager save for images & .ogg voice notes
 * - Clipboard image staging (user-gesture only)
 * - Full JSON config backup & restore
 */
object CoreBridgeHelper {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val TRACKING_PARAM_PREFIXES = listOf("utm_", "mc_", "mtm_", "pk_", "oly_")
    private val TRACKING_PARAM_KEYS = setOf(
        "si", "fbclid", "gclid", "dclid", "msclkid", "igsh", "igshid", "ref", "ref_src",
        "ref_url", "spm", "feature", "s", "t", "share_id", "ab_channel"
    )

    fun cleanTrackingUrl(
        rawUrl: String,
        clearUrls: Boolean = AppPrefs.getEnabledPluginsMap()["ClearURLs"] != false,
        fixMedia: Boolean = AppPrefs.getEnabledPluginsMap()["FixMediaLinks"] == true
    ): String {
        if (rawUrl.isBlank()) return rawUrl
        return try {
            val uri = Uri.parse(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return rawUrl
            if (scheme != "http" && scheme != "https") return rawUrl

            var host = uri.host.orEmpty()
            if (fixMedia) {
                val lower = host.lowercase()
                host = when {
                    lower == "x.com" || lower == "www.x.com" || lower == "twitter.com" || lower == "www.twitter.com" -> "fxtwitter.com"
                    lower == "tiktok.com" || lower == "www.tiktok.com" -> "vxtiktok.com"
                    lower == "instagram.com" || lower == "www.instagram.com" -> "ddinstagram.com"
                    else -> host
                }
            }

            val builder = uri.buildUpon().authority(host)
            if (clearUrls && uri.queryParameterNames.isNotEmpty()) {
                builder.clearQuery()
                for (name in uri.queryParameterNames) {
                    val low = name.lowercase()
                    val drop = low in TRACKING_PARAM_KEYS || TRACKING_PARAM_PREFIXES.any { low.startsWith(it) }
                    if (!drop) {
                        for (value in uri.getQueryParameters(name)) {
                            builder.appendQueryParameter(name, value)
                        }
                    }
                }
            }
            builder.build().toString()
        } catch (_: Exception) {
            rawUrl
        }
    }

    fun resolveDynamicAccentColor(context: Context, fallback: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                ContextCompat.getColor(context, android.R.color.system_accent1_500)
            } catch (_: Exception) {
                fallback
            }
        }
        return fallback
    }

    fun saveMediaToDownloads(context: Context, rawUrl: String, suggestedName: String?): Boolean {
        val uri = try { Uri.parse(rawUrl) } catch (_: Exception) { return false }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host.orEmpty().lowercase()
        val allowed = host.endsWith("discordapp.com") || host.endsWith("discordapp.net") ||
            host.endsWith("discord.com") || host.endsWith("storage.googleapis.com")
        if (!allowed) return false

        val cleanName = (suggestedName.orEmpty().ifBlank {
            uri.lastPathSegment.orEmpty().ifBlank { "floatcord_${System.currentTimeMillis()}" }
        }).replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)

        return try {
            val req = DownloadManager.Request(uri)
                .setTitle(cleanName)
                .setDescription("FloatCord")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, cleanName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return false
            dm.enqueue(req)
            mainHandler.post {
                Toast.makeText(context.applicationContext, "Đang tải tệp: $cleanName", Toast.LENGTH_SHORT).show()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun translateTextAsync(
        text: String,
        targetLang: String = "vi",
        onResult: (ok: Boolean, translated: String) -> Unit
    ) {
        val trimmed = text.trim().take(1200)
        if (trimmed.isEmpty()) {
            onResult(false, "")
            return
        }
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val url = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7_000
                    readTimeout = 7_000
                    setRequestProperty("User-Agent", "Mozilla/5.0 CordBubble")
                }
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val outer = JSONArray(raw)
                val sentences = outer.optJSONArray(0) ?: JSONArray()
                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val part = sentences.optJSONArray(i)?.optString(0).orEmpty()
                    sb.append(part)
                }
                val result = sb.toString().trim()
                mainHandler.post {
                    onResult(result.isNotEmpty(), result)
                }
            } catch (_: Exception) {
                mainHandler.post {
                    onResult(false, "Không dịch được tin nhắn lúc này.")
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }
    }

    fun readClipboardImageMeta(context: Context): Pair<Uri, String>? {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            val uri = clip.getItemAt(0)?.uri ?: return null
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            if (!mime.startsWith("image/")) return null
            uri to mime
        } catch (_: Exception) {
            null
        }
    }

    fun encodeClipboardImageBase64(context: Context, uri: Uri, onReady: (base64: String?, mime: String) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    mainHandler.post { onReady(null, "image/jpeg") }
                    return@execute
                }
                var sample = 1
                while (max(bounds.outWidth / sample, bounds.outHeight / sample) > 1280 * 2) sample *= 2
                val bmp = appContext.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: run {
                    mainHandler.post { onReady(null, "image/jpeg") }
                    return@execute
                }
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                bmp.recycle()
                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                mainHandler.post { onReady(b64, "image/jpeg") }
            } catch (_: Exception) {
                mainHandler.post { onReady(null, "image/jpeg") }
            }
        }
    }

    data class BackupRestoreResult(
        val ok: Boolean,
        val pendingUserScript: String? = null
    )

    fun buildFullBackupJson(): String {
        val pluginsObj = JSONObject()
        AppPrefs.getEnabledPluginsMap().forEach { (k, v) -> pluginsObj.put(k, v) }
        val pinnedArr = JSONArray()
        PinnedChannelStore.getAll().forEach { ch ->
            pinnedArr.put(JSONObject().apply {
                put("id", ch.id)
                put("name", ch.name)
                put("url", ch.url)
                put("iconUrl", ch.iconUrl ?: JSONObject.NULL)
                put("isDefault", ch.isDefault)
                put("order", ch.order)
            })
        }
        val themeState = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        return JSONObject().apply {
            put("backupVersion", 2)
            put("exportedAt", System.currentTimeMillis())
            put("styleConfig", JSONObject(AppPrefs.styleConfig.toJson()))
            put("discordUiConfig", JSONObject(AppPrefs.discordUiConfig.toJson()))
            put("themeState", JSONObject(themeState.toJson()))
            put("enabledPlugins", pluginsObj)
            put("pluginSettings", AppPrefs.getPluginSettingsObject())
            put("quickCss", AppPrefs.quickCssText)
            if (AppPrefs.userScriptText.isNotBlank()) {
                put("userScript", AppPrefs.userScriptText)
            }
            put("pinnedChannels", pinnedArr)
            put("tabBarMode", AppPrefs.tabBarMode.key)
            put("ramMode", AppPrefs.ramMode.key)
            put("isDesktopMode", AppPrefs.isDesktopMode)
            put("isCompactCssEnabled", AppPrefs.isCompactCssEnabled)
            put("isDndTitleBadgeEnabled", AppPrefs.isDndTitleBadgeEnabled)
            put("notifyOnlyDmAndPinned", AppPrefs.notifyOnlyDmAndPinned)
            put("showRamChipOnPanel", AppPrefs.showRamChipOnPanel)
            put("hibernateMinutes", AppPrefs.hibernateMinutes)
            put("autoHibernateOnLowMemory", AppPrefs.autoHibernateOnLowMemory)
            put("isMessagePreviewEnabled", AppPrefs.isMessagePreviewEnabled)
            put("messagePreviewDurationMs", AppPrefs.messagePreviewDurationMs)
            put("messagePreviewMaxLines", AppPrefs.messagePreviewMaxLines)
            put("hidePreviewInLandscape", AppPrefs.hidePreviewInLandscape)
            put("showMiniAppBadge", AppPrefs.showMiniAppBadge)
            put("landscapePureChatOnly", AppPrefs.landscapePureChatOnly)
            put("landscapeSidebarOnRight", AppPrefs.landscapeSidebarOnRight)
        }.toString(2)
    }

    fun restoreFullBackupJson(rawJson: String): Boolean =
        restoreFullBackupJsonWithScriptCheck(rawJson, allowUserScript = false).ok

    fun restoreFullBackupJsonWithScriptCheck(
        rawJson: String,
        allowUserScript: Boolean = false
    ): BackupRestoreResult {
        return try {
            val root = JSONObject(rawJson)
            if (!root.has("backupVersion")) return BackupRestoreResult(false)
            root.optJSONObject("styleConfig")?.let {
                AppPrefs.styleConfig = BubbleStyleConfig.fromJson(it.toString()).copy(
                    customAvatarPath = AppPrefs.styleConfig.customAvatarPath
                )
            }
            root.optJSONObject("discordUiConfig")?.let {
                AppPrefs.discordUiConfig = DiscordUiConfig.fromJson(it.toString())
            }
            root.optJSONObject("enabledPlugins")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    AppPrefs.setPluginEnabled(k, obj.optBoolean(k, false))
                }
            }
            root.optJSONObject("pluginSettings")?.let {
                AppPrefs.pluginSettingsJson = it.toString()
            }
            root.optJSONObject("themeState")?.let { tsObj ->
                var restored = com.cordbubble.app.core.theme.FloatCordThemeState.fromJsonSafe(tsObj.toString())
                val filesDir = AppPrefs.appFilesDir()
                val hasCustomFont = com.cordbubble.app.core.theme.FontEngine.hasCustomFont(filesDir)
                val hasChatWall = com.cordbubble.app.core.theme.WallpaperEngine.getChatWallpaperFile(filesDir) != null
                if (restored.font.family == "custom" && !hasCustomFont) {
                    restored = restored.copy(font = restored.font.copy(family = "system"))
                }
                if (!hasChatWall) {
                    AppPrefs.setPluginEnabled("CustomChatWallpaper", false)
                }
                com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(restored)
            }
            if (root.has("quickCss")) AppPrefs.quickCssText = root.optString("quickCss", "")
            val rawScript = if (root.has("userScript")) root.optString("userScript", "").trim() else ""
            val quarantined = if (rawScript.isNotEmpty() && !allowUserScript) {
                rawScript
            } else {
                if (allowUserScript && root.has("userScript")) {
                    AppPrefs.userScriptText = rawScript
                }
                null
            }
            root.optJSONArray("pinnedChannels")?.let { arr ->
                val list = mutableListOf<PinnedChannel>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = PinnedChannelStore.normalizeDiscordChannelUrl(o.optString("url")) ?: continue
                    val name = PinnedChannelStore.cleanTitle(o.optString("name", "Kênh"))
                    val icon = if (o.isNull("iconUrl")) null else o.optString("iconUrl").takeIf { it.isNotBlank() }
                    list.add(
                        PinnedChannel(
                            id = o.optString("id", "ch_$i"),
                            name = name,
                            url = url,
                            iconUrl = icon,
                            isDefault = o.optBoolean("isDefault", false),
                            order = o.optInt("order", i)
                        )
                    )
                }
                PinnedChannelStore.saveAll(list)
            }
            if (root.has("tabBarMode")) AppPrefs.tabBarMode = TabBarMode.fromKey(root.optString("tabBarMode"))
            if (root.has("ramMode")) AppPrefs.ramMode = RamMode.fromKey(root.optString("ramMode"))
            if (root.has("isDesktopMode")) AppPrefs.isDesktopMode = root.optBoolean("isDesktopMode", false)
            if (root.has("isCompactCssEnabled")) AppPrefs.isCompactCssEnabled = root.optBoolean("isCompactCssEnabled", true)
            if (root.has("isDndTitleBadgeEnabled")) AppPrefs.isDndTitleBadgeEnabled = root.optBoolean("isDndTitleBadgeEnabled", true)
            if (root.has("notifyOnlyDmAndPinned")) AppPrefs.notifyOnlyDmAndPinned = root.optBoolean("notifyOnlyDmAndPinned", true)
            if (root.has("showRamChipOnPanel")) AppPrefs.showRamChipOnPanel = root.optBoolean("showRamChipOnPanel", true)
            if (root.has("hibernateMinutes")) AppPrefs.hibernateMinutes = root.optInt("hibernateMinutes", 0)
            if (root.has("autoHibernateOnLowMemory")) AppPrefs.autoHibernateOnLowMemory = root.optBoolean("autoHibernateOnLowMemory", false)
            if (root.has("isMessagePreviewEnabled")) AppPrefs.isMessagePreviewEnabled = root.optBoolean("isMessagePreviewEnabled", true)
            if (root.has("messagePreviewDurationMs")) AppPrefs.messagePreviewDurationMs = root.optLong("messagePreviewDurationMs", 4000L)
            if (root.has("messagePreviewMaxLines")) AppPrefs.messagePreviewMaxLines = root.optInt("messagePreviewMaxLines", 3)
            if (root.has("hidePreviewInLandscape")) AppPrefs.hidePreviewInLandscape = root.optBoolean("hidePreviewInLandscape", false)
            if (root.has("showMiniAppBadge")) AppPrefs.showMiniAppBadge = root.optBoolean("showMiniAppBadge", true)
            if (root.has("landscapePureChatOnly")) AppPrefs.landscapePureChatOnly = root.optBoolean("landscapePureChatOnly", false)
            if (root.has("landscapeSidebarOnRight")) AppPrefs.landscapeSidebarOnRight = root.optBoolean("landscapeSidebarOnRight", false)
            BackupRestoreResult(ok = true, pendingUserScript = quarantined)
        } catch (_: Exception) {
            BackupRestoreResult(false)
        }
    }
}
