package com.cordbubble.app.core.theme

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import org.json.JSONObject

/**
 * 10-second safety rollback guard protecting users against broken .fctheme.json,
 * QuickCSS, UserScript, or extreme custom colors — with an Application-scoped timer
 * so leaving BubbleCustomizeActivity early never leaves an orphaned deadline behind.
 */
object SafetyRollbackManager {

    const val ROLLBACK_WINDOW_MS = 10_000L
    private val appMainHandler = Handler(Looper.getMainLooper())
    private val autoRevertRunnable = Runnable {
        if (AppPrefs.pendingRollbackDeadlineMs > 0L) {
            revertNow()
            try {
                Toast.makeText(
                    CordBubbleApp.instance,
                    R.string.msg_rollback_reverted,
                    Toast.LENGTH_SHORT
                ).show()
            } catch (_: Exception) {
            }
        }
    }

    fun captureSnapshot(): String {
        val pluginsObj = JSONObject()
        AppPrefs.getEnabledPluginsMap().forEach { (k, v) -> pluginsObj.put(k, v) }
        return JSONObject().apply {
            put("themeState", JSONObject(FloatCordThemeState.loadCurrent().toJson()))
            put("styleConfig", JSONObject(AppPrefs.styleConfig.toJson()))
            put("quickCss", AppPrefs.quickCssText)
            put("userScript", AppPrefs.userScriptText)
            put("safeMode", AppPrefs.isSafeModeEnabled)
            put("enabledPlugins", pluginsObj)
        }.toString()
    }

    fun beginPendingChange(snapshotJson: String = captureSnapshot()) {
        AppPrefs.lastSafeSnapshotJson = snapshotJson
        AppPrefs.pendingRollbackDeadlineMs = System.currentTimeMillis() + ROLLBACK_WINDOW_MS
        appMainHandler.removeCallbacks(autoRevertRunnable)
        appMainHandler.postDelayed(autoRevertRunnable, ROLLBACK_WINDOW_MS)
    }

    fun hasPendingRollback(): Boolean = AppPrefs.pendingRollbackDeadlineMs > 0L

    fun remainingSeconds(): Int {
        val dl = AppPrefs.pendingRollbackDeadlineMs
        if (dl <= 0L) return 0
        val left = ((dl - System.currentTimeMillis()) + 999L) / 1000L
        return left.toInt().coerceIn(0, 10)
    }

    fun confirmKeep() {
        appMainHandler.removeCallbacks(autoRevertRunnable)
        AppPrefs.pendingRollbackDeadlineMs = 0L
        AppPrefs.lastSafeSnapshotJson = null
    }

    fun revertNow(): Boolean {
        appMainHandler.removeCallbacks(autoRevertRunnable)
        val raw = AppPrefs.lastSafeSnapshotJson
        AppPrefs.pendingRollbackDeadlineMs = 0L
        AppPrefs.lastSafeSnapshotJson = null
        if (raw.isNullOrBlank()) {
            AppPrefs.quickCssText = ""
            AppPrefs.userScriptText = ""
            CordBubbleApp.instance.notifyStyleChanged()
            return false
        }
        return try {
            val obj = JSONObject(raw)
            obj.optJSONObject("themeState")?.let {
                FloatCordThemeState.saveCurrent(FloatCordThemeState.fromJsonSafe(it.toString()))
            }
            obj.optJSONObject("styleConfig")?.let {
                AppPrefs.styleConfig = com.cordbubble.app.config.BubbleStyleConfig.fromJson(it.toString())
            }
            AppPrefs.quickCssText = obj.optString("quickCss", "")
            AppPrefs.userScriptText = obj.optString("userScript", "")
            AppPrefs.isSafeModeEnabled = obj.optBoolean("safeMode", false)
            obj.optJSONObject("enabledPlugins")?.let { pObj ->
                val keys = pObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    AppPrefs.setPluginEnabled(k, pObj.optBoolean(k, false))
                }
            }
            CordBubbleApp.instance.notifyStyleChanged()
            true
        } catch (_: Exception) {
            AppPrefs.quickCssText = ""
            AppPrefs.userScriptText = ""
            CordBubbleApp.instance.notifyStyleChanged()
            false
        }
    }

    /**
     * Called on Application.onCreate() and Service.onCreate(): if the app crashed or was killed
     * while an unconfirmed change was pending, automatically restore the last known safe snapshot.
     */
    fun recoverIfPendingOnStartup(): Boolean {
        if (AppPrefs.pendingRollbackDeadlineMs > 0L) {
            return revertNow()
        }
        return false
    }
}
