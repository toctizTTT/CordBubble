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
    val sizeDp: Int = 56,
    val borderWidthDp: Int = 2,
    val borderColorStart: Int = Color.parseColor("#FFFFFF"),
    val borderColorEnd: Int = Color.parseColor("#FFFFFF"),
    val bubbleFillColor: Int = Color.parseColor("#E31B1B"),
    val activeAlphaPercent: Int = 100,
    val idleAlphaPercent: Int = 45,
    val autoTuckOnCollapse: Boolean = true,
    val edgeTuckPercent: Int = 50,
    val idleDimDelayMs: Long = 800L,
    val panelWidthPercent: Int = 92,
    val panelHeightPercent: Int = 64,
    val panelAlphaPercent: Int = 40,
    val snapToEdge: Boolean = true,
    val autoDimWhenIdle: Boolean = true,
    val showShadow: Boolean = false,
    val showUnreadBadge: Boolean = true,
    val hapticFeedback: Boolean = true,
    val customAvatarPath: String? = null
) {
    fun clamped(): BubbleStyleConfig = copy(
        sizeDp = sizeDp.coerceIn(44, 88),
        borderWidthDp = borderWidthDp.coerceIn(0, 8),
        activeAlphaPercent = activeAlphaPercent.coerceIn(45, 100),
        idleAlphaPercent = idleAlphaPercent.coerceIn(20, 100),
        edgeTuckPercent = edgeTuckPercent.coerceIn(0, 60),
        panelWidthPercent = panelWidthPercent.coerceIn(72, 98),
        panelHeightPercent = panelHeightPercent.coerceIn(42, 86),
        panelAlphaPercent = panelAlphaPercent.coerceIn(0, 100)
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
        put("autoTuckOnCollapse", autoTuckOnCollapse)
        put("edgeTuckPercent", edgeTuckPercent)
        put("idleDimDelayMs", idleDimDelayMs)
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
                    sizeDp = obj.optInt("sizeDp", 56),
                    borderWidthDp = obj.optInt("borderWidthDp", 2),
                    borderColorStart = obj.optInt("borderColorStart", Color.parseColor("#FFFFFF")),
                    borderColorEnd = obj.optInt("borderColorEnd", Color.parseColor("#FFFFFF")),
                    bubbleFillColor = obj.optInt("bubbleFillColor", Color.parseColor("#E31B1B")),
                    activeAlphaPercent = obj.optInt("activeAlphaPercent", 100),
                    idleAlphaPercent = obj.optInt("idleAlphaPercent", 45),
                    autoTuckOnCollapse = obj.optBoolean("autoTuckOnCollapse", true),
                    edgeTuckPercent = obj.optInt("edgeTuckPercent", 50),
                    idleDimDelayMs = obj.optLong("idleDimDelayMs", 800L),
                    panelWidthPercent = obj.optInt("panelWidthPercent", 92),
                    panelHeightPercent = obj.optInt("panelHeightPercent", 64),
                    panelAlphaPercent = obj.optInt("panelAlphaPercent", 40),
                    snapToEdge = obj.optBoolean("snapToEdge", true),
                    autoDimWhenIdle = obj.optBoolean("autoDimWhenIdle", true),
                    showShadow = obj.optBoolean("showShadow", false),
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
            sizeDp = 58,
            borderWidthDp = 2,
            borderColorStart = Color.parseColor("#0068FF"),
            borderColorEnd = Color.parseColor("#00B8D9"),
            bubbleFillColor = Color.parseColor("#0068FF"),
            activeAlphaPercent = 100,
            idleAlphaPercent = 50,
            autoTuckOnCollapse = true,
            edgeTuckPercent = 50,
            idleDimDelayMs = 800L,
            panelWidthPercent = 94,
            panelHeightPercent = 66,
            panelAlphaPercent = 45,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = false,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )

        fun presetNeon(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.SQUIRCLE,
            sizeDp = 58,
            borderWidthDp = 3,
            borderColorStart = Color.parseColor("#5865F2"),
            borderColorEnd = Color.parseColor("#5865F2"),
            bubbleFillColor = Color.parseColor("#5865F2"),
            activeAlphaPercent = 100,
            idleAlphaPercent = 48,
            autoTuckOnCollapse = true,
            edgeTuckPercent = 45,
            idleDimDelayMs = 800L,
            panelWidthPercent = 92,
            panelHeightPercent = 64,
            panelAlphaPercent = 40,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = false,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )

        fun presetMinimal(existingAvatar: String?): BubbleStyleConfig = BubbleStyleConfig(
            shape = BubbleShape.ROUNDED,
            sizeDp = 52,
            borderWidthDp = 1,
            borderColorStart = Color.parseColor("#FFFFFF"),
            borderColorEnd = Color.parseColor("#FFFFFF"),
            bubbleFillColor = Color.parseColor("#141414"),
            activeAlphaPercent = 100,
            idleAlphaPercent = 38,
            autoTuckOnCollapse = true,
            edgeTuckPercent = 50,
            idleDimDelayMs = 500L,
            panelWidthPercent = 88,
            panelHeightPercent = 58,
            panelAlphaPercent = 35,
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
            borderWidthDp = 2,
            borderColorStart = Color.parseColor("#E31B1B"),
            borderColorEnd = Color.parseColor("#E31B1B"),
            bubbleFillColor = Color.parseColor("#E31B1B"),
            activeAlphaPercent = 95,
            idleAlphaPercent = 35,
            autoTuckOnCollapse = true,
            edgeTuckPercent = 55,
            idleDimDelayMs = 500L,
            panelWidthPercent = 84,
            panelHeightPercent = 56,
            panelAlphaPercent = 20,
            snapToEdge = true,
            autoDimWhenIdle = true,
            showShadow = false,
            showUnreadBadge = true,
            hapticFeedback = true,
            customAvatarPath = existingAvatar
        )
    }
}
