package com.cordbubble.app.core.theme

/**
 * 5 independent UI structural archetypes applied consistently across Launcher Activities,
 * Floating Overlay Panel, Message Preview Flyout, and Discord Web CSS.
 */
enum class UiArchetype(
    val key: String,
    val labelVi: String,
    val cardRadiusDp: Int,
    val buttonRadiusDp: Int,
    val chipRadiusDp: Int,
    val borderWidthDp: Int,
    val showBorders: Boolean,
    val densityPaddingDp: Int,
    val headerHeightDp: Int,
    val pressScale: Float,
    val chatBubbleMode: Boolean
) {
    SWISS_GRID(
        key = "SWISS_GRID",
        labelVi = "Lưới Thụy Sĩ",
        cardRadiusDp = 6,
        buttonRadiusDp = 6,
        chipRadiusDp = 4,
        borderWidthDp = 1,
        showBorders = true,
        densityPaddingDp = 14,
        headerHeightDp = 44,
        pressScale = 0.98f,
        chatBubbleMode = false
    ),
    SOFT_BENTO(
        key = "SOFT_BENTO",
        labelVi = "Bo mềm Bento",
        cardRadiusDp = 16,
        buttonRadiusDp = 14,
        chipRadiusDp = 10,
        borderWidthDp = 0,
        showBorders = false,
        densityPaddingDp = 16,
        headerHeightDp = 48,
        pressScale = 0.96f,
        chatBubbleMode = false
    ),
    TACTILE_HARDWARE(
        key = "TACTILE_HARDWARE",
        labelVi = "Viền dày cơ khí",
        cardRadiusDp = 8,
        buttonRadiusDp = 8,
        chipRadiusDp = 4,
        borderWidthDp = 2,
        showBorders = true,
        densityPaddingDp = 14,
        headerHeightDp = 46,
        pressScale = 0.94f,
        chatBubbleMode = false
    ),
    GAMING_HUD_COMPACT(
        key = "GAMING_HUD_COMPACT",
        labelVi = "Gọn chơi game",
        cardRadiusDp = 2,
        buttonRadiusDp = 2,
        chipRadiusDp = 2,
        borderWidthDp = 1,
        showBorders = true,
        densityPaddingDp = 10,
        headerHeightDp = 38,
        pressScale = 0.99f,
        chatBubbleMode = false
    ),
    ZALO_BUBBLE(
        key = "ZALO_BUBBLE",
        labelVi = "Bong bóng Zalo",
        cardRadiusDp = 14,
        buttonRadiusDp = 20,
        chipRadiusDp = 16,
        borderWidthDp = 1,
        showBorders = false,
        densityPaddingDp = 14,
        headerHeightDp = 44,
        pressScale = 0.96f,
        chatBubbleMode = true
    );

    companion object {
        fun fromKey(key: String?): UiArchetype =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SWISS_GRID
    }
}
