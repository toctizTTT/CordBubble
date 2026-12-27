package com.cordbubble.app.config

import org.json.JSONObject

enum class DiscordInnerTheme(val key: String) {
    DEFAULT("default"),
    AMOLED_BLACK("amoled"),
    SOFT_DARK("soft_dark"),
    MIDNIGHT("midnight");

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
    val innerTheme: DiscordInnerTheme = DiscordInnerTheme.DEFAULT,
    val focusChatOnly: Boolean = false,
    val messageFontScalePercent: Int = 95,
    val messageDensity: MessageDensity = MessageDensity.BALANCED,
    val hideDiscordHeader: Boolean = true,
    val hideMessageAvatars: Boolean = false,
    val compactMediaEmbeds: Boolean = true,
    val gamingLiteCss: Boolean = true,
    val syncInputAccent: Boolean = true
) {
    fun clamped(): DiscordUiConfig = copy(
        messageFontScalePercent = messageFontScalePercent.coerceIn(80, 130)
    )

    fun toJson(): String = JSONObject().apply {
        put("innerTheme", innerTheme.key)
        put("focusChatOnly", focusChatOnly)
        put("messageFontScalePercent", messageFontScalePercent)
        put("messageDensity", messageDensity.key)
        put("hideDiscordHeader", hideDiscordHeader)
        put("hideMessageAvatars", hideMessageAvatars)
        put("compactMediaEmbeds", compactMediaEmbeds)
        put("gamingLiteCss", gamingLiteCss)
        put("syncInputAccent", syncInputAccent)
    }.toString()

    fun buildDynamicCss(accentColorInt: Int): String {
        val accentHex = String.format("#%06X", 0xFFFFFF and accentColorInt)
        val sb = StringBuilder(1024)

        // 1. Inner theme background palette
        when (innerTheme) {
            DiscordInnerTheme.DEFAULT -> Unit
            DiscordInnerTheme.AMOLED_BLACK -> sb.append(
                """
                :root, body, [class*="app_"], [class*="bg_"], [class*="chat_"], [class*="chatContent_"],
                [class*="messagesWrapper_"], [class*="scroller_"], [class*="form_"] {
                    background-color: #000000 !important;
                }
                [class*="channelTextArea_"], [class*="scrollableContainer_"],
                [class*="sidebar_"], [class*="guilds_"] {
                    background-color: #111214 !important;
                }
                [class*="message_"]:hover {
                    background-color: rgba(255,255,255,0.04) !important;
                }
                """.trimIndent()
            ).append('\n')
            DiscordInnerTheme.SOFT_DARK -> sb.append(
                """
                :root, body, [class*="app_"], [class*="chat_"], [class*="chatContent_"],
                [class*="messagesWrapper_"] {
                    background-color: #18191C !important;
                }
                [class*="channelTextArea_"], [class*="scrollableContainer_"] {
                    background-color: #23252A !important;
                }
                """.trimIndent()
            ).append('\n')
            DiscordInnerTheme.MIDNIGHT -> sb.append(
                """
                :root, body, [class*="app_"], [class*="chat_"], [class*="chatContent_"],
                [class*="messagesWrapper_"] {
                    background-color: #0F172A !important;
                }
                [class*="channelTextArea_"], [class*="scrollableContainer_"],
                [class*="sidebar_"] {
                    background-color: #1E293B !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 2. Focus chat only (hide guild rail, channel list, member list — never modals)
        if (focusChatOnly) {
            sb.append(
                """
                nav[class*="guilds_"], [class*="guilds_"],
                div[class*="sidebar_"], aside[class*="sidebar_"],
                div[class*="membersWrap_"], aside[class*="membersWrap_"] {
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

        // 3. Hide Discord Web top header bar (avoids duplicate header with native bar)
        if (hideDiscordHeader) {
            sb.append(
                """
                section[class*="title_"][aria-label],
                [class*="chat_"] > section[class*="title_"] {
                    display: none !important;
                    height: 0 !important;
                    min-height: 0 !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 4. Font scale
        val scale = messageFontScalePercent.coerceIn(80, 130)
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
                img[class*="avatar_"], [class*="avatarDecoration_"] {
                    display: none !important;
                }
                [class*="cozy_"][class*="wrapper_"] {
                    padding-left: 12px !important;
                }
                [class*="contents_"] {
                    margin-left: 0 !important;
                }
                """.trimIndent()
            ).append('\n')
        }

        // 7. Compact media / embeds height (scoped to message scroller so lightbox zoom stays full-size!)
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

        // 8. Gaming Lite CSS (kills heavy GPU effects & enables content-visibility)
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
                [class*="profileEffects_"], [class*="avatarDecoration_"], [class*="banner_"] video {
                    display: none !important;
                }
                [class*="messageListItem_"], li[id^="chat-messages-"] {
                    content-visibility: auto !important;
                    contain-intrinsic-size: auto 60px !important;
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

        return sb.toString()
    }

    companion object {
        fun fromJson(raw: String?): DiscordUiConfig {
            if (raw.isNullOrBlank()) return DiscordUiConfig()
            return try {
                val obj = JSONObject(raw)
                DiscordUiConfig(
                    innerTheme = DiscordInnerTheme.fromKey(obj.optString("innerTheme")),
                    focusChatOnly = obj.optBoolean("focusChatOnly", false),
                    messageFontScalePercent = obj.optInt("messageFontScalePercent", 95),
                    messageDensity = MessageDensity.fromKey(obj.optString("messageDensity")),
                    hideDiscordHeader = obj.optBoolean("hideDiscordHeader", true),
                    hideMessageAvatars = obj.optBoolean("hideMessageAvatars", false),
                    compactMediaEmbeds = obj.optBoolean("compactMediaEmbeds", true),
                    gamingLiteCss = obj.optBoolean("gamingLiteCss", true),
                    syncInputAccent = obj.optBoolean("syncInputAccent", true)
                ).clamped()
            } catch (_: Exception) {
                DiscordUiConfig()
            }
        }
    }
}
