package com.cordbubble.app.core.theme

import android.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 12 semantic color tokens driving BOTH the Android Launcher Activities AND the floating
 * overlay + Discord Web layer. Zero hardcoded dark values required in views.
 */
data class ThemeTokens(
    val id: String,
    val displayName: String,
    val group: ThemeGroup,
    val isLight: Boolean,
    val canvas: Int,
    val surface: Int,
    val surfaceElevated: Int,
    val border: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentInk: Int,
    val danger: Int,
    val chatSelfBg: Int,
    val chatOtherBg: Int
) {
    fun toHex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    fun textContrastRatio(): Double = contrastRatio(textPrimary, canvas)

    companion object {
        private val HEX_COLOR_REGEX = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

        fun isValidHex(hex: String?): Boolean =
            !hex.isNullOrBlank() && HEX_COLOR_REGEX.matches(hex.trim())

        fun parseHex(hex: String?, fallback: Int): Int {
            if (!isValidHex(hex)) return fallback
            return try {
                Color.parseColor(hex!!.trim())
            } catch (_: Exception) {
                fallback
            }
        }

        fun relativeLuminance(color: Int): Double {
            fun channel(c: Int): Double {
                val s = c / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(Color.red(color)) +
                0.7152 * channel(Color.green(color)) +
                0.0722 * channel(Color.blue(color))
        }

        fun contrastRatio(fg: Int, bg: Int): Double {
            val l1 = relativeLuminance(fg)
            val l2 = relativeLuminance(bg)
            return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
        }

        fun pickReadableInk(background: Int): Int {
            val white = Color.WHITE
            val dark = Color.parseColor("#0A0A0A")
            return if (contrastRatio(white, background) >= contrastRatio(dark, background)) white else dark
        }

        fun blend(base: Int, mix: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            val inv = 1f - t
            val r = (Color.red(base) * inv + Color.red(mix) * t).toInt().coerceIn(0, 255)
            val g = (Color.green(base) * inv + Color.green(mix) * t).toInt().coerceIn(0, 255)
            val b = (Color.blue(base) * inv + Color.blue(mix) * t).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }
    }
}

enum class ThemeGroup(val key: String, val labelVi: String) {
    OLED("oled", "OLED"),
    SOFT_DARK("soft_dark", "Dịu mắt"),
    LIGHT("light", "Sáng"),
    CUSTOM("custom", "Tự tạo")
}

data class CustomThemeColors(
    val isLight: Boolean = false,
    val canvasHex: String = "#0A0A0A",
    val surfaceHex: String = "#141414",
    val accentHex: String = "#E31B1B",
    val textPrimaryHex: String = "#FAFAFA"
)
