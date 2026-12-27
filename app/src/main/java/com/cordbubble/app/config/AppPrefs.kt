package com.cordbubble.app.config

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

object AppPrefs {
    private const val PREFS_NAME = "cordbubble_prefs"
    private const val KEY_STYLE_JSON = "style_json"
    private const val KEY_DISCORD_UI_JSON = "discord_ui_json"
    private const val KEY_TAB_BAR_MODE = "tab_bar_mode"
    private const val KEY_POS_X_RATIO = "bubble_pos_x_ratio"
    private const val KEY_POS_Y_RATIO = "bubble_pos_y_ratio"
    private const val KEY_LOGGED_IN = "discord_logged_in"
    private const val KEY_RAM_MODE = "ram_mode"
    private const val KEY_COMPACT_CSS = "compact_css_enabled"
    private const val KEY_SAFE_MODE = "safe_mode_enabled"
    private const val KEY_DND_BADGE = "dnd_title_badge_enabled"
    private const val KEY_NOTIFY_ONLY_DM_PINNED = "notify_only_dm_and_pinned"
    private const val KEY_LAST_PATH = "last_discord_path"
    private const val KEY_MSG_PREVIEW_ENABLED = "msg_preview_enabled"
    private const val KEY_MSG_PREVIEW_DURATION = "msg_preview_duration_ms"
    private const val KEY_MSG_PREVIEW_MAX_LINES = "msg_preview_max_lines"
    private const val KEY_HIDE_PREVIEW_LANDSCAPE = "hide_preview_landscape"
    private const val KEY_SHOW_MINI_APP_BADGE = "show_mini_app_badge"
    private const val KEY_SHOW_RAM_CHIP = "show_ram_chip_on_panel"
    private const val KEY_HIBERNATE_MINUTES = "hibernate_minutes"
    private const val KEY_AUTO_HIBERNATE_LOW_MEM = "auto_hibernate_on_low_memory"
    private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
    private const val KEY_LANDSCAPE_PURE_CHAT = "landscape_pure_chat_only"
    private const val KEY_LANDSCAPE_SIDEBAR_RIGHT = "landscape_sidebar_on_right"
    private const val KEY_DESKTOP_MODE = "discord_desktop_mode"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check_time"
    private const val KEY_LAST_NOTIFIED_UPDATE_CODE = "last_notified_update_code"
    private const val KEY_CACHED_UPDATE_JSON = "cached_update_json"
    private const val KEY_PLUGIN_STATES_JSON = "plugin_states_json"
    private const val KEY_QUICK_CSS = "quick_css_text"
    private const val KEY_OTA_RULES_JSON = "ota_rules_json"
    private const val KEY_OTA_RULES_SYNC_MS = "ota_rules_sync_ms"
    private const val KEY_CORE_BOOT_CRASH_COUNT = "core_boot_crash_count"
    private const val KEY_PLUGIN_SETTINGS_JSON = "plugin_settings_json"
    private const val KEY_WALLPAPER_PATH = "chat_wallpaper_path"
    private const val KEY_THEME_STATE_JSON = "fc_theme_state_json"
    private const val KEY_USER_SCRIPT = "fc_user_script"
    private const val KEY_SAFE_SNAPSHOT_JSON = "fc_last_safe_snapshot_json"
    private const val KEY_ROLLBACK_DEADLINE_MS = "fc_rollback_deadline_ms"
    private const val KEY_LAUNCHER_WALL_VER = "fc_launcher_wall_ver"
    private const val KEY_CHAT_WALL_VER = "fc_chat_wall_ver"
    private const val KEY_CUSTOM_FONT_VER = "fc_custom_font_ver"
    private const val KEY_CUSTOM_FONT_EXT = "fc_custom_font_ext"
    private const val AVATAR_FILE_NAME = "custom_avatar.png"
    private const val WALLPAPER_FILE_NAME = "chat_wallpaper.jpg"

    private lateinit var prefs: SharedPreferences
    private lateinit var filesDir: File

    fun init(context: Context) {
        val app = context.applicationContext
        prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        filesDir = app.filesDir
    }

    var styleConfig: BubbleStyleConfig
        get() = BubbleStyleConfig.fromJson(prefs.getString(KEY_STYLE_JSON, null))
        set(value) {
            prefs.edit().putString(KEY_STYLE_JSON, value.clamped().toJson()).apply()
        }

    var discordUiConfig: DiscordUiConfig
        get() = DiscordUiConfig.fromJson(prefs.getString(KEY_DISCORD_UI_JSON, null))
        set(value) {
            prefs.edit().putString(KEY_DISCORD_UI_JSON, value.clamped().toJson()).apply()
        }

