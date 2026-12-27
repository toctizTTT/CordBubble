package com.cordbubble.app.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.databinding.ActivityLoginBinding
import com.cordbubble.app.service.BubbleOverlayService
import com.cordbubble.app.web.DiscordWebEngine
import com.cordbubble.app.web.WebViewSessionHelper

class LoginActivity : AppCompatActivity(), DiscordWebEngine.EngineListener, CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivityLoginBinding
    private var webEngine: DiscordWebEngine? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var loginCompleted = false
    private var loginPageFinishedAfterAuth = false
    private var initialLoginUrlLoaded = false

    private val urlPollRunnable = object : Runnable {
        override fun run() {
            if (loginCompleted || isFinishing) return
            val currentUrl = webEngine?.webView?.url.orEmpty()
            if (isAuthenticatedDiscordUrl(currentUrl)) {
                completeLogin(currentUrl)
                return
            }
            mainHandler.postDelayed(this, 1200L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.topBar,
            bottomView = binding.loginWebContainer,
            applyImeToBottom = true
        )

        binding.btnBack.setOnClickListener { finish() }
        com.cordbubble.app.CordBubbleApp.instance.registerStyleListener(this)
        com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
        binding.btnReloadLogin.setOnClickListener {
            webEngine?.reload()
        }
        binding.btnConfirmDone.setOnClickListener {
            completeLogin(webEngine?.webView?.url ?: "https://discord.com/channels/@me")
        }

        val engine = DiscordWebEngine(this, this, notifyOverlayOnFilePicker = false)
        webEngine = engine
        binding.loginWebContainer.addView(
            engine.webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        engine.setPanelVisible(true)
        // Load login URL ONLY ONCE when savedInstanceState == null so switching to 2FA app never loses state!
        if (savedInstanceState == null) {
            initialLoginUrlLoaded = true
            engine.loadUrl("https://discord.com/login")
        } else {
            val restored = engine.webView.restoreState(savedInstanceState)
            initialLoginUrlLoaded = restored != null
            if (!initialLoginUrlLoaded) {
                initialLoginUrlLoaded = true
                engine.loadUrl("https://discord.com/login")
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webEngine?.goBackInPage() != true) {
                    finish()
                }
            }
        })

        // Layer 2: gentle URL polling fallback for SPA login transitions
        mainHandler.postDelayed(urlPollRunnable, 1500L)
    }

    // Layer 1: Bridge SPA route / DOM readiness detection
    override fun onRouteChanged(path: String, channelId: String, title: String, isAppReady: Boolean) {
        if (isAppReady || path.startsWith("/channels")) {
            AppPrefs.lastDiscordPath = if (path.startsWith("/channels")) path else "/channels/@me"
            completeLogin("https://discord.com${AppPrefs.lastDiscordPath}")
        }
    }

    override fun onUnreadChanged(count: Int, hasDot: Boolean) {
        // Not needed during login screen
    }

    override fun onNotificationReceived(notifId: String, title: String, body: String, path: String) {
        // Not needed during login screen
    }

    override fun onPageLoading(isLoading: Boolean) {
        binding.loginProgress.visibility = if (isLoading) View.VISIBLE else View.GONE
        val currentUrl = webEngine?.webView?.url.orEmpty()
        if (!isLoading && isAuthenticatedDiscordUrl(currentUrl)) {
            if (loginCompleted && !loginPageFinishedAfterAuth) {
                loginPageFinishedAfterAuth = true
                // Second flush once page fully finishes settling, then finish safely
                WebViewSessionHelper.flushSessionNow()
                mainHandler.postDelayed({ finalizeAndExitLogin() }, 400L)
            } else {
                completeLogin(currentUrl)
            }
        }
    }

    override fun onRenderProcessRecovered() {
        binding.tvLoginStatus.text = getString(R.string.overlay_render_recovered)
    }

    private fun isAuthenticatedDiscordUrl(url: String): Boolean {
        return url.startsWith("https://discord.com/channels") ||
            url.startsWith("https://discord.com/app")
    }

    private fun completeLogin(url: String) {
        if (loginCompleted) return
        loginCompleted = true
        mainHandler.removeCallbacks(urlPollRunnable)

        // First flush immediately so Chromium starts committing cookies & LevelDB to disk
        WebViewSessionHelper.flushSessionNow()
        if (url.contains("/channels")) {
            val idx = url.indexOf("/channels")
            if (idx >= 0) {
                AppPrefs.lastDiscordPath = url.substring(idx)
            }
        }
        binding.tvLoginStatus.text = getString(R.string.login_detected)

        // Keep WebView alive >= 950ms so Chromium finishes persisting localStorage (LevelDB)
        mainHandler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                WebViewSessionHelper.flushSessionNow()
                finalizeAndExitLogin()
            }
        }, 950L)
    }

    private fun finalizeAndExitLogin() {
        if (isFinishing || isDestroyed) return
        mainHandler.removeCallbacksAndMessages(null)
        AppPrefs.isLoggedInConfirmed = true
        WebViewSessionHelper.flushSessionNow()
        BubbleOverlayService.reloadWeb(this)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("initial_login_loaded", initialLoginUrlLoaded)
        webEngine?.webView?.saveState(outState)
    }

    override fun onPause() {
        WebViewSessionHelper.flushSessionNow()
        super.onPause()
    }

    override fun onStyleChanged() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
            }
        }
    }

    override fun onDestroy() {
        com.cordbubble.app.CordBubbleApp.instance.unregisterStyleListener(this)
        WebViewSessionHelper.flushSessionNow()
        mainHandler.removeCallbacksAndMessages(null)
        webEngine?.destroy()
        webEngine = null
        super.onDestroy()
    }
}
