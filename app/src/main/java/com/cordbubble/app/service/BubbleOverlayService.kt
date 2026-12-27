package com.cordbubble.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleStyleConfig
import com.cordbubble.app.overlay.BackAwareFrameLayout
import com.cordbubble.app.overlay.BubbleAvatarView
import com.cordbubble.app.overlay.BubblePhysicsController
import com.cordbubble.app.overlay.DismissTargetView
import com.cordbubble.app.ui.BubbleCustomizeActivity
import com.cordbubble.app.ui.ExternalLinkProxyActivity
import com.cordbubble.app.ui.OnboardingActivity
import com.cordbubble.app.web.DiscordWebEngine
import com.cordbubble.app.web.RecentChannel

class BubbleOverlayService : Service(),
    DiscordWebEngine.EngineListener,
    CordBubbleApp.StyleChangeListener {

    private lateinit var windowManager: WindowManager
    private lateinit var themedContext: Context
    private lateinit var inflater: LayoutInflater
    private val mainHandler = Handler(Looper.getMainLooper())

    private var webEngine: DiscordWebEngine? = null
    private var physicsController: BubblePhysicsController? = null

    private var bubbleView: View? = null
    private var bubbleAvatar: BubbleAvatarView? = null
    private var tvUnreadBadge: TextView? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams

    private var dismissView: View? = null
    private var dismissTarget: DismissTargetView? = null
    private lateinit var dismissParams: WindowManager.LayoutParams

    private var panelView: BackAwareFrameLayout? = null
    private var panelCard: LinearLayout? = null
    private var tvPanelTitle: TextView? = null
    private var panelProgress: ProgressBar? = null
    private var channelTabContainer: LinearLayout? = null
    private var webViewContainer: FrameLayout? = null
    private lateinit var panelParams: WindowManager.LayoutParams

    private var isPanelExpanded = false
    private var isBubbleAttached = false
    private var isDismissAttached = false
    private var isPanelAttached = false
    private var currentImeBottomPx = 0

    private var unreadCount = 0
    private var hasUnreadDot = false
    private var currentPath = "/channels/@me"
    private val recentChannels = mutableListOf<RecentChannel>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        themedContext = ContextThemeWrapper(this, R.style.Theme_CordBubble)
        inflater = LayoutInflater.from(themedContext)

        startForegroundSafely()
        CordBubbleApp.instance.isOverlayServiceRunning = true
        CordBubbleApp.instance.registerStyleListener(this)

        recentChannels.add(
            RecentChannel(
                path = "/channels/@me",
                title = getString(R.string.overlay_tab_home),
                channelId = "@me"
            )
        )

        setupOverlayWindows()
        setupWebEngine()
        applyStyleHotReload()
        renderChannelTabs()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PANEL -> {
                if (isPanelExpanded) collapsePanel() else expandPanel()
            }
            ACTION_RELOAD_STYLE -> {
                applyStyleHotReload()
            }
            ACTION_RELOAD_WEB -> {
                webEngine?.reload()
            }
            ACTION_OPEN_CHANNEL -> {
                val notifId = intent.getStringExtra(EXTRA_NOTIF_ID)
                val path = intent.getStringExtra(EXTRA_CHANNEL_PATH)
                expandPanel()
                if (!notifId.isNullOrBlank()) {
                    webEngine?.triggerNotificationClick(notifId)
                } else if (!path.isNullOrBlank()) {
                    webEngine?.navigateToChannelPath(path)
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafely() {
        val notification = buildServiceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildServiceNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, OnboardingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, BubbleOverlayService::class.java).setAction(ACTION_TOGGLE_PANEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, BubbleOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CordBubbleApp.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notif_bubble)
            .setContentTitle(getString(R.string.notif_service_title))
            .setContentText(getString(R.string.notif_service_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_toggle), toggleIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun setupOverlayWindows() {
        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val style = AppPrefs.styleConfig
        val bubbleTotalPx = computeBubbleWindowPx(style)

        // 1. Floating bubble window
        val bView = inflater.inflate(R.layout.overlay_bubble, null)
        bubbleView = bView
        bubbleAvatar = bView.findViewById(R.id.bubbleAvatar)
        tvUnreadBadge = bView.findViewById(R.id.tvUnreadBadge)

        bubbleParams = WindowManager.LayoutParams(
            bubbleTotalPx,
            bubbleTotalPx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        physicsController = BubblePhysicsController(
            context = this,
            windowManager = windowManager,
            bubbleView = bView,
            bubbleParams = bubbleParams,
            callbacks = object : BubblePhysicsController.Callbacks {
                override fun onBubbleClicked() {
                    if (isPanelExpanded) collapsePanel() else expandPanel()
                }

                override fun onDragStarted() {
                    showDismissTarget()
                }

                override fun onDragMoved(isInsideDismiss: Boolean, dismissCenterX: Int, dismissCenterY: Int) {
                    dismissTarget?.setHot(isInsideDismiss)
                }

                override fun onDragEnded(shouldDismiss: Boolean) {
                    hideDismissTarget()
                    if (shouldDismiss) {
                        stopSelf()
                    }
                }
            }
        )
        bView.setOnTouchListener(physicsController)

        try {
            windowManager.addView(bView, bubbleParams)
            isBubbleAttached = true
            physicsController?.applySavedPositionRatio()
            physicsController?.scheduleIdleDim()
        } catch (_: Exception) {
            stopSelf()
            return
        }

        // 2. Dismiss target window
        val dView = inflater.inflate(R.layout.overlay_dismiss, null)
        dismissView = dView
        dismissTarget = dView.findViewById(R.id.dismissTarget)
        dismissParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            OemCompatibilityHelper.dpToPx(this, 136),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }

        // 3. Chat panel window
        val pView = inflater.inflate(R.layout.overlay_panel, null) as BackAwareFrameLayout
        panelView = pView
        panelCard = pView.findViewById(R.id.panelCard)
        tvPanelTitle = pView.findViewById(R.id.tvPanelTitle)
        panelProgress = pView.findViewById(R.id.panelProgress)
        channelTabContainer = pView.findViewById(R.id.channelTabContainer)
        webViewContainer = pView.findViewById(R.id.webViewContainer)

        pView.onBackPressedListener = {
            if (isPanelExpanded) {
                val handledByWeb = webEngine?.goBackInPage() ?: false
                if (!handledByWeb) {
                    collapsePanel()
                }
                true
            } else {
                false
            }
        }

        pView.findViewById<ImageButton>(R.id.btnPanelReload).setOnClickListener {
            webEngine?.reload()
        }
        pView.findViewById<ImageButton>(R.id.btnPanelCustomize).setOnClickListener {
            collapsePanel()
            startActivity(
                Intent(this, BubbleCustomizeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        pView.findViewById<ImageButton>(R.id.btnPanelExternal).setOnClickListener {
            val url = "https://discord.com$currentPath"
            ExternalLinkProxyActivity.launch(this, url)
        }
        pView.findViewById<ImageButton>(R.id.btnPanelMinimize).setOnClickListener {
            collapsePanel()
        }

        panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(pView) { _, insets ->
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeBottom = imeInsets.bottom
            if (imeBottom != currentImeBottomPx) {
                currentImeBottomPx = imeBottom
                updatePanelGeometry()
            }
            insets
        }
    }

    private fun setupWebEngine() {
        val engine = DiscordWebEngine(themedContext, this)
        webEngine = engine
        webViewContainer?.removeAllViews()
        webViewContainer?.addView(
            engine.webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        engine.loadLastOrHome()
        engine.setPanelVisible(false)
    }

    override fun onStyleChanged() {
        mainHandler.post { applyStyleHotReload() }
    }

    private fun applyStyleHotReload() {
        val style = AppPrefs.styleConfig
        bubbleAvatar?.applyStyle(style)

        val newSize = computeBubbleWindowPx(style)
        if (isBubbleAttached && bubbleView != null) {
            bubbleParams.width = newSize
            bubbleParams.height = newSize
            try {
                windowManager.updateViewLayout(bubbleView, bubbleParams)
            } catch (_: Exception) {
            }
        }

        physicsController?.updateStyle(style)
        renderUnreadBadge(style)

        panelCard?.alpha = style.panelAlphaPercent / 100f
        updatePanelGeometry()
        webEngine?.applyCompactCssNow()
    }

    private fun updatePanelGeometry() {
        val pView = panelView ?: return
        val style = AppPrefs.styleConfig
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(this)
        val isLandscape = bounds.totalWidth > bounds.totalHeight

        val widthPct = if (isLandscape) (style.panelWidthPercent.coerceAtMost(72)) else style.panelWidthPercent
        val desiredW = (bounds.usableWidth * widthPct / 100f).toInt().coerceAtLeast(
            OemCompatibilityHelper.dpToPx(this, 260)
        )
        val availableHeight = (bounds.usableHeight - currentImeBottomPx).coerceAtLeast(
            OemCompatibilityHelper.dpToPx(this, 220)
        )
        val desiredH = if (currentImeBottomPx > 0) {
            (availableHeight * 0.94f).toInt().coerceAtLeast(OemCompatibilityHelper.dpToPx(this, 220))
        } else {
            val hPct = if (isLandscape) (style.panelHeightPercent.coerceAtLeast(78)) else style.panelHeightPercent
            (availableHeight * hPct / 100f).toInt().coerceAtLeast(OemCompatibilityHelper.dpToPx(this, 280))
        }

        panelParams.width = desiredW.coerceAtMost(bounds.usableWidth)
        panelParams.height = desiredH.coerceAtMost(availableHeight)
        panelParams.gravity = if (currentImeBottomPx > 0) {
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        } else {
            Gravity.CENTER
        }
        panelParams.y = if (currentImeBottomPx > 0) {
            bounds.safeTop + OemCompatibilityHelper.dpToPx(this, 6)
        } else {
            0
        }

        if (isPanelAttached) {
            try {
                windowManager.updateViewLayout(pView, panelParams)
            } catch (_: Exception) {
            }
        }
    }

    private fun expandPanel() {
        val pView = panelView ?: return
        if (isPanelExpanded) return
        isPanelExpanded = true

        currentImeBottomPx = 0
        updatePanelGeometry()

        if (!isPanelAttached) {
            try {
                windowManager.addView(pView, panelParams)
                isPanelAttached = true
            } catch (_: Exception) {
                isPanelExpanded = false
                return
            }
        }
        pView.visibility = View.VISIBLE
        pView.alpha = 0f
        pView.scaleX = 0.94f
        pView.scaleY = 0.94f
        pView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()

        bubbleView?.visibility = View.GONE
        webEngine?.setPanelVisible(true)
        unreadCount = 0
        hasUnreadDot = false
        renderUnreadBadge(AppPrefs.styleConfig)
    }

    private fun collapsePanel() {
        val pView = panelView ?: return
        if (!isPanelExpanded) return
        isPanelExpanded = false
        currentImeBottomPx = 0

        webEngine?.setPanelVisible(false)
        pView.animate()
            .alpha(0f)
            .scaleX(0.94f)
            .scaleY(0.94f)
            .setDuration(140L)
            .withEndAction {
                if (!isPanelExpanded && isPanelAttached) {
                    try {
                        windowManager.removeView(pView)
                    } catch (_: Exception) {
                    }
                    isPanelAttached = false
                }
            }
            .start()

        bubbleView?.visibility = View.VISIBLE
        physicsController?.wakeUpAlpha()
    }

    private fun showDismissTarget() {
        val dView = dismissView ?: return
        if (!isDismissAttached) {
            try {
                windowManager.addView(dView, dismissParams)
                isDismissAttached = true
            } catch (_: Exception) {
                return
            }
        }
        dismissTarget?.setHot(false)
        dView.alpha = 0f
        dView.translationY = 40f
        dView.animate().alpha(1f).translationY(0f).setDuration(160L).start()
    }

    private fun hideDismissTarget() {
        val dView = dismissView ?: return
        if (!isDismissAttached) return
        dView.animate()
            .alpha(0f)
            .translationY(40f)
            .setDuration(140L)
            .withEndAction {
                if (isDismissAttached) {
                    try {
                        windowManager.removeView(dView)
                    } catch (_: Exception) {
                    }
                    isDismissAttached = false
                }
            }
            .start()
    }

    private fun renderUnreadBadge(style: BubbleStyleConfig) {
        val badge = tvUnreadBadge ?: return
        if (!style.showUnreadBadge || (!hasUnreadDot && unreadCount <= 0)) {
            badge.visibility = View.GONE
            return
        }
        badge.visibility = View.VISIBLE
        badge.text = when {
            unreadCount > 99 -> "99+"
            unreadCount > 0 -> unreadCount.toString()
            else -> "•"
        }
    }

    private fun renderChannelTabs() {
        val container = channelTabContainer ?: return
        container.removeAllViews()
        val accent = ContextCompat.getColor(themedContext, R.color.brand_primary)
        val idleTint = 0xFF2F3136.toInt()

        for (channel in recentChannels) {
            val tabView = inflater.inflate(R.layout.item_channel_tab, container, false)
            val dot = tabView.findViewById<View>(R.id.tabDot)
            val title = tabView.findViewById<TextView>(R.id.tvTabTitle)
            title.text = channel.title
            dot.visibility = if (channel.hasUnreadDot || channel.unreadCount > 0) View.VISIBLE else View.GONE
            val isActive = channel.path == currentPath
            tabView.backgroundTintList = ColorStateList.valueOf(if (isActive) accent else idleTint)

            tabView.setOnClickListener {
                currentPath = channel.path
                val idx = recentChannels.indexOfFirst { it.path == channel.path }
                if (idx >= 0) {
                    recentChannels[idx] = recentChannels[idx].copy(unreadCount = 0, hasUnreadDot = false)
                }
                if (!channel.lastNotificationId.isNullOrBlank()) {
                    webEngine?.triggerNotificationClick(channel.lastNotificationId)
                } else {
                    webEngine?.navigateToChannelPath(channel.path)
                }
                tvPanelTitle?.text = channel.title
                renderChannelTabs()
            }
            container.addView(tabView)
        }
    }

    private fun upsertRecentChannel(path: String, title: String, channelId: String, notifId: String? = null, markUnread: Boolean = false) {
        if (!path.startsWith("/channels")) return
        val existingIdx = recentChannels.indexOfFirst { it.path == path }
        val cleanTitle = title.ifBlank { getString(R.string.overlay_title_discord) }
        val entry = if (existingIdx >= 0) {
            val old = recentChannels.removeAt(existingIdx)
            old.copy(
                title = cleanTitle,
                channelId = channelId.ifBlank { old.channelId },
                unreadCount = if (markUnread) old.unreadCount + 1 else 0,
                hasUnreadDot = markUnread,
                lastNotificationId = notifId ?: old.lastNotificationId,
                lastActiveMs = System.currentTimeMillis()
            )
        } else {
            RecentChannel(
                path = path,
                title = cleanTitle,
                channelId = channelId,
                unreadCount = if (markUnread) 1 else 0,
                hasUnreadDot = markUnread,
                lastNotificationId = notifId,
                lastActiveMs = System.currentTimeMillis()
            )
        }

        // Keep home pinned first, most recent next
        if (entry.path == "/channels/@me") {
            recentChannels.add(0, entry)
        } else {
            val insertAt = if (recentChannels.firstOrNull()?.path == "/channels/@me") 1 else 0
            recentChannels.add(insertAt, entry)
        }
        while (recentChannels.size > MAX_RECENT_CHANNELS) {
            recentChannels.removeAt(recentChannels.lastIndex)
        }
        renderChannelTabs()
    }

    override fun onUnreadChanged(count: Int, hasDot: Boolean) {
        if (!isPanelExpanded) {
            unreadCount = count
            hasUnreadDot = hasDot
            renderUnreadBadge(AppPrefs.styleConfig)
        }
    }

    override fun onRouteChanged(path: String, channelId: String, title: String, isAppReady: Boolean) {
        if (path.startsWith("/channels")) {
            currentPath = path
            tvPanelTitle?.text = title.ifBlank { getString(R.string.overlay_title_discord) }
            upsertRecentChannel(path, title, channelId)
        }
    }

    override fun onNotificationReceived(notifId: String, title: String, body: String, path: String) {
        if (!isPanelExpanded) {
            unreadCount = (unreadCount + 1).coerceAtLeast(1)
            hasUnreadDot = true
            renderUnreadBadge(AppPrefs.styleConfig)
            physicsController?.wakeUpAlpha()
        }
        if (path.startsWith("/channels")) {
            upsertRecentChannel(path, title, "", notifId = notifId, markUnread = !isPanelExpanded)
        }
    }

    override fun onPageLoading(isLoading: Boolean) {
        panelProgress?.visibility = if (isLoading) View.VISIBLE else View.GONE
    }

    override fun onRenderProcessRecovered() {
        Toast.makeText(themedContext, R.string.overlay_render_recovered, Toast.LENGTH_SHORT).show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        physicsController?.applySavedPositionRatio()
        updatePanelGeometry()
    }

    override fun onDestroy() {
        CordBubbleApp.instance.unregisterStyleListener(this)
        CordBubbleApp.instance.isOverlayServiceRunning = false
        physicsController?.destroy()
        physicsController = null

        webEngine?.destroy()
        webEngine = null

        removeViewSafely(bubbleView, isBubbleAttached)
        isBubbleAttached = false
        removeViewSafely(dismissView, isDismissAttached)
        isDismissAttached = false
        removeViewSafely(panelView, isPanelAttached)
        isPanelAttached = false

        super.onDestroy()
    }

    private fun removeViewSafely(view: View?, attached: Boolean) {
        if (view != null && attached) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun computeBubbleWindowPx(style: BubbleStyleConfig): Int {
        return OemCompatibilityHelper.dpToPx(this, style.sizeDp + 10)
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.cordbubble.app.action.START"
        const val ACTION_STOP = "com.cordbubble.app.action.STOP"
        const val ACTION_TOGGLE_PANEL = "com.cordbubble.app.action.TOGGLE_PANEL"
        const val ACTION_RELOAD_STYLE = "com.cordbubble.app.action.RELOAD_STYLE"
        const val ACTION_RELOAD_WEB = "com.cordbubble.app.action.RELOAD_WEB"
        const val ACTION_OPEN_CHANNEL = "com.cordbubble.app.action.OPEN_CHANNEL"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_CHANNEL_PATH = "extra_channel_path"
        private const val MAX_RECENT_CHANNELS = 8

        fun start(context: Context) {
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun reloadStyle(context: Context) {
            if (!CordBubbleApp.instance.isOverlayServiceRunning) return
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_RELOAD_STYLE)
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Fallback direct listener notification already handled in CordBubbleApp
            }
        }

        fun reloadWeb(context: Context) {
            if (!CordBubbleApp.instance.isOverlayServiceRunning) return
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_RELOAD_WEB)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