    var tabBarMode: TabBarMode
        get() = TabBarMode.fromKey(prefs.getString(KEY_TAB_BAR_MODE, TabBarMode.ALL.key))
        set(value) {
            prefs.edit().putString(KEY_TAB_BAR_MODE, value.key).apply()
        }

    var bubblePosXRatio: Float
        get() = prefs.getFloat(KEY_POS_X_RATIO, 1.0f).coerceIn(0f, 1f)
        set(value) {
            prefs.edit().putFloat(KEY_POS_X_RATIO, value.coerceIn(0f, 1f)).apply()
        }

    var bubblePosYRatio: Float
        get() = prefs.getFloat(KEY_POS_Y_RATIO, 0.34f).coerceIn(0.05f, 0.92f)
        set(value) {
            prefs.edit().putFloat(KEY_POS_Y_RATIO, value.coerceIn(0.05f, 0.92f)).apply()
        }

    var isLoggedInConfirmed: Boolean
        get() = prefs.getBoolean(KEY_LOGGED_IN, false)
        set(value) {
            prefs.edit().putBoolean(KEY_LOGGED_IN, value).apply()
        }

    var ramMode: RamMode
        get() = RamMode.fromKey(prefs.getString(KEY_RAM_MODE, RamMode.STANDBY.key))
        set(value) {
            prefs.edit().putString(KEY_RAM_MODE, value.key).apply()
        }

