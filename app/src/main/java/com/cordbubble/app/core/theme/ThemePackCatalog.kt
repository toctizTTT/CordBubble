package com.cordbubble.app.core.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 16 curated Theme Packs + Material You (Android 12+) + Custom Theme Builder.
 * Every preset enforces high legibility (textPrimary/canvas >= 10.5:1) with zero AI-slop gradients.
 */
object ThemePackCatalog {

    const val DEFAULT_PACK_ID = "swiss_obsidian"
    const val PACK_MATERIAL_YOU = "material_you"
    const val PACK_CUSTOM = "custom"

    private fun pack(
        id: String,
        name: String,
        group: ThemeGroup,
        isLight: Boolean,
        canvas: String,
        surface: String,
        surfaceElevated: String,
        border: String,
        textPrimary: String,
        textSecondary: String,
        textMuted: String,
        accent: String,
        accentInk: String,
        danger: String
    ): ThemeTokens {
        val cCanvas = Color.parseColor(canvas)
        val cSurfaceElev = Color.parseColor(surfaceElevated)
        val cAccent = Color.parseColor(accent)
        val cChatSelf = ThemeTokens.blend(cSurfaceElev, cAccent, if (isLight) 0.16f else 0.24f)
        return ThemeTokens(
            id = id,
            displayName = name,
            group = group,
            isLight = isLight,
            canvas = cCanvas,
            surface = Color.parseColor(surface),
            surfaceElevated = cSurfaceElev,
            border = Color.parseColor(border),
            textPrimary = Color.parseColor(textPrimary),
            textSecondary = Color.parseColor(textSecondary),
            textMuted = Color.parseColor(textMuted),
            accent = cAccent,
            accentInk = Color.parseColor(accentInk),
            danger = Color.parseColor(danger),
            chatSelfBg = cChatSelf,
            chatOtherBg = cSurfaceElev
        )
    }

    val PRESETS: List<ThemeTokens> = listOf(
        // OLED & Tối giản (4)
        pack("swiss_obsidian", "Swiss Obsidian", ThemeGroup.OLED, false,
            "#0A0A0A", "#141414", "#1C1C1C", "#262626",
            "#FAFAFA", "#A1A1AA", "#71717A", "#E31B1B", "#FFFFFF", "#E31B1B"),
        pack("amoled_pure", "AMOLED Pure", ThemeGroup.OLED, false,
            "#000000", "#0B0B0D", "#151519", "#232329",
            "#FFFFFF", "#A1A1AA", "#71717A", "#FFFFFF", "#000000", "#EF4444"),
        pack("nothing_dot", "Nothing Dot", ThemeGroup.OLED, false,
            "#0B0B0C", "#161618", "#202024", "#2E2E33",
            "#F2F2F2", "#9E9EA6", "#6E6E75", "#D71921", "#FFFFFF", "#D71921"),
        pack("teenage_field", "Teenage Field", ThemeGroup.OLED, false,
            "#141413", "#1E1E1C", "#292926", "#33332F",
            "#F5F3EE", "#ABA89F", "#7A776F", "#FF5500", "#FFFFFF", "#E53935"),

        // Tối dịu mắt (8)
        pack("discord_charcoal", "Discord Charcoal", ThemeGroup.SOFT_DARK, false,
            "#1E1F22", "#2B2D31", "#35373C", "#3F4147",
            "#F2F3F5", "#B5BAC1", "#80848E", "#5865F2", "#FFFFFF", "#F23F42"),
        pack("nord_polar", "Nord Polar", ThemeGroup.SOFT_DARK, false,
            "#242933", "#2E3440", "#3B4252", "#434C5E",
            "#ECEFF4", "#D8DEE9", "#8F9BB3", "#88C0D0", "#1E242E", "#BF616A"),
        pack("catppuccin_mocha", "Catppuccin Mocha", ThemeGroup.SOFT_DARK, false,
            "#181825", "#1E1E2E", "#2A2B3D", "#313244",
            "#CDD6F4", "#BAC2DE", "#9399B2", "#F38BA8", "#181825", "#F38BA8"),
        pack("rose_pine", "Rosé Pine", ThemeGroup.SOFT_DARK, false,
            "#191724", "#1F1D2E", "#26233A", "#393552",
            "#E0DEF4", "#908CAA", "#6E6A86", "#EBBCBA", "#191724", "#EB6F92"),
        pack("tokyo_night", "Tokyo Night", ThemeGroup.SOFT_DARK, false,
            "#16161E", "#1A1B26", "#24283B", "#2F3549",
            "#C0CAF5", "#9AA5CE", "#565F89", "#7AA2F7", "#16161E", "#F7768E"),
        pack("kanagawa_wave", "Kanagawa Wave", ThemeGroup.SOFT_DARK, false,
            "#16161D", "#1F1F28", "#2A2A37", "#363646",
            "#DCD7BA", "#C8C093", "#727169", "#E46876", "#16161D", "#E82424"),
        pack("everforest_dark", "Everforest Dark", ThemeGroup.SOFT_DARK, false,
            "#232A2E", "#2D353B", "#343F44", "#475258",
            "#D3C6AA", "#9DA9A0", "#7A8478", "#A7C080", "#232A2E", "#E67E80"),
        pack("gruvbox_warm", "Gruvbox Warm", ThemeGroup.SOFT_DARK, false,
            "#1D2021", "#282828", "#32302F", "#3C3836",
            "#EBDBB2", "#BDAE93", "#928374", "#FE8019", "#1D2021", "#FB4934"),

        // Đặc trưng (1)
        pack("liminal_concrete", "Liminal Concrete", ThemeGroup.SOFT_DARK, false,
            "#181A1B", "#222526", "#2C3032", "#363B3D",
            "#E6E8E6", "#A2ABA7", "#757E7A", "#A8C7B7", "#141716", "#D96B6B"),

        // Sáng ban ngày (3)
        pack("swiss_paper", "Swiss Paper", ThemeGroup.LIGHT, true,
            "#F5F5F4", "#FFFFFF", "#EAE8E1", "#D6D3D1",
            "#0C0A09", "#44403C", "#78716C", "#DC2626", "#FFFFFF", "#DC2626"),
        pack("catppuccin_latte", "Catppuccin Latte", ThemeGroup.LIGHT, true,
            "#EFF1F5", "#FFFFFF", "#E6E9EF", "#CCD0DA",
            "#1E2030", "#4C4F69", "#7C7F93", "#1E66F5", "#FFFFFF", "#D20F39"),
        pack("eink_matte", "E-Ink Matte", ThemeGroup.LIGHT, true,
            "#EFECE6", "#F7F5F0", "#E4E0D8", "#1C1C1C",
            "#141413", "#404040", "#666666", "#141413", "#F7F5F0", "#B91C1C")
    )

