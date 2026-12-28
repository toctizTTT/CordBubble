package com.cordbubble.app.core.theme

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.WindowCompat
import com.cordbubble.app.R
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputLayout

/**
 * Zero-flicker hot-reload theme applier for all 6 Launcher Activities (NO Activity.recreate()).
 * Safely updates Status/Nav bar icon polarity, backdrop wallpaper/pattern, radii, borders,
 * semantic colors, and cached Typeface in a single recursive pass.
 */
object LauncherThemeApplier {

    private val KNOWN_PRIMARY = setOf(0xFFFAFAFA.toInt(), 0xFFFFFFFF.toInt(), 0xFF0C0A09.toInt(), 0xFFF2F3F5.toInt(), 0xFFECEFF4.toInt(), 0xFFCDD6F4.toInt(), 0xFFE0DEF4.toInt(), 0xFFC0CAF5.toInt(), 0xFFDCD7BA.toInt(), 0xFFD3C6AA.toInt(), 0xFFEBDBB2.toInt(), 0xFFE6E8E6.toInt(), 0xFF1E2030.toInt(), 0xFF141413.toInt(), 0xFFF5F3EE.toInt(), 0xFFF2F2F2.toInt())
    private val KNOWN_SECONDARY = setOf(0xFFA1A1AA.toInt(), 0xFF9E9EA6.toInt(), 0xFFABA89F.toInt(), 0xFFB5BAC1.toInt(), 0xFFD8DEE9.toInt(), 0xFFBAC2DE.toInt(), 0xFF908CAA.toInt(), 0xFF9AA5CE.toInt(), 0xFFC8C093.toInt(), 0xFF9DA9A0.toInt(), 0xFFBDAE93.toInt(), 0xFFA2ABA7.toInt(), 0xFF44403C.toInt(), 0xFF4C4F69.toInt(), 0xFF404040.toInt())
    private val KNOWN_MUTED = setOf(0xFF8E8E93.toInt(), 0xFF71717A.toInt(), 0xFF6E6E75.toInt(), 0xFF7A776F.toInt(), 0xFF80848E.toInt(), 0xFF8F9BB3.toInt(), 0xFF9399B2.toInt(), 0xFF6E6A86.toInt(), 0xFF565F89.toInt(), 0xFF727169.toInt(), 0xFF7A8478.toInt(), 0xFF928374.toInt(), 0xFF757E7A.toInt(), 0xFF78716C.toInt(), 0xFF7C7F93.toInt(), 0xFF666666.toInt())

    private const val ROLE_KEEP = 0
    private const val ROLE_PRIMARY = 1
    private const val ROLE_SECONDARY = 2
    private const val ROLE_MUTED = 3
    private const val ROLE_ACCENT = 4
    private const val ROLE_ACCENT_INK = 5

    fun apply(
        activity: Activity,
        root: ViewGroup,
        state: FloatCordThemeState = FloatCordThemeState.loadCurrent()
    ) {
        val tokens = state.resolveTokens(activity)
        val arch = state.archetype
        val tf = FontEngine.getActiveTypeface(activity, state.font.family)
        val density = activity.resources.displayMetrics.density

        // 1. Dynamic Status Bar & Navigation Bar colors + Light/Dark icon polarity (fixes Audit #5!)
        @Suppress("DEPRECATION")
        activity.window.statusBarColor = tokens.canvas
        @Suppress("DEPRECATION")
        activity.window.navigationBarColor = tokens.canvas
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = tokens.isLight
        controller.isAppearanceLightNavigationBars = tokens.isLight

        // 2. Backdrop (pre-blurred static bitmap OR zero-alloc repeating pattern OR solid canvas)
        root.background = buildLauncherBackdrop(activity, tokens, state.wallpaper, density)

        // 3. Single recursive pass over the view tree
        walkAndStyle(root, tokens, arch, tf, density, isRoot = true)
    }

