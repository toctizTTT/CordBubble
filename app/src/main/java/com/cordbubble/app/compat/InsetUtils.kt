package com.cordbubble.app.compat

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

object InsetUtils {

    /**
     * Applies safe system bar & display cutout insets for Android 15 edge-to-edge
     * so top toolbars never collide with the status bar and bottom controls clear nav bars.
     */
    fun applySystemBarInsets(
        activity: Activity,
        topView: View?,
        bottomView: View? = null,
        applyImeToBottom: Boolean = false
    ) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val root = activity.findViewById<View>(android.R.id.content) ?: return

        val topBaseTop = topView?.paddingTop ?: 0
        val topBaseLeft = topView?.paddingLeft ?: 0
        val topBaseRight = topView?.paddingRight ?: 0
        val topBaseBottom = topView?.paddingBottom ?: 0

        val bottomBaseTop = bottomView?.paddingTop ?: 0
        val bottomBaseBottom = bottomView?.paddingBottom ?: 0
        val bottomBaseLeft = bottomView?.paddingLeft ?: 0
        val bottomBaseRight = bottomView?.paddingRight ?: 0

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeBottom = if (applyImeToBottom) {
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            } else {
                0
            }

            if (topView != null && bottomView !== topView) {
                topView.setPadding(
                    topBaseLeft + sysBars.left,
                    topBaseTop + sysBars.top,
                    topBaseRight + sysBars.right,
                    topBaseBottom
                )
            }

            if (bottomView != null) {
                val targetBottom = maxOf(sysBars.bottom, imeBottom)
                if (bottomView === topView) {
                    bottomView.setPadding(
                        topBaseLeft + sysBars.left,
                        topBaseTop + sysBars.top,
                        topBaseRight + sysBars.right,
                        bottomBaseBottom + targetBottom
                    )
                } else {
                    bottomView.setPadding(
                        bottomBaseLeft + sysBars.left,
                        bottomBaseTop,
                        bottomBaseRight + sysBars.right,
                        bottomBaseBottom + targetBottom
                    )
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
