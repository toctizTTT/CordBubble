package com.cordbubble.app.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.RamMode
import com.cordbubble.app.core.prefs.PinnedChannelStore
import com.cordbubble.app.ui.ExternalLinkProxyActivity
import com.cordbubble.app.ui.FilePickerProxyActivity
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

class DiscordWebEngine(
    rawContext: Context,
    private val listener: EngineListener,
    private val notifyOverlayOnFilePicker: Boolean = true
) {
    interface EngineListener {
        fun onUnreadChanged(count: Int, hasDot: Boolean)
        fun onRouteChanged(path: String, channelId: String, title: String, isAppReady: Boolean)
        fun onNotificationReceived(notifId: String, title: String, body: String, path: String)
        fun onIncomingMessageNotification(
            source: String,
            messageId: String,
            notifId: String,
            authorName: String,
            content: String,
            path: String,
            isMention: Boolean,
            channelId: String = "",
            guildId: String = "",
            isDm: Boolean = false,
            isPinned: Boolean = false
        ) {
            onNotificationReceived(notifId, authorName, content, path)
        }
        fun onPageLoading(isLoading: Boolean)
        fun onRenderProcessRecovered()
        fun onSessionExpiredHint(show: Boolean) {}
        fun onHapticRequested(kind: String) {}
        fun onSafeModeAutoTriggered(reason: String) {}
        fun onElementSelectorPicked(selector: String) {}
        fun onHideKeyboardRequested() {}
        fun onInputFocusChanged(focused: Boolean) {}
    }

    data class CurrentChannelInfo(
        val url: String,
        val path: String,
        val title: String,
        val iconUrl: String?
    )

    private val themedContext = ContextThemeWrapper(rawContext.applicationContext, R.style.Theme_CordBubble)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val miniPatcherJs: String by lazy { loadAssetText("mini_patcher.js") }
    private val pluginsPhase2Js: String by lazy { loadAssetText("plugins_phase2.js") }
    private val bridgeJs: String by lazy { loadAssetText("bridge_init.js") }
    private val compactCss: String by lazy { loadAssetText("compact_zalo.css") }
    private val transparentVideoPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }
    private val nativeTelemetryBlockedCount = AtomicInteger(0)
    private val verifyCallbacks = java.util.concurrent.ConcurrentHashMap<String, (String) -> Unit>()
    private val verifySeq = AtomicInteger(0)
    private val bridgeEventCount = AtomicInteger(0)
    private val healAttempts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile
    private var lastCoreDiagJson: String? = null
    @Volatile
    private var lastIsBubbleCollapsed: Boolean = true

    var webView: WebView = createWebView()
        private set

    private var isHidden: Boolean = false
    private var isHibernated: Boolean = false
    private var isOnLoginRoute: Boolean = false
    private var isPageCurrentlyLoading: Boolean = false
    private var hasDocumentStartScript: Boolean = false
    private var docStartScriptHandler: androidx.webkit.ScriptHandler? = null
    private var lastDocStartBootJson: String = ""
    private var lastAppliedUserScript: String = ""
    private val docStartRefreshRunnable = Runnable { refreshDocumentStartScriptNow() }
    private val hibernateRunnable = Runnable { performHibernatePause() }
    private val sessionExpiredHintRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!isOnLoginRoute) return
            if (isPageCurrentlyLoading) {
                mainHandler.postDelayed(this, 1500L)
                return
            }
            listener.onSessionExpiredHint(true)
        }
    }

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
        wv.setBackgroundColor(effectiveThemeTokens().canvas)
        // Keep Chromium renderer alive at IMPORTANT priority even when overlay is hidden (prevents LMK reload!)
        wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

        WebViewSessionHelper.applyPersistentSettings(themedContext, wv)

        installSecureBridge(wv)
        installServiceWorkerInterceptor(themedContext)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                return interceptWebRequest(themedContext, request, nativeTelemetryBlockedCount)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url ?: return false
                val scheme = uri.scheme.orEmpty().lowercase()
                val host = uri.host.orEmpty().lowercase()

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
                isPageCurrentlyLoading = true
                listener.onPageLoading(true)
                if (url != null && isDiscordOrigin(url)) {
                    healAttempts.remove(url)
                    if (!hasDocumentStartScript) {
                        injectBridgeFallback(view)
                    }
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                isPageCurrentlyLoading = false
                listener.onPageLoading(false)
                if (url != null && isDiscordOrigin(url)) {
                    verifyAndHealCore(view, url)
                    mainHandler.postDelayed({
                        if (!isHibernated && view === webView && !isPageCurrentlyLoading) {
                            verifyAndHealCore(view, url)
                        }
                    }, 1_500L)
                    applyCoreBootConfigNow()
                    applyCompactCssNow()
                    applyDynamicUiCssNow()
                    applyHiddenStateToPage(isHidden)
                    setBubbleCollapsed(lastIsBubbleCollapsed)
                    executeUserScriptIfAllowed(force = true)
                    view.evaluateJavascript("window.__cordBubbleProbeState && window.__cordBubbleProbeState();", null)
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                handleRenderProcessGone(view)
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = transparentVideoPoster

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                val acceptTypes = fileChooserParams?.acceptTypes ?: emptyArray()
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                // Hide floating overlay BEFORE launching picker so system picker is never occluded
                if (notifyOverlayOnFilePicker) {
                    CordBubbleApp.instance.notifyFilePickerOpened()
                }
                FilePickerProxyActivity.launch(
                    context = themedContext,
                    acceptTypes = acceptTypes,
                    allowMultiple = allowMultiple,
                    callback = filePathCallback,
                    notifyOverlay = notifyOverlayOnFilePicker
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

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            (miniPatcherJs.isNotBlank() || bridgeJs.isNotBlank())
        ) {
            try {
                // Hydrate boot config & Mini Webpack/Rspack Patcher BEFORE Discord JS executes
                val bootJson = buildBootConfigJsonString()
                val combined = buildDocumentStartScript(bootJson)
                docStartScriptHandler = WebViewCompat.addDocumentStartJavaScript(wv, combined, ALLOWED_ORIGINS)
                lastDocStartBootJson = bootJson
                hasDocumentStartScript = true
            } catch (_: Exception) {
                hasDocumentStartScript = false
            }
        }
    }

    private fun installServiceWorkerInterceptor(context: Context) {
        if (serviceWorkerHookInstalled.get()) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return
        if (!serviceWorkerHookInstalled.compareAndSet(false, true)) return
        try {
            val appCtx = context.applicationContext
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                        return interceptWebRequest(appCtx, request, sharedNativeTelemetryBlocked)
                    }
                }
            )
        } catch (_: Exception) {
            serviceWorkerHookInstalled.set(false)
        }
    }

    private fun effectiveThemeTokens(): com.cordbubble.app.core.theme.ThemeTokens {
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        return state.resolveTokens(themedContext)
    }

    private fun effectiveAccentColor(): Int {
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val base = state.resolveTokens(themedContext).accent
        return if (AppPrefs.getEnabledPluginsMap()["DynamicSystemTheme"] == true) {
            com.cordbubble.app.core.patcher.CoreBridgeHelper.resolveDynamicAccentColor(themedContext, base)
        } else {
            base
        }
    }

    private fun buildBootConfigJsonString(): String {
        val bounds = com.cordbubble.app.compat.OemCompatibilityHelper.getSafeScreenBounds(themedContext)
        val isLand = bounds.totalWidth > bounds.totalHeight
        val rulesJson = com.cordbubble.app.core.patcher.PatchRulesRepository.getActiveRulesJson(themedContext)
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(themedContext)
        return AppPrefs.discordUiConfig.buildBootConfigJson(
            safeMode = AppPrefs.isSafeModeEnabled,
            accentColorInt = effectiveAccentColor(),
            isLandscape = isLand,
            otaRulesJson = rulesJson,
            themeTokens = tokens,
            themeState = state
        )
    }

    private fun buildBootHydrationJs(bootJson: String = buildBootConfigJsonString()): String {
        return "window.__FLOATCORD_BOOT_CONFIG__ = $bootJson; window.__CORDBUBBLE_BOOT_CONFIG__ = window.__FLOATCORD_BOOT_CONFIG__;"
    }

    private fun wrapScriptIsolated(label: String, js: String): String {
        val qLabel = JSONObject.quote(label)
        return "try {\n$js\n} catch (_fcErr) { window.__FLOATCORD_BOOT_ERRORS__ = window.__FLOATCORD_BOOT_ERRORS__ || []; window.__FLOATCORD_BOOT_ERRORS__.push($qLabel + ': ' + String((_fcErr && (_fcErr.message || _fcErr)) || 'err')); }"
    }

    private fun buildDocumentStartScript(bootJson: String = buildBootConfigJsonString()): String {
        return buildString(miniPatcherJs.length + pluginsPhase2Js.length + bridgeJs.length + bootJson.length + 2048) {
            append(wrapScriptIsolated("bootConfig", buildBootHydrationJs(bootJson)))
            append('\n')
            if (bridgeJs.isNotBlank()) {
                append(wrapScriptIsolated("bridge_init.js", bridgeJs))
                append('\n')
            }
            if (miniPatcherJs.isNotBlank()) {
                append(wrapScriptIsolated("mini_patcher.js", miniPatcherJs))
                append('\n')
            }
            if (pluginsPhase2Js.isNotBlank()) {
                append(wrapScriptIsolated("plugins_phase2.js", pluginsPhase2Js))
            }
        }
    }

    private fun refreshDocumentStartScriptNow(bootJsonOpt: String? = null) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val bootJson = bootJsonOpt ?: buildBootConfigJsonString()
        if (bootJson == lastDocStartBootJson && docStartScriptHandler != null) return
        try {
            docStartScriptHandler?.remove()
            docStartScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                webView,
                buildDocumentStartScript(bootJson),
                ALLOWED_ORIGINS
            )
            lastDocStartBootJson = bootJson
            hasDocumentStartScript = true
        } catch (_: Exception) {
        }
    }

    private fun verifyAndHealCore(wv: WebView, pageUrl: String) {
        val attempts = healAttempts[pageUrl] ?: 0
        if (attempts >= 2) return
        try {
            wv.evaluateJavascript(
                "(function(){ return !!(window.__FloatCordCore && window.__FloatCordCore.__booted); })()"
            ) { raw ->
                if (raw?.trim() != "true" && !isHibernated) {
                    val nextAttempt = (healAttempts[pageUrl] ?: 0) + 1
                    if (nextAttempt <= 2) {
                        healAttempts[pageUrl] = nextAttempt
                        injectBridgeFallback(wv)
                        applyCurrentConfigToWebView()
                        setBubbleCollapsed(lastIsBubbleCollapsed)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun setBubbleCollapsed(collapsed: Boolean) {
        lastIsBubbleCollapsed = collapsed
        if (isHibernated) return
        webView.evaluateJavascript(
            "window.__FloatCordCore && window.__FloatCordCore.setBubbleCollapsed && window.__FloatCordCore.setBubbleCollapsed($collapsed); window.__setBubbleCollapsed && window.__setBubbleCollapsed($collapsed); window.__cbSetBubbleCollapsed && window.__cbSetBubbleCollapsed($collapsed);",
            null
        )
    }

    private fun injectBridgeFallback(wv: WebView) {
        val combined = buildDocumentStartScript()
        if (combined.isBlank()) return
        wv.evaluateJavascript(combined, null)
    }

    private fun handleBridgeMessage(rawJson: String) {
        mainHandler.post {
            try {
                val countNow = bridgeEventCount.incrementAndGet()
                CordBubbleApp.instance.bridgeEventsReceived = countNow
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
                        val title = PinnedChannelStore.cleanTitle(obj.optString("title", "Discord"))
                        val isReady = obj.optBoolean("isAppReady", false)
                        if (isReady && path.startsWith("/channels") && AppPrefs.coreBootCrashCount > 0) {
                            AppPrefs.coreBootCrashCount = 0
                        }
                        if (path.startsWith("/channels")) {
                            isOnLoginRoute = false
                            mainHandler.removeCallbacks(sessionExpiredHintRunnable)
                            listener.onSessionExpiredHint(false)
                            AppPrefs.lastDiscordPath = path
                            AppPrefs.lastChannelUrl = "https://discord.com$path"
                            WebViewSessionHelper.flushSessionNow()
                        } else if (path.startsWith("/login") || path.startsWith("/register")) {
                            // Never auto-reset isLoggedIn or kick user on transient SPA boot redirects!
                            if (!isOnLoginRoute) {
                                isOnLoginRoute = true
                                mainHandler.removeCallbacks(sessionExpiredHintRunnable)
                                mainHandler.postDelayed(sessionExpiredHintRunnable, SESSION_HINT_DELAY_MS)
                            }
                        } else {
                            isOnLoginRoute = false
                            mainHandler.removeCallbacks(sessionExpiredHintRunnable)
                            listener.onSessionExpiredHint(false)
                        }
                        listener.onRouteChanged(path, channelId, title, isReady)
                    }
                    "incoming_message_notification" -> {
                        val source = obj.optString("source", "web_notification")
                        val author = PinnedChannelStore.cleanTitle(
                            obj.optString("authorName").ifBlank { obj.optString("title", "Discord") }
                        )
                        val content = obj.optString("content").ifBlank { obj.optString("body", "") }
                        val chId = obj.optString("channelId", "")
                        val guildId = obj.optString("guildId", "")
                        val path = obj.optString("path", "").ifBlank {
                            if (chId.isNotBlank()) "/channels/${guildId.ifBlank { "@me" }}/$chId" else ""
                        }
                        val msgId = obj.optString("messageId", "")
                        val notifId = obj.optString("id", "")
                        val isMention = obj.optBoolean("isMention", false)
                        val isDm = obj.optBoolean("isDm", false)
                        val isPinned = obj.optBoolean("isPinned", false)
                        CordBubbleApp.instance.lastNotifSource = source
                        CordBubbleApp.instance.lastNotifTimeMs = System.currentTimeMillis()
                        if (source == "flux") CordBubbleApp.instance.lastRealtimeMode = "flux"
                        else if ((source == "dom_chat" || source == "dom_observer" || source == "dom_badge") &&
                            CordBubbleApp.instance.lastRealtimeMode != "flux"
                        ) {
                            CordBubbleApp.instance.lastRealtimeMode = "dom_observer"
                        }
                        listener.onIncomingMessageNotification(
                            source = source,
                            messageId = msgId,
                            notifId = notifId,
                            authorName = author,
                            content = content,
                            path = path,
                            isMention = isMention,
                            channelId = chId,
                            guildId = guildId,
                            isDm = isDm,
                            isPinned = isPinned
                        )
                    }
                    "notification" -> {
                        CordBubbleApp.instance.lastNotifSource = "web_notification"
                        CordBubbleApp.instance.lastNotifTimeMs = System.currentTimeMillis()
                        listener.onIncomingMessageNotification(
                            source = "web_notification",
                            messageId = obj.optString("messageId", ""),
                            notifId = obj.optString("id", ""),
                            authorName = PinnedChannelStore.cleanTitle(obj.optString("title", "Discord")),
                            content = obj.optString("body", ""),
                            path = obj.optString("path", ""),
                            isMention = obj.optBoolean("isMention", false)
                        )
                    }
                    "flux_message" -> {
                        CordBubbleApp.instance.lastNotifSource = "flux"
                        CordBubbleApp.instance.lastNotifTimeMs = System.currentTimeMillis()
                        CordBubbleApp.instance.lastRealtimeMode = "flux"
                        listener.onIncomingMessageNotification(
                            source = "flux",
                            messageId = obj.optString("messageId", ""),
                            notifId = "",
                            authorName = PinnedChannelStore.cleanTitle(obj.optString("title", "Discord")),
                            content = obj.optString("body", ""),
                            path = obj.optString("path", ""),
                            isMention = obj.optBoolean("mentioned", false),
                            channelId = obj.optString("channelId", ""),
                            guildId = obj.optString("guildId", ""),
                            isDm = obj.optBoolean("isDm", false),
                            isPinned = obj.optBoolean("isPinned", false)
                        )
                    }
                    "flux_unread" -> {
                        listener.onUnreadChanged(
                            count = obj.optInt("count", 0).coerceAtLeast(0),
                            hasDot = obj.optBoolean("hasDot", false)
                        )
                    }
                    "haptic" -> {
                        listener.onHapticRequested(obj.optString("kind", "tick"))
                    }
                    "copy_text" -> {
                        val txt = obj.optString("text", "")
                        if (txt.isNotEmpty()) {
                            val cm = themedContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("FloatCord", txt))
                        }
                    }
                    "save_media" -> {
                        val url = obj.optString("url", "")
                        val name = obj.optString("fileName", "")
                        if (url.isNotBlank()) {
                            com.cordbubble.app.core.patcher.CoreBridgeHelper.saveMediaToDownloads(themedContext, url, name)
                        }
                    }
                    "translate_text" -> {
                        val reqId = obj.optString("reqId", "")
                        val text = obj.optString("text", "")
                        val target = obj.optString("targetLang", "vi")
                        com.cordbubble.app.core.patcher.CoreBridgeHelper.translateTextAsync(text, target) { ok, translated ->
                            if (reqId.isNotBlank()) {
                                val rQ = JSONObject.quote(reqId)
                                val tQ = JSONObject.quote(translated)
                                webView.evaluateJavascript(
                                    "window.__cbOnTranslateResult && window.__cbOnTranslateResult($rQ, $ok, $tQ);",
                                    null
                                )
                            }
                        }
                    }
                    "inspector_picked" -> {
                        val selector = obj.optString("selector", "")
                        if (selector.isNotBlank()) {
                            val cm = themedContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("FloatCord Selector", selector))
                            listener.onElementSelectorPicked(selector)
                        }
                    }
                    "request_hide_keyboard" -> {
                        listener.onHideKeyboardRequested()
                    }
                    "input_focus_state" -> {
                        listener.onInputFocusChanged(obj.optBoolean("focused", false))
                    }
                    "bridge_ready" -> {
                        applyCoreBootConfigNow()
                        applyCompactCssNow()
                        applyDynamicUiCssNow()
                        applyHiddenStateToPage(isHidden)
                        setBubbleCollapsed(lastIsBubbleCollapsed)
                    }
                    "core_diag" -> {
                        val reason = obj.optString("reason", "")
                        val diagObj = obj.optJSONObject("diagnostics")
                        if (diagObj != null) {
                            diagObj.put("nativeTelemetryBlocked", totalNativeTelemetryBlocked())
                            lastCoreDiagJson = diagObj.toString()
                        }
                        if (reason == "auto_error_threshold" || reason == "watchdog_unmounted") {
                            if (com.cordbubble.app.core.theme.SafetyRollbackManager.hasPendingRollback()) {
                                com.cordbubble.app.core.theme.SafetyRollbackManager.revertNow()
                                listener.onSafeModeAutoTriggered("rollback_reverted")
                                return@post
                            }
                            val strikes = AppPrefs.coreBootCrashCount + 1
                            AppPrefs.coreBootCrashCount = strikes
                            if (strikes >= 2 || reason == "auto_error_threshold") {
                                AppPrefs.isSafeModeEnabled = true
                                applyCoreBootConfigNow()
                                applyCompactCssNow()
                                applyDynamicUiCssNow()
                                listener.onSafeModeAutoTriggered(reason)
                            }
                        }
                    }
                    "core_verify" -> {
                        val reqId = obj.optString("reqId", "")
                        val report = obj.optJSONObject("report")?.toString() ?: obj.optString("report", "{}")
                        verifyCallbacks.remove(reqId)?.invoke(report)
                    }
                }
            } catch (_: Exception) {
                // Ignore malformed payloads
            }
        }
    }

    private fun handleRenderProcessGone(deadView: WebView) {
        mainHandler.post {
            if (com.cordbubble.app.core.theme.SafetyRollbackManager.hasPendingRollback()) {
                com.cordbubble.app.core.theme.SafetyRollbackManager.revertNow()
            }
            WebViewSessionHelper.flushSessionNow()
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
            // Restore directly into the exact channel user was viewing before OS killed renderer
            isHibernated = false
            webView.loadUrl(AppPrefs.lastChannelUrl)
            listener.onRenderProcessRecovered()
        }
    }

    /** Prefers the user's pinned default channel to avoid loading heavy server overview. */
    fun loadStartupChannelOrHome() {
        val defaultPinned = PinnedChannelStore.getDefaultChannel()
        val targetPath = when {
            defaultPinned != null -> defaultPinned.path
            AppPrefs.lastDiscordPath.startsWith("/channels") -> AppPrefs.lastDiscordPath
            else -> "/channels/@me"
        }
        isHibernated = false
        webView.loadUrl("https://discord.com$targetPath")
    }

    fun loadLastOrHome() = loadStartupChannelOrHome()

    fun loadUrl(url: String) {
        isHibernated = false
        webView.loadUrl(url)
    }

    fun reload() {
        healAttempts.clear()
        mainHandler.removeCallbacks(docStartRefreshRunnable)
        refreshDocumentStartScriptNow()
        webView.evaluateJavascript("window.__FLOATCORD_BOOT_ERRORS__ = [];", null)
        webView.settings.userAgentString = WebViewSessionHelper.buildUserAgent(themedContext)
        if (isHibernated) {
            isHibernated = false
            webView.onResume()
            loadStartupChannelOrHome()
        } else {
            webView.reload()
        }
    }

    fun dismissActiveOverlay(callback: (Boolean) -> Unit) {
        if (isHibernated) {
            callback(false)
            return
        }
        try {
            webView.evaluateJavascript(
                "(function(){ var c = window.__FloatCordCore; return !!(c && typeof c.dismissActiveOverlay === 'function' && c.dismissActiveOverlay()); })()"
            ) { raw ->
                callback(raw?.trim() == "true")
            }
        } catch (_: Exception) {
            callback(false)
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
        val normalized = PinnedChannelStore.normalizeDiscordChannelUrl(path) ?: return
        val cleanPath = normalized.substring(normalized.indexOf("/channels"))
        if (isHibernated) {
            isHibernated = false
            webView.onResume()
            webView.loadUrl(normalized)
            return
        }
        val escaped = JSONObject.quote(cleanPath)
        webView.evaluateJavascript(
            "window.__navigateToChannel && window.__navigateToChannel($escaped);",
            null
        )
    }

    fun triggerNotificationClick(notifId: String) {
        if (notifId.isBlank()) return
        val escaped = JSONObject.quote(notifId)
        webView.evaluateJavascript("window.__openNotificationChannel && window.__openNotificationChannel($escaped);", null)
    }

    fun queryCurrentChannelInfo(callback: (CurrentChannelInfo?) -> Unit) {
        if (isHibernated) {
            callback(null)
            return
        }
        webView.evaluateJavascript(
            "window.__getCurrentChannelInfo ? window.__getCurrentChannelInfo() : null;"
        ) { rawResult ->
            val info = try {
                if (rawResult.isNullOrBlank() || rawResult == "null") {
                    null
                } else {
                    // evaluateJavascript returns a JSON-quoted string
                    val unquoted = JSONObject("{\"v\":$rawResult}").optString("v")
                    val obj = JSONObject(unquoted)
                    val path = obj.optString("path", "/channels/@me")
                    val url = PinnedChannelStore.normalizeDiscordChannelUrl(obj.optString("url", path))
                        ?: "https://discord.com$path"
                    CurrentChannelInfo(
                        url = url,
                        path = path,
                        title = PinnedChannelStore.cleanTitle(obj.optString("title", "Discord")),
                        iconUrl = obj.optString("icon").takeIf { it.isNotBlank() }
                    )
                }
            } catch (_: Exception) {
                null
            }
            callback(info)
        }
    }

    fun applyCoreBootConfigNow() {
        val bootJson = buildBootConfigJsonString()
        webView.evaluateJavascript(
            "window.__cordBubbleApplyBootConfig && window.__cordBubbleApplyBootConfig($bootJson);",
            null
        )
        if (bootJson != lastDocStartBootJson) {
            mainHandler.removeCallbacks(docStartRefreshRunnable)
            mainHandler.postDelayed(docStartRefreshRunnable, 800L)
        }
        executeUserScriptIfAllowed(force = false)
    }

    fun executeUserScriptIfAllowed(force: Boolean) {
        if (isHibernated || AppPrefs.isSafeModeEnabled) return
        val script = AppPrefs.userScriptText.trim()
        if (script.isEmpty()) {
            lastAppliedUserScript = ""
            return
        }
        if (!force && script == lastAppliedUserScript) return
        lastAppliedUserScript = script
        val wrapped = """
            try {
                (function(FloatCord){
                    $script
                })(window.__FloatCordCore || window.__CordBubbleCore);
            } catch (_fcUserErr) {
                if (window.__FloatCordCore && window.__FloatCordCore.reportUserScriptError) {
                    window.__FloatCordCore.reportUserScriptError(String(_fcUserErr));
                }
            }
        """.trimIndent()
        webView.evaluateJavascript(wrapped, null)
    }

    fun armElementInspector() {
        if (isHibernated) return
        webView.evaluateJavascript(
            "window.__FloatCordCore && window.__FloatCordCore.startInspector && window.__FloatCordCore.startInspector();",
            null
        )
    }

    fun setOrientationLandscape(isLandscape: Boolean) {
        if (isHibernated) return
        webView.evaluateJavascript(
            "window.__CordBubbleCore && window.__CordBubbleCore.setOrientation && window.__CordBubbleCore.setOrientation($isLandscape);",
            null
        )
    }

    fun markCurrentChannelRead(callback: ((Boolean) -> Unit)? = null) {
        if (isHibernated) {
            callback?.invoke(false)
            return
        }
        webView.evaluateJavascript(
            "typeof window.__cbMarkCurrentRead === 'function' ? window.__cbMarkCurrentRead() : false;"
        ) { raw ->
            callback?.invoke(raw == "true")
        }
    }

    fun queryCachedChannels(callback: (String) -> Unit) {
        if (isHibernated) {
            callback("[]")
            return
        }
        webView.evaluateJavascript(
            "typeof window.__cbListCachedChannels === 'function' ? window.__cbListCachedChannels() : '[]';"
        ) { raw ->
            val unquoted = try {
                if (raw.isNullOrBlank() || raw == "null") "[]" else JSONObject("{\"v\":$raw}").optString("v", "[]")
            } catch (_: Exception) { "[]" }
            callback(unquoted)
        }
    }

    fun pasteClipboardImage(base64: String, mime: String, fileName: String, callback: ((Boolean) -> Unit)? = null) {
        if (isHibernated) {
            callback?.invoke(false)
            return
        }
        val bQ = JSONObject.quote(base64)
        val mQ = JSONObject.quote(mime)
        val fQ = JSONObject.quote(fileName)
        webView.evaluateJavascript(
            "typeof window.__cbPasteBase64Image === 'function' ? window.__cbPasteBase64Image($bQ, $mQ, $fQ) : false;"
        ) { raw ->
            callback?.invoke(raw == "true")
        }
    }

    fun exportCurrentChannel(format: String, callback: (String) -> Unit) {
        if (isHibernated) {
            callback("{}")
            return
        }
        val fQ = JSONObject.quote(format)
        webView.evaluateJavascript(
            "typeof window.__cbExportChannelMessages === 'function' ? window.__cbExportChannelMessages($fQ) : '{}';"
        ) { raw ->
            val unquoted = try {
                if (raw.isNullOrBlank() || raw == "null") "{}" else JSONObject("{\"v\":$raw}").optString("v", "{}")
            } catch (_: Exception) { "{}" }
            callback(unquoted)
        }
    }

    fun applyCurrentConfigToWebView() {
        if (isHibernated) return
        applyCoreBootConfigNow()
        applyCompactCssNow()
        applyDynamicUiCssNow()
    }

    private fun totalNativeTelemetryBlocked(): Int =
        nativeTelemetryBlockedCount.get() + sharedNativeTelemetryBlocked.get()

    fun queryJsHeapMb(callback: (Int) -> Unit) {
        if (isHibernated) {
            callback(-1)
            return
        }
        try {
            webView.evaluateJavascript(
                "(window.performance && performance.memory && performance.memory.usedJSHeapSize) ? Math.round(performance.memory.usedJSHeapSize / 1048576) : -1;"
            ) { raw ->
                val v = raw?.trim()?.toIntOrNull() ?: -1
                callback(if (v >= 0) v else -1)
            }
        } catch (_: Exception) {
            callback(-1)
        }
    }

    fun verifyWebViewState(callback: (String) -> Unit) {
        if (isHibernated) {
            callback(JSONObject().apply {
                put("error", "WebView đang tạm ngủ đông.")
            }.toString())
            return
        }
        val reqId = "vr_${verifySeq.incrementAndGet()}"
        verifyCallbacks[reqId] = callback
        mainHandler.postDelayed({
            verifyCallbacks.remove(reqId)?.let { cb ->
                cb(JSONObject().apply {
                    put("error", "Hết thời gian chờ phản hồi từ trang Discord.")
                }.toString())
            }
        }, 5000L)
        val escaped = JSONObject.quote(reqId)
        webView.evaluateJavascript(
            "if (window.__FloatCordCore && window.__FloatCordCore.verifyState) { window.__FloatCordCore.verifyState($escaped); } else { window.CordBubbleBridge && window.CordBubbleBridge.postMessage(JSON.stringify({type:'core_verify',reqId:$escaped,report:{error:'Lõi FloatCord chưa sẵn sàng'}})); }",
            null
        )
    }

    fun queryCoreDiagnostics(callback: (String) -> Unit) {
        if (isHibernated) {
            callback(
                JSONObject().apply {
                    put("schemaVersion", com.cordbubble.app.config.DiscordUiConfig.SCHEMA_VERSION)
                    put("safeMode", AppPrefs.isSafeModeEnabled)
                    put("patcherEnabled", AppPrefs.discordUiConfig.patcherEnabled)
                    put("nativeTelemetryBlocked", totalNativeTelemetryBlocked())
                    put("state", "hibernated")
                    lastCoreDiagJson?.let { put("lastSnapshot", it) }
                }.toString()
            )
            return
        }
        webView.evaluateJavascript(
            "(function(){ var c = window.__FloatCordCore; return c && c.getDiagnosticsJson ? c.getDiagnosticsJson() : JSON.stringify({ coreBooted: false, bootErrors: window.__FLOATCORD_BOOT_ERRORS__ || [] }); })();"
        ) { rawResult ->
            val merged = try {
                val base = if (!rawResult.isNullOrBlank() && rawResult != "null") {
                    val unquoted = JSONObject("{\"v\":$rawResult}").optString("v")
                    JSONObject(unquoted)
                } else {
                    JSONObject().apply {
                        put("schemaVersion", com.cordbubble.app.config.DiscordUiConfig.SCHEMA_VERSION)
                        put("safeMode", AppPrefs.isSafeModeEnabled)
                        put("patcherEnabled", AppPrefs.discordUiConfig.patcherEnabled)
                        put("coreBooted", false)
                        put("cspMode", "not-loaded")
                    }
                }
                base.put("nativeTelemetryBlocked", totalNativeTelemetryBlocked())
                base.put("bridgeEventsReceived", bridgeEventCount.get())
                base.put("lastNotifSource", CordBubbleApp.instance.lastNotifSource)
                base.put("lastNotifTimeMs", CordBubbleApp.instance.lastNotifTimeMs)
                if (!base.has("realtimeMode")) {
                    base.put("realtimeMode", CordBubbleApp.instance.lastRealtimeMode)
                }
                lastCoreDiagJson = base.toString()
                base.toString()
            } catch (_: Exception) {
                lastCoreDiagJson ?: "{}"
            }
            callback(merged)
        }
    }

    fun applyCompactCssNow() {
        val enabled = AppPrefs.effectiveCompactCssEnabled()
        val cssQuoted = if (enabled) JSONObject.quote(compactCss) else "\"\""
        webView.evaluateJavascript(
            "window.__cordBubbleSetCompactCss && window.__cordBubbleSetCompactCss($enabled, $cssQuoted);",
            null
        )
    }

    fun applyDynamicUiCssNow() {
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(themedContext)
        webView.setBackgroundColor(tokens.canvas)
        val enabled = AppPrefs.effectiveDynamicUiEnabled()
        val css = if (enabled) {
            AppPrefs.discordUiConfig.buildDynamicCss(
                accentColorInt = tokens.accent,
                themeTokens = tokens,
                themeState = state
            )
        } else {
            ""
        }
        val cssQuoted = JSONObject.quote(css)
        webView.evaluateJavascript(
            "window.__cordBubbleSetDynamicUiCss && window.__cordBubbleSetDynamicUiCss($enabled, $cssQuoted);",
            null
        )
    }

    fun setPanelVisible(visible: Boolean) {
        isHidden = !visible
        mainHandler.removeCallbacks(hibernateRunnable)
        if (visible) {
            webView.visibility = View.VISIBLE
            if (isHibernated) {
                isHibernated = false
                webView.onResume()
                webView.loadUrl(AppPrefs.lastChannelUrl)
            } else {
                applyHiddenStateToPage(false)
                applyCompactCssNow()
                applyDynamicUiCssNow()
            }
        } else {
            // Checkpoint session cookies cleanly on every ACTIVE -> STANDBY transition
            // NEVER call webView.onPause(), pauseTimers(), or detach WebView in STANDBY!
            WebViewSessionHelper.flushSessionNow()
            when (AppPrefs.ramMode) {
                RamMode.ACTIVE -> {
                    // Still pause 3s DOM heartbeat & CSS animations when collapsed (keeps WebSocket/Flux live for 0ms reopen!)
                    applyHiddenStateToPage(true)
                }
                RamMode.STANDBY -> {
                    applyHiddenStateToPage(true)
                }
                RamMode.HIBERNATED -> {
                    applyHiddenStateToPage(true)
                    val mins = AppPrefs.hibernateMinutes
                    if (mins > 0) {
                        mainHandler.postDelayed(hibernateRunnable, mins * 60_000L)
                    }
                }
            }
        }
    }

    /**
     * Pauses WebView rendering & flushes session to disk WITHOUT clearing cookies,
     * WebStorage, cache, or navigating to about:blank (prevents accidental Discord logout).
     */
    fun forceHibernateNow() {
        mainHandler.removeCallbacks(hibernateRunnable)
        if (!isHibernated) {
            isHidden = true
            isHibernated = true
            WebViewSessionHelper.flushSessionNow()
            applyHiddenStateToPage(true)
            webView.onPause()
        }
    }

    private fun performHibernatePause() {
        if (!isHidden || AppPrefs.ramMode != RamMode.HIBERNATED) return
        forceHibernateNow()
    }

    private fun applyHiddenStateToPage(hidden: Boolean) {
        webView.evaluateJavascript(
            "window.__cordBubbleSetHidden && window.__cordBubbleSetHidden($hidden);",
            null
        )
    }

    fun clearCacheOnly() {
        // Clears temporary HTTP cache files ONLY (preserves cookies & localStorage!)
        webView.clearCache(true)
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try {
            docStartScriptHandler?.remove()
        } catch (_: Exception) {
        }
        docStartScriptHandler = null
        try {
            // Flush session & stop loading cleanly — DO NOT loadUrl("about:blank") or clearHistory()!
            webView.stopLoading()
            WebViewSessionHelper.flushSessionNow()
            (webView.parent as? ViewGroup)?.removeView(webView)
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
        private const val HIBERNATE_DELAY_MS = 45_000L
        private const val SESSION_HINT_DELAY_MS = 3_500L
        private val serviceWorkerHookInstalled = java.util.concurrent.atomic.AtomicBoolean(false)
        private val sharedNativeTelemetryBlocked = AtomicInteger(0)

        private fun interceptWebRequest(
            context: Context,
            request: WebResourceRequest?,
            blockedCounter: AtomicInteger
        ): WebResourceResponse? {
            val uri = request?.url ?: return null
            val path = uri.path.orEmpty()
            val host = uri.host.orEmpty().lowercase()
            if (path.startsWith("/__fc_local__/") && (host == "discord.com" || host.endsWith(".discord.com"))) {
                return serveLocalAssetStatic(context.filesDir, path)
            }
            if (!AppPrefs.isSafeModeEnabled && AppPrefs.getEnabledPluginsMap()["NoClientTelemetry"] != false) {
                if (isBlockedTelemetryRequest(uri)) {
                    blockedCounter.incrementAndGet()
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        204,
                        "No Content",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
            }
            return null
        }

        private fun serveLocalAssetStatic(filesDir: java.io.File, path: String): WebResourceResponse {
            val themeState = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
            val useBlurredChat = themeState.wallpaper.chatBlurPx > 0
            val fileAndMime: Pair<java.io.File?, String> = when (path) {
                "/__fc_local__/chat_wallpaper.jpg" ->
                    com.cordbubble.app.core.theme.WallpaperEngine.getChatWallpaperFile(filesDir, blurred = useBlurredChat) to "image/jpeg"
                "/__fc_local__/custom_font.ttf" ->
                    com.cordbubble.app.core.theme.FontEngine.getCustomFontFile(filesDir)
                        ?.takeIf { it.name.endsWith(".ttf", ignoreCase = true) } to "font/ttf"
                "/__fc_local__/custom_font.otf" ->
                    com.cordbubble.app.core.theme.FontEngine.getCustomFontFile(filesDir)
                        ?.takeIf { it.name.endsWith(".otf", ignoreCase = true) } to "font/otf"
                else -> null to "text/plain"
            }
            val file = fileAndMime.first
            if (file == null || !file.exists() || !file.isFile) {
                return WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    404,
                    "Not Found",
                    mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*"),
                    ByteArrayInputStream(ByteArray(0))
                )
            }
            return try {
                val headers = mapOf(
                    "Cache-Control" to "no-store, must-revalidate",
                    "Access-Control-Allow-Origin" to "*"
                )
                WebResourceResponse(
                    fileAndMime.second,
                    null,
                    200,
                    "OK",
                    headers,
                    java.io.FileInputStream(file)
                )
            } catch (_: Exception) {
                WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    404,
                    "Not Found",
                    mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*"),
                    ByteArrayInputStream(ByteArray(0))
                )
            }
        }

        val ALLOWED_ORIGINS: Set<String> = setOf(
            "https://discord.com",
            "https://ptb.discord.com",
            "https://canary.discord.com",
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

        private fun isBlockedTelemetryRequest(uri: Uri): Boolean {
            val host = uri.host.orEmpty().lowercase()
            val path = uri.path.orEmpty().lowercase()
            if (host == "sentry.io" || host.endsWith(".sentry.io")) return true
            if (host == "discord.com" || host.endsWith(".discord.com") ||
                host == "discordapp.com" || host.endsWith(".discordapp.com")
            ) {
                return path.startsWith("/api/v9/science") ||
                    path.startsWith("/api/v10/science") ||
                    path.startsWith("/api/v9/track") ||
                    path.startsWith("/api/v10/track")
            }
            return false
        }

        private fun isAllowedInWebViewHost(host: String): Boolean {
            return host == "discord.com" ||
                host.endsWith(".discord.com") ||
                host == "discord.gg" ||
                host == "discordapp.com" ||
                host.endsWith(".discordapp.com") ||
                host == "discordapp.net" ||
                host.endsWith(".discordapp.net") ||
                host == "cdn.discordapp.com" ||
                host == "media.discordapp.net" ||
                host == "storage.googleapis.com" ||
                host.endsWith(".storage.googleapis.com") ||
                host.endsWith(".hcaptcha.com") ||
                host == "hcaptcha.com" ||
                host == "accounts.google.com" ||
                host == "challenges.cloudflare.com" ||
                host.endsWith(".cloudflare.com") ||
                host.endsWith(".recaptcha.net") ||
                host.endsWith(".gstatic.com")
        }

        fun getWebViewVersionLabel(context: Context): String =
            WebViewSessionHelper.getWebViewVersionLabel(context)

        fun buildDynamicChromeUserAgent(context: Context): String =
            WebViewSessionHelper.buildUserAgent(context)
    }
}
