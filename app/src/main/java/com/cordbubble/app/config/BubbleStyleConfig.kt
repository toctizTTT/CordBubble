package com.cordbubble.app.config

import android.graphics.Color
import org.json.JSONObject

enum class BubbleShape(val key: String) {
    CIRCLE("circle"),
    SQUIRCLE("squircle"),
    ROUNDED("rounded"),
    HEXAGON("hexagon");

    companion object {
        fun fromKey(key: String?): BubbleShape =
            entries.firstOrNull { it.key == key } ?: CIRCLE
    }
}

enum class RamMode(val key: String) {
    ACTIVE("active"),
    STANDBY("standby"),
    HIBERNATED("hibernated");

    companion object {
        fun fromKey(key: String?): RamMode =
            entries.firstOrNull { it.key == key } ?: STANDBY
    }
}

data class BubbleStyleConfig(
    val shape: BubbleShape = BubbleShape.CIRCLE,
    val sizeDp: Int = 60,
    val borderWidthDp: Int = 3,
    val borderColorStart: Int = Color.parseColor("#5865F2"),
    val borderColorEnd: Int = Color.parseColor("#00D2B4"),
    val bubbleFillColor: Int = Color.parseColor("#5865F2"),
    val activeAlphaPercent: Int = 100,
    val idleAlphaPercent: Int = 72,
    val panelWidthPercent: Int = 92,
    val panelHeightPercent: Int = 64,
    val panelAlphaPercent: Int = 96,
    val snapToEdge: Boolean = true,
    val autoDimWhenIdle: Boolean = true,
    val showShadow: Boolean = true,
    val showUnreadBadge: Boolean = true,
    val hapticFeedback: Boolean = true,
    val customAvatarPath: String? = null
) {
    fun clamped(): BubbleStyleConfig = copy(
        sizeDp = sizeDp.coerceIn(44, 88),
        borderWidthDp = borderWidthDp.coerceIn(0, 8),
        activeAlphaPercent = activeAlphaPercent.coerceIn(45, 100),
        idleAlphaPercent = idleAlphaPercent.coerceIn(25, 100),
        panelWidthPercent = panelWidthPercent.coerceIn(72, 98),
        panelHeightPercent = panelHeightPercent.coerceIn(42, 86),
        panelAlphaPercent = panelAlphaPercent.coerceIn(70, 100)
    )

    fun toJson(): String = JSONObject().apply {
        put("shape", shape.key)
        put("sizeDp", sizeDp)
        put("borderWidthDp", borderWidthDp)
        put("borderColorStart", borderColorStart)
        put("borderColorEnd", borderColorEnd)
        put("bubbleFillColor", bubbleFillColor)
        put("activeAlphaPercent", activeAlphaPercent)
        put("idleAlphaPercent", idleAlphaPercent)
        put("panelWidthPercent", panelWidthPercent)
        put("panelHeightPercent", panelHeightPercent)
        put("panelAlphaPercent", panelAlphaPercent)
        put("snapToEdge", snapToEdge)
        put("autoDimWhenIdle", autoDimWhenIdle)
        put("showShadow", showShadow)
        put("showUnreadBadge", showUnreadBadge)
        put("hapticFeedback", hapticFeedback)
        put("customAvatarPath", customAvatarPath ?: JSONObject.NULL)
    }.toString()

    companion object {
        fun fromJson(raw: String?): BubbleStyleConfig {
            if (raw.isNullOrBlank()) return BubbleStyleConfig()
            return try {
                val obj = JSONObject(raw)
                val avatar = if (obj.isNull("customAvatarPath")) null else obj.optString("customAvatarPath").takeIf { it.isNotBlank() }
                BubbleStyleConfig(
                    shape = BubbleShape.fromKey(obj.optString("shape")),
                    sizeDp = obj.optInt("sizeDp", 60),
                    borderWidthDp = obj.optInt("borderWidthDp", 3),
                    borderColorStart = obj.optInt("borderColorStart", Color.parseColor("#5865F2")),
                    borderColorEnd = obj.optInt("borderColorEnd", Color.parseColor("#00D2B4")),
                    bubbleFillColor = obj.optInt("bubbleFillColor", Color.parseColor("#5865F2")),
                    activeAlphaPercent = obj.optInt("activeAlphaPercent", 100),
                    idleAlphaPercent = obj.optInt("idleAlphaPercent", 72),
                    panelWidthPercent = obj.optInt("panelWidthPercent", 92),
                    panelHeightPercent = obj.optInt("panelHeightPercent", 64),
                    panelAlphaPercent = obj.optInt("panelAlphaPercent", 96),
                    snapToEdge = obj.optBoolean("snapToEdge", true),
                    autoDimWhenIdle = obj.optBoolean("autoDimWhenIdle", true),
                    showShadow = obj.optBoolean("showShadow", true),
                    showUnreadBadge = obj.optBoolean("showUnreadBadge", true),
                    hapticFeedback = obj.optBoolean("hapticFeedback", true),
                    customAvatarPath = avatar
                ).clamped()
            } catch (_: Exception) {
                BubbleStyleConfig()
            }
        }

        fun presetClassic(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.CIRCLE,
            sizeDp = 60,
            borderWidthDp = 3,
            borderColorStart = Color.parseColor("#0068FF"),
            borderColorEnd = Color.parseColor("#00B8D9"),
            bubbleFillColor = Color.parseColor("#0068FF"),
            activeAlphaPercent = 100,
            idleAlphaPercent = 76,
            panelWidthPercent = 94,
            panelHeightPercent = 66,
            panelAlphaPercent = 98,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = true,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )

        fun presetNeon(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.SQUIRCLE,
            sizeDp = 62,
            borderWidthDp = 4,
            borderColorStart = Color.parseColor("#9B5DE5"),
            borderColorEnd = Color.parseColor("#F15BB5"),
            bubbleFillColor = Color.parseColor("#5865F2"),
            activeAlphaPercent = 100,
            idleAlphaPercent = 68,
            panelWidthPercent = 92,
            panelHeightPercent = 64,
            panelAlphaPercent = 94,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = true,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )

        fun presetMinimal(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.ROUNDED,
            sizeDp = 52,
            borderWidthDp = 2,
            borderColorStart = Color.parseColor("#64748B"),
            borderColorEnd = Color.parseColor("#CBD5E1"),
            bubbleFillColor = Color.parseColor("#334155"),
            activeAlphaPercent = 92,
            idleAlphaPercent = 52,
            panelWidthPercent = 88,
            panelHeightPercent = 58,
            panelAlphaPercent = 90,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = false,
            showUnreadBadge = true,
            hapticFeedback = false,
            customAvatarPath = existingAvatar
        )

        fun presetGaming(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.HEXAGON,
            sizeDp = 50,
            borderWidthDp = 3,
            borderColorStart = Color.parseColor("#10B981"),
            borderColorEnd = Color.parseColor("#06B6D4"),
            bubbleFillColor = Color.parseColor("#0F172A"),
            activeAlphaPercent = 90,
            idleAlphaPercent = 42,
            panelWidthPercent = 84,
            panelHeightPercent = 56,
            panelAlphaPercent = 88,
            snapToEdge = false,
            autoDimWhenIdle = true,
            showShadow = true,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )
    }
}
