package com.cordbubble.app.overlay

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
import android.view.View
import androidx.core.content.ContextCompat
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleShape
import com.cordbubble.app.config.BubbleStyleConfig
import kotlin.math.cos
import kotlin.math.sin

class BubbleAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var config: BubbleStyleConfig = BubbleStyleConfig()
    private var avatarBitmap: Bitmap? = null
    private var cachedAvatarPath: String? = null
    private val brandIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_bubble_brand)?.mutate()

    private val shapePath = Path()
    private val innerPath = Path()
    private val shadowPath = Path()
    private val rect = RectF()
    private val innerRect = RectF()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(65, 0, 0, 0)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun applyStyle(newConfig: BubbleStyleConfig) {
        config = newConfig.clamped()
        if (config.customAvatarPath != cachedAvatarPath) {
            cachedAvatarPath = config.customAvatarPath
            avatarBitmap = AppPrefs.loadCustomAvatarBitmap(cachedAvatarPath)
        }
        rebuildPaths(width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPaths(w, h)
    }

    private fun rebuildPaths(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density
        val shadowPad = if (config.showShadow) 5f * density else 1f * density
        val borderPx = config.borderWidthDp * density
        val halfBorder = borderPx / 2f

        rect.set(shadowPad + halfBorder, shadowPad + halfBorder, w - shadowPad - halfBorder, h - shadowPad - halfBorder)
        innerRect.set(rect.left + halfBorder, rect.top + halfBorder, rect.right - halfBorder, rect.bottom - halfBorder)

        buildShapePath(shapePath, rect, config.shape)
        buildShapePath(innerPath, innerRect, config.shape)

        val shadowRect = RectF(rect).apply { offset(0f, 2.5f * density) }
        buildShapePath(shadowPath, shadowRect, config.shape)

        borderPaint.strokeWidth = borderPx
        borderPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            config.borderColorStart,
            config.borderColorEnd,
            Shader.TileMode.CLAMP
        )
        fillPaint.color = config.bubbleFillColor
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        if (config.showShadow) {
            shadowPaint.color = Color.argb(46, 0, 0, 0)
            canvas.drawPath(shadowPath, shadowPaint)
        }

        canvas.drawPath(innerPath, fillPaint)

        val bmp = avatarBitmap
        if (bmp != null && !bmp.isRecycled) {
            val saveCount = canvas.save()
            canvas.clipPath(innerPath)
            canvas.drawBitmap(bmp, null, innerRect, bitmapPaint)
            canvas.restoreToCount(saveCount)
        } else if (brandIcon != null) {
            val inset = (innerRect.width() * 0.22f).toInt()
            brandIcon.setBounds(
                (innerRect.left + inset).toInt(),
                (innerRect.top + inset).toInt(),
                (innerRect.right - inset).toInt(),
                (innerRect.bottom - inset).toInt()
            )
            brandIcon.draw(canvas)
        }

        if (config.borderWidthDp > 0) {
            canvas.drawPath(shapePath, borderPaint)
        }
    }
}
