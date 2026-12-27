package com.cordbubble.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleStyleConfig
import kotlin.math.abs
import kotlin.math.hypot

class BubblePhysicsController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val bubbleView: View,
    private val bubbleParams: WindowManager.LayoutParams,
    private val callbacks: Callbacks
) : View.OnTouchListener {

    interface Callbacks {
        fun onBubbleClicked()
        fun onDragStarted()
        fun onDragMoved(isInsideDismiss: Boolean, dismissCenterX: Int, dismissCenterY: Int)
        fun onDragEnded(shouldDismiss: Boolean)
    }

    private var style: BubbleStyleConfig = AppPrefs.styleConfig
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val mainHandler = Handler(Looper.getMainLooper())
    private var velocityTracker: VelocityTracker? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var startParamX = 0
    private var startParamY = 0
    private var isDragging = false
    private var wasInsideDismiss = false

    private val springHolderX = FloatValueHolder(0f)
    private val springHolderY = FloatValueHolder(0f)

    private val springX = SpringAnimation(springHolderX).apply {
        spring = SpringForce().apply {
            stiffness = SpringForce.STIFFNESS_MEDIUM
            dampingRatio = SpringForce.DAMPING_RATIO_LOW_BOUNCY
        }
        addUpdateListener { _, value, _ ->
            bubbleParams.x = value.toInt()
            safeUpdateLayout()
        }
    }

    private val springY = SpringAnimation(springHolderY).apply {
        spring = SpringForce().apply {
            stiffness = SpringForce.STIFFNESS_MEDIUM
            dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
        }
        addUpdateListener { _, value, _ ->
            bubbleParams.y = value.toInt()
            safeUpdateLayout()
        }
    }

    private val idleDimRunnable = Runnable {
        if (!isDragging && style.autoDimWhenIdle) {
            val targetAlpha = style.idleAlphaPercent / 100f
            bubbleView.animate().alpha(targetAlpha).setDuration(320L).start()
        }
    }

    fun updateStyle(newStyle: BubbleStyleConfig) {
        style = newStyle.clamped()
        bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(180L).start()
        scheduleIdleDim()
        applySavedPositionRatio()
    }

    fun applySavedPositionRatio() {
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
        val size = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))
        val minX = bounds.safeLeft
        val maxX = (bounds.safeRight - size).coerceAtLeast(minX)
        val minY = bounds.safeTop
        val maxY = (bounds.safeBottom - size).coerceAtLeast(minY)

        val targetX = if (style.snapToEdge) {
            if (AppPrefs.bubblePosXRatio < 0.5f) minX else maxX
        } else {
            (minX + (maxX - minX) * AppPrefs.bubblePosXRatio).toInt().coerceIn(minX, maxX)
        }
        val targetY = (minY + (maxY - minY) * AppPrefs.bubblePosYRatio).toInt().coerceIn(minY, maxY)

        cancelSprings()
        bubbleParams.x = targetX
        bubbleParams.y = targetY
        safeUpdateLayout()
    }

    fun wakeUpAlpha() {
        mainHandler.removeCallbacks(idleDimRunnable)
        bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(120L).start()
        scheduleIdleDim()
    }

    fun scheduleIdleDim() {
        mainHandler.removeCallbacks(idleDimRunnable)
        if (style.autoDimWhenIdle) {
            mainHandler.postDelayed(idleDimRunnable, IDLE_DIM_DELAY_MS)
        }
    }

    fun destroy() {
        mainHandler.removeCallbacks(idleDimRunnable)
        cancelSprings()
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun cancelSprings() {
        if (springX.isRunning) springX.cancel()
        if (springY.isRunning) springY.cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelSprings()
                mainHandler.removeCallbacks(idleDimRunnable)
                bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(90L).start()
                bubbleView.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90L).start()

                downRawX = event.rawX
                downRawY = event.rawY
                startParamX = bubbleParams.x
                startParamY = bubbleParams.y
                isDragging = false
                wasInsideDismiss = false

                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY

                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                    callbacks.onDragStarted()
                }

                if (isDragging) {
                    val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
                    val size = bubbleParams.width
                    val rawX = (startParamX + dx).toInt()
                    val rawY = (startParamY + dy).toInt()

                    val dismissCx = bounds.totalWidth / 2
                    val dismissCy = bounds.safeBottom - OemCompatibilityHelper.dpToPx(context, 78)
                    val bubbleCx = rawX + size / 2
                    val bubbleCy = rawY + size / 2
                    val dist = hypot((bubbleCx - dismissCx).toDouble(), (bubbleCy - dismissCy).toDouble())
                    val magnetRadius = OemCompatibilityHelper.dpToPx(context, 78).toDouble()
                    val insideDismiss = dist <= magnetRadius

                    if (insideDismiss) {
                        if (!wasInsideDismiss) {
                            wasInsideDismiss = true
                            vibrateTick()
                        }
                        // Magnetic snap toward dismiss X center
                        bubbleParams.x = dismissCx - size / 2
                        bubbleParams.y = dismissCy - size / 2
                    } else {
                        wasInsideDismiss = false
                        bubbleParams.x = rawX
                        bubbleParams.y = rawY
                    }
                    safeUpdateLayout()
                    callbacks.onDragMoved(insideDismiss, dismissCx, dismissCy)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                bubbleView.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val velX = velocityTracker?.xVelocity ?: 0f
                val velY = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (!isDragging) {
                    scheduleIdleDim()
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        vibrateTick()
                        callbacks.onBubbleClicked()
                    }
                    return true
                }

                val dismissNow = wasInsideDismiss && event.actionMasked == MotionEvent.ACTION_UP
                callbacks.onDragEnded(dismissNow)
                if (dismissNow) {
                    return true
                }

                val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
                val size = bubbleParams.width
                val minX = bounds.safeLeft
                val maxX = (bounds.safeRight - size).coerceAtLeast(minX)
                val minY = bounds.safeTop
                val maxY = (bounds.safeBottom - size).coerceAtLeast(minY)

                val predictedX = bubbleParams.x + velX * 0.12f
                val targetX = if (style.snapToEdge) {
                    val midX = (minX + maxX) / 2f
                    if (predictedX + size / 2f < midX) minX.toFloat() else maxX.toFloat()
                } else {
                    predictedX.coerceIn(minX.toFloat(), maxX.toFloat())
                }
                val targetY = (bubbleParams.y + velY * 0.08f).coerceIn(minY.toFloat(), maxY.toFloat())

                // Persist normalized % ratios so rotation keeps position proportional
                val widthSpan = (maxX - minX).coerceAtLeast(1)
                val heightSpan = (maxY - minY).coerceAtLeast(1)
                AppPrefs.bubblePosXRatio = ((targetX - minX) / widthSpan).coerceIn(0f, 1f)
                AppPrefs.bubblePosYRatio = ((targetY - minY) / heightSpan).coerceIn(0.05f, 0.92f)

                springHolderX.value = bubbleParams.x.toFloat()
                springHolderY.value = bubbleParams.y.toFloat()
                springX.setStartVelocity(velX * 0.5f)
                springY.setStartVelocity(velY * 0.4f)
                springX.animateToFinalPosition(targetX)
                springY.animateToFinalPosition(targetY)

                scheduleIdleDim()
                return true
            }
        }
        return false
    }

    private fun safeUpdateLayout() {
        try {
            if (bubbleView.isAttachedToWindow) {
                windowManager.updateViewLayout(bubbleView, bubbleParams)
            }
        } catch (_: Exception) {
            // Ignore race if window was detached
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateTick() {
        if (!style.hapticFeedback) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                vibrator.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
            // Ignore missing vibrator hardware
        }
    }

    companion object {
        private const val IDLE_DIM_DELAY_MS = 3500L
    }
}
