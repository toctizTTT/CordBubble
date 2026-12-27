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
import com.cordbubble.app.overlay.engine.ShapedBubbleContainer
import kotlin.math.abs

class BubblePhysicsController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val bubbleView: View,
    private val bubbleContainer: ShapedBubbleContainer?,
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
    private var isTucked = false
    private var dockedOnLeft = false

    // Pre-computed per-drag constants to keep ACTION_MOVE 0-allocation at 120Hz
    private var dragDismissCx = 0
    private var dragDismissCy = 0
    private var dragMagnetRadiusSq = 0L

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

    private val idleTuckAndDimRunnable = Runnable {
        if (!isDragging) {
            applyTuckAndDimNow(animate = true)
        }
    }

    fun updateStyle(newStyle: BubbleStyleConfig) {
        style = newStyle.clamped()
        bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(140L).start()
        bubbleContainer?.setShadowActive(style.showShadow)
        dockedOnLeft = AppPrefs.bubblePosXRatio < 0.5f
        applySavedPositionRatio(tuckImmediately = false)
        scheduleIdleTuckAndDim()
    }

    fun onPanelCollapsed() {
        dockedOnLeft = AppPrefs.bubblePosXRatio < 0.5f
        bubbleContainer?.setShadowActive(style.showShadow)
        if (style.autoTuckOnCollapse) {
            applyTuckAndDimNow(animate = true)
        } else {
            applySavedPositionRatio(tuckImmediately = false)
            scheduleIdleTuckAndDim()
        }
    }

    fun onConfigurationRotated() {
        dockedOnLeft = AppPrefs.bubblePosXRatio < 0.5f
        cancelSprings()
        applySavedPositionRatio(tuckImmediately = style.autoTuckOnCollapse)
        if (style.autoDimWhenIdle && style.idleDimDelayMs >= 0L) {
            bubbleView.alpha = style.idleAlphaPercent / 100f
            bubbleContainer?.setShadowActive(false)
        }
    }

    fun applySavedPositionRatio(tuckImmediately: Boolean = style.autoTuckOnCollapse) {
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
        val size = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))
        val minY = bounds.safeTop
        val maxY = (bounds.safeBottom - size).coerceAtLeast(minY)
        val targetY = (minY + (maxY - minY) * AppPrefs.bubblePosYRatio).toInt().coerceIn(minY, maxY)

        dockedOnLeft = AppPrefs.bubblePosXRatio < 0.5f
        val targetX = if (tuckImmediately && style.snapToEdge) {
            isTucked = true
            computeTuckedX(bounds.totalWidth, size, dockedOnLeft)
        } else if (style.snapToEdge) {
            isTucked = false
            computeUntuckedX(bounds.safeLeft, bounds.safeRight, size, dockedOnLeft)
        } else {
            isTucked = false
            val span = (bounds.safeRight - size - bounds.safeLeft).coerceAtLeast(0)
            (bounds.safeLeft + span * AppPrefs.bubblePosXRatio).toInt()
        }

        cancelSprings()
        bubbleParams.x = targetX
        bubbleParams.y = targetY
        safeUpdateLayout()
    }

    fun wakeUpAlpha() {
        mainHandler.removeCallbacks(idleTuckAndDimRunnable)
        isTucked = false
        bubbleContainer?.setShadowActive(style.showShadow)
        bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(100L).start()
        scheduleIdleTuckAndDim()
    }

    /** Untucks and brightens bubble while a message preview flyout is displayed. */
    fun revealForPreview() {
        mainHandler.removeCallbacks(idleTuckAndDimRunnable)
        isTucked = false
        dockedOnLeft = AppPrefs.bubblePosXRatio < 0.5f
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
        val size = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))
        val targetX = computeUntuckedX(bounds.safeLeft, bounds.safeRight, size, dockedOnLeft)
        animateBubbleX(targetX.toFloat())
        bubbleContainer?.setShadowActive(style.showShadow)
        bubbleView.animate().alpha(style.activeAlphaPercent / 100f).setDuration(120L).start()
    }

    fun isDockedOnLeft(): Boolean = dockedOnLeft

    fun getUntuckedBubbleX(): Int {
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
        val size = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))
        return computeUntuckedX(bounds.safeLeft, bounds.safeRight, size, dockedOnLeft)
    }

    fun getBubbleY(): Int = bubbleParams.y

    fun getBubbleSizePx(): Int = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))

    fun scheduleIdleTuckAndDim() {
        mainHandler.removeCallbacks(idleTuckAndDimRunnable)
        val delay = style.idleDimDelayMs
        if (delay >= 0L && (style.autoDimWhenIdle || style.autoTuckOnCollapse)) {
            mainHandler.postDelayed(idleTuckAndDimRunnable, delay)
        }
    }

    private fun applyTuckAndDimNow(animate: Boolean) {
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
        val size = bubbleParams.width.coerceAtLeast(OemCompatibilityHelper.dpToPx(context, style.sizeDp))
        val targetAlpha = if (style.autoDimWhenIdle && style.idleDimDelayMs >= 0L) {
            style.idleAlphaPercent / 100f
        } else {
            style.activeAlphaPercent / 100f
        }

        // Disable shadow while tucked & dimmed to minimize SurfaceFlinger cost in games
        bubbleContainer?.setShadowActive(false)

        if (style.autoTuckOnCollapse && style.snapToEdge) {
            isTucked = true
            val tuckX = computeTuckedX(bounds.totalWidth, size, dockedOnLeft)
            if (animate) {
                animateBubbleX(tuckX.toFloat())
            } else {
                cancelSprings()
                bubbleParams.x = tuckX
                safeUpdateLayout()
            }
        }

        if (animate) {
            bubbleView.animate().alpha(targetAlpha).setDuration(220L).start()
        } else {
            bubbleView.alpha = targetAlpha
        }
    }

    private fun computeTuckedX(totalWidth: Int, bubbleSize: Int, onLeft: Boolean): Int {
        val tuckPx = (bubbleSize * style.edgeTuckPercent / 100f).toInt()
        return if (onLeft) -tuckPx else (totalWidth - bubbleSize + tuckPx)
    }

    private fun computeUntuckedX(safeLeft: Int, safeRight: Int, bubbleSize: Int, onLeft: Boolean): Int {
        return if (onLeft) safeLeft else (safeRight - bubbleSize).coerceAtLeast(safeLeft)
    }

    private fun animateBubbleX(targetX: Float, startVelX: Float = 0f) {
        springHolderX.value = bubbleParams.x.toFloat()
        if (springX.isRunning) springX.cancel()
        springX.setStartVelocity(startVelX)
        springX.animateToFinalPosition(targetX)
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        bubbleView.animate().cancel()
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
                mainHandler.removeCallbacks(idleTuckAndDimRunnable)
                bubbleContainer?.setShadowActive(style.showShadow)
                bubbleView.animate()
                    .alpha(style.activeAlphaPercent / 100f)
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .setDuration(80L)
                    .start()

                downRawX = event.rawX
                downRawY = event.rawY
                startParamX = bubbleParams.x
                startParamY = bubbleParams.y
                isDragging = false
                wasInsideDismiss = false

                // Cache bounds & dismiss geometry once per gesture (0 IPC / 0 allocs in ACTION_MOVE)
                val bounds = OemCompatibilityHelper.getSafeScreenBounds(context)
                val magnetR = OemCompatibilityHelper.dpToPx(context, 78)
                dragDismissCx = bounds.totalWidth / 2
                dragDismissCy = bounds.safeBottom - magnetR
                dragMagnetRadiusSq = magnetR.toLong() * magnetR.toLong()

                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY

                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                    isTucked = false
                    callbacks.onDragStarted()
                }

                if (isDragging) {
                    val size = bubbleParams.width
                    val rawX = (startParamX + dx).toInt()
                    val rawY = (startParamY + dy).toInt()

                    val diffX = (rawX + size / 2 - dragDismissCx).toLong()
                    val diffY = (rawY + size / 2 - dragDismissCy).toLong()
                    val insideDismiss = (diffX * diffX + diffY * diffY) <= dragMagnetRadiusSq

                    if (insideDismiss) {
                        if (!wasInsideDismiss) {
                            wasInsideDismiss = true
                            vibrateTick()
                        }
                        bubbleParams.x = dragDismissCx - size / 2
                        bubbleParams.y = dragDismissCy - size / 2
                    } else {
                        wasInsideDismiss = false
                        bubbleParams.x = rawX
                        bubbleParams.y = rawY
                    }
                    safeUpdateLayout()
                    callbacks.onDragMoved(insideDismiss, dragDismissCx, dragDismissCy)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                bubbleView.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val velX = velocityTracker?.xVelocity ?: 0f
                val velY = velocityTracker?.yVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (!isDragging) {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        vibrateTick()
                        // Single tap on tucked half opens panel directly (no double tap needed!)
                        isTucked = false
                        callbacks.onBubbleClicked()
                    } else {
                        scheduleIdleTuckAndDim()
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
                dockedOnLeft = (predictedX + size / 2f) < ((minX + maxX) / 2f)

                val targetX = if (style.snapToEdge) {
                    computeUntuckedX(minX, bounds.safeRight, size, dockedOnLeft).toFloat()
                } else {
                    predictedX.coerceIn(minX.toFloat(), maxX.toFloat())
                }
                val targetY = (bubbleParams.y + velY * 0.08f).coerceIn(minY.toFloat(), maxY.toFloat())

                val widthSpan = (maxX - minX).coerceAtLeast(1)
                val heightSpan = (maxY - minY).coerceAtLeast(1)
                AppPrefs.bubblePosXRatio = if (style.snapToEdge) {
                    if (dockedOnLeft) 0f else 1f
                } else {
                    ((targetX - minX) / widthSpan).coerceIn(0f, 1f)
                }
                AppPrefs.bubblePosYRatio = ((targetY - minY) / heightSpan).coerceIn(0.05f, 0.92f)

                springHolderX.value = bubbleParams.x.toFloat()
                springHolderY.value = bubbleParams.y.toFloat()
                springX.setStartVelocity(velX * 0.5f)
                springY.setStartVelocity(velY * 0.4f)
                springX.animateToFinalPosition(targetX)
                springY.animateToFinalPosition(targetY)

                scheduleIdleTuckAndDim()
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
}
