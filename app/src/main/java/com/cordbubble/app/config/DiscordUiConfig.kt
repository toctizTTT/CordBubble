package com.cordbubble.app.config

import android.graphics.Color
import org.json.JSONObject

enum class DiscordInnerTheme(val key: String) {
    DEFAULT("default"),
    AMOLED_BLACK("amoled"),
    SOFT_DARK("soft_dark"),
    MIDNIGHT("midnight");

    fun opaqueBgInt(): Int = when (this) {
        DEFAULT -> Color.parseColor("#FF313338")
        AMOLED_BLACK -> Color.parseColor("#FF000000")
        SOFT_DARK -> Color.parseColor("#FF18191C")
        MIDNIGHT -> Color.parseColor("#FF0F172A")
    }

    fun opaqueBgHex(): String = when (this) {
        DEFAULT -> "#313338"
        AMOLED_BLACK -> "#000000"
        SOFT_DARK -> "#18191C"
        MIDNIGHT -> "#0F172A"
    }

    fun opaqueInputHex(): String = when (this) {
        DEFAULT -> "#383A40"
        AMOLED_BLACK -> "#111214"
        SOFT_DARK -> "#23252A"
        MIDNIGHT -> "#1E293B"
    }

    companion object {
        fun fromKey(key: String?): DiscordInnerTheme =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

enum class MessageDensity(val key: String) {
    COMPACT("compact"),
    BALANCED("balanced"),
    COMFORTABLE("comfortable");

    companion object {
        fun fromKey(key: String?): MessageDensity =
            entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

enum class TabBarMode(val key: String) {
    ALL("all"),
    PINNED_ONLY("pinned_only"),
    HIDDEN("hidden");

    companion object {
        fun fromKey(key: String?): TabBarMode =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

data class DiscordUiConfig(
    val schemaVersion: Int = SCHEMA_VERSION,
    val innerTheme: DiscordInnerTheme = DiscordInnerTheme.DEFAULT,
    val focusChatOnly: Boolean = false,
    val messageFontScalePercent: Int = 95,
    val messageDensity: MessageDensity = MessageDensity.BALANCED,
    val hideDiscordHeader: Boolean = true,
    val hideMessageAvatars: Boolean = false,
    val compactMediaEmbeds: Boolean = true,
    val gamingLiteCss: Boolean = true,
    val syncInputAccent: Boolean = true,
    val patcherEnabled: Boolean = true,
    val telemetryBlockEnabled: Boolean = true,
    val quickScrollPluginEnabled: Boolean = true
) {
    fun opaqueBackgroundColor(): Int = innerTheme.opaqueBgInt()

    fun clamped(): DiscordUiConfig = copy(
        schemaVersion = SCHEMA_VERSION,
        messageFontScalePercent = messageFontScalePercent.coerceIn(80, 130)
    )

    fun toJson(): String = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("innerTheme", innerTheme.key)
        put("focusChatOnly", focusChatOnly)
        put("messageFontScalePercent", messageFontScalePercent)
        put("messageDensity", messageDensity.key)
        put("hideDiscordHeader", hideDiscordHeader)
        put("hideMessageAvatars", hideMessageAvatars)
        put("compactMediaEmbeds", compactMediaEmbeds)
        put("gamingLiteCss", gamingLiteCss)
        put("syncInputAccent", syncInputAccent)
        put("patcherEnabled", patcherEnabled)
        put("telemetryBlockEnabled", telemetryBlockEnabled)
        put("quickScrollPluginEnabled", quickScrollPluginEnabled)
    }.toString()

    /**
     * Generates the unified schemaVersion = 1 contract consumed by window.__CordBubbleCore
     * (Layers 1–5) synced between Android Native and WebView.
     */
    fun buildBootConfigJson(
        safeMode: Boolean,
        accentColorInt: Int,
        isLandscape: Boolean = false,
        enabledPluginsOverride: Map<String, Boolean>? = null,
        quickCss: String = AppPrefs.quickCssText,
        otaRulesJson: String? = null,
        themeTokens: com.cordbubble.app.core.theme.ThemeTokens? = null,
        themeState: com.cordbubble.app.core.theme.FloatCordThemeState = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
    ): String {
        val tokens = themeTokens ?: com.cordbubble.app.core.theme.ThemePackCatalog.resolve(
            com.cordbubble.app.CordBubbleApp.instance,
            themeState.themePackId,
            themeState.customColors
        )
        val accentHex = String.format("#%06X", 0xFFFFFF and accentColorInt)
        val mergedPlugins = (enabledPluginsOverride ?: AppPrefs.getEnabledPluginsMap()).toMutableMap()
        if (!safeMode && isLandscape && (mergedPlugins["ContextAwareAutoProfile"] ?: true)) {
            mergedPlugins["LandscapeGamingHUD"] = true
        }
        val pluginsJson = JSONObject()
        for ((k, v) in mergedPlugins) pluginsJson.put(k, v && !safeMode)

        val settingsObj = AppPrefs.getPluginSettingsObject()
        val filesDir = AppPrefs.appFilesDir()
        // Same-origin virtual URLs (NO Base64 IPC bloat!)
        val chatWallUrl = AppPrefs.getChatWallpaperLocalUrl()
        if (!safeMode && mergedPlugins["CustomChatWallpaper"] == true && chatWallUrl != null) {
            settingsObj.put("chatWallpaperUrl", chatWallUrl)
        } else {
            settingsObj.remove("chatWallpaperUrl")
        }
        settingsObj.remove("wallpaperDataUri")
        val fontUrl = com.cordbubble.app.core.theme.FontEngine.getCustomFontLocalUrl(filesDir)
        if (themeState.font.family == "custom" && fontUrl != null) {
            settingsObj.put("customFontUrl", fontUrl)
        } else {
            settingsObj.remove("customFontUrl")
        }
        settingsObj.put("fontFamily", themeState.font.family)
        settingsObj.put("messageRadiusPx", themeState.font.messageRadiusPx)
        settingsObj.put("wallpaperDimPercent", themeState.wallpaper.chatDimPercent)
        settingsObj.put("wallpaperBlurPx", themeState.wallpaper.chatBlurPx)
        if (mergedPlugins["DynamicSystemTheme"] == true) {
            val inkColorInt = com.cordbubble.app.core.theme.ThemeTokens.pickReadableInk(accentColorInt)
            val inkHex = String.format("#%06X", 0xFFFFFF and inkColorInt)
            settingsObj.put("dynamicAccentHex", accentHex)
            settingsObj.put("dynamicAccentInkHex", inkHex)
        }

        return JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("safeMode", safeMode)
            put("patcherEnabled", patcherEnabled && !safeMode)
            put("isLandscape", isLandscape)
            put("notifyOnlyDmAndPinned", AppPrefs.notifyOnlyDmAndPinned)
            put("pinnedChannelIds", org.json.JSONArray(com.cordbubble.app.core.prefs.PinnedChannelStore.getPinnedChannelIds().toList()))
            put("pinnedChannelNames", org.json.JSONArray(com.cordbubble.app.core.prefs.PinnedChannelStore.getPinnedChannelNames().toList()))
            put("enabledPlugins", pluginsJson)
            put("pluginSettings", settingsObj)
            put("theme", JSONObject().apply {
                put("id", tokens.id)
                put("isLight", tokens.isLight)
                put("canvas", tokens.toHex(tokens.canvas))
                put("surface", tokens.toHex(tokens.surface))
                put("surfaceElevated", tokens.toHex(tokens.surfaceElevated))
                put("border", tokens.toHex(tokens.border))
                put("textPrimary", tokens.toHex(tokens.textPrimary))
                put("textSecondary", tokens.toHex(tokens.textSecondary))
                put("textMuted", tokens.toHex(tokens.textMuted))
                put("accent", tokens.toHex(tokens.accent))
                put("accentInk", tokens.toHex(tokens.accentInk))
                put("danger", tokens.toHex(tokens.danger))
                put("chatSelfBg", tokens.toHex(tokens.chatSelfBg))
                put("chatOtherBg", tokens.toHex(tokens.chatOtherBg))
            })
            put("archetype", JSONObject().apply {
                put("key", themeState.archetype.key)
                put("cardRadiusDp", themeState.archetype.cardRadiusDp)
                put("chatBubbleMode", themeState.archetype.chatBubbleMode)
            })
            put("tokens", JSONObject().apply {
                put("bg", tokens.toHex(tokens.canvas))
                put("input", tokens.toHex(tokens.surfaceElevated))
                put("accent", tokens.toHex(tokens.accent))
                put("textScale", themeState.font.scalePercent.coerceIn(80, 130))
                put("density", messageDensity.key)
                put("radius", "${themeState.font.messageRadiusPx}px")
                put("isLight", tokens.isLight)
                put("pattern", themeState.wallpaper.pattern.key)
                put("fontFamily", themeState.font.family)
                if (fontUrl != null) put("customFontUrl", fontUrl)
            })
            put("quickCss", if (safeMode) "" else quickCss)
            if (!otaRulesJson.isNullOrBlank()) {
                try { put("otaRules", JSONObject(otaRulesJson)) } catch (_: Exception) {}
            }
        }.toString()
    }

    fun buildDynamicCss(
        accentColorInt: Int,
        themeTokens: com.cordbubble.app.core.theme.ThemeTokens? = null,
        themeState: com.cordbubble.app.core.theme.FloatCordThemeState = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
    ): String {
        val tokens = themeTokens ?: com.cordbubble.app.core.theme.ThemePackCatalog.resolve(
            com.cordbubble.app.CordBubbleApp.instance,
            themeState.themePackId,
            themeState.customColors
        )
        val accentHex = tokens.toHex(tokens.accent)
        val bgHex = tokens.toHex(tokens.canvas)
        val surfaceHex = tokens.toHex(tokens.surface)
        val inputHex = tokens.toHex(tokens.surfaceElevated)
        val borderHex = tokens.toHex(tokens.border)
        val textHex = tokens.toHex(tokens.textPrimary)
        val textSecHex = tokens.toHex(tokens.textSecondary)
        val textMutedHex = tokens.toHex(tokens.textMuted)
        val chatSelfBgHex = tokens.toHex(tokens.chatSelfBg)
        val chatOtherBgHex = tokens.toHex(tokens.chatOtherBg)
        val sb = StringBuilder(3584)

        // 1. Always override BOTH legacy and Discord 2025/2026 Visual Refresh CSS variables (Light & Dark!)
        val enabledPlugins = AppPrefs.getEnabledPluginsMap()
        val filesDir = AppPrefs.appFilesDir()
        val rawWallUrl = AppPrefs.getChatWallpaperLocalUrl()
        val hasWallFile = rawWallUrl != null &&
            com.cordbubble.app.core.theme.WallpaperEngine.getChatWallpaperFile(filesDir) != null
        val wallActive = !AppPrefs.isSafeModeEnabled && enabledPlugins["CustomChatWallpaper"] == true && hasWallFile
        val patternCss = com.cordbubble.app.core.theme.WallpaperEngine.buildChatPatternCss(themeState.wallpaper.pattern, tokens)
        val hasVisualBackdrop = wallActive || patternCss.isNotBlank()

        sb.append(
            """
            :root, .theme-dark, .theme-light, .theme-midnight, .theme-darker, .theme-ash {
                --background-primary: $bgHex !important;
                --background-secondary: $surfaceHex !important;
                --background-secondary-alt: $surfaceHex !important;
                --background-tertiary: $inputHex !important;
                --background-base-lower: $bgHex !important;
                --background-base-low: $surfaceHex !important;
                --background-base-lowest: $bgHex !important;
                --bg-base-primary: $bgHex !important;
                --bg-base-secondary: $surfaceHex !important;
                --bg-base-tertiary: $inputHex !important;
                --bg-overlay-chat: $bgHex !important;
                --chat-background-default: $bgHex !important;
                --channeltextarea-background: $inputHex !important;
                --text-normal: $textHex !important;
                --text-muted: $textMutedHex !important;
                --header-primary: $textHex !important;
                --header-secondary: $textSecHex !important;
                --interactive-normal: $textSecHex !important;
                --interactive-hover: $textHex !important;
                --interactive-active: $textHex !important;
                --channel-icon: $textSecHex !important;
                --channels-default: $textSecHex !important;
                --fc-canvas: $bgHex !important;
                --fc-surface: $surfaceHex !important;
                --fc-surface-elevated: $inputHex !important;
                --fc-chat-self-bg: $chatSelfBgHex !important;
                --fc-chat-other-bg: $chatOtherBgHex !important;
                --fc-border: $borderHex !important;
                --fc-text: $textHex !important;
                --fc-text-secondary: $textSecHex !important;
                --fc-accent: $accentHex !important;
            }
            """.trimIndent()
        ).append('\n')

        if (hasVisualBackdrop) {
            val dimAlpha = (themeState.wallpaper.chatDimPercent.coerceIn(0, 85) / 100.0)
            val scrimRgb = if (tokens.isLight) "255,255,255" else "0,0,0"
            val scrimStr = String.format(java.util.Locale.US, "rgba(%s,%.2f)", scrimRgb, dimAlpha)
            // Opaque root canvas holds wallpaper/pattern + scrim (NEVER see-through to Android apps behind!)
            val backdropDecl = if (wallActive && rawWallUrl != null) {
                """
                background-color: $bgHex !important;
                background-image: linear-gradient($scrimStr, $scrimStr), url("$rawWallUrl") !important;
                background-size: cover !important;
                background-position: center center !important;
                background-repeat: no-repeat !important;
                background-attachment: fixed !important;
                """.trimIndent()
            } else {
                """
                background-color: $bgHex !important;
                $patternCss
                """.trimIndent()
            }
            sb.append(
                """
                html, body, #app-mount, [class*="app_"], [class*="bg_"], [class*="chat_"] {
                    $backdropDecl
                    color: $textHex !important;
                    overscroll-behavior: contain !important;
                }
                /* Transparent inner chat layers so wallpaper/pattern shows directly behind messages */
                [class*="chat_"] > [class*="content_"],
                [class*="chatContent_"],
                [class*="messagesWrapper_"],
                [class*="messagesWrapper_"] [class*="scroller_"],
                [class*="scrollerContent_"],
                [class*="scrollerInner_"],
                [class*="chat_"] [class*="form_"],
                [class*="chatContent_"] [class*="form_"],
                [data-list-id="chat-messages"],
                [role="log"] {
                    background: transparent !important;
                    background-color: transparent !important;
                    --background-primary: transparent !important;
                    --background-base-lower: transparent !important;
                    --background-base-low: transparent !important;
                    --bg-base-primary: transparent !important;
                    --bg-overlay-chat: transparent !important;
                    --chat-background-default: transparent !important;
                }
                """.trimIndent()
            ).append('\n')
        } else {
            // Solid Theme Pack mode across root & chat layers (100% opaque, matches active Theme Pack!)
            sb.append(
                """
                html, body, #app-mount, [class*="app_"], [class*="bg_"],
                [class*="chat_"], [class*="chatContent_"],
                [class*="messagesWrapper_"], [class*="messagesWrapper_"] [class*="scroller_"],
                [class*="scrollerContent_"], [class*="scrollerInner_"], [class*="form_"] {
                    background-color: $bgHex !important;
                    background-image: none !important;
                    color: $textHex !important;
                    overscroll-behavior: contain !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // Keep composer, reply bars, and text legibility sharp on both solid & wallpaper modes
        sb.append(
            """
            [class*="channelTextArea_"], [class*="scrollableContainer_"], [class*="attachedBars_"] {
                background-color: $inputHex !important;
                border: ${themeState.archetype.borderWidthDp}px solid $borderHex !important;
                border-radius: ${themeState.font.messageRadiusPx}px !important;
            }
            [class*="scrollerContent_"] {
                padding-bottom: 28px !important;
            }
            [class*="messageContent_"], [class*="markup_"], [class*="slateTextArea_"] {
                color: $textHex !important;
            }
            [class*="placeholder_"] {
                color: $textMutedHex !important;
            }
            """.trimIndent()
        ).append('\n')

        // Highlight hover row cleanly for both dark & light themes
        val hoverTint = if (tokens.isLight) "rgba(0,0,0,0.04)" else "rgba(255,255,255,0.04)"
        sb.append("[class*=\"message_\"]:hover { background-color: $hoverTint !important; }\n")

        // 2. Focus chat only — strictly scoped outer columns so popups/autocomplete NEVER disappear
        if (focusChatOnly) {
            sb.append(
                """
                [class*="base_"] > [class*="content_"] > nav[class*="guilds_"],
                [class*="app_"] > div > nav[class*="guilds_"],
                [class*="base_"] > [class*="content_"] > [class*="sidebar_"],
                [class*="base_"] > [class*="content_"] > div > [class*="sidebar_"],
                [class*="chat_"] > [class*="content_"] > [class*="membersWrap_"],
                [class*="chat_"] [class*="membersWrap_"] {
                    display: none !important;
                    width: 0 !important;
                    min-width: 0 !important;
                    visibility: hidden !important;
                }
                [class*="base_"], [class*="content_"], [class*="chat_"], [class*="chatContent_"] {
                    width: 100% !important;
                    max-width: 100% !important;
                    margin-left: 0 !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 3. Hide Discord Web top header ("Direct Messages" / channel title bar) on Mobile & Desktop
        if (hideDiscordHeader) {
            sb.append(
                """
                [class*="chat_"] > section[class*="title_"],
                [class*="chat_"] > [class*="subtitleContainer_"],
                [class*="page_"] > section[class*="title_"],
                [class*="page_"] > [class*="subtitleContainer_"],
                [class*="page_"] > [class*="titleBar_"],
                [class*="base_"] > [class*="bar_"],
                [class*="container_"] > section[class*="title_"][aria-label],
                [class*="container_"] > [class*="subtitleContainer_"],
                [class*="subtitleContainer_"] > section[class*="title_"],
                [class*="subtitleContainer_"] > section[class*="container_"],
                [class*="base_"] > [class*="content_"] > [class*="page_"] [role="banner"],
                header[class*="mobileHeader_"],
                [class*="mobileHeader_"],
                [class*="headerBar_"][role="banner"],
                [class*="header_"][role="banner"],
                [class*="bar_"][role="banner"],
                [class*="chat_"] > [role="banner"],
                [class*="chat_"] [role="banner"],
                [class*="chat_"] [class*="title_"][role="region"],
                section[class*="container_"][aria-label*="Channel header" i],
                section[class*="container_"][aria-label*="Tiêu đề kênh" i],
                [class*="privateChannels_"] [class*="header_"][role="banner"],
                [class*="chat_"] > [class*="container_"][class*="themed_"] {
                    display: none !important;
                    height: 0 !important;
                    min-height: 0 !important;
                    max-height: 0 !important;
                    margin: 0 !important;
                    padding: 0 !important;
                    border: 0 !important;
                    overflow: hidden !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 4. Font scale
        val scale = themeState.font.scalePercent.coerceIn(80, 130)
        sb.append(
            """
            [class*="messageContent_"], [class*="markup_"] {
                font-size: ${scale}% !important;
                line-height: ${if (messageDensity == MessageDensity.COMPACT) "1.26" else if (messageDensity == MessageDensity.COMFORTABLE) "1.52" else "1.38"} !important;
            }
            """.trimIndent()
        ).append('\n')

        // 5. Message density
        when (messageDensity) {
            MessageDensity.COMPACT -> sb.append(
                """
                [class*="message_"] {
                    padding-top: 1px !important;
                    padding-bottom: 1px !important;
                    margin-top: 2px !important;
                }
                [class*="cozy_"][class*="wrapper_"] {
                    padding-top: 1px !important;
                    padding-bottom: 1px !important;
                }
                """.trimIndent()
            ).append('\n')
            MessageDensity.BALANCED -> sb.append(
                """
                [class*="message_"] {
                    padding-top: 3px !important;
                    padding-bottom: 3px !important;
                }
                """.trimIndent()
            ).append('\n')
            MessageDensity.COMFORTABLE -> sb.append(
                """
                [class*="message_"] {
                    padding-top: 6px !important;
                    padding-bottom: 6px !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 6. Hide message avatars for ultra-compact text reading
        if (hideMessageAvatars) {
            sb.append(
                """
                [class*="messagesWrapper_"] img[class*="avatar_"],
                [class*="messagesWrapper_"] [class*="avatarDecoration_"] {
                    display: none !important;
                }
                [class*="messagesWrapper_"] [class*="cozy_"][class*="wrapper_"] {
                    padding-left: 12px !important;
                }
                [class*="messagesWrapper_"] [class*="contents_"] {
                    margin-left: 0 !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 7. Compact media / embeds height (scoped to message scroller so lightbox zoom stays full-size)
        if (compactMediaEmbeds) {
            sb.append(
                """
                [class*="messagesWrapper_"] [class*="imageWrapper_"],
                [class*="messagesWrapper_"] [class*="mediaAttachmentsContainer_"] img,
                [class*="messagesWrapper_"] [class*="mediaAttachmentsContainer_"] video,
                [class*="messagesWrapper_"] [class*="embedMedia_"],
                [class*="messagesWrapper_"] [class*="embedImage_"] {
                    max-height: 220px !important;
                    width: auto !important;
                    object-fit: contain !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 8. Smooth Gaming Lite CSS (NO content-visibility: auto — prevents WebView scroll jank!)
        if (gamingLiteCss) {
            sb.append(
                """
                *, *::before, *::after {
                    backdrop-filter: none !important;
                    -webkit-backdrop-filter: none !important;
                    box-shadow: none !important;
                    text-shadow: none !important;
                    transition: none !important;
                    animation-duration: 0.001ms !important;
                    animation-iteration-count: 1 !important;
                }
                [class*="profileEffects_"], [class*="banner_"] video {
                    display: none !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 9. Accent color sync on message input container
        if (syncInputAccent) {
            sb.append(
                """
                [class*="channelTextArea_"]:focus-within,
                [class*="scrollableContainer_"]:focus-within {
                    outline: 1.5px solid $accentHex !important;
                    outline-offset: -1px !important;
                }
                [class*="form_"] button[type="submit"],
                [class*="attachButton_"] svg {
                    color: $accentHex !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 10. High-priority slash command / autocomplete popup protection (ALWAYS opaque & visible!)
        sb.append(
            """
            [class*="chatContent_"],
            [class*="form_"],
            [class*="channelTextArea_"],
            [class*="scrollableContainer_"] {
                overflow: visible !important;
            }
            [class*="autocomplete_"],
            [class*="autocompleteInner_"] {
                display: block !important;
                visibility: visible !important;
                opacity: 1 !important;
                max-height: 45vh !important;
                overflow-y: auto !important;
                overflow-x: hidden !important;
                z-index: 1000 !important;
                background-color: $inputHex !important;
            }
            [class*="autocomplete_"] [class*="rail_"],
            [class*="autocomplete_"] [class*="wrapper_"],
            [class*="autocomplete_"] nav,
            [class*="autocomplete_"] [class*="scroller_"] {
                display: flex !important;
                visibility: visible !important;
                opacity: 1 !important;
                background-color: $inputHex !important;
            }
            [class*="popout_"],
            [class*="layerContainer_"] [role="dialog"],
            [class*="layerContainer_"] [role="listbox"] {
                visibility: visible !important;
                opacity: 1 !important;
                z-index: 1000 !important;
            }
            """.trimIndent()
        ).append('\n')

        return sb.toString()
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun fromJson(raw: String?): DiscordUiConfig {
            if (raw.isNullOrBlank()) return DiscordUiConfig()
            return try {
                val obj = JSONObject(raw)
                // Backward-compatible migration from v1 (missing plugin fields default safely to true)
                DiscordUiConfig(
                    schemaVersion = SCHEMA_VERSION,
                    innerTheme = DiscordInnerTheme.fromKey(obj.optString("innerTheme")),
                    focusChatOnly = obj.optBoolean("focusChatOnly", false),
                    messageFontScalePercent = obj.optInt("messageFontScalePercent", 95),
                    messageDensity = MessageDensity.fromKey(obj.optString("messageDensity")),
                    hideDiscordHeader = obj.optBoolean("hideDiscordHeader", true),
                    hideMessageAvatars = obj.optBoolean("hideMessageAvatars", false),
                    compactMediaEmbeds = obj.optBoolean("compactMediaEmbeds", true),
                    gamingLiteCss = obj.optBoolean("gamingLiteCss", true),
                    syncInputAccent = obj.optBoolean("syncInputAccent", true),
                    patcherEnabled = obj.optBoolean("patcherEnabled", true),
                    telemetryBlockEnabled = obj.optBoolean("telemetryBlockEnabled", true),
                    quickScrollPluginEnabled = obj.optBoolean("quickScrollPluginEnabled", true)
                ).clamped()
            } catch (_: Exception) {
                DiscordUiConfig()
            }
        }
    }
}
