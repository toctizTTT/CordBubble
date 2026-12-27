package com.cordbubble.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.RamMode
import com.cordbubble.app.ui.ExternalLinkProxyActivity
import com.cordbubble.app.ui.FilePickerProxyActivity
import org.json.JSONObject

class DiscordWebEngine(
    rawContext: Context,
    private val listener: EngineListener
) {
    interface EngineListener {
        fun onUnreadChanged(count: Int, hasDot: Boolean)
        fun onRouteChanged(path: String, channelId: String, title: String, isAppReady: Boolean)
        fun onNotificationReceived(notifId: String, title: String, body: String, path: String)
        fun onPageLoading(isLoading: Boolean)
        fun onRenderProcessRecovered()
    }

    private val themedContext = ContextThemeWrapper(rawContext.applicationContext, R.style.Theme_CordBubble)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bridgeJs: String by lazy { loadAssetText("bridge_init.js") }
    private val compactCss: String by lazy { loadAssetText("compact_zalo.css") }

    var webView: WebView = createWebView()
        private set

    private var isHidden: Boolean = false
    private var isHibernatedUrlCleared: Boolean = false
    private val hibernateRunnable = Runnable { performHibernateUnload() }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        val wv = WebView(themedContext)
        wv.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        wv.isVerticalScrollBarEnabled = false
        wv.isHorizontalScrollBarEnabled = false
        wv.setBackgroundColor(themedContext.getColor(R.color.overlay_panel_bg))

        wv.settings.apply {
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
            userAgentString = buildDynamicChromeUserAgent(themedContext)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(wv.settings, false)
            } catch (_: Exception) {
                // Safe fallback on OEM WebViews
            }
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        installSecureBridge(wv)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url ?: return false
                val scheme = uri.scheme.orEmpty().lowercase()
                val host = uri.host.orEmpty().lowercase()

                // Block deep-link hijack schemes that leave the bubble broken
                if (scheme == "discord" || scheme == "intent" || scheme == "market") {
                    return true
                }
                if (scheme == "http" || scheme == "https") {
                    if (isAllowedInWebViewHost(host)) {
                        return false
                    }
                    ExternalLinkProxyActivity.launch(themedContext, uri.toString())
                    return true
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                listener.onPageLoading(true)
                if (url != null && isDiscordOrigin(url)) {
                    injectBridgeFallback(view)
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                listener.onPageLoading(false)
                if (url != null && isDiscordOrigin(url)) {
                    injectBridgeFallback(view)
                    applyCompactCssNow()
                    applyHiddenStateToPage(isHidden)
                    view.evaluateJavascript("window.__cordBubbleProbeState && window.__cordBubbleProbeState();", null)
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                handleRenderProcessGone(view)
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                val acceptTypes = fileChooserParams?.acceptTypes ?: emptyArray()
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                FilePickerProxyActivity.launch(
                    context = themedContext,
                    acceptTypes = acceptTypes,
                    allowMultiple = allowMultiple,
                    callback = filePathCallback
                )
                return true
            }
        }

        return wv
    }

    private fun installSecureBridge(wv: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                wv,
                BRIDGE_OBJECT_NAME,
                ALLOWED_ORIGINS
            ) { _, message, sourceOrigin, _, _ ->
                if (!isDiscordOrigin(sourceOrigin.toString())) return@addWebMessageListener
                val raw = message.data ?: return@addWebMessageListener
                handleBridgeMessage(raw)
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && bridgeJs.isNotBlank()) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, bridgeJs, ALLOWED_ORIGINS)
            } catch (_: Exception) {
                // Will fall back to onPageStarted/onPageFinished injection
            }
        }
    }

    private fun injectBridgeFallback(wv: WebView) {
        if (bridgeJs.isBlank()) return
        wv.evaluateJavascript(bridgeJs, null)
    }

    private fun handleBridgeMessage(rawJson: String) {
        mainHandler.post {
            try {
                val obj = JSONObject(rawJson)
                when (obj.optString("type")) {
                    "unread" -> {
                        if (AppPrefs.isDndTitleBadgeEnabled) {
                            listener.onUnreadChanged(
                                count = obj.optInt("count", 0).coerceAtLeast(0),
                                hasDot = obj.optBoolean("hasDot", false)
                            )
                        }
                    }
                    "route" -> {
                        val path = obj.optString("path", "/channels/@me")
                        val channelId = obj.optString("channelId", "")
                        val title = obj.optString("title", "Discord")
                        val isReady = obj.optBoolean("isAppReady", false)
                        if (path.startsWith("/channels")) {
                            AppPrefs.lastDiscordPath = path
                        }
                        listener.onRouteChanged(path, channelId, title, isReady)
                    }
                    "notification" -> {
                        listener.onNotificationReceived(
                            notifId = obj.optString("id", ""),
                            title = obj.optString("title", "Discord"),
                            body = obj.optString("body", ""),
                            path = obj.optString("path", "")
                        )
                    }
                    "bridge_ready" -> {
                        applyCompactCssNow()
                        applyHiddenStateToPage(isHidden)
                    }
                }
            } catch (_: Exception) {
                // Ignore malformed payloads
            }
        }
    }

    private fun handleRenderProcessGone(deadView: WebView) {
        mainHandler.post {
            val parent = deadView.parent as? ViewGroup
            val index = parent?.indexOfChild(deadView) ?: -1
            parent?.removeView(deadView)
            try {
                deadView.destroy()
            } catch (_: Exception) {
                // Ignore cleanup exceptions on dead renderer
            }
            webView = createWebView()
            if (parent != null && index >= 0) {
                parent.addView(webView, index)
            }
            loadLastOrHome()
            listener.onRenderProcessRecovered()
        }
    }

    fun loadLastOrHome() {
        val target = AppPrefs.lastDiscordPath.takeIf { it.startsWith("/channels") } ?: "/channels/@me"
        isHibernatedUrlCleared = false
        webView.loadUrl("https://discord.com$target")
    }

    fun loadUrl(url: String) {
        isHibernatedUrlCleared = false
        webView.loadUrl(url)
    }

    fun reload() {
        if (isHibernatedUrlCleared) {
            loadLastOrHome()
        } else {
            webView.reload()
        }
    }

    fun goBackInPage(): Boolean {
        return if (webView.canGoBack()) {
            webView.goBack()
            true
        } else {
            false
        }
    }

    fun navigateToChannelPath(path: String) {
        if (!path.startsWith("/")) return
        if (isHibernatedUrlCleared) {
            webView.loadUrl("https://discord.com$path")
            isHibernatedUrlCleared = false
            return
        }
        val escaped = JSONObject.quote(path)
        webView.evaluateJavascript("window.__cordBubbleNavigate && window.__cordBubbleNavigate($escaped);", null)
    }

    fun triggerNotificationClick(notifId: String) {
        if (notifId.isBlank()) return
        val escaped = JSONObject.quote(notifId)
        webView.evaluateJavascript("window.__cordBubbleTriggerNotif && window.__cordBubbleTriggerNotif($escaped);", null)
    }

    fun applyCompactCssNow() {
        val enabled = AppPrefs.effectiveCompactCssEnabled()
        val cssQuoted = if (enabled) JSONObject.quote(compactCss) else "\"\""
        webView.evaluateJavascript(
            "window.__cordBubbleSetCompactCss && window.__cordBubbleSetCompactCss($enabled, $cssQuoted);",
            null
        )
    }

    fun setPanelVisible(visible: Boolean) {
        isHidden = !visible
        mainHandler.removeCallbacks(hibernateRunnable)
        if (visible) {
            webView.visibility = View.VISIBLE
            webView.onResume()
            if (isHibernatedUrlCleared) {
                loadLastOrHome()
            } else {
                applyHiddenStateToPage(false)
                applyCompactCssNow()
            }
        } else {
            when (AppPrefs.ramMode) {
                RamMode.ACTIVE -> {
                    applyHiddenStateToPage(false)
                }
                RamMode.STANDBY -> {
                    applyHiddenStateToPage(true)
                }
                RamMode.HIBERNATED -> {
                    applyHiddenStateToPage(true)
                    webView.onPause()
                    mainHandler.postDelayed(hibernateRunnable, HIBERNATE_DELAY_MS)
                }
            }
        }
    }

    private fun performHibernateUnload() {
        if (!isHidden || AppPrefs.ramMode != RamMode.HIBERNATED) return
        webView.clearCache(false)
        webView.loadUrl("about:blank")
        isHibernatedUrlCleared = true
    }

    private fun applyHiddenStateToPage(hidden: Boolean) {
        webView.evaluateJavascript(
            "window.__cordBubbleSetHidden && window.__cordBubbleSetHidden($hidden);",
            null
        )
    }

    fun clearCache() {
        webView.clearCache(true)
    }

    fun destroy() {
        mainHandler.removeCallbacks(hibernateRunnable)
        try {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.destroy()
        } catch (_: Exception) {
            // Safe teardown
        }
    }

    private fun loadAssetText(assetName: String): String {
        return try {
            themedContext.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private const val BRIDGE_OBJECT_NAME = "CordBubbleBridge"
        private const val HIBERNATE_DELAY_MS = 120_000L

        val ALLOWED_ORIGINS: Set<String> = setOf(
            "https://discord.com",
            "https://*.discord.com"
        )

        private fun isDiscordOrigin(url: String): Boolean {
            val uri = try {
                Uri.parse(url)
            } catch (_: Exception) {
                return false
            }
            val host = uri.host.orEmpty().lowercase()
            return uri.scheme.equals("https", ignoreCase = true) &&
                (host == "discord.com" || host.endsWith(".discord.com"))
        }

        private fun isAllowedInWebViewHost(host: String): Boolean {
            return host == "discord.com" ||
                host.endsWith(".discord.com") ||
                host == "discordapp.com" ||
                host.endsWith(".discordapp.com") ||
                host == "discordapp.net" ||
                host.endsWith(".discordapp.net") ||
                host.endsWith(".hcaptcha.com") ||
                host == "hcaptcha.com" ||
                host == "accounts.google.com" ||
                host == "challenges.cloudflare.com"
        }

        fun getWebViewVersionLabel(context: Context): String {
            return WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "Không xác định"
        }

        fun buildDynamicChromeUserAgent(context: Context): String {
            val fullVersion = WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "131.0.0.0"
            val major = fullVersion.substringBefore('.').toIntOrNull()?.coerceAtLeast(100) ?: 131
            val androidVer = Build.VERSION.RELEASE.orEmpty().ifBlank { "14" }
            val model = Build.MODEL.orEmpty().replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Pixel 8" }
            return "Mozilla/5.0 (Linux; Android $androidVer; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
        }
    }
}
