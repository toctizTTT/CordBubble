package com.cordbubble.app.core.theme

import android.content.Context
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleShape
import com.cordbubble.app.config.BubbleStyleConfig
import com.cordbubble.app.config.DiscordInnerTheme
import org.json.JSONObject

enum class WallpaperPattern(val key: String, val labelVi: String) {
    NONE("NONE", "Trơn"),
    DOT_GRID("DOT_GRID", "Chấm lưới"),
    FINE_GRID("FINE_GRID", "Kẻ ô mảnh"),
    SCANLINE("SCANLINE", "Sọc ngang nhẹ");

    companion object {
        fun fromKey(key: String?): WallpaperPattern =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: NONE
    }
}

data class WallpaperConfig(
    val pattern: WallpaperPattern = WallpaperPattern.NONE,
    val syncWallpaper: Boolean = true,
    val launcherDimPercent: Int = 55,
    val launcherBlurPx: Int = 4,
    val chatDimPercent: Int = 60,
    val chatBlurPx: Int = 2
) {
    fun clamped(): WallpaperConfig = copy(
        launcherDimPercent = launcherDimPercent.coerceIn(0, 85),
        launcherBlurPx = launcherBlurPx.coerceIn(0, 16),
        chatDimPercent = chatDimPercent.coerceIn(0, 85),
        chatBlurPx = chatBlurPx.coerceIn(0, 16)
    )
}

data class FontConfig(
    val family: String = "system",
    val scalePercent: Int = 95,
    val messageRadiusPx: Int = 8
) {
    fun clamped(): FontConfig = copy(
        family = family.lowercase().takeIf { it in VALID_FAMILIES } ?: "system",
        scalePercent = scalePercent.coerceIn(80, 130),
        messageRadiusPx = messageRadiusPx.coerceIn(0, 20)
    )

    companion object {
        val VALID_FAMILIES = setOf("system", "sans", "serif", "mono", "custom")
    }
}

data class ThemeImportResult(
    val state: FloatCordThemeState?,
    val pendingUserScript: String? = null,
    val error: String? = null
)

/**
 * Unified FloatCord Theme State (schemaVersion = 2, format = "floatcord-theme").
 * Backward-compatible with legacy .cbtheme.json and schemaVersion = 1 backups.
 */