    private fun buildLauncherBackdrop(
        activity: Activity,
        tokens: ThemeTokens,
        wall: WallpaperConfig,
        density: Float
    ) = run {
        val bmp: Bitmap? = WallpaperEngine.loadLauncherBitmapCached(activity, wall.launcherBlurPx)
        if (bmp != null && !bmp.isRecycled) {
            val bmpDrawable = BitmapDrawable(activity.resources, bmp).apply {
                gravity = Gravity.FILL
            }
            val dimAlpha = (wall.launcherDimPercent.coerceIn(0, 85) * 255) / 100
            val dimBase = if (tokens.isLight) Color.WHITE else Color.BLACK
            val scrim = ColorDrawable(Color.argb(dimAlpha, Color.red(dimBase), Color.green(dimBase), Color.blue(dimBase)))
            LayerDrawable(arrayOf(bmpDrawable, scrim))
        } else if (wall.pattern != WallpaperPattern.NONE) {
            WallpaperEngine.PatternDrawable(density, wall.pattern, tokens.canvas, tokens.textMuted)
        } else {
            ColorDrawable(tokens.canvas)
        }
    }

    private fun walkAndStyle(
        view: View,
        tokens: ThemeTokens,
        arch: UiArchetype,
        tf: Typeface,
        density: Float,
        isRoot: Boolean = false
    ) {
        val tagStr = view.tag as? String
        if (tagStr == "fc_skip_theme") return

        val strokePx = if (arch.showBorders) OemCompatibilityHelper.dpToPx(view.context, arch.borderWidthDp) else 0
        val cardRad = arch.cardRadiusDp * density
        val btnRad = OemCompatibilityHelper.dpToPx(view.context, arch.buttonRadiusDp)
        val chipRad = arch.chipRadiusDp * density

        if (view is SwissCollapsibleRail) {
            view.applyTheme(tokens, arch)
            return
        }

        if (!isRoot) {
            when (tagStr) {
                "fc_canvas" -> view.setBackgroundColor(tokens.canvas)
                "fc_surface" -> view.setBackgroundColor(tokens.surface)
                "fc_divider" -> view.setBackgroundColor(tokens.border)
                "fc_card" -> {
                    view.elevation = 0f
                    view.background = roundedRect(tokens.surface, tokens.border, cardRad, strokePx)
                }
                "fc_accent_card" -> {
                    view.elevation = 0f
                    view.background = roundedRect(tokens.surface, tokens.accent, cardRad, maxOf(1, strokePx))
                }
                "fc_elevated" -> {
                    view.elevation = 0f
                    view.background = roundedRect(tokens.surfaceElevated, tokens.border, chipRad, strokePx)
                }
            }
        }

        when (view) {
            is MaterialButton -> {
                view.elevation = 0f
                view.cornerRadius = btnRad
                val isDanger = tagStr == "fc_btn_danger" || view.id == R.id.btnLogoutDiscord
                val isSecondary = tagStr == "fc_btn_secondary" || (!isDanger && view.strokeWidth > 0)
                when {
                    isDanger -> {
                        view.backgroundTintList = ColorStateList.valueOf(tokens.surface)
                        view.setTextColor(tokens.danger)
                        view.strokeColor = ColorStateList.valueOf(tokens.danger)
                        view.strokeWidth = maxOf(1, strokePx)
                    }
                    isSecondary -> {
                        view.backgroundTintList = ColorStateList.valueOf(tokens.surface)
                        view.setTextColor(tokens.textPrimary)
                        view.strokeColor = ColorStateList.valueOf(tokens.border)
                        view.strokeWidth = maxOf(1, strokePx)
                    }
                    else -> {
                        view.backgroundTintList = ColorStateList.valueOf(tokens.accent)
                        view.setTextColor(tokens.accentInk)
                        view.strokeWidth = 0
                    }
                }
                view.typeface = tf
                return
            }

            is Chip -> {
                view.elevation = 0f
                view.chipCornerRadius = chipRad
                view.chipStrokeWidth = maxOf(1f, arch.borderWidthDp * density)
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                view.chipBackgroundColor = ColorStateList(states, intArrayOf(tokens.accent, tokens.surface))
                view.chipStrokeColor = ColorStateList(states, intArrayOf(tokens.accent, tokens.border))
                view.setTextColor(ColorStateList(states, intArrayOf(tokens.accentInk, tokens.textPrimary)))
                view.typeface = tf
                return
            }

            is MaterialSwitch -> {
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                view.thumbTintList = ColorStateList(states, intArrayOf(tokens.accentInk, tokens.textSecondary))
                view.trackTintList = ColorStateList(states, intArrayOf(tokens.accent, tokens.surfaceElevated))
                view.trackDecorationTintList = ColorStateList(states, intArrayOf(tokens.accent, tokens.border))
                view.setTextColor(tokens.textPrimary)
                view.typeface = tf
                return
            }

            is Slider -> {
                view.thumbTintList = ColorStateList.valueOf(tokens.accent)
                view.trackActiveTintList = ColorStateList.valueOf(tokens.accent)
                view.trackInactiveTintList = ColorStateList.valueOf(tokens.border)
                return
            }

            is ProgressBar -> {
                view.progressTintList = ColorStateList.valueOf(tokens.accent)
                view.indeterminateTintList = ColorStateList.valueOf(tokens.accent)
                view.progressBackgroundTintList = ColorStateList.valueOf(tokens.border)
                return
            }

            is TextInputLayout -> {
                view.setBoxStrokeColorStateList(
                    ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                        intArrayOf(tokens.accent, tokens.border)
                    )
                )
                view.defaultHintTextColor = ColorStateList.valueOf(tokens.textMuted)
                view.setBoxCornerRadii(cardRad, cardRad, cardRad, cardRad)
            }

            is EditText -> {
                view.setTextColor(tokens.textPrimary)
                view.setHintTextColor(tokens.textMuted)
                // Always keep code editors strictly MONOSPACE!
                view.typeface = if (tagStr == "fc_code_editor") Typeface.MONOSPACE else tf
                if (tagStr == "fc_code_editor" || tagStr == "fc_card") {
                    view.background = roundedRect(tokens.surface, tokens.border, cardRad, maxOf(1, strokePx))
                }
                return
            }

            is ImageButton -> {
                if (view.id != R.id.btnDelete) {
                    view.imageTintList = ColorStateList.valueOf(tokens.textPrimary)
                } else {
                    view.imageTintList = ColorStateList.valueOf(tokens.danger)
                }
            }

            is ImageView -> {
                if (tagStr == "fc_icon_tint") {
                    view.imageTintList = ColorStateList.valueOf(tokens.textSecondary)
                }
            }

            is TextView -> {
                if (tagStr != "fc_keep_color") {
                    val role = (view.getTag(R.id.tag_fc_text_role) as? Int) ?: run {
                        val c = view.currentTextColor
                        val detected = when {
                            tagStr == "fc_text_primary" -> ROLE_PRIMARY
                            tagStr == "fc_text_secondary" -> ROLE_SECONDARY
                            tagStr == "fc_text_muted" -> ROLE_MUTED
                            tagStr == "fc_text_accent" -> ROLE_ACCENT
                            tagStr == "fc_text_accent_ink" -> ROLE_ACCENT_INK
                            c in KNOWN_PRIMARY -> ROLE_PRIMARY
                            c in KNOWN_SECONDARY -> ROLE_SECONDARY
                            c in KNOWN_MUTED -> ROLE_MUTED
                            else -> ROLE_KEEP
                        }
                        view.setTag(R.id.tag_fc_text_role, detected)
                        detected
                    }
                    when (role) {
                        ROLE_PRIMARY -> view.setTextColor(tokens.textPrimary)
                        ROLE_SECONDARY -> view.setTextColor(tokens.textSecondary)
                        ROLE_MUTED -> view.setTextColor(tokens.textMuted)
                        ROLE_ACCENT -> view.setTextColor(tokens.accent)
                        ROLE_ACCENT_INK -> view.setTextColor(tokens.accentInk)
                    }
                }
                view.typeface = if (tagStr == "fc_code_editor") Typeface.MONOSPACE else tf
                return
            }
        }

        // Convert legacy 1dp flat divider Views cleanly (remember role once across theme switches)
        if (!isRoot && view !is ViewGroup && view.layoutParams?.height in 1..4 && tagStr == null) {
            val isDivider = (view.getTag(R.id.tag_fc_divider_role) as? Boolean) ?: run {
                val bg = view.background
                val detected = bg is ColorDrawable && (bg.color == 0xFF262626.toInt() || bg.color == 0xFFD6D3D1.toInt())
                view.setTag(R.id.tag_fc_divider_role, detected)
                detected
            }
            if (isDivider) {
                view.setBackgroundColor(tokens.border)
            }
        }

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                walkAndStyle(view.getChildAt(i), tokens, arch, tf, density, isRoot = false)
            }
        }
    }

    fun roundedRect(fill: Int, stroke: Int, radiusPx: Float, strokePx: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusPx
            if (strokePx > 0) setStroke(strokePx, stroke)
        }
}