    var isCompactCssEnabled: Boolean
        get() = prefs.getBoolean(KEY_COMPACT_CSS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_COMPACT_CSS, value).apply()
        }

    var isSafeModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_SAFE_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SAFE_MODE, value).apply()
        }

    var isDndTitleBadgeEnabled: Boolean
        get() = prefs.getBoolean(KEY_DND_BADGE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_DND_BADGE, value).apply()
        }

    var notifyOnlyDmAndPinned: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_ONLY_DM_PINNED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_NOTIFY_ONLY_DM_PINNED, value).apply()
        }

    var lastDiscordPath: String
        get() = prefs.getString(KEY_LAST_PATH, "/channels/@me") ?: "/channels/@me"
        set(value) {
            if (value.startsWith("/")) {
                prefs.edit().putString(KEY_LAST_PATH, value).apply()
            }
        }

    var isMessagePreviewEnabled: Boolean
        get() = prefs.getBoolean(KEY_MSG_PREVIEW_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MSG_PREVIEW_ENABLED, value).apply()
        }

    var messagePreviewDurationMs: Long
        get() = prefs.getLong(KEY_MSG_PREVIEW_DURATION, 4000L).coerceIn(2500L, 6000L)
        set(value) {
            prefs.edit().putLong(KEY_MSG_PREVIEW_DURATION, value.coerceIn(2500L, 6000L)).apply()
        }

    var messagePreviewMaxLines: Int
        get() = prefs.getInt(KEY_MSG_PREVIEW_MAX_LINES, 3).coerceIn(2, 3)
        set(value) {
            prefs.edit().putInt(KEY_MSG_PREVIEW_MAX_LINES, value.coerceIn(2, 3)).apply()
        }

    var hidePreviewInLandscape: Boolean
        get() = prefs.getBoolean(KEY_HIDE_PREVIEW_LANDSCAPE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HIDE_PREVIEW_LANDSCAPE, value).apply()
        }

    var showMiniAppBadge: Boolean
        get() = prefs.getBoolean(KEY_SHOW_MINI_APP_BADGE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_MINI_APP_BADGE, value).apply()
        }

    var showRamChipOnPanel: Boolean
        get() = prefs.getBoolean(KEY_SHOW_RAM_CHIP, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_RAM_CHIP, value).apply()
        }

    /** Default 0 = auto-hibernate disabled so Discord stays alive when minimized. */
    var hibernateMinutes: Int
        get() = prefs.getInt(KEY_HIBERNATE_MINUTES, 0).coerceAtLeast(0)
        set(value) {
            prefs.edit().putInt(KEY_HIBERNATE_MINUTES, value.coerceAtLeast(0)).apply()
        }

    /** Default false = only manual "Xả RAM" or critical memory when user opts in. */
    var autoHibernateOnLowMemory: Boolean
        get() = prefs.getBoolean(KEY_AUTO_HIBERNATE_LOW_MEM, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_HIBERNATE_LOW_MEM, value).apply()
        }

    var lastChannelUrl: String
        get() = prefs.getString(KEY_LAST_CHANNEL_URL, "https://discord.com/channels/@me")
            ?.takeIf { it.startsWith("https://discord.com/channels") }
            ?: "https://discord.com/channels/@me"
        set(value) {
            if (value.startsWith("https://discord.com/channels")) {
                prefs.edit().putString(KEY_LAST_CHANNEL_URL, value).apply()
            }
        }

    var landscapePureChatOnly: Boolean
        get() = prefs.getBoolean(KEY_LANDSCAPE_PURE_CHAT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_LANDSCAPE_PURE_CHAT, value).apply()
        }

    var landscapeSidebarOnRight: Boolean
        get() = prefs.getBoolean(KEY_LANDSCAPE_SIDEBAR_RIGHT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_LANDSCAPE_SIDEBAR_RIGHT, value).apply()
        }

    var isDesktopMode: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DESKTOP_MODE, value).apply()
        }

    var lastUpdateCheckTime: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()
        }

    var lastNotifiedUpdateVersionCode: Int
        get() = prefs.getInt(KEY_LAST_NOTIFIED_UPDATE_CODE, 0)
        set(value) {
            prefs.edit().putInt(KEY_LAST_NOTIFIED_UPDATE_CODE, value).apply()
        }

    var cachedUpdateJson: String?
        get() = prefs.getString(KEY_CACHED_UPDATE_JSON, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_CACHED_UPDATE_JSON).apply()
            } else {
                prefs.edit().putString(KEY_CACHED_UPDATE_JSON, value).apply()
            }
        }

    var pluginStatesJson: String?
        get() = prefs.getString(KEY_PLUGIN_STATES_JSON, null)
        set(value) {
            prefs.edit().putString(KEY_PLUGIN_STATES_JSON, value ?: "{}").apply()
        }

    var quickCssText: String
        get() = prefs.getString(KEY_QUICK_CSS, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_QUICK_CSS, value).apply()
        }

    var userScriptText: String
        get() = prefs.getString(KEY_USER_SCRIPT, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_USER_SCRIPT, value).apply()
        }

    var themeStateJson: String?
        get() = prefs.getString(KEY_THEME_STATE_JSON, null)
        set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove(KEY_THEME_STATE_JSON).apply()
            else prefs.edit().putString(KEY_THEME_STATE_JSON, value).apply()
        }

    var lastSafeSnapshotJson: String?
        get() = prefs.getString(KEY_SAFE_SNAPSHOT_JSON, null)
        set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove(KEY_SAFE_SNAPSHOT_JSON).apply()
            else prefs.edit().putString(KEY_SAFE_SNAPSHOT_JSON, value).apply()
        }

    var pendingRollbackDeadlineMs: Long
        get() = prefs.getLong(KEY_ROLLBACK_DEADLINE_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_ROLLBACK_DEADLINE_MS, value).apply()
        }

    var launcherWallpaperVersion: Long
        get() = prefs.getLong(KEY_LAUNCHER_WALL_VER, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAUNCHER_WALL_VER, value).apply()
        }

    var chatWallpaperVersion: Long
        get() = prefs.getLong(KEY_CHAT_WALL_VER, 0L)
        set(value) {
            prefs.edit().putLong(KEY_CHAT_WALL_VER, value).apply()
        }

    var customFontVersion: Long
        get() = prefs.getLong(KEY_CUSTOM_FONT_VER, 0L)
        set(value) {
            prefs.edit().putLong(KEY_CUSTOM_FONT_VER, value).apply()
        }

    var customFontExt: String
        get() = prefs.getString(KEY_CUSTOM_FONT_EXT, "ttf") ?: "ttf"
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_FONT_EXT, value).apply()
        }

    fun appFilesDir(): File = filesDir

    var cachedOtaRulesJson: String?
        get() = prefs.getString(KEY_OTA_RULES_JSON, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_OTA_RULES_JSON).apply()
            } else {
                prefs.edit().putString(KEY_OTA_RULES_JSON, value).apply()
            }
        }

    var lastOtaRulesSyncMs: Long
        get() = prefs.getLong(KEY_OTA_RULES_SYNC_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_OTA_RULES_SYNC_MS, value).apply()
        }

    var coreBootCrashCount: Int
        get() = prefs.getInt(KEY_CORE_BOOT_CRASH_COUNT, 0).coerceAtLeast(0)
        set(value) {
            prefs.edit().putInt(KEY_CORE_BOOT_CRASH_COUNT, value.coerceAtLeast(0)).apply()
        }

    var pluginSettingsJson: String
        get() = prefs.getString(KEY_PLUGIN_SETTINGS_JSON, null) ?: "{}"
        set(value) {
            prefs.edit().putString(KEY_PLUGIN_SETTINGS_JSON, value).apply()
        }

    var chatWallpaperPath: String?
        get() = prefs.getString(KEY_WALLPAPER_PATH, null)?.takeIf { File(it).exists() }
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_WALLPAPER_PATH).apply()
            } else {
                prefs.edit().putString(KEY_WALLPAPER_PATH, value).apply()
            }
        }

    fun getPluginSettingsObject(): org.json.JSONObject {
        val obj = try {
            org.json.JSONObject(pluginSettingsJson)
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        if (!obj.has("quickReactEmoji")) obj.put("quickReactEmoji", "👍")
        if (!obj.has("noReplyMentionExceptions")) obj.put("noReplyMentionExceptions", "")
        if (!obj.has("quickMacros")) {
            obj.put("quickMacros", org.json.JSONObject().apply {
                put(";dc", "https://discord.gg/")
                put("/shrug", "¯\\_(ツ)_/¯")
                put(";ok", "Ok bạn ơi!")
            }.toString())
        }
        if (!obj.has("keywords")) obj.put("keywords", "")
        if (!obj.has("softIgnoreList")) obj.put("softIgnoreList", "")
        if (!obj.has("localNicknames")) obj.put("localNicknames", "{}")
        if (!obj.has("timestampMode")) obj.put("timestampMode", "24h")
        if (!obj.has("fontFamily")) obj.put("fontFamily", "system")
        if (!obj.has("messageRadiusPx")) obj.put("messageRadiusPx", 8)
        if (!obj.has("wallpaperDimPercent")) obj.put("wallpaperDimPercent", 55)
        if (!obj.has("wallpaperBlurPx")) obj.put("wallpaperBlurPx", 2)
        if (!obj.has("privacyBlurActive")) obj.put("privacyBlurActive", false)
        if (!obj.has("readOnlyLockActive")) obj.put("readOnlyLockActive", false)
        return obj
    }

    fun updatePluginSettings(mutator: (org.json.JSONObject) -> Unit) {
        val obj = getPluginSettingsObject()
        mutator(obj)
        pluginSettingsJson = obj.toString()
    }

    fun saveChatWallpaperFromUri(context: Context, uri: Uri, blurPx: Int = 0): String? {
        val saved = com.cordbubble.app.core.theme.WallpaperEngine.saveChatWallpaperFromUri(context, uri, blurPx)
        if (saved != null) {
            chatWallpaperPath = saved
        }
        return saved
    }

    fun clearChatWallpaper() {
        com.cordbubble.app.core.theme.WallpaperEngine.clearChatWallpaper(contextFilesDir = filesDir)
        chatWallpaperPath = null
    }

    fun getChatWallpaperLocalUrl(): String? {
        val file = com.cordbubble.app.core.theme.WallpaperEngine.getChatWallpaperFile(filesDir) ?: return null
        val ver = chatWallpaperVersion.takeIf { it > 0L } ?: file.lastModified()
        return "https://discord.com/__fc_local__/chat_wallpaper.jpg?v=$ver"
    }

    fun getEnabledPluginsMap(): MutableMap<String, Boolean> {
        val map = com.cordbubble.app.core.patcher.PluginCatalog.defaultEnabledMap().toMutableMap()
        val raw = pluginStatesJson
        if (!raw.isNullOrBlank()) {
            try {
                val obj = org.json.JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = obj.optBoolean(k, map[k] ?: false)
                }
            } catch (_: Exception) {
            }
        }
        return map
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val map = getEnabledPluginsMap()
        map[pluginId] = enabled
        val obj = org.json.JSONObject()
        for ((k, v) in map) obj.put(k, v)
        pluginStatesJson = obj.toString()
    }

    fun effectiveCompactCssEnabled(): Boolean = isCompactCssEnabled && !isSafeModeEnabled

    fun effectiveDynamicUiEnabled(): Boolean = !isSafeModeEnabled

    fun saveCustomAvatarFromUri(context: Context, uri: Uri): String? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val maxDim = 512
            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDim * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val side = minOf(rawBitmap.width, rawBitmap.height)
            val cropX = (rawBitmap.width - side) / 2
            val cropY = (rawBitmap.height - side) / 2
            val square = Bitmap.createBitmap(rawBitmap, cropX, cropY, side, side)
            val finalSide = minOf(side, 192)
            val scaled = if (side != finalSide) {
                Bitmap.createScaledBitmap(square, finalSide, finalSide, true)
            } else {
                square
            }

            val targetFile = File(filesDir, AVATAR_FILE_NAME)
            FileOutputStream(targetFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 92, out)
            }

            if (scaled !== square) scaled.recycle()
            if (square !== rawBitmap) square.recycle()
            rawBitmap.recycle()

            targetFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    fun clearCustomAvatar() {
        val file = File(filesDir, AVATAR_FILE_NAME)
        if (file.exists()) {
            file.delete()
        }
        styleConfig = styleConfig.copy(customAvatarPath = null)
    }

    fun loadCustomAvatarBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }
}
