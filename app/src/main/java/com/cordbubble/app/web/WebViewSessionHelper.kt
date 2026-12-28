package com.cordbubble.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cordbubble.app.config.AppPrefs

/**
 * Single shared source of truth for WebView settings, User-Agent, and cookie/session
 * persistence across LoginActivity and DiscordWebEngine.
 *
 * Guarantees identical storage/origin/UA identity so Discord never invalidates the
 * session when switching between Login and the floating overlay.
 */
object WebViewSessionHelper {

    fun getWebViewVersionLabel(context: Context): String {
        return WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "Không xác định"
    }

    fun buildUserAgent(context: Context, desktopMode: Boolean = AppPrefs.isDesktopMode): String {
        val fullVersion = WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "131.0.0.0"
        val major = fullVersion.substringBefore('.').toIntOrNull()?.coerceAtLeast(100) ?: 131
        if (desktopMode) {
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }
        val androidVer = Build.VERSION.RELEASE.orEmpty().ifBlank { "14" }
        val model = Build.MODEL.orEmpty().replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Pixel 8" }
        return "Mozilla/5.0 (Linux; Android $androidVer; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun applyPersistentSettings(context: Context, webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = buildUserAgent(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
            } catch (_: Exception) {
                // Safe fallback on OEM WebViews
            }
        }

        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        } catch (_: Exception) {
            // Safe fallback if WebView provider is temporarily unavailable
        }
    }

    /**
     * Forces Chromium to flush buffered cookies & session metadata to flash storage.
     * Safe and lightweight to call on login completion, panel collapse, task removal,
     * and service teardown.
     */
    fun flushSessionNow() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
            // Ignore provider errors during teardown
        }
    }

    /**
     * ONLY call this from the user's explicit "Đăng xuất" confirmation button in SettingsActivity.
     * Never invoke automatically on close, dismiss, hibernate, or trimMemory.
     */
    fun logoutAndClearSession() {
        try {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        } catch (_: Exception) {
        }
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }
        AppPrefs.isLoggedInConfirmed = false
        AppPrefs.lastDiscordPath = "/channels/@me"
    }
}
