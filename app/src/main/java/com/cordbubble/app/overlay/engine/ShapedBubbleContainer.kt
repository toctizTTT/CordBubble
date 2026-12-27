package com.cordbubble.app.overlay.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleShape
import com.cordbubble.app.config.BubbleStyleConfig
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared container for BOTH the live preview in BubbleCustomizeActivity and the real
 * floating bubble in BubbleOverlayService. Guarantees identical clipping & borders
 * for CIRCLE, SQUIRCLE, ROUNDED, and HEXAGON on every Android 9–15 device.
 *
 * Place the unread badge OUTSIDE this container so clipPath never trims the badge.
 */
class ShapedBubbleContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private var config: BubbleStyleConfig = BubbleStyleConfig()
    private var shadowActive: Boolean = true
    private var avatarBitmap: Bitmap? = null
    private var cachedAvatarPath: String? = null
    private var lastShaderSig: Long = Long.MIN_VALUE
    private val brandIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_bubble_brand)?.mutate()
    private val brandMonoIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_notif_bubble)?.mutate()

    private val clipPath = Path()
    private val borderPath = Path()
    private val boundsRect = RectF()
    private val borderRect = RectF()
    private val shadowRect = RectF()
    private val shadowPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(56, 0, 0, 0)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        setWillNotDraw(false)
    }

    fun applyStyle(newConfig: BubbleStyleConfig) {
        config = newConfig.clamped()
        if (config.customAvatarPath != cachedAvatarPath) {
            cachedAvatarPath = config.customAvatarPath
            val oldBmp = avatarBitmap
            avatarBitmap = AppPrefs.loadCustomAvatarBitmap(cachedAvatarPath)
            if (oldBmp != null && oldBmp !== avatarBitmap && !oldBmp.isRecycled) {
                oldBmp.recycle()
            }
        }
        rebuildPaths(width, height)
        invalidate()
    }

    fun setShadowActive(active: Boolean) {
        if (shadowActive == active) return
        shadowActive = active
        elevation = 0f
        rebuildPaths(width, height)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!cachedAvatarPath.isNullOrBlank() && (avatarBitmap == null || avatarBitmap?.isRecycled == true)) {
            avatarBitmap = AppPrefs.loadCustomAvatarBitmap(cachedAvatarPath)
            invalidate()
        }
    }

    fun release() {
        val bmp = avatarBitmap
        avatarBitmap = null
        if (bmp != null && !bmp.isRecycled) {
            bmp.recycle()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPaths(w, h)
    }

    private fun rebuildPaths(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density
        val drawShadow = config.showShadow && shadowActive
        val shadowPad = if (drawShadow) 4f * density else 0.5f * density
        val borderPx = config.borderWidthDp * density
        val halfBorder = borderPx / 2f

        boundsRect.set(shadowPad, shadowPad, w - shadowPad, h - shadowPad)
        borderRect.set(
            boundsRect.left + halfBorder,
            boundsRect.top + halfBorder,
            boundsRect.right - halfBorder,
            boundsRect.bottom - halfBorder
        )

        buildShapePath(clipPath, boundsRect, config.shape)
        buildShapePath(borderPath, borderRect, config.shape)

        shadowRect.set(boundsRect)
        shadowRect.offset(0f, 2f * density)
        buildShapePath(shadowPath, shadowRect, config.shape)

        fillPaint.color = config.bubbleFillColor
        borderPaint.strokeWidth = borderPx
        val shaderSig = (w.toLong() shl 40) xor (h.toLong() shl 24) xor
            (config.borderColorStart.toLong() shl 4) xor config.borderColorEnd.toLong() xor
            (if (drawShadow) 1L else 0L)
        if (shaderSig != lastShaderSig) {
            lastShaderSig = shaderSig
            if (config.borderColorStart == config.borderColorEnd) {
                borderPaint.shader = null
                borderPaint.color = config.borderColorStart
            } else {
                borderPaint.shader = LinearGradient(
                    borderRect.left,
                    borderRect.top,
                    borderRect.right,
                    borderRect.bottom,
                    config.borderColorStart,
                    config.borderColorEnd,
                    Shader.TileMode.CLAMP
                )
            }
        }
    }

    private fun buildShapePath(target: Path, bounds: RectF, shape: BubbleShape) {
        target.reset()
        val w = bounds.width()
        val h = bounds.height()
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val r = minOf(w, h) / 2f

        when (shape) {
            BubbleShape.CIRCLE -> {
                target.addOval(bounds, Path.Direction.CW)
            }
            BubbleShape.SQUIRCLE -> {
                val radius = minOf(w, h) * 0.34f
                target.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            }
            BubbleShape.ROUNDED -> {
                val radius = minOf(w, h) * 0.22f
                target.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            }
            BubbleShape.HEXAGON -> {
                // Flat-top / pointy-top crisp regular hexagon centered inside bounds
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60 * i - 30).toDouble())
                    val px = cx + (r * cos(angle)).toFloat()
                    val py = cy + (r * sin(angle)).toFloat()
                    if (i == 0) target.moveTo(px, py) else target.lineTo(px, py)
                }
                target.close()
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        // 1. Optional lightweight shadow drawn underneath clipped shape (disabled when tucked in game)
        if (config.showShadow && shadowActive) {
            canvas.drawPath(shadowPath, shadowPaint)
        }

        // 2. Clip background, avatar/icon, and any child views to exact shape path
        val saveCount = canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawPath(clipPath, fillPaint)

        val bmp = avatarBitmap
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, null, boundsRect, bitmapPaint)
        } else if (config.bubbleFillColor == DEFAULT_BRAND_RED && brandIcon != null) {
            // Draw new #E31B1B + white wings logo full-bleed inside clipped Circle/Squircle/Rounded/Hexagon
            brandIcon.setBounds(
                boundsRect.left.toInt(),
                boundsRect.top.toInt(),
                boundsRect.right.toInt(),
                boundsRect.bottom.toInt()
            )
            brandIcon.draw(canvas)
        } else if (brandMonoIcon != null) {
            // Preserve user's custom fill color with centered transparent white emblem
            val inset = (boundsRect.width() * 0.14f).toInt()
            brandMonoIcon.setBounds(
                (boundsRect.left + inset).toInt(),
                (boundsRect.top + inset).toInt(),
                (boundsRect.right - inset).toInt(),
                (boundsRect.bottom - inset).toInt()
            )
            brandMonoIcon.draw(canvas)
        }

        super.dispatchDraw(canvas)
        canvas.restoreToCount(saveCount)

        // 3. Draw crisp anti-aliased gradient border on top
        if (config.borderWidthDp > 0) {
            canvas.drawPath(borderPath, borderPaint)
        }
    }

    companion object {
        private const val DEFAULT_BRAND_RED = 0xFFE31B1B.toInt()
    }
}