data class FloatCordThemeState(
    val name: String = "Swiss Obsidian",
    val themePackId: String = ThemePackCatalog.DEFAULT_PACK_ID,
    val customColors: CustomThemeColors = CustomThemeColors(),
    val archetype: UiArchetype = UiArchetype.SWISS_GRID,
    val wallpaper: WallpaperConfig = WallpaperConfig(),
    val font: FontConfig = FontConfig()
) {
    fun resolveTokens(context: Context): ThemeTokens =
        ThemePackCatalog.resolve(context, themePackId, customColors)

    fun toJson(): String = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("format", FORMAT_ID)
        put("name", name)
        put("themePackId", themePackId)
        put("customColors", JSONObject().apply {
            put("isLight", customColors.isLight)
            put("canvas", customColors.canvasHex)
            put("surface", customColors.surfaceHex)
            put("accent", customColors.accentHex)
            put("textPrimary", customColors.textPrimaryHex)
        })
        put("archetype", archetype.key)
        put("wallpaper", JSONObject().apply {
            put("pattern", wallpaper.pattern.key)
            put("syncWallpaper", wallpaper.syncWallpaper)
            put("launcherDimPercent", wallpaper.launcherDimPercent)
            put("launcherBlurPx", wallpaper.launcherBlurPx)
            put("chatDimPercent", wallpaper.chatDimPercent)
            put("chatBlurPx", wallpaper.chatBlurPx)
        })
        put("font", JSONObject().apply {
            put("family", font.family)
            put("scalePercent", font.scalePercent)
            put("messageRadiusPx", font.messageRadiusPx)
        })
    }.toString()

    fun toExportJson(
        style: BubbleStyleConfig = AppPrefs.styleConfig,
        quickCss: String = AppPrefs.quickCssText,
        userScript: String = AppPrefs.userScriptText,
        enabledPlugins: Map<String, Boolean> = AppPrefs.getEnabledPluginsMap(),
        includeUserScript: Boolean = false
    ): String {
        val base = JSONObject(toJson())
        base.put("bubble", JSONObject().apply {
            put("shape", style.shape.key)
            put("sizeDp", style.sizeDp)
            put("borderWidthDp", style.borderWidthDp)
            put("borderColor", String.format("#%06X", 0xFFFFFF and style.borderColorStart))
            put("fillColor", String.format("#%06X", 0xFFFFFF and style.bubbleFillColor))
        })
        base.put("quickCss", quickCss)
        if (includeUserScript && userScript.isNotBlank()) {
            base.put("userScript", userScript)
        }
        val pObj = JSONObject()
        enabledPlugins.forEach { (k, v) -> pObj.put(k, v) }
        base.put("enabledPlugins", pObj)
        return base.toString(2)
    }

    companion object {
        const val SCHEMA_VERSION = 2
        const val FORMAT_ID = "floatcord-theme"

        fun loadCurrent(): FloatCordThemeState = fromJsonSafe(AppPrefs.themeStateJson)

        fun saveCurrent(state: FloatCordThemeState) {
            AppPrefs.themeStateJson = state.toJson()
            // Sync font & wallpaper fields into plugin settings & DiscordUiConfig for zero split-state
            AppPrefs.updatePluginSettings {
                it.put("fontFamily", state.font.family)
                it.put("messageRadiusPx", state.font.messageRadiusPx)
                it.put("wallpaperDimPercent", state.wallpaper.chatDimPercent)
                it.put("wallpaperBlurPx", state.wallpaper.chatBlurPx)
            }
            AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(
                messageFontScalePercent = state.font.scalePercent.coerceIn(80, 130)
            )
            if (state.archetype.chatBubbleMode) {
                AppPrefs.setPluginEnabled("TrueBubbleLayout", true)
            }
        }

        fun fromJsonSafe(raw: String?): FloatCordThemeState {
            if (raw.isNullOrBlank()) return migrateFromLegacyPrefs()
            return try {
                parse(raw)
            } catch (_: Exception) {
                migrateFromLegacyPrefs()
            }
        }

        private fun migrateFromLegacyPrefs(): FloatCordThemeState {
            val packId = when (AppPrefs.discordUiConfig.innerTheme) {
                DiscordInnerTheme.AMOLED_BLACK -> "amoled_pure"
                DiscordInnerTheme.MIDNIGHT -> "tokyo_night"
                DiscordInnerTheme.SOFT_DARK -> "discord_charcoal"
                DiscordInnerTheme.DEFAULT -> ThemePackCatalog.DEFAULT_PACK_ID
            }
            val ps = AppPrefs.getPluginSettingsObject()
            return FloatCordThemeState(
                themePackId = packId,
                font = FontConfig(
                    family = ps.optString("fontFamily", "system"),
                    scalePercent = AppPrefs.discordUiConfig.messageFontScalePercent,
                    messageRadiusPx = ps.optInt("messageRadiusPx", 8)
                ).clamped(),
                wallpaper = WallpaperConfig(
                    chatDimPercent = ps.optInt("wallpaperDimPercent", 60),
                    chatBlurPx = ps.optInt("wallpaperBlurPx", 2)
                ).clamped()
            )
        }

        private fun parse(raw: String): FloatCordThemeState {
            val obj = JSONObject(raw)
            val customObj = obj.optJSONObject("customColors")
            val custom = if (customObj != null) {
                CustomThemeColors(
                    isLight = customObj.optBoolean("isLight", false),
                    canvasHex = customObj.optString("canvas", "#0A0A0A"),
                    surfaceHex = customObj.optString("surface", "#141414"),
                    accentHex = customObj.optString("accent", "#E31B1B"),
                    textPrimaryHex = customObj.optString("textPrimary", "#FAFAFA")
                )
            } else CustomThemeColors()
            val wallObj = obj.optJSONObject("wallpaper")
            val wallpaper = if (wallObj != null) {
                WallpaperConfig(
                    pattern = WallpaperPattern.fromKey(wallObj.optString("pattern", "NONE")),
                    syncWallpaper = wallObj.optBoolean("syncWallpaper", true),
                    launcherDimPercent = wallObj.optInt("launcherDimPercent", 55),
                    launcherBlurPx = wallObj.optInt("launcherBlurPx", 4),
                    chatDimPercent = wallObj.optInt("chatDimPercent", 60),
                    chatBlurPx = wallObj.optInt("chatBlurPx", 2)
                ).clamped()
            } else WallpaperConfig()
            val fontObj = obj.optJSONObject("font")
            val font = if (fontObj != null) {
                FontConfig(
                    family = fontObj.optString("family", "system"),
                    scalePercent = fontObj.optInt("scalePercent", 95),
                    messageRadiusPx = fontObj.optInt("messageRadiusPx", 8)
                ).clamped()
            } else FontConfig()

            return FloatCordThemeState(
                name = obj.optString("name", "FloatCord Theme").take(64),
                themePackId = obj.optString("themePackId", ThemePackCatalog.DEFAULT_PACK_ID),
                customColors = custom,
                archetype = UiArchetype.fromKey(obj.optString("archetype", "SWISS_GRID")),
                wallpaper = wallpaper,
                font = font
            )
        }

        /**
         * Validates and applies an imported .fctheme.json / .cbtheme.json / v1 JSON string.
         * Never auto-persists or executes userScript unless allowUserScript = true.
         */
        fun importAndValidate(rawJson: String, allowUserScript: Boolean = false): ThemeImportResult {
            return try {
                val obj = JSONObject(rawJson)
                val customObj = obj.optJSONObject("customColors")
                if (customObj != null) {
                    listOf("canvas", "surface", "accent", "textPrimary").forEach { key ->
                        val hex = customObj.optString(key, "")
                        if (hex.isNotBlank() && !ThemeTokens.isValidHex(hex)) {
                            return ThemeImportResult(null, null, "Mã màu '$key' chưa đúng định dạng #RRGGBB.")
                        }
                    }
                }
                val parsed = parse(rawJson)
                saveCurrent(parsed)

                // Optional bubble overrides
                obj.optJSONObject("bubble")?.let { b ->
                    val cur = AppPrefs.styleConfig
                    val borderHex = b.optString("borderColor", "")
                    val fillHex = b.optString("fillColor", "")
                    AppPrefs.styleConfig = cur.copy(
                        shape = if (b.has("shape")) BubbleShape.fromKey(b.optString("shape")) else cur.shape,
                        sizeDp = if (b.has("sizeDp")) b.optInt("sizeDp", cur.sizeDp) else cur.sizeDp,
                        borderWidthDp = if (b.has("borderWidthDp")) b.optInt("borderWidthDp", cur.borderWidthDp) else cur.borderWidthDp,
                        borderColorStart = if (ThemeTokens.isValidHex(borderHex)) ThemeTokens.parseHex(borderHex, cur.borderColorStart) else cur.borderColorStart,
                        borderColorEnd = if (ThemeTokens.isValidHex(borderHex)) ThemeTokens.parseHex(borderHex, cur.borderColorEnd) else cur.borderColorEnd,
                        bubbleFillColor = if (ThemeTokens.isValidHex(fillHex)) ThemeTokens.parseHex(fillHex, cur.bubbleFillColor) else cur.bubbleFillColor
                    ).clamped()
                }
                if (obj.has("quickCss")) AppPrefs.quickCssText = obj.optString("quickCss", "")
                val rawScript = if (obj.has("userScript")) obj.optString("userScript", "").trim() else ""
                val quarantinedScript = if (rawScript.isNotEmpty() && !allowUserScript) {
                    rawScript
                } else {
                    if (allowUserScript && obj.has("userScript")) {
                        AppPrefs.userScriptText = rawScript
                    }
                    null
                }
                obj.optJSONObject("enabledPlugins")?.let { pObj ->
                    val keys = pObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        AppPrefs.setPluginEnabled(k, pObj.optBoolean(k, false))
                    }
                }
                ThemeImportResult(state = parsed, pendingUserScript = quarantinedScript, error = null)
            } catch (_: Exception) {
                ThemeImportResult(null, null, "Tệp giao diện không đúng cú pháp JSON.")
            }
        }
    }
}
