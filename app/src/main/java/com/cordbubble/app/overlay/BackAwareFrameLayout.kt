package com.cordbubble.app.overlay

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class BackAwareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onBackPressedListener: (() -> Boolean)? = null
    var onOutsideTouchListener: (() -> Boolean)? = null

    private var backCallback: Any? = null
    private var backDownTracked = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            val handled = onOutsideTouchListener?.invoke() ?: false
            if (handled) return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerPredictiveBackIfSupported()
    }

    override fun onDetachedFromWindow() {
        unregisterPredictiveBackIfSupported()
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                backDownTracked = true
                return true
            } else if (event.action == KeyEvent.ACTION_UP && backDownTracked) {
                backDownTracked = false
                if (!event.isCanceled) {
                    val handled = onBackPressedListener?.invoke() ?: false
                    if (handled) return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun registerPredictiveBackIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val dispatcher = findOnBackInvokedDispatcher() ?: return
            val callback = OnBackInvokedCallback {
                onBackPressedListener?.invoke()
            }
            dispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
            backCallback = callback
        }
    }

    private fun unregisterPredictiveBackIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = backCallback as? OnBackInvokedCallback ?: return
            try {
                findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb)
            } catch (_: Exception) {
                // Ignore if window dispatcher already torn down
            }
            backCallback = null
        }
    }
}
