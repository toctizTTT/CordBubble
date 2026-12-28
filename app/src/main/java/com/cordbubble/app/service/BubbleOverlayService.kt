package com.cordbubble.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import com.cordbubble.app.config.DiscordInnerTheme
import com.cordbubble.app.config.TabBarMode
import com.cordbubble.app.core.prefs.PinnedChannelStore
import com.cordbubble.app.overlay.BackAwareFrameLayout
import com.cordbubble.app.overlay.BubblePhysicsController
import com.cordbubble.app.overlay.DismissTargetView
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.cordbubble.app.overlay.engine.ShapedBubbleContainer
import com.cordbubble.app.ui.BubbleCustomizeActivity
import com.cordbubble.app.ui.ExternalLinkProxyActivity
import com.cordbubble.app.ui.FilePickerProxyActivity
import com.cordbubble.app.ui.LoginActivity
import com.cordbubble.app.ui.OnboardingActivity
import com.cordbubble.app.ui.PinnedChannelsActivity
import com.cordbubble.app.ui.PluginManagerActivity
import com.cordbubble.app.web.DiscordWebEngine
import com.cordbubble.app.web.RecentChannel
import com.cordbubble.app.web.WebViewSessionHelper
import kotlin.math.abs

class BubbleOverlayService : Service(),
    DiscordWebEngine.EngineListener,
    CordBubbleApp.StyleChangeListener,
    CordBubbleApp.FilePickerBridgeListener {

    private lateinit var windowManager: WindowManager
    private lateinit var themedContext: Context
    private lateinit var inflater: LayoutInflater
    private val mainHandler = Handler(Looper.getMainLooper())

    private var webEngine: DiscordWebEngine? = null
    private var physicsController: BubblePhysicsController? = null

    private var bubbleView: View? = null
    private var bubbleContainer: ShapedBubbleContainer? = null
    private var ivMiniAppBadge: ImageView? = null
    private var tvUnreadBadge: TextView? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams

    private var dismissView: View? = null
    private var dismissTarget: DismissTargetView? = null
    private lateinit var dismissParams: WindowManager.LayoutParams

    private var panelView: BackAwareFrameLayout? = null
    private var panelCard: LinearLayout? = null
    private var panelHeader: LinearLayout? = null
    private var panelHeaderDivider: View? = null
    private var tvPanelTitle: TextView? = null
    private var btnPanelRamChip: LinearLayout? = null
    private var ramChipDot: View? = null
    private var tvRamChipText: TextView? = null
    private var ramDetailCard: LinearLayout? = null
    private var tvRamDetailApp: TextView? = null
    private var tvRamDetailSub: TextView? = null
    private var tvRamDetailJs: TextView? = null
    private var tvRamDetailDevice: TextView? = null
    private var btnRamDetailFlush: TextView? = null
    private var btnRamDetailClose: TextView? = null
    private val ramTickRunnable = object : Runnable {
        override fun run() {
            if (isDestroyed || !isPanelExpanded || isAwaitingFilePicker) return
            updatePanelRamHudNow()
            mainHandler.postDelayed(this, 2_500L)
        }
    }
    private var btnPanelMarkRead: ImageButton? = null
    private var btnPanelPin: ImageButton? = null
    private var btnPanelPinnedList: ImageButton? = null
    private var btnPanelReload: ImageButton? = null
    private var btnPanelCustomize: ImageButton? = null
    private var btnPanelSidebar: ImageButton? = null
    private var btnPanelHideKeyboard: ImageButton? = null
    private var btnPanelMinimize: ImageButton? = null
    private var panelProgress: ProgressBar? = null
    private var sessionWarningBanner: LinearLayout? = null
    private var tvSessionWarningText: TextView? = null
    private var btnBannerRelogin: TextView? = null
    private var clipboardSuggestBanner: LinearLayout? = null
    private var tvClipSuggestText: TextView? = null
    private var btnClipPasteNow: TextView? = null
    private var btnClipDismiss: ImageButton? = null
    private var pendingClipImageUri: Uri? = null
    private var lastPromptedClipUri: String = ""
    private var channelTabScroll: HorizontalScrollView? = null
    private var channelTabContainer: LinearLayout? = null
    private var panelBodyRow: LinearLayout? = null
    private var webViewHostWrap: FrameLayout? = null
    private var webViewContainer: FrameLayout? = null
    // Landscape Swiss Collapsible Rail + Drawer Pane & floating pure-chat pill
    private var landscapeSideColumn: LinearLayout? = null
    private var landscapeRail: SwissCollapsibleRail? = null
    private var landscapeDrawerPane: LinearLayout? = null
    private var tvLandDrawerHeader: TextView? = null
    private var landscapeChatPane: View? = null
    private var landscapeSettingsPane: View? = null
    private var landscapeChannelContainer: LinearLayout? = null
    private var landscapeFloatingActions: LinearLayout? = null
    private var btnLandHideHeader: TextView? = null
    private var btnLandThemeDefault: TextView? = null
    private var btnLandThemeAmoled: TextView? = null
    private var btnLandThemeMidnight: TextView? = null
    private var btnLandSafeMode: TextView? = null
    private var btnLandSwapSide: TextView? = null
    private var btnLandOpenCustomize: TextView? = null
    private var btnLandShowSide: ImageButton? = null
    private var btnLandCloseFloat: ImageButton? = null
    private var isLandscapeSettingsTabActive = false
    private var isLandscapeDrawerOpen = true
    private var lastNotifDedupSig = ""
    private var lastNotifDedupTimeMs = 0L
    private lateinit var panelParams: WindowManager.LayoutParams

    // Window 4: Zalo-style floating message preview flyout (0% CPU/GPU when idle!)
    private var previewFlyoutView: View? = null
    private var previewFlyoutCard: LinearLayout? = null
    private var tvPreviewSender: TextView? = null
    private var tvPreviewBody: TextView? = null
    private lateinit var previewParams: WindowManager.LayoutParams
    private var isPreviewAttached = false
    private var activePreviewSender: String = ""
    private var activePreviewPath: String = ""
    private var activePreviewNotifId: String = ""
    private var previewFadeGen: Int = 0
    private var activePinnedPopup: PopupMenu? = null
    private val activePreviewLines = ArrayDeque<String>(3)
    private val previewHideRunnable = Runnable { dismissMessagePreview(reTuckBubble = true) }

    private var isPanelExpanded = false
    private var isAwaitingFilePicker = false
    private var isDismissTargetVisible = false
    private var isDestroyed = false
    private var isBubbleAttached = false
    private var isDismissAttached = false
    private var isPanelAttached = false
    private var currentImeBottomPx = 0
    private var currentSystemBarBottomPx = 0
    private var isWebInputFocused = false
    private var lastKeyboardHideMs = 0L

    private var unreadCount = 0
    private var hasUnreadDot = false
    private var currentPath = "/channels/@me"
    private val recentChannels = mutableListOf<RecentChannel>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Always satisfy startForegroundService() contract BEFORE any early stopSelf()
        startForegroundSafely()
        com.cordbubble.app.core.theme.SafetyRollbackManager.recoverIfPendingOnStartup()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        themedContext = ContextThemeWrapper(this, R.style.Theme_CordBubble)
        inflater = LayoutInflater.from(themedContext)

        CordBubbleApp.instance.isOverlayServiceRunning = true
        CordBubbleApp.instance.registerStyleListener(this)
        CordBubbleApp.instance.activeFilePickerListener = this
        CordBubbleApp.instance.activeDiagnosticsProvider = { cb ->
            mainHandler.post {
                val engine = webEngine
                if (engine != null && !isDestroyed) {
                    engine.queryCoreDiagnostics(cb)
                } else {
                    cb("")
                }
            }
        }
        CordBubbleApp.instance.activeInspectorTrigger = {
            mainHandler.post {
                if (!isDestroyed) {
                    expandPanel()
                    webEngine?.armElementInspector()
                    Toast.makeText(themedContext, R.string.msg_inspector_armed, Toast.LENGTH_SHORT).show()
                }
            }
        }
        CordBubbleApp.instance.activeVerifyProvider = { cb ->
            mainHandler.post {
                val engine = webEngine
                if (engine != null && !isDestroyed) {
                    engine.verifyWebViewState(cb)
                } else {
                    cb("")
                }
            }
        }

        val defaultPinned = PinnedChannelStore.getDefaultChannel()
        if (defaultPinned != null) {
            currentPath = defaultPinned.path
        } else {
            recentChannels.add(
                RecentChannel(
                    path = "/channels/@me",
                    title = getString(R.string.overlay_tab_home),
                    channelId = "@me"
                )
            )
        }

        setupOverlayWindows()
        setupWebEngine()
        applyStyleHotReload()
        renderChannelTabs()
        physicsController?.onPanelCollapsed()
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
                if (isAwaitingFilePicker) {
                    recoverFromStuckFilePicker()
                } else if (isPanelExpanded) {
                    collapsePanel()
                } else {
                    expandPanel()
                }
            }
            ACTION_RELOAD_STYLE -> {
                applyStyleHotReload()
            }
            ACTION_RELOAD_WEB -> {
                webEngine?.reload()
            }
            ACTION_CLEAR_CACHE -> {
                webEngine?.clearCacheOnly()
            }
            ACTION_HIBERNATE_RAM -> {
                if (!isAwaitingFilePicker) {
                    dismissMessagePreview(reTuckBubble = false)
                    if (isPanelExpanded) collapsePanel()
                    webEngine?.forceHibernateNow()
                    Toast.makeText(themedContext, R.string.msg_ram_flushed, Toast.LENGTH_SHORT).show()
                }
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Guarantee cookies & session metadata hit disk even when user swipes app away from Recents
        WebViewSessionHelper.flushSessionNow()
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Only auto-hibernate when user explicitly opts in AND OS hits critical memory pressure
        if (AppPrefs.autoHibernateOnLowMemory &&
            !isPanelExpanded && !isAwaitingFilePicker &&
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            mainHandler.post {
                if (!isDestroyed && !isPanelExpanded && !isAwaitingFilePicker) {
                    webEngine?.forceHibernateNow()
                }
            }
        }
    }

    // ---- File picker z-order fix (NEVER pauses/freezes WebView!) ----
    override fun onFilePickerOpened() {
        mainHandler.post {
            if (isDestroyed || isAwaitingFilePicker) return@post
            dismissMessagePreview(reTuckBubble = false)
            activePinnedPopup?.dismiss()
            activePinnedPopup = null
            isAwaitingFilePicker = true
            mainHandler.removeCallbacks(ramTickRunnable)
            ramDetailCard?.visibility = View.GONE
            panelView?.let { pView ->
                pView.animate().cancel()
                pView.visibility = View.GONE
                panelParams.flags = (panelParams.flags or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv() and
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
                panelParams.dimAmount = 0f
                safeUpdateWindowView(pView, panelParams, isPanelAttached)
            }
            bubbleView?.visibility = View.GONE
        }
    }

    override fun onFilePickerClosed() {
        mainHandler.post {
            if (isDestroyed || !isAwaitingFilePicker) return@post
            isAwaitingFilePicker = false
            panelView?.let { pView ->
                panelParams.flags = (panelParams.flags and
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() and
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()) or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                applyPanelScrimDim(AppPrefs.styleConfig)
                safeUpdateWindowView(pView, panelParams, isPanelAttached)
            }
            if (isPanelExpanded) {
                panelView?.visibility = View.VISIBLE
                bubbleView?.visibility = View.GONE
                updatePanelGeometry()
            } else {
                bubbleView?.visibility = View.VISIBLE
                expandPanel()
            }
        }
    }

    private fun recoverFromStuckFilePicker() {
        FilePickerProxyActivity.cancelPendingCallback()
        isAwaitingFilePicker = false
        panelParams.flags = (panelParams.flags and
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() and
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()) or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        applyPanelScrimDim(AppPrefs.styleConfig)
        expandPanel()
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
        val flushIntent = PendingIntent.getService(
            this,
            13,
            Intent(this, BubbleOverlayService::class.java).setAction(ACTION_HIBERNATE_RAM),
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
            .addAction(0, getString(R.string.notif_action_flush_ram), flushIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun setupOverlayWindows() {
        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val style = AppPrefs.styleConfig
        val bubbleTotalPx = computeBubbleWindowPx(style)

        // Window 1: Floating bubble (ONLY window with FLAG_LAYOUT_NO_LIMITS for clean 50% edge tuck!)
        val bView = inflater.inflate(R.layout.overlay_bubble, null)
        bubbleView = bView
        bubbleContainer = bView.findViewById(R.id.bubbleContainer)
        ivMiniAppBadge = bView.findViewById(R.id.ivMiniAppBadge)
        tvUnreadBadge = bView.findViewById(R.id.tvUnreadBadge)

        bubbleParams = WindowManager.LayoutParams(
            bubbleTotalPx,
            bubbleTotalPx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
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
            bubbleContainer = bubbleContainer,
            bubbleParams = bubbleParams,
            callbacks = object : BubblePhysicsController.Callbacks {
                override fun onBubbleClicked() {
                    if (isAwaitingFilePicker) {
                        recoverFromStuckFilePicker()
                    } else if (isPanelExpanded) {
                        collapsePanel()
                    } else {
                        expandPanel()
                    }
                }

                override fun onDragStarted() {
                    dismissMessagePreview(reTuckBubble = false)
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

        if (safeAddWindowView(bView, bubbleParams)) {
            isBubbleAttached = true
            physicsController?.applySavedPositionRatio(tuckImmediately = style.autoTuckOnCollapse)
        } else {
            stopSelf()
            return
        }

        // Window 2: Magnetic dismiss X target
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

        // Window 3: Chat panel (NO FLAG_LAYOUT_NO_LIMITS so IME resizing always works properly!)
        val pView = inflater.inflate(R.layout.overlay_panel, null) as BackAwareFrameLayout
        panelView = pView
        panelCard = pView.findViewById(R.id.panelCard)
        tvPanelTitle = pView.findViewById(R.id.tvPanelTitle)
        btnPanelRamChip = pView.findViewById(R.id.btnPanelRamChip)
        ramChipDot = pView.findViewById(R.id.ramChipDot)
        tvRamChipText = pView.findViewById(R.id.tvRamChipText)
        ramDetailCard = pView.findViewById(R.id.ramDetailCard)
        tvRamDetailApp = pView.findViewById(R.id.tvRamDetailApp)
        tvRamDetailSub = pView.findViewById(R.id.tvRamDetailSub)
        tvRamDetailJs = pView.findViewById(R.id.tvRamDetailJs)
        tvRamDetailDevice = pView.findViewById(R.id.tvRamDetailDevice)
        btnPanelRamChip?.setOnClickListener {
            val card = ramDetailCard ?: return@setOnClickListener
            val show = card.visibility != View.VISIBLE
            card.visibility = if (show) View.VISIBLE else View.GONE
            if (show) updatePanelRamHudNow()
        }
        btnRamDetailFlush = pView.findViewById(R.id.btnRamDetailFlush)
        btnRamDetailFlush?.setOnClickListener {
            ramDetailCard?.visibility = View.GONE
            collapsePanel()
            webEngine?.forceHibernateNow()
            Toast.makeText(themedContext, R.string.msg_ram_flushed, Toast.LENGTH_SHORT).show()
        }
        btnRamDetailClose = pView.findViewById(R.id.btnRamDetailClose)
        btnRamDetailClose?.setOnClickListener {
            ramDetailCard?.visibility = View.GONE
        }
        panelHeaderDivider = pView.findViewById(R.id.panelHeaderDivider)
        btnPanelMarkRead = pView.findViewById(R.id.btnPanelMarkRead)
        btnPanelPin = pView.findViewById(R.id.btnPanelPin)
        btnPanelPinnedList = pView.findViewById(R.id.btnPanelPinnedList)
        btnPanelReload = pView.findViewById(R.id.btnPanelReload)
        btnPanelCustomize = pView.findViewById(R.id.btnPanelCustomize)
        btnPanelSidebar = pView.findViewById(R.id.btnPanelSidebar)
        btnPanelHideKeyboard = pView.findViewById(R.id.btnPanelHideKeyboard)
        btnPanelMinimize = pView.findViewById(R.id.btnPanelMinimize)
        btnPanelHideKeyboard?.setOnClickListener { hideKeyboardCleanly() }
        panelProgress = pView.findViewById(R.id.panelProgress)
        sessionWarningBanner = pView.findViewById(R.id.sessionWarningBanner)
        tvSessionWarningText = pView.findViewById(R.id.tvSessionWarningText)
        clipboardSuggestBanner = pView.findViewById(R.id.clipboardSuggestBanner)
        tvClipSuggestText = pView.findViewById(R.id.tvClipSuggestText)
        btnClipPasteNow = pView.findViewById(R.id.btnClipPasteNow)
        btnClipPasteNow?.setOnClickListener {
            pastePendingClipboardImage()
        }
        btnClipDismiss = pView.findViewById(R.id.btnClipDismiss)
        btnClipDismiss?.setOnClickListener {
            pendingClipImageUri = null
            clipboardSuggestBanner?.visibility = View.GONE
        }
        btnBannerRelogin = pView.findViewById(R.id.btnBannerRelogin)
        btnBannerRelogin?.setOnClickListener {
            collapsePanel()
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        channelTabScroll = pView.findViewById(R.id.channelTabScroll)
        channelTabContainer = pView.findViewById(R.id.channelTabContainer)
        panelHeader = pView.findViewById(R.id.panelHeader)
        panelHeader?.setOnClickListener {
            if (currentImeBottomPx > 0 || isWebInputFocused) hideKeyboardCleanly()
        }
        tvPanelTitle?.setOnClickListener {
            if (currentImeBottomPx > 0 || isWebInputFocused) hideKeyboardCleanly()
        }
        panelBodyRow = pView.findViewById(R.id.panelBodyRow)
        webViewHostWrap = pView.findViewById(R.id.webViewHostWrap)
        webViewContainer = pView.findViewById(R.id.webViewContainer)
        setupLandscapeSideColumn(pView)

        pView.onOutsideTouchListener = {
            if (isPanelExpanded && !isAwaitingFilePicker) {
                val now = System.currentTimeMillis()
                if (currentImeBottomPx > 0 || isWebInputFocused) {
                    hideKeyboardCleanly()
                } else if (now - lastKeyboardHideMs > 280L) {
                    collapsePanel()
                }
                true
            } else {
                false
            }
        }

        pView.onBackPressedListener = {
            if (isPanelExpanded) {
                if (currentImeBottomPx > 0 || isWebInputFocused) {
                    // Tier 1: Dismiss keyboard (including floating OEM keyboards!) only
                    hideKeyboardCleanly()
                    true
                } else {
                    // Tier 2: Dismiss active Discord popup/modal/Apps Launcher/Emoji/Search
                    val engine = webEngine
                    if (engine != null) {
                        engine.dismissActiveOverlay { dismissed ->
                            // Tier 3: Collapse panel only when no keyboard and no popup remain
                            if (!dismissed && !isDestroyed && isPanelExpanded) {
                                collapsePanel()
                            }
                        }
                    } else {
                        collapsePanel()
                    }
                    true
                }
            } else {
                false
            }
        }

        btnPanelSidebar?.setOnClickListener { toggleDiscordSidebarHot() }
        pView.findViewById<ImageButton>(R.id.btnPanelMarkRead).setOnClickListener {
            triggerMarkCurrentChannelRead()
        }
        btnPanelPin?.setOnClickListener { togglePinCurrentChannel() }
        pView.findViewById<ImageButton>(R.id.btnPanelPinnedList).setOnClickListener { anchor ->
            showPinnedChannelsPopup(anchor)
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
        pView.findViewById<ImageButton>(R.id.btnPanelMinimize).setOnClickListener {
            collapsePanel()
        }

        panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(pView) { _, insets ->
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val sysBottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            val changed = (imeBottom != currentImeBottomPx) || (sysBottom != currentSystemBarBottomPx)
            currentImeBottomPx = imeBottom
            currentSystemBarBottomPx = sysBottom
            if (imeBottom == 0 && System.currentTimeMillis() - lastKeyboardHideMs < 600L) {
                isWebInputFocused = false
            }
            btnPanelHideKeyboard?.visibility = if (imeBottom > 0 || isWebInputFocused) View.VISIBLE else View.GONE
            if (changed && isPanelExpanded && !isAwaitingFilePicker) {
                updatePanelGeometry()
            }
            insets
        }

        // Window 4: Zalo-style preview flyout (NOT attached until a message arrives -> 0% idle cost!)
        setupPreviewFlyoutView(overlayType)
    }

    private fun setupLandscapeSideColumn(pView: View) {
        landscapeSideColumn = pView.findViewById(R.id.landscapeSideColumn)
        landscapeRail = pView.findViewById(R.id.landscapeRail)
        landscapeDrawerPane = pView.findViewById(R.id.landscapeDrawerPane)
        tvLandDrawerHeader = pView.findViewById(R.id.tvLandDrawerHeader)
        landscapeChatPane = pView.findViewById(R.id.landscapeChatPane)
        landscapeSettingsPane = pView.findViewById(R.id.landscapeSettingsPane)
        landscapeChannelContainer = pView.findViewById(R.id.landscapeChannelContainer)
        landscapeFloatingActions = pView.findViewById(R.id.landscapeFloatingActions)
        btnLandHideHeader = pView.findViewById(R.id.btnLandHideHeader)
        btnLandThemeDefault = pView.findViewById(R.id.btnLandThemeDefault)
        btnLandThemeAmoled = pView.findViewById(R.id.btnLandThemeAmoled)
        btnLandThemeMidnight = pView.findViewById(R.id.btnLandThemeMidnight)
        btnLandSafeMode = pView.findViewById(R.id.btnLandSafeMode)

        landscapeRail?.setDestinations(
            destinations = listOf(
                SwissCollapsibleRail.Destination("chat", getString(R.string.rail_chat), R.drawable.ic_channel_hash),
                SwissCollapsibleRail.Destination("search", getString(R.string.rail_quick_switch), R.drawable.ic_search),
                SwissCollapsibleRail.Destination("mark_read", getString(R.string.rail_mark_read), R.drawable.ic_check_done),
                SwissCollapsibleRail.Destination("privacy_blur", getString(R.string.rail_privacy_blur), R.drawable.ic_eye_off),
                SwissCollapsibleRail.Destination("readonly_lock", getString(R.string.rail_readonly_lock), R.drawable.ic_lock),
                SwissCollapsibleRail.Destination("pin", getString(R.string.rail_pin), R.drawable.ic_pin_outline),
                SwissCollapsibleRail.Destination("plugins", getString(R.string.rail_plugins), R.drawable.ic_grid_plugins),
                SwissCollapsibleRail.Destination("settings", getString(R.string.rail_customize), R.drawable.ic_palette),
                SwissCollapsibleRail.Destination("reload", getString(R.string.rail_reload), R.drawable.ic_refresh),
                SwissCollapsibleRail.Destination("hide_rail", getString(R.string.rail_hide_panel), R.drawable.ic_menu),
                SwissCollapsibleRail.Destination("minimize", getString(R.string.rail_minimize), R.drawable.ic_minimize)
            ),
            initialSelectedId = "chat"
        ) { id ->
            when (id) {
                "chat" -> {
                    if (landscapeRail?.isRailExpanded() == true) {
                        landscapeRail?.setExpanded(false, animate = true)
                        isLandscapeSettingsTabActive = false
                        isLandscapeDrawerOpen = true
                    } else if (!isLandscapeSettingsTabActive) {
                        isLandscapeDrawerOpen = !isLandscapeDrawerOpen
                    } else {
                        isLandscapeSettingsTabActive = false
                        isLandscapeDrawerOpen = true
                    }
                    updateLandscapePaneSelection()
                    if (isPanelExpanded) updatePanelGeometry()
                }
                "search" -> {
                    showQuickSwitcherDialog()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "mark_read" -> {
                    triggerMarkCurrentChannelRead()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "privacy_blur" -> {
                    togglePrivacyBlurMode()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "readonly_lock" -> {
                    toggleReadOnlyLock()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "pin" -> {
                    togglePinCurrentChannel()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "plugins" -> {
                    collapsePanel()
                    startActivity(
                        Intent(this, PluginManagerActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                "settings" -> {
                    if (landscapeRail?.isRailExpanded() == true) {
                        landscapeRail?.setExpanded(false, animate = true)
                        isLandscapeSettingsTabActive = true
                        isLandscapeDrawerOpen = true
                    } else if (isLandscapeSettingsTabActive) {
                        isLandscapeDrawerOpen = !isLandscapeDrawerOpen
                    } else {
                        isLandscapeSettingsTabActive = true
                        isLandscapeDrawerOpen = true
                    }
                    updateLandscapePaneSelection()
                    if (isPanelExpanded) updatePanelGeometry()
                }
                "reload" -> {
                    webEngine?.reload()
                    landscapeRail?.setSelected(if (isLandscapeSettingsTabActive) "settings" else "chat")
                }
                "hide_rail" -> {
                    AppPrefs.landscapePureChatOnly = true
                    updatePanelGeometry()
                }
                "minimize" -> collapsePanel()
            }
        }

        landscapeRail?.setExpandedChangedListener { expanded ->
            landscapeDrawerPane?.visibility = if (!expanded && isLandscapeDrawerOpen) View.VISIBLE else View.GONE
            if (isPanelExpanded) updatePanelGeometry()
        }

        btnLandHideHeader?.setOnClickListener {
            val next = AppPrefs.discordUiConfig.copy(
                hideDiscordHeader = !AppPrefs.discordUiConfig.hideDiscordHeader
            )
            AppPrefs.discordUiConfig = next
            applyStyleHotReload()
        }
        btnLandThemeDefault?.setOnClickListener {
            val st = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
            com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(st.copy(themePackId = "discord_charcoal"))
            AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(innerTheme = DiscordInnerTheme.DEFAULT)
            applyStyleHotReload()
        }
        btnLandThemeAmoled?.setOnClickListener {
            val st = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
            com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(st.copy(themePackId = "amoled_pure"))
            AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(innerTheme = DiscordInnerTheme.AMOLED_BLACK)
            applyStyleHotReload()
        }
        btnLandThemeMidnight?.setOnClickListener {
            val st = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
            com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(st.copy(themePackId = "tokyo_night"))
            AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(innerTheme = DiscordInnerTheme.MIDNIGHT)
            applyStyleHotReload()
        }
        btnLandSafeMode?.setOnClickListener {
            AppPrefs.isSafeModeEnabled = !AppPrefs.isSafeModeEnabled
            applyStyleHotReload()
        }
        btnLandSwapSide = pView.findViewById(R.id.btnLandSwapSide)
        btnLandSwapSide?.setOnClickListener {
            AppPrefs.landscapeSidebarOnRight = !AppPrefs.landscapeSidebarOnRight
            updateLandscapeColumnOrder()
            updatePanelGeometry()
        }
        btnLandOpenCustomize = pView.findViewById(R.id.btnLandOpenCustomize)
        btnLandOpenCustomize?.setOnClickListener {
            collapsePanel()
            startActivity(
                Intent(this, BubbleCustomizeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }

        btnLandShowSide = pView.findViewById(R.id.btnLandShowSide)
        btnLandShowSide?.setOnClickListener {
            AppPrefs.landscapePureChatOnly = false
            updatePanelGeometry()
        }
        btnLandCloseFloat = pView.findViewById(R.id.btnLandCloseFloat)
        btnLandCloseFloat?.setOnClickListener { collapsePanel() }

        updateLandscapePaneSelection()
    }

    private fun updateLandscapePaneSelection() {
        val showSettings = isLandscapeSettingsTabActive
        val railExpanded = landscapeRail?.isRailExpanded() == true
        landscapeDrawerPane?.visibility = if (isLandscapeDrawerOpen && !railExpanded) View.VISIBLE else View.GONE
        tvLandDrawerHeader?.text = getString(if (showSettings) R.string.land_tab_setting else R.string.land_tab_chat)
        landscapeChatPane?.visibility = if (showSettings) View.GONE else View.VISIBLE
        landscapeSettingsPane?.visibility = if (showSettings) View.VISIBLE else View.GONE
        landscapeRail?.setSelected(if (showSettings) "settings" else "chat")
        refreshLandscapeQuickSettingChips()
    }

    private fun refreshLandscapeQuickSettingChips() {
        val ui = AppPrefs.discordUiConfig
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(this)
        val activeBg = ColorStateList.valueOf(tokens.accent)
        val idleBg = ColorStateList.valueOf(tokens.surfaceElevated)
        val activeText = tokens.accentInk
        val idleText = tokens.textPrimary

        fun styleQuickChip(view: TextView?, active: Boolean) {
            view ?: return
            view.backgroundTintList = if (active) activeBg else idleBg
            view.setTextColor(if (active) activeText else idleText)
        }

        styleQuickChip(btnLandHideHeader, ui.hideDiscordHeader)
        styleQuickChip(btnLandSafeMode, AppPrefs.isSafeModeEnabled)
        styleQuickChip(btnLandThemeDefault, state.themePackId == "discord_charcoal")
        styleQuickChip(btnLandThemeAmoled, state.themePackId == "amoled_pure")
        styleQuickChip(btnLandThemeMidnight, state.themePackId == "tokyo_night")
    }

    private fun updateLandscapeColumnOrder() {
        val row = panelBodyRow ?: return
        val side = landscapeSideColumn ?: return
        val rail = landscapeRail
        val drawer = landscapeDrawerPane
        val host = webViewHostWrap ?: return
        val wantRight = AppPrefs.landscapeSidebarOnRight
        val sideIdx = row.indexOfChild(side)
        if (wantRight && sideIdx == 0) {
            row.removeView(side)
            row.addView(side)
        } else if (!wantRight && sideIdx > 0) {
            row.removeView(side)
            row.addView(side, 0)
        }
        if (rail != null && drawer != null) {
            rail.setBorderOnLeft(wantRight)
            val railIdx = side.indexOfChild(rail)
            if (wantRight && railIdx == 0) {
                side.removeView(rail)
                side.addView(rail)
            } else if (!wantRight && railIdx > 0) {
                side.removeView(rail)
                side.addView(rail, 0)
            }
        }
        // Keep floating pill at top|end safely inside host
        val lp = landscapeFloatingActions?.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.gravity = Gravity.TOP or (if (wantRight) Gravity.START else Gravity.END)
            landscapeFloatingActions?.layoutParams = lp
        }
        host.requestLayout()
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun setupPreviewFlyoutView(overlayType: Int) {
        val fView = inflater.inflate(R.layout.overlay_message_preview, null)
        previewFlyoutView = fView
        previewFlyoutCard = fView.findViewById(R.id.previewFlyoutCard)
        tvPreviewSender = fView.findViewById(R.id.tvPreviewSender)
        tvPreviewBody = fView.findViewById(R.id.tvPreviewBody)

        previewParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        var downX = 0f
        var swiped = false
        val swipeThreshold = OemCompatibilityHelper.dpToPx(this, 48).toFloat()
        fView.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    swiped = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    if (abs(dx) > 12f) {
                        v.translationX = dx * 0.85f
                    }
                    if (abs(dx) >= swipeThreshold) {
                        swiped = true
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (swiped) {
                        dismissMessagePreview(reTuckBubble = true)
                    } else {
                        v.translationX = 0f
                        val targetPath = activePreviewPath
                        val targetNotifId = activePreviewNotifId
                        dismissMessagePreview(reTuckBubble = false)
                        expandPanel()
                        if (targetNotifId.isNotBlank()) {
                            webEngine?.triggerNotificationClick(targetNotifId)
                        } else if (targetPath.startsWith("/channels")) {
                            webEngine?.navigateToChannelPath(targetPath)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.translationX = 0f
                    true
                }
                else -> false
            }
        }
    }

    private fun showOrUpdateMessagePreview(notifId: String, rawSender: String, rawBody: String, path: String) {
        if (isDestroyed || isPanelExpanded || isAwaitingFilePicker) return
        if (!AppPrefs.isMessagePreviewEnabled) return
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(this)
        val isLandscape = bounds.totalWidth > bounds.totalHeight
        if (isLandscape && AppPrefs.hidePreviewInLandscape) return

        val fView = previewFlyoutView ?: return
        val card = previewFlyoutCard ?: return
        val senderView = tvPreviewSender ?: return
        val bodyView = tvPreviewBody ?: return

        val sender = PinnedChannelStore.cleanTitle(rawSender)
        val body = rawBody.trim().ifBlank { "Tin nhắn mới" }
        val maxLines = AppPrefs.messagePreviewMaxLines

        if (isPreviewAttached && sender == activePreviewSender) {
            // Stack consecutive messages from same sender (max 2–3 newest lines)
            if (activePreviewLines.size >= maxLines) {
                activePreviewLines.removeFirst()
            }
            activePreviewLines.addLast(body)
        } else {
            activePreviewSender = sender
            activePreviewLines.clear()
            activePreviewLines.addLast(body)
        }
        activePreviewPath = path
        activePreviewNotifId = notifId

        // Theme-aware preview card matching current Theme Pack & UiArchetype
        val tState = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tTokens = tState.resolveTokens(this)
        val tArch = tState.archetype
        card.elevation = 0f
        card.background = GradientDrawable().apply {
            setColor(tTokens.surface)
            cornerRadius = OemCompatibilityHelper.dpToPx(this@BubbleOverlayService, tArch.cardRadiusDp).toFloat()
            if (tArch.showBorders) {
                setStroke(
                    OemCompatibilityHelper.dpToPx(this@BubbleOverlayService, maxOf(1, tArch.borderWidthDp)),
                    tTokens.border
                )
            }
        }
        senderView.setTextColor(tTokens.textPrimary)
        bodyView.setTextColor(tTokens.textSecondary)

        val maxCardWidth = minOf(
            (bounds.usableWidth * 0.68f).toInt(),
            OemCompatibilityHelper.dpToPx(this, 280)
        )
        senderView.maxWidth = maxCardWidth - OemCompatibilityHelper.dpToPx(this, 32)
        bodyView.maxWidth = maxCardWidth - OemCompatibilityHelper.dpToPx(this, 32)
        bodyView.maxLines = maxLines
        senderView.text = sender
        bodyView.text = activePreviewLines.joinToString("\n")

        // Measure exact card size (tight wrap_content for short 1-word messages!)
        fView.measure(
            View.MeasureSpec.makeMeasureSpec(maxCardWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(bounds.usableHeight / 2, View.MeasureSpec.AT_MOST)
        )
        val measuredW = fView.measuredWidth.coerceAtMost(maxCardWidth)
        val measuredH = fView.measuredHeight

        // Wake bubble smoothly out of 50% tuck while preview is visible
        physicsController?.revealForPreview()
        val bubbleOnLeft = physicsController?.isDockedOnLeft() ?: (AppPrefs.bubblePosXRatio < 0.5f)
        val bubbleX = physicsController?.getUntuckedBubbleX() ?: bubbleParams.x
        val bubbleY = physicsController?.getBubbleY() ?: bubbleParams.y
        val bubbleSize = physicsController?.getBubbleSizePx() ?: bubbleParams.width
        val gapPx = OemCompatibilityHelper.dpToPx(this, 8)

        val targetX = if (bubbleOnLeft) {
            (bubbleX + bubbleSize + gapPx).coerceAtMost(bounds.safeRight - measuredW)
        } else {
            (bubbleX - gapPx - measuredW).coerceAtLeast(bounds.safeLeft)
        }
        val centeredY = bubbleY + (bubbleSize - measuredH) / 2
        val targetY = centeredY.coerceIn(
            bounds.safeTop,
            (bounds.safeBottom - measuredH).coerceAtLeast(bounds.safeTop)
        )

        previewParams.x = targetX
        previewParams.y = targetY

        previewFadeGen++
        mainHandler.removeCallbacks(previewHideRunnable)
        fView.animate().cancel()

        if (!isPreviewAttached && !fView.isAttachedToWindow) {
            if (safeAddWindowView(fView, previewParams)) {
                isPreviewAttached = true
                val slideFrom = OemCompatibilityHelper.dpToPx(this, if (bubbleOnLeft) -12 else 12).toFloat()
                fView.alpha = 0f
                fView.translationX = slideFrom
                fView.animate().alpha(1f).translationX(0f).setDuration(160L).start()
            } else {
                isPreviewAttached = false
                return
            }
        } else {
            isPreviewAttached = true
            fView.alpha = 1f
            fView.translationX = 0f
            safeUpdateWindowView(fView, previewParams, isPreviewAttached)
        }

        mainHandler.postDelayed(previewHideRunnable, AppPrefs.messagePreviewDurationMs)
    }

    private fun dismissMessagePreview(reTuckBubble: Boolean) {
        mainHandler.removeCallbacks(previewHideRunnable)
        val fView = previewFlyoutView ?: return
        val fadeToken = ++previewFadeGen
        fView.animate().cancel()
        if (!isPreviewAttached && !fView.isAttachedToWindow) return

        val removeNow = {
            if (fadeToken == previewFadeGen) {
                safeRemoveWindowView(fView, isPreviewAttached)
                isPreviewAttached = false
                activePreviewLines.clear()
                activePreviewSender = ""
                if (reTuckBubble && !isPanelExpanded && !isDestroyed) {
                    physicsController?.scheduleIdleTuckAndDim()
                }
            }
        }

        if (reTuckBubble && !isDestroyed) {
            fView.animate()
                .alpha(0f)
                .setDuration(140L)
                .withEndAction { removeNow() }
                .start()
        } else {
            removeNow()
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
        engine.loadStartupChannelOrHome()
        engine.setPanelVisible(false)
        engine.setBubbleCollapsed(true)
    }

    private fun toggleDiscordSidebarHot() {
        val next = AppPrefs.discordUiConfig.copy(
            focusChatOnly = !AppPrefs.discordUiConfig.focusChatOnly
        )
        AppPrefs.discordUiConfig = next
        webEngine?.applyDynamicUiCssNow()
        updateHeaderIconsState()
        Toast.makeText(
            themedContext,
            if (next.focusChatOnly) R.string.msg_sidebar_hidden else R.string.msg_sidebar_shown,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun togglePinCurrentChannel() {
        val engine = webEngine ?: return
        engine.queryCurrentChannelInfo { info ->
            val url = info?.url ?: PinnedChannelStore.normalizeDiscordChannelUrl(currentPath)
            val title = info?.title ?: PinnedChannelStore.cleanTitle(tvPanelTitle?.text?.toString())
            if (url == null) {
                Toast.makeText(themedContext, R.string.msg_pin_invalid_url, Toast.LENGTH_SHORT).show()
                return@queryCurrentChannelInfo
            }
            val nowPinned = PinnedChannelStore.togglePin(url, title, info?.iconUrl)
            updateHeaderIconsState()
            renderChannelTabs()
            webEngine?.applyCoreBootConfigNow()
            Toast.makeText(
                themedContext,
                if (nowPinned) getString(R.string.msg_channel_pinned, title)
                else getString(R.string.msg_channel_unpinned, title),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showPinnedChannelsPopup(anchor: View) {
        activePinnedPopup?.dismiss()
        val popup = PopupMenu(themedContext, anchor)
        activePinnedPopup = popup
        popup.setOnDismissListener {
            if (activePinnedPopup === popup) activePinnedPopup = null
        }
        val pinned = PinnedChannelStore.getAll()
        pinned.forEachIndexed { index, ch ->
            val label = if (ch.isDefault) {
                "${ch.name} (${getString(R.string.pinned_default_badge)})"
            } else {
                ch.name
            }
            popup.menu.add(Menu.NONE, 100 + index, index, label)
        }
        val quickSwitchId = 9003
        val privacyId = 9004
        val readOnlyId = 9005
        val inspectId = 9009
        val exportTxtId = 9006
        val exportMdId = 9007
        val pluginsId = 9008
        val manageId = 9001
        val browserId = 9002
        popup.menu.add(Menu.NONE, quickSwitchId, 890, getString(R.string.menu_quick_switch))
        val blurOn = AppPrefs.getEnabledPluginsMap()["PrivacyBlurMode"] == true && AppPrefs.getPluginSettingsObject().optBoolean("privacyBlurActive", true)
        popup.menu.add(Menu.NONE, privacyId, 891, if (blurOn) getString(R.string.menu_privacy_blur_off) else getString(R.string.menu_privacy_blur_on))
        val lockOn = AppPrefs.getEnabledPluginsMap()["ReadOnlyLock"] == true && AppPrefs.getPluginSettingsObject().optBoolean("readOnlyLockActive", true)
        popup.menu.add(Menu.NONE, readOnlyId, 892, if (lockOn) getString(R.string.menu_readonly_off) else getString(R.string.menu_readonly_on))
        popup.menu.add(Menu.NONE, inspectId, 892, getString(R.string.menu_inspect_element))
        popup.menu.add(Menu.NONE, exportTxtId, 893, getString(R.string.menu_export_txt))
        popup.menu.add(Menu.NONE, exportMdId, 894, getString(R.string.menu_export_md))
        popup.menu.add(Menu.NONE, pluginsId, 895, getString(R.string.btn_manage_plugins))
        popup.menu.add(Menu.NONE, manageId, 900, getString(R.string.menu_manage_pinned))
        popup.menu.add(Menu.NONE, browserId, 901, getString(R.string.overlay_open_browser))

        popup.setOnMenuItemClickListener { item ->
            when {
                item.itemId == quickSwitchId -> {
                    showQuickSwitcherDialog()
                    true
                }
                item.itemId == privacyId -> {
                    togglePrivacyBlurMode()
                    true
                }
                item.itemId == readOnlyId -> {
                    toggleReadOnlyLock()
                    true
                }
                item.itemId == inspectId -> {
                    webEngine?.armElementInspector()
                    Toast.makeText(themedContext, R.string.msg_inspector_armed, Toast.LENGTH_SHORT).show()
                    true
                }
                item.itemId == exportTxtId -> {
                    exportChannelChat("txt")
                    true
                }
                item.itemId == exportMdId -> {
                    exportChannelChat("md")
                    true
                }
                item.itemId == pluginsId -> {
                    collapsePanel()
                    startActivity(
                        Intent(this, PluginManagerActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }
                item.itemId == manageId -> {
                    collapsePanel()
                    startActivity(
                        Intent(this, PinnedChannelsActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }
                item.itemId == browserId -> {
                    ExternalLinkProxyActivity.launch(this, "https://discord.com$currentPath")
                    true
                }
                item.itemId >= 100 -> {
                    val ch = pinned.getOrNull(item.itemId - 100)
                    if (ch != null) {
                        switchToChannelPath(ch.path, ch.name, null)
                    }
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun togglePrivacyBlurMode() {
        val current = AppPrefs.getEnabledPluginsMap()["PrivacyBlurMode"] == true &&
            AppPrefs.getPluginSettingsObject().optBoolean("privacyBlurActive", true)
        val next = !current
        AppPrefs.setPluginEnabled("PrivacyBlurMode", next)
        AppPrefs.updatePluginSettings { it.put("privacyBlurActive", next) }
        webEngine?.applyCoreBootConfigNow()
        Toast.makeText(
            themedContext,
            if (next) R.string.msg_privacy_blur_on else R.string.msg_privacy_blur_off,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleReadOnlyLock() {
        val current = AppPrefs.getEnabledPluginsMap()["ReadOnlyLock"] == true &&
            AppPrefs.getPluginSettingsObject().optBoolean("readOnlyLockActive", true)
        val next = !current
        AppPrefs.setPluginEnabled("ReadOnlyLock", next)
        AppPrefs.updatePluginSettings { it.put("readOnlyLockActive", next) }
        webEngine?.applyCoreBootConfigNow()
        Toast.makeText(
            themedContext,
            if (next) R.string.msg_readonly_on else R.string.msg_readonly_off,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showQuickSwitcherDialog() {
        if (AppPrefs.getEnabledPluginsMap()["NativeQuickSwitcher"] == false) return
        val engine = webEngine ?: return
        engine.queryCachedChannels { rawJson ->
            val entries = linkedMapOf<String, String>()
            PinnedChannelStore.getAll().forEach { entries[it.path] = "[Ghim] ${it.name}" }
            recentChannels.forEach { if (!entries.containsKey(it.path)) entries[it.path] = it.title }
            try {
                val arr = org.json.JSONArray(rawJson)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val p = o.optString("path", "")
                    val t = o.optString("title", "DM")
                    if (p.startsWith("/channels") && !entries.containsKey(p)) entries[p] = t
                }
            } catch (_: Exception) {
            }
            val list = entries.entries.toList()
            val items = list.map { it.value }.toTypedArray()
            if (items.isEmpty()) return@queryCachedChannels
            try {
                val dialog = android.app.AlertDialog.Builder(themedContext)
                    .setTitle(R.string.menu_quick_switch)
                    .setItems(items) { _, idx ->
                        val chosen = list.getOrNull(idx) ?: return@setItems
                        switchToChannelPath(chosen.key, chosen.value.removePrefix("[Ghim] ").trim(), null)
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .create()
                dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                dialog.show()
            } catch (_: Exception) {
            }
        }
    }

    private fun exportChannelChat(format: String) {
        val engine = webEngine ?: return
        engine.exportCurrentChannel(format) { rawJson ->
            try {
                val obj = org.json.JSONObject(rawJson)
                val content = obj.optString("content", "")
                if (content.isBlank()) {
                    Toast.makeText(themedContext, R.string.msg_export_empty, Toast.LENGTH_SHORT).show()
                    return@exportCurrentChannel
                }
                val ext = if (format == "md") "md" else "txt"
                val safeTitle = obj.optString("title", "chat").replace(Regex("[^A-Za-z0-9_-]"), "_").take(36).ifBlank { "chat" }
                val exportDir = java.io.File(cacheDir, "exports").apply { if (!exists()) mkdirs() }
                val outFile = java.io.File(exportDir, "${safeTitle}_${System.currentTimeMillis()}.$ext")
                outFile.writeText(content, Charsets.UTF_8)
                val fpUri = androidx.core.content.FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    outFile
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = if (ext == "md") "text/markdown" else "text/plain"
                    putExtra(Intent.EXTRA_STREAM, fpUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                collapsePanel()
                startActivity(Intent.createChooser(share, getString(R.string.menu_export_txt)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                Toast.makeText(themedContext, R.string.msg_export_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkClipboardImageSuggestion() {
        if (AppPrefs.getEnabledPluginsMap()["ClipboardImageBridge"] == false) {
            clipboardSuggestBanner?.visibility = View.GONE
            return
        }
        val meta = com.cordbubble.app.core.patcher.CoreBridgeHelper.readClipboardImageMeta(this)
        if (meta != null && meta.first.toString() != lastPromptedClipUri) {
            pendingClipImageUri = meta.first
            lastPromptedClipUri = meta.first.toString()
            clipboardSuggestBanner?.visibility = View.VISIBLE
        } else if (meta == null) {
            pendingClipImageUri = null
            clipboardSuggestBanner?.visibility = View.GONE
        }
    }

    private fun pastePendingClipboardImage() {
        val uri = pendingClipImageUri ?: return
        clipboardSuggestBanner?.visibility = View.GONE
        pendingClipImageUri = null
        com.cordbubble.app.core.patcher.CoreBridgeHelper.encodeClipboardImageBase64(this, uri) { b64, mime ->
            if (b64.isNullOrBlank()) {
                Toast.makeText(themedContext, R.string.msg_clip_paste_fail, Toast.LENGTH_SHORT).show()
                return@encodeClipboardImageBase64
            }
            webEngine?.pasteClipboardImage(b64, mime, "clip_${System.currentTimeMillis()}.jpg") { ok ->
                Toast.makeText(
                    themedContext,
                    if (ok) R.string.msg_clip_paste_ok else R.string.msg_clip_paste_fail,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun triggerMarkCurrentChannelRead() {
        webEngine?.markCurrentChannelRead { ok ->
            Toast.makeText(
                themedContext,
                if (ok) R.string.msg_mark_read_done else R.string.msg_mark_read_unavailable,
                Toast.LENGTH_SHORT
            ).show()
            if (ok) {
                unreadCount = 0
                hasUnreadDot = false
                renderUnreadBadge(AppPrefs.styleConfig)
                landscapeRail?.setDotVisible("chat", false)
            }
        }
    }

    private fun updateHeaderIconsState() {
        val tokens = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent().resolveTokens(this)
        val pinned = PinnedChannelStore.isPinned(currentPath)
        val pinIcon = if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_outline
        val pinTint = ColorStateList.valueOf(if (pinned) tokens.accent else tokens.textSecondary)
        btnPanelPin?.setImageResource(pinIcon)
        btnPanelPin?.imageTintList = pinTint
        val focusOnly = AppPrefs.discordUiConfig.focusChatOnly
        btnPanelSidebar?.imageTintList = ColorStateList.valueOf(
            if (focusOnly) tokens.accent else tokens.textSecondary
        )
    }

    private fun applyPanelOpaqueBackground() {
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(this)
        val arch = state.archetype
        val radiusPx = OemCompatibilityHelper.dpToPx(this, arch.cardRadiusDp).toFloat()
        val chipRadPx = OemCompatibilityHelper.dpToPx(this, arch.chipRadiusDp).toFloat()
        val stroke1 = OemCompatibilityHelper.dpToPx(this, 1)
        val strokePx = if (arch.showBorders) OemCompatibilityHelper.dpToPx(this, maxOf(1, arch.borderWidthDp)) else 0
        panelCard?.elevation = 0f
        panelCard?.alpha = 1f
        panelCard?.background = GradientDrawable().apply {
            setColor(tokens.canvas)
            cornerRadius = radiusPx
            if (strokePx > 0) setStroke(strokePx, tokens.border)
        }
        panelHeader?.setBackgroundColor(tokens.surface)
        panelHeaderDivider?.setBackgroundColor(tokens.border)
        tvPanelTitle?.setTextColor(tokens.textPrimary)

        val secondaryTint = ColorStateList.valueOf(tokens.textSecondary)
        val primaryTint = ColorStateList.valueOf(tokens.textPrimary)
        btnPanelMarkRead?.imageTintList = secondaryTint
        btnPanelPinnedList?.imageTintList = secondaryTint
        btnPanelReload?.imageTintList = secondaryTint
        btnPanelCustomize?.imageTintList = secondaryTint
        btnPanelHideKeyboard?.imageTintList = primaryTint
        btnPanelMinimize?.imageTintList = primaryTint
        updateHeaderIconsState()

        panelProgress?.indeterminateTintList = ColorStateList.valueOf(tokens.accent)
        panelProgress?.progressBackgroundTintList = ColorStateList.valueOf(tokens.border)

        val accentChipBg = ColorStateList.valueOf(tokens.accent)
        val idleChipBg = ColorStateList.valueOf(tokens.surfaceElevated)
        btnPanelRamChip?.background = GradientDrawable().apply {
            setColor(tokens.surfaceElevated)
            cornerRadius = chipRadPx
            setStroke(stroke1, tokens.border)
        }
        tvRamChipText?.setTextColor(tokens.textPrimary)
        ramDetailCard?.background = GradientDrawable().apply {
            setColor(tokens.surface)
            if (arch.showBorders) {
                setStroke(stroke1, tokens.border)
            }
        }
        tvRamDetailApp?.setTextColor(tokens.textPrimary)
        tvRamDetailSub?.setTextColor(tokens.textSecondary)
        tvRamDetailJs?.setTextColor(tokens.textSecondary)
        tvRamDetailDevice?.setTextColor(tokens.textSecondary)
        btnRamDetailFlush?.backgroundTintList = accentChipBg
        btnRamDetailFlush?.setTextColor(tokens.accentInk)
        btnRamDetailClose?.backgroundTintList = idleChipBg
        btnRamDetailClose?.setTextColor(tokens.textPrimary)

        sessionWarningBanner?.background = GradientDrawable().apply {
            setColor(tokens.surfaceElevated)
            setStroke(stroke1, tokens.danger)
        }
        tvSessionWarningText?.setTextColor(tokens.textPrimary)
        btnBannerRelogin?.backgroundTintList = accentChipBg
        btnBannerRelogin?.setTextColor(tokens.accentInk)

        clipboardSuggestBanner?.background = GradientDrawable().apply {
            setColor(tokens.surfaceElevated)
            setStroke(stroke1, tokens.border)
        }
        tvClipSuggestText?.setTextColor(tokens.textPrimary)
        btnClipPasteNow?.backgroundTintList = accentChipBg
        btnClipPasteNow?.setTextColor(tokens.accentInk)
        btnClipDismiss?.imageTintList = secondaryTint

        landscapeSideColumn?.setBackgroundColor(tokens.surface)
        landscapeDrawerPane?.setBackgroundColor(tokens.surface)
        tvLandDrawerHeader?.setTextColor(tokens.textMuted)
        btnLandSwapSide?.backgroundTintList = idleChipBg
        btnLandSwapSide?.setTextColor(tokens.textPrimary)
        btnLandOpenCustomize?.backgroundTintList = accentChipBg
        btnLandOpenCustomize?.setTextColor(tokens.accentInk)
        landscapeFloatingActions?.background = GradientDrawable().apply {
            setColor(
                android.graphics.Color.argb(
                    242,
                    android.graphics.Color.red(tokens.surface),
                    android.graphics.Color.green(tokens.surface),
                    android.graphics.Color.blue(tokens.surface)
                )
            )
            cornerRadius = chipRadPx
            setStroke(stroke1, tokens.border)
        }
        btnLandShowSide?.imageTintList = primaryTint
        btnLandCloseFloat?.imageTintList = primaryTint

        landscapeRail?.applyTheme(tokens, arch)
        dismissTarget?.applyTheme(tokens)
        channelTabScroll?.setBackgroundColor(tokens.surface)
        webViewHostWrap?.setBackgroundColor(tokens.canvas)
        webViewContainer?.setBackgroundColor(tokens.canvas)
        webEngine?.webView?.setBackgroundColor(tokens.canvas)
    }

    private fun applyPanelScrimDim(style: BubbleStyleConfig) {
        if (!::panelParams.isInitialized) return
        val pct = style.panelAlphaPercent.coerceIn(0, 100)
        if (pct > 0 && !isAwaitingFilePicker) {
            panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
            panelParams.dimAmount = (pct / 100f) * 0.75f
        } else {
            panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            panelParams.dimAmount = 0f
        }
    }

    override fun onStyleChanged() {
        mainHandler.post {
            if (!isDestroyed) applyStyleHotReload()
        }
    }

    private fun applyStyleHotReload() {
        val style = AppPrefs.styleConfig
        bubbleContainer?.applyStyle(style)

        val newSize = computeBubbleWindowPx(style)
        if (bubbleView != null) {
            bubbleParams.width = newSize
            bubbleParams.height = newSize
            safeUpdateWindowView(bubbleView, bubbleParams, isBubbleAttached)
        }

        if (!isPanelExpanded) {
            physicsController?.updateStyle(style)
        }
        renderUnreadBadge(style)
        ivMiniAppBadge?.visibility = if (AppPrefs.showMiniAppBadge) View.VISIBLE else View.GONE
        updateHeaderIconsState()
        refreshLandscapeQuickSettingChips()
        applyPanelOpaqueBackground()
        applyPanelScrimDim(style)

        renderChannelTabs()
        updatePanelGeometry()
        btnPanelRamChip?.visibility = if (AppPrefs.showRamChipOnPanel) View.VISIBLE else View.GONE
        if (!AppPrefs.showRamChipOnPanel) {
            ramDetailCard?.visibility = View.GONE
            mainHandler.removeCallbacks(ramTickRunnable)
        } else if (isPanelExpanded) {
            mainHandler.removeCallbacks(ramTickRunnable)
            mainHandler.post(ramTickRunnable)
        }
        webEngine?.applyCurrentConfigToWebView()
    }

    private fun updatePanelRamHudNow() {
        val engine = webEngine
        if (engine != null && ramDetailCard?.visibility == View.VISIBLE) {
            engine.queryJsHeapMb { jsMb ->
                if (!isDestroyed && isPanelExpanded) renderRamSnapshotToPanel(jsMb)
            }
        } else {
            renderRamSnapshotToPanel(-1)
        }
    }

    private fun renderRamSnapshotToPanel(jsHeapMb: Int) {
        val snap = com.cordbubble.app.core.perf.RamMonitor.sample(this, jsHeapMb)
        tvRamChipText?.text = "${snap.totalPssMb} MB"
        val dotColor = when (snap.level) {
            com.cordbubble.app.core.perf.RamLevel.RED -> android.graphics.Color.parseColor("#E31B1B")
            com.cordbubble.app.core.perf.RamLevel.YELLOW -> android.graphics.Color.parseColor("#F59E0B")
            com.cordbubble.app.core.perf.RamLevel.GREEN -> android.graphics.Color.parseColor("#22C55E")
        }
        ramChipDot?.backgroundTintList = ColorStateList.valueOf(dotColor)

        if (ramDetailCard?.visibility == View.VISIBLE) {
            tvRamDetailApp?.text = getString(R.string.ram_detail_app, snap.totalPssMb)
            tvRamDetailSub?.text = getString(R.string.ram_detail_split, snap.dalvikPssMb, snap.nativeGraphicsPssMb)
            if (snap.jsHeapMb >= 0) {
                tvRamDetailJs?.visibility = View.VISIBLE
                tvRamDetailJs?.text = getString(R.string.ram_detail_js, snap.jsHeapMb)
            } else {
                tvRamDetailJs?.visibility = View.GONE
            }
            val devLine = getString(R.string.ram_detail_device, snap.usedDeviceGb, snap.totalDeviceGb, snap.availDeviceMb)
            tvRamDetailDevice?.text = if (snap.lowMemory) {
                "$devLine\n${getString(R.string.ram_detail_low_warn)}"
            } else {
                devLine
            }
        }
    }

    private fun updatePanelGeometry() {
        val pView = panelView ?: return
        val style = AppPrefs.styleConfig
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(this)
        val isLandscape = bounds.totalWidth > bounds.totalHeight

        // Toggle Portrait vs Roblox-style Landscape layout cleanly (ZERO overlap!)
        if (isLandscape) {
            panelHeader?.visibility = View.GONE
            channelTabScroll?.visibility = View.GONE
            val pureChat = AppPrefs.landscapePureChatOnly
            landscapeSideColumn?.visibility = if (pureChat) View.GONE else View.VISIBLE
            landscapeFloatingActions?.visibility = if (pureChat) View.VISIBLE else View.GONE
            updateLandscapeColumnOrder()
        } else {
            panelHeader?.visibility = View.VISIBLE
            channelTabScroll?.visibility = if (AppPrefs.tabBarMode == TabBarMode.HIDDEN) View.GONE else View.VISIBLE
            landscapeSideColumn?.visibility = View.GONE
            landscapeFloatingActions?.visibility = View.GONE
        }

        // Window height already excludes activeBottomInset (NO double-subtraction!)
        val activeBottomInset = maxOf(currentImeBottomPx, currentSystemBarBottomPx)
        val basePad = OemCompatibilityHelper.dpToPx(this, if (isLandscape) 4 else 6)
        pView.setPadding(basePad, basePad, basePad, basePad)

        val availableH = (bounds.totalHeight - bounds.safeTop - activeBottomInset).coerceAtLeast(
            OemCompatibilityHelper.dpToPx(this, 200)
        )

        if (isLandscape) {
            val pureChat = AppPrefs.landscapePureChatOnly
            val railW = if (landscapeRail?.isRailExpanded() == true) 176 else 60
            val drawerW = if (isLandscapeDrawerOpen && landscapeRail?.isRailExpanded() != true) 132 else 0
            val desiredW = if (pureChat) {
                // Pure 1-box chat: 48%–60% safe width anchored cleanly to one side
                val landWidthPct = (style.panelWidthPercent * 0.62f).toInt().coerceIn(48, 60)
                (bounds.usableWidth * landWidthPct / 100f).toInt().coerceAtLeast(
                    OemCompatibilityHelper.dpToPx(this, 280)
                )
            } else {
                // Split Roblox-style + Collapsible Rail: comfortable side area + chat box
                maxOf(
                    (bounds.usableWidth * 78 / 100f).toInt(),
                    OemCompatibilityHelper.dpToPx(this, railW + drawerW + 240)
                )
            }
            val desiredH = if (currentImeBottomPx > 0) {
                (availableH - OemCompatibilityHelper.dpToPx(this, 6)).coerceAtLeast(
                    OemCompatibilityHelper.dpToPx(this, 180)
                )
            } else {
                (availableH * 0.94f).toInt().coerceAtLeast(OemCompatibilityHelper.dpToPx(this, 200))
            }

            panelParams.width = desiredW.coerceAtMost(bounds.usableWidth)
            panelParams.height = desiredH.coerceAtMost(availableH)
            val anchorRight = AppPrefs.landscapeSidebarOnRight || (!AppPrefs.landscapeSidebarOnRight && AppPrefs.bubblePosXRatio >= 0.5f && pureChat)
            panelParams.gravity = Gravity.TOP or (if (anchorRight) Gravity.END else Gravity.START)
            panelParams.x = if (anchorRight) bounds.totalWidth - bounds.safeRight else bounds.safeLeft
            panelParams.y = bounds.safeTop + OemCompatibilityHelper.dpToPx(this, 2)
        } else {
            val desiredW = (bounds.usableWidth * style.panelWidthPercent / 100f).toInt().coerceAtLeast(
                OemCompatibilityHelper.dpToPx(this, 260)
            )
            val desiredH = if (currentImeBottomPx > 0) {
                (availableH - OemCompatibilityHelper.dpToPx(this, 8)).coerceAtLeast(
                    OemCompatibilityHelper.dpToPx(this, 220)
                )
            } else {
                (availableH * style.panelHeightPercent / 100f).toInt().coerceAtLeast(
                    OemCompatibilityHelper.dpToPx(this, 280)
                )
            }

            panelParams.width = desiredW.coerceAtMost(bounds.usableWidth)
            panelParams.height = desiredH.coerceAtMost(availableH)
            panelParams.x = 0
            panelParams.gravity = if (currentImeBottomPx > 0) {
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            } else {
                Gravity.CENTER
            }
            panelParams.y = if (currentImeBottomPx > 0) {
                bounds.safeTop + OemCompatibilityHelper.dpToPx(this, 4)
            } else {
                0
            }
        }

        applyPanelScrimDim(style)
        safeUpdateWindowView(pView, panelParams, isPanelAttached)
    }

    private fun expandPanel() {
        dismissMessagePreview(reTuckBubble = false)
        val pView = panelView ?: return
        pView.animate().cancel()
        if (isPanelExpanded) {
            pView.alpha = 1f
            pView.scaleX = 1f
            pView.scaleY = 1f
            pView.visibility = View.VISIBLE
            updatePanelGeometry()
            return
        }
        isPanelExpanded = true

        updatePanelGeometry()

        if (!isPanelAttached && !pView.isAttachedToWindow) {
            if (safeAddWindowView(pView, panelParams)) {
                isPanelAttached = true
            } else {
                isPanelExpanded = false
                return
            }
        }
        pView.visibility = View.VISIBLE
        pView.alpha = 0f
        pView.scaleX = 0.96f
        pView.scaleY = 0.96f
        pView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).start()

        bubbleView?.visibility = View.GONE
        webEngine?.setBubbleCollapsed(false)
        webEngine?.setPanelVisible(true)
        unreadCount = 0
        hasUnreadDot = false
        renderUnreadBadge(AppPrefs.styleConfig)
        updateHeaderIconsState()
        checkClipboardImageSuggestion()
        btnPanelRamChip?.visibility = if (AppPrefs.showRamChipOnPanel) View.VISIBLE else View.GONE
        mainHandler.removeCallbacks(ramTickRunnable)
        if (AppPrefs.showRamChipOnPanel) {
            mainHandler.post(ramTickRunnable)
        }
    }

    private fun collapsePanel() {
        mainHandler.removeCallbacks(ramTickRunnable)
        ramDetailCard?.visibility = View.GONE
        activePinnedPopup?.dismiss()
        activePinnedPopup = null
        val pView = panelView ?: return
        pView.animate().cancel()
        if (!isPanelExpanded) return
        isPanelExpanded = false
        currentImeBottomPx = 0
        isWebInputFocused = false
        btnPanelHideKeyboard?.visibility = View.GONE

        webEngine?.setBubbleCollapsed(true)
        webEngine?.setPanelVisible(false)
        pView.visibility = View.GONE
        safeRemoveWindowView(pView, isPanelAttached)
        isPanelAttached = false

        bubbleView?.visibility = View.VISIBLE
        physicsController?.onPanelCollapsed()
    }

    private fun showDismissTarget() {
        val dView = dismissView ?: return
        isDismissTargetVisible = true
        dView.animate().cancel()
        if (!isDismissAttached && !dView.isAttachedToWindow) {
            if (safeAddWindowView(dView, dismissParams)) {
                isDismissAttached = true
            } else {
                isDismissTargetVisible = false
                return
            }
        }
        dismissTarget?.setHot(false)
        dView.alpha = 0f
        dView.translationY = 40f
        dView.animate().alpha(1f).translationY(0f).setDuration(140L).start()
    }

    private fun hideDismissTarget() {
        val dView = dismissView ?: return
        isDismissTargetVisible = false
        dView.animate().cancel()
        if (!isDismissAttached && !dView.isAttachedToWindow) return
        dView.animate()
            .alpha(0f)
            .translationY(40f)
            .setDuration(120L)
            .withEndAction {
                if (!isDismissTargetVisible && !isDestroyed) {
                    safeRemoveWindowView(dView, isDismissAttached)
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

    private fun switchToChannelPath(path: String, title: String, notifId: String?) {
        currentPath = path
        val idx = recentChannels.indexOfFirst { it.path == path }
        if (idx >= 0) {
            recentChannels[idx] = recentChannels[idx].copy(unreadCount = 0, hasUnreadDot = false)
        }
        if (!notifId.isNullOrBlank()) {
            webEngine?.triggerNotificationClick(notifId)
        } else {
            webEngine?.navigateToChannelPath(path)
        }
        tvPanelTitle?.text = PinnedChannelStore.cleanTitle(title)
        updateHeaderIconsState()
        renderChannelTabs()
        if (isPanelExpanded) {
            updatePanelGeometry()
        }
    }

    private fun renderChannelTabs() {
        val scroll = channelTabScroll ?: return
        val container = channelTabContainer ?: return
        val mode = AppPrefs.tabBarMode

        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(this)
        val accent = tokens.accent
        val activeText = tokens.accentInk
        val idleText = tokens.textPrimary
        val idleMuted = tokens.textSecondary
        val idleTint = tokens.surfaceElevated
        val pinnedList = PinnedChannelStore.getAll()
        val pinnedPaths = pinnedList.map { it.path }.toSet()

        // Always keep landscape vertical channel column & rail dot up-to-date
        renderLandscapeChannelList(pinnedList, pinnedPaths, accent)
        val anyChannelUnread = hasUnreadDot || unreadCount > 0 || recentChannels.any { it.hasUnreadDot || it.unreadCount > 0 }
        landscapeRail?.setDotVisible("chat", anyChannelUnread)

        if (mode == TabBarMode.HIDDEN) {
            scroll.visibility = View.GONE
            return
        }
        val bounds = OemCompatibilityHelper.getSafeScreenBounds(this)
        if (bounds.totalWidth > bounds.totalHeight) {
            scroll.visibility = View.GONE
        } else {
            scroll.visibility = View.VISIBLE
        }
        container.removeAllViews()

        // 1. Pinned channels first
        for (ch in pinnedList) {
            val tabView = inflater.inflate(R.layout.item_channel_tab, container, false)
            val ivPin = tabView.findViewById<ImageView>(R.id.ivTabPin)
            val dot = tabView.findViewById<View>(R.id.tabDot)
            val title = tabView.findViewById<TextView>(R.id.tvTabTitle)
            val btnClose = tabView.findViewById<ImageButton>(R.id.btnCloseTab)

            val isActive = (ch.path == currentPath)
            ivPin.visibility = View.VISIBLE
            ivPin.imageTintList = ColorStateList.valueOf(if (isActive) activeText else idleMuted)
            btnClose.visibility = View.GONE
            val dynamicMatch = recentChannels.firstOrNull { it.path == ch.path }
            dot.visibility = if (dynamicMatch?.hasUnreadDot == true || (dynamicMatch?.unreadCount ?: 0) > 0) {
                View.VISIBLE
            } else {
                View.GONE
            }
            title.text = PinnedChannelStore.cleanTitle(ch.name)
            title.setTextColor(if (isActive) activeText else idleText)
            tabView.backgroundTintList = ColorStateList.valueOf(if (isActive) accent else idleTint)

            tabView.setOnClickListener {
                switchToChannelPath(ch.path, ch.name, dynamicMatch?.lastNotificationId)
            }
            tabView.setOnLongClickListener {
                PinnedChannelStore.removeById(ch.id)
                updateHeaderIconsState()
                renderChannelTabs()
                Toast.makeText(
                    themedContext,
                    getString(R.string.msg_channel_unpinned, ch.name),
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
            container.addView(tabView)
        }

        // 2. Dynamic tabs (if mode == ALL)
        if (mode == TabBarMode.ALL) {
            for (ch in recentChannels) {
                if (ch.path in pinnedPaths) continue
                val tabView = inflater.inflate(R.layout.item_channel_tab, container, false)
                val ivPin = tabView.findViewById<ImageView>(R.id.ivTabPin)
                val dot = tabView.findViewById<View>(R.id.tabDot)
                val title = tabView.findViewById<TextView>(R.id.tvTabTitle)
                val btnClose = tabView.findViewById<ImageButton>(R.id.btnCloseTab)

                val isActive = (ch.path == currentPath)
                ivPin.visibility = View.GONE
                btnClose.visibility = View.VISIBLE
                btnClose.imageTintList = ColorStateList.valueOf(if (isActive) activeText else idleMuted)
                dot.visibility = if (ch.hasUnreadDot || ch.unreadCount > 0) View.VISIBLE else View.GONE
                title.text = PinnedChannelStore.cleanTitle(ch.title)
                title.setTextColor(if (isActive) activeText else idleText)
                tabView.backgroundTintList = ColorStateList.valueOf(if (isActive) accent else idleTint)

                tabView.setOnClickListener {
                    switchToChannelPath(ch.path, ch.title, ch.lastNotificationId)
                }
                btnClose.setOnClickListener {
                    recentChannels.removeAll { it.path == ch.path }
                    renderChannelTabs()
                }
                container.addView(tabView)
            }
        }
    }

    private fun renderLandscapeChannelList(
        pinnedList: List<com.cordbubble.app.core.prefs.PinnedChannel>,
        pinnedPaths: Set<String>,
        accent: Int
    ) {
        val landContainer = landscapeChannelContainer ?: return
        landContainer.removeAllViews()
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(this)
        val activeText = tokens.accentInk
        val idleText = tokens.textPrimary
        val idleMuted = tokens.textSecondary
        val idleTint = tokens.surfaceElevated

        for (ch in pinnedList) {
            val row = inflater.inflate(R.layout.item_landscape_channel, landContainer, false)
            val ivPin = row.findViewById<ImageView>(R.id.ivLandPin)
            val dot = row.findViewById<View>(R.id.landDot)
            val title = row.findViewById<TextView>(R.id.tvLandTitle)
            val btnClose = row.findViewById<ImageButton>(R.id.btnLandCloseTab)

            val isActive = (ch.path == currentPath)
            ivPin.visibility = View.VISIBLE
            ivPin.imageTintList = ColorStateList.valueOf(if (isActive) activeText else idleMuted)
            btnClose.visibility = View.GONE
            val dynamicMatch = recentChannels.firstOrNull { it.path == ch.path }
            dot.visibility = if (dynamicMatch?.hasUnreadDot == true || (dynamicMatch?.unreadCount ?: 0) > 0) View.VISIBLE else View.GONE
            title.text = PinnedChannelStore.cleanTitle(ch.name)
            title.setTextColor(if (isActive) activeText else idleText)
            row.backgroundTintList = ColorStateList.valueOf(if (isActive) accent else idleTint)

            row.setOnClickListener {
                switchToChannelPath(ch.path, ch.name, dynamicMatch?.lastNotificationId)
            }
            landContainer.addView(row)
        }

        for (ch in recentChannels) {
            if (ch.path in pinnedPaths) continue
            val row = inflater.inflate(R.layout.item_landscape_channel, landContainer, false)
            val ivPin = row.findViewById<ImageView>(R.id.ivLandPin)
            val dot = row.findViewById<View>(R.id.landDot)
            val title = row.findViewById<TextView>(R.id.tvLandTitle)
            val btnClose = row.findViewById<ImageButton>(R.id.btnLandCloseTab)

            val isActive = (ch.path == currentPath)
            ivPin.visibility = View.GONE
            btnClose.visibility = View.VISIBLE
            btnClose.imageTintList = ColorStateList.valueOf(if (isActive) activeText else idleMuted)
            dot.visibility = if (ch.hasUnreadDot || ch.unreadCount > 0) View.VISIBLE else View.GONE
            title.text = PinnedChannelStore.cleanTitle(ch.title)
            title.setTextColor(if (isActive) activeText else idleText)
            row.backgroundTintList = ColorStateList.valueOf(if (isActive) accent else idleTint)

            row.setOnClickListener {
                switchToChannelPath(ch.path, ch.title, ch.lastNotificationId)
            }
            btnClose.setOnClickListener {
                recentChannels.removeAll { it.path == ch.path }
                renderChannelTabs()
            }
            landContainer.addView(row)
        }
    }

    private fun upsertRecentChannel(path: String, title: String, channelId: String, notifId: String? = null, markUnread: Boolean = false) {
        if (!path.startsWith("/channels")) return
        val existingIdx = recentChannels.indexOfFirst { it.path == path }
        val cleanTitle = PinnedChannelStore.cleanTitle(title)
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
        val anyUnread = hasDot || count > 0 || recentChannels.any { it.hasUnreadDot || it.unreadCount > 0 }
        landscapeRail?.setDotVisible("chat", anyUnread)
    }

    override fun onRouteChanged(path: String, channelId: String, title: String, isAppReady: Boolean) {
        if (path.startsWith("/channels")) {
            currentPath = path
            tvPanelTitle?.text = PinnedChannelStore.cleanTitle(title)
            upsertRecentChannel(path, title, channelId)
            updateHeaderIconsState()
        }
    }

    override fun onNotificationReceived(notifId: String, title: String, body: String, path: String) {
        onIncomingMessageNotification(
            source = "legacy",
            messageId = "",
            notifId = notifId,
            authorName = title,
            content = body,
            path = path,
            isMention = false
        )
    }

    override fun onIncomingMessageNotification(
        source: String,
        messageId: String,
        notifId: String,
        authorName: String,
        content: String,
        path: String,
        isMention: Boolean,
        channelId: String,
        guildId: String,
        isDm: Boolean,
        isPinned: Boolean
    ) {
        // Hard Layer-2 Kotlin filter: drop all non-DM, non-pinned server messages when enabled!
        if (AppPrefs.notifyOnlyDmAndPinned && source != "test") {
            val isUnverifiedWebNotif = (source == "web_notification" && channelId.isBlank())
            val resolvedChannelId = if (isUnverifiedWebNotif) {
                ""
            } else {
                channelId.ifBlank {
                    Regex("^/channels/(?:@me|\\d+)/(\\d+)").find(path)?.groupValues?.getOrNull(1).orEmpty()
                }
            }
            val resolvedGuildId = if (isUnverifiedWebNotif) {
                // Never infer DM ("@me") from a stale location.pathname on web_notification!
                if (isDm) "@me" else "server"
            } else {
                guildId.ifBlank {
                    when {
                        path.startsWith("/channels/@me") -> "@me"
                        path.startsWith("/channels/") -> path.removePrefix("/channels/").substringBefore("/")
                        else -> if (isDm) "@me" else "server"
                    }
                }
            }
            val safePath = if (isUnverifiedWebNotif) "" else path
            val allowed = PinnedChannelStore.isDmOrPinned(
                channelId = resolvedChannelId.ifBlank { null },
                guildId = resolvedGuildId,
                path = safePath,
                isDmFlag = isDm || isPinned
            )
            if (!allowed) return
        }

        val cleanSender = PinnedChannelStore.cleanTitle(authorName)
        if (!com.cordbubble.app.core.notify.FloatCordNotifier.shouldAccept(messageId, cleanSender, content)) {
            if (notifId.isNotBlank()) activePreviewNotifId = notifId
            return
        }
        lastNotifDedupSig = "$cleanSender|${content.trim()}"
        lastNotifDedupTimeMs = System.currentTimeMillis()

        if (!isPanelExpanded && !isAwaitingFilePicker) {
            unreadCount = (unreadCount + 1).coerceAtLeast(1)
            hasUnreadDot = true
            renderUnreadBadge(AppPrefs.styleConfig)
            landscapeRail?.setDotVisible("chat", true)
            showOrUpdateMessagePreview(notifId, cleanSender, content, path)
            // Layer 4: real Android IMPORTANCE_HIGH heads-up notification matching test alert pipeline
            com.cordbubble.app.core.notify.FloatCordNotifier.postMessageNotification(
                context = this,
                notifId = notifId,
                sender = cleanSender,
                body = content,
                channelPath = path,
                isMention = isMention
            )
            if (isMention && AppPrefs.styleConfig.hapticFeedback) {
                onHapticRequested("mention")
            }
        }
        if (path.startsWith("/channels")) {
            upsertRecentChannel(path, cleanSender, "", notifId = notifId, markUnread = !isPanelExpanded)
        }
    }

    override fun onHapticRequested(kind: String) {
        if (!AppPrefs.styleConfig.hapticFeedback) return
        if (AppPrefs.getEnabledPluginsMap()["HapticBridge"] == false) return
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val durationMs = if (kind == "mention") 36L else 14L
            val amp = if (kind == "mention") 160 else 90
            vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, amp))
        } catch (_: Exception) {
        }
    }

    override fun onSafeModeAutoTriggered(reason: String) {
        val msg = if (reason == "rollback_reverted") R.string.msg_rollback_reverted else R.string.msg_safe_mode_auto
        Toast.makeText(themedContext, msg, Toast.LENGTH_LONG).show()
        applyStyleHotReload()
    }

    private fun hideKeyboardCleanly() {
        lastKeyboardHideMs = System.currentTimeMillis()
        isWebInputFocused = false
        val wv = webEngine?.webView
        wv?.evaluateJavascript(
            "try{document.activeElement&&document.activeElement.blur&&document.activeElement.blur();window.getSelection&&window.getSelection().removeAllRanges&&window.getSelection().removeAllRanges();}catch(_e){}",
            null
        )
        wv?.clearFocus()
        panelView?.clearFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val token = wv?.windowToken ?: panelView?.windowToken
        if (token != null) {
            imm?.hideSoftInputFromWindow(token, 0)
        }
        btnPanelHideKeyboard?.visibility = View.GONE
    }

    override fun onHideKeyboardRequested() {
        if (isPanelExpanded && !isAwaitingFilePicker) {
            hideKeyboardCleanly()
        }
    }

    override fun onInputFocusChanged(focused: Boolean) {
        isWebInputFocused = focused
        btnPanelHideKeyboard?.visibility = if (currentImeBottomPx > 0 || focused) View.VISIBLE else View.GONE
    }

    override fun onElementSelectorPicked(selector: String) {
        Toast.makeText(themedContext, getString(R.string.msg_inspector_copied, selector), Toast.LENGTH_LONG).show()
    }

    override fun onSessionExpiredHint(show: Boolean) {
        sessionWarningBanner?.visibility = if (show) View.VISIBLE else View.GONE
    }

    override fun onPageLoading(isLoading: Boolean) {
        panelProgress?.visibility = if (isLoading) View.VISIBLE else View.GONE
    }

    override fun onRenderProcessRecovered() {
        Toast.makeText(themedContext, R.string.overlay_render_recovered, Toast.LENGTH_SHORT).show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        activePinnedPopup?.dismiss()
        activePinnedPopup = null
        dismissMessagePreview(reTuckBubble = false)
        physicsController?.onConfigurationRotated()
        val isLand = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        webEngine?.setOrientationLandscape(isLand)
        webEngine?.applyCoreBootConfigNow()
        renderChannelTabs()
        if (isPanelExpanded && !isAwaitingFilePicker) {
            panelView?.let { ViewCompat.requestApplyInsets(it) }
            updatePanelGeometry()
        }
    }

    override fun onDestroy() {
        isDestroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        activePinnedPopup?.dismiss()
        activePinnedPopup = null
        WebViewSessionHelper.flushSessionNow()
        CordBubbleApp.instance.unregisterStyleListener(this)
        if (CordBubbleApp.instance.activeFilePickerListener === this) {
            CordBubbleApp.instance.activeFilePickerListener = null
        }
        CordBubbleApp.instance.activeDiagnosticsProvider = null
        CordBubbleApp.instance.activeInspectorTrigger = null
        CordBubbleApp.instance.activeVerifyProvider = null
        if (isAwaitingFilePicker) {
            FilePickerProxyActivity.cancelPendingCallback()
            isAwaitingFilePicker = false
        }
        CordBubbleApp.instance.isOverlayServiceRunning = false

        previewFlyoutView?.animate()?.cancel()
        bubbleView?.animate()?.cancel()
        dismissView?.animate()?.cancel()
        panelView?.animate()?.cancel()

        previewFlyoutView?.setOnTouchListener(null)
        bubbleView?.setOnTouchListener(null)
        panelView?.let { pView ->
            pView.onBackPressedListener = null
            pView.onOutsideTouchListener = null
            ViewCompat.setOnApplyWindowInsetsListener(pView, null)
        }

        physicsController?.destroy()
        physicsController = null

        bubbleContainer?.release()
        bubbleContainer = null

        webEngine?.destroy()
        webEngine = null

        safeRemoveWindowView(previewFlyoutView, isPreviewAttached)
        isPreviewAttached = false
        safeRemoveWindowView(bubbleView, isBubbleAttached)
        isBubbleAttached = false
        safeRemoveWindowView(dismissView, isDismissAttached)
        isDismissAttached = false
        safeRemoveWindowView(panelView, isPanelAttached)
        isPanelAttached = false

        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }

        super.onDestroy()
    }

    private fun safeAddWindowView(view: View, params: WindowManager.LayoutParams): Boolean {
        if (view.isAttachedToWindow) return true
        return try {
            windowManager.addView(view, params)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun safeUpdateWindowView(view: View?, params: WindowManager.LayoutParams, trackedAttached: Boolean) {
        if (view == null || (!trackedAttached && !view.isAttachedToWindow)) return
        try {
            if (view.isAttachedToWindow) {
                windowManager.updateViewLayout(view, params)
            }
        } catch (_: Exception) {
        }
    }

    private fun safeRemoveWindowView(view: View?, trackedAttached: Boolean) {
        if (view != null && (trackedAttached || view.isAttachedToWindow)) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun computeBubbleWindowPx(style: BubbleStyleConfig): Int {
        return OemCompatibilityHelper.dpToPx(this, style.sizeDp + 8)
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.cordbubble.app.action.START"
        const val ACTION_STOP = "com.cordbubble.app.action.STOP"
        const val ACTION_TOGGLE_PANEL = "com.cordbubble.app.action.TOGGLE_PANEL"
        const val ACTION_RELOAD_STYLE = "com.cordbubble.app.action.RELOAD_STYLE"
        const val ACTION_RELOAD_WEB = "com.cordbubble.app.action.RELOAD_WEB"
        const val ACTION_CLEAR_CACHE = "com.cordbubble.app.action.CLEAR_CACHE"
        const val ACTION_HIBERNATE_RAM = "com.cordbubble.app.action.HIBERNATE_RAM"
        const val ACTION_OPEN_CHANNEL = "com.cordbubble.app.action.OPEN_CHANNEL"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_CHANNEL_PATH = "extra_channel_path"
        private const val MAX_RECENT_CHANNELS = 8

        fun start(context: Context) {
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_START)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, BubbleOverlayService::class.java))
            } catch (_: Exception) {
            }
        }

        fun reloadStyle(context: Context) {
            if (!CordBubbleApp.instance.isOverlayServiceRunning) return
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_RELOAD_STYLE)
            try {
                context.startService(intent)
            } catch (_: Exception) {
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

        fun flushRam(context: Context) {
            if (!CordBubbleApp.instance.isOverlayServiceRunning) return
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_HIBERNATE_RAM)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun clearTempCache(context: Context) {
            if (!CordBubbleApp.instance.isOverlayServiceRunning) return
            val intent = Intent(context, BubbleOverlayService::class.java).setAction(ACTION_CLEAR_CACHE)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