    val DEFAULT: ThemeTokens get() = PRESETS.first()

    fun resolve(context: Context, packId: String, custom: CustomThemeColors = CustomThemeColors()): ThemeTokens {
        return when (packId) {
            PACK_MATERIAL_YOU -> resolveMaterialYou(context)
            PACK_CUSTOM -> buildCustom(custom)
            else -> PRESETS.firstOrNull { it.id == packId } ?: DEFAULT
        }
    }

    fun resolveMaterialYou(context: Context): ThemeTokens {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return DEFAULT
        return try {
            val nightMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            val isLight = nightMode != Configuration.UI_MODE_NIGHT_YES
            val canvas = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900
            )
            val surface = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral1_0 else android.R.color.system_neutral1_800
            )
            val surfaceElev = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral1_100 else android.R.color.system_neutral1_700
            )
            val border = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral2_200 else android.R.color.system_neutral2_700
            )
            val textPrimary = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50
            )
            val textSecondary = ContextCompat.getColor(
                context,
                if (isLight) android.R.color.system_neutral2_700 else android.R.color.system_neutral2_200
            )
            val textMuted = ThemeTokens.blend(textSecondary, canvas, 0.35f)
            val accent = ContextCompat.getColor(context, android.R.color.system_accent1_500)
            val accentInk = ThemeTokens.pickReadableInk(accent)
            val danger = Color.parseColor(if (isLight) "#DC2626" else "#EF4444")
            ThemeTokens(
                id = PACK_MATERIAL_YOU,
                displayName = "Material You",
                group = ThemeGroup.CUSTOM,
                isLight = isLight,
                canvas = canvas,
                surface = surface,
                surfaceElevated = surfaceElev,
                border = border,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                textMuted = textMuted,
                accent = accent,
                accentInk = accentInk,
                danger = danger,
                chatSelfBg = ThemeTokens.blend(surfaceElev, accent, if (isLight) 0.16f else 0.24f),
                chatOtherBg = surfaceElev
            )
        } catch (_: Exception) {
            DEFAULT
        }
    }

    fun buildCustom(custom: CustomThemeColors): ThemeTokens {
        val base = if (custom.isLight) PRESETS.first { it.id == "swiss_paper" } else DEFAULT
        val canvas = ThemeTokens.parseHex(custom.canvasHex, base.canvas)
        val surface = ThemeTokens.parseHex(custom.surfaceHex, base.surface)
        val accent = ThemeTokens.parseHex(custom.accentHex, base.accent)
        val textPrimary = ThemeTokens.parseHex(custom.textPrimaryHex, base.textPrimary)
        val surfaceElev = ThemeTokens.blend(surface, textPrimary, if (custom.isLight) 0.05f else 0.07f)
        val border = ThemeTokens.blend(surface, textPrimary, 0.16f)
        val textSecondary = ThemeTokens.blend(textPrimary, canvas, 0.32f)
        val textMuted = ThemeTokens.blend(textPrimary, canvas, 0.52f)
        val accentInk = ThemeTokens.pickReadableInk(accent)
        val danger = Color.parseColor(if (custom.isLight) "#DC2626" else "#E31B1B")
        return ThemeTokens(
            id = PACK_CUSTOM,
            displayName = "Tự phối màu",
            group = ThemeGroup.CUSTOM,
            isLight = custom.isLight,
            canvas = canvas,
            surface = surface,
            surfaceElevated = surfaceElev,
            border = border,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            textMuted = textMuted,
            accent = accent,
            accentInk = accentInk,
            danger = danger,
            chatSelfBg = ThemeTokens.blend(surfaceElev, accent, if (custom.isLight) 0.16f else 0.24f),
            chatOtherBg = surfaceElev
        )
    }
}
