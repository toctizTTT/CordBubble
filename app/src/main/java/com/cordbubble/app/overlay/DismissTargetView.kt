package com.cordbubble.app.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.cordbubble.app.R

class DismissTargetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var isHot: Boolean = false
    private val closeIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_close)?.mutate()
    private var idleCircleColor: Int = ContextCompat.getColor(context, R.color.dismiss_circle_idle)
    private var hotCircleColor: Int = ContextCompat.getColor(context, R.color.dismiss_circle_hot)

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = Color.argb(190, 255, 255, 255)
    }

    fun applyTheme(tokens: com.cordbubble.app.core.theme.ThemeTokens) {
        idleCircleColor = Color.argb(230, Color.red(tokens.surface), Color.green(tokens.surface), Color.blue(tokens.surface))
        hotCircleColor = Color.argb(242, Color.red(tokens.danger), Color.green(tokens.danger), Color.blue(tokens.danger))
        strokePaint.color = tokens.border
        closeIcon?.setTint(tokens.textPrimary)
        invalidate()
    }

    fun setHot(hot: Boolean) {
        if (isHot == hot) return
        isHot = hot
        animate()
            .scaleX(if (hot) 1.22f else 1f)
            .scaleY(if (hot) 1.22f else 1f)
            .setDuration(140L)
            .start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) / 2f) - (strokePaint.strokeWidth * 1.5f)
        circlePaint.color = if (isHot) hotCircleColor else idleCircleColor
        canvas.drawCircle(cx, cy, radius, circlePaint)
        canvas.drawCircle(cx, cy, radius, strokePaint)

        closeIcon?.let { icon ->
            val iconSize = (radius * 0.85f).toInt()
            icon.setBounds(
                (cx - iconSize / 2f).toInt(),
                (cy - iconSize / 2f).toInt(),
                (cx + iconSize / 2f).toInt(),
                (cy + iconSize / 2f).toInt()
            )
            icon.draw(canvas)
        }
    }
}
