package com.cordbubble.app.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.BuildConfig
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.RamMode
import com.cordbubble.app.config.TabBarMode
import com.cordbubble.app.core.update.AppUpdateManager
import com.cordbubble.app.databinding.ActivitySettingsBinding
import com.cordbubble.app.service.BubbleOverlayService
import com.cordbubble.app.web.WebViewSessionHelper
import java.io.File

class SettingsActivity : AppCompatActivity(), CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivitySettingsBinding
    private var availableUpdate: AppUpdateManager.UpdateInfo? = null
    private var pendingInstallApk: File? = null
    private var lastVerifiedJsHeapMb: Int = -1
    private val ramHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val ramTickRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            renderLiveRamCard()
            ramHandler.postDelayed(this, 2_500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.topBar,
            bottomView = binding.scrollBody
        )

        binding.btnBack.setOnClickListener { finish() }
        CordBubbleApp.instance.registerStyleListener(this)
        com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
        binding.tvVersionFooter.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)
        binding.tvCurrentVersion.text = getString(
            R.string.update_current_version,
            BuildConfig.VERSION_NAME,
            BuildConfig.BUILD_COMMIT
        )
        setupUpdateControls()

        if (AppPrefs.isDesktopMode) {
            binding.rbDisplayDesktop.isChecked = true
        } else {
            binding.rbDisplayMobile.isChecked = true
        }
        binding.rgDisplayMode.setOnCheckedChangeListener { _, checkedId ->
            val wantDesktop = (checkedId == R.id.rbDisplayDesktop)
            if (AppPrefs.isDesktopMode != wantDesktop) {
                AppPrefs.isDesktopMode = wantDesktop
                BubbleOverlayService.reloadWeb(this)
                Toast.makeText(this, R.string.msg_reloaded, Toast.LENGTH_SHORT).show()
            }
        }

        when (AppPrefs.ramMode) {
            RamMode.ACTIVE -> binding.rbRamActive.isChecked = true
            RamMode.STANDBY -> binding.rbRamStandby.isChecked = true
            RamMode.HIBERNATED -> binding.rbRamHibernated.isChecked = true
        }
        binding.rgRamMode.setOnCheckedChangeListener { _, checkedId ->
            val nextMode = when (checkedId) {
                R.id.rbRamActive -> RamMode.ACTIVE
                R.id.rbRamHibernated -> RamMode.HIBERNATED
                else -> RamMode.STANDBY
            }
            AppPrefs.ramMode = nextMode
            AppPrefs.hibernateMinutes = if (nextMode == RamMode.HIBERNATED) 5 else 0
            CordBubbleApp.instance.notifyStyleChanged()
        }

        binding.switchAutoHibernateCritical.isChecked = AppPrefs.autoHibernateOnLowMemory
        binding.switchAutoHibernateCritical.setOnCheckedChangeListener { _, checked ->
            AppPrefs.autoHibernateOnLowMemory = checked
        }

        binding.switchShowRamChip.isChecked = AppPrefs.showRamChipOnPanel
        binding.switchShowRamChip.setOnCheckedChangeListener { _, checked ->
            AppPrefs.showRamChipOnPanel = checked
            CordBubbleApp.instance.notifyStyleChanged()
        }

        binding.btnFlushRam.setOnClickListener {
            BubbleOverlayService.flushRam(this)
            Toast.makeText(this, R.string.msg_ram_flushed, Toast.LENGTH_SHORT).show()
            ramHandler.postDelayed({ if (!isFinishing && !isDestroyed) renderLiveRamCard() }, 500L)
        }

        binding.btnSettingsVerifyWebView.setOnClickListener {
            showWebViewVerifyDialog()
        }

        when (AppPrefs.tabBarMode) {
            TabBarMode.ALL -> binding.rbTabAll.isChecked = true
            TabBarMode.PINNED_ONLY -> binding.rbTabPinned.isChecked = true
            TabBarMode.HIDDEN -> binding.rbTabHidden.isChecked = true
        }
        binding.rgTabBarMode.setOnCheckedChangeListener { _, checkedId ->
            AppPrefs.tabBarMode = when (checkedId) {
                R.id.rbTabPinned -> TabBarMode.PINNED_ONLY
                R.id.rbTabHidden -> TabBarMode.HIDDEN
                else -> TabBarMode.ALL
            }
            CordBubbleApp.instance.notifyStyleChanged()
        }

        binding.btnManagePinned.setOnClickListener {
            startActivity(Intent(this, PinnedChannelsActivity::class.java))
        }
        binding.btnManagePlugins.setOnClickListener {
            startActivity(Intent(this, PluginManagerActivity::class.java))
        }

        // Message Preview Flyout (Zalo style)
        binding.switchMsgPreview.isChecked = AppPrefs.isMessagePreviewEnabled
        binding.switchMsgPreview.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isMessagePreviewEnabled = checked
        }
        when (AppPrefs.messagePreviewDurationMs) {
            2500L -> binding.rbDur2500.isChecked = true
            6000L -> binding.rbDur6000.isChecked = true
            else -> binding.rbDur4000.isChecked = true
        }
        binding.rgPreviewDuration.setOnCheckedChangeListener { _, checkedId ->
            AppPrefs.messagePreviewDurationMs = when (checkedId) {
                R.id.rbDur2500 -> 2500L
                R.id.rbDur6000 -> 6000L
                else -> 4000L
            }
        }
        if (AppPrefs.messagePreviewMaxLines == 2) {
            binding.rbLines2.isChecked = true
        } else {
            binding.rbLines3.isChecked = true
        }
        binding.rgPreviewLines.setOnCheckedChangeListener { _, checkedId ->
            AppPrefs.messagePreviewMaxLines = if (checkedId == R.id.rbLines2) 2 else 3
        }
        binding.switchHidePreviewLandscape.isChecked = AppPrefs.hidePreviewInLandscape
        binding.switchHidePreviewLandscape.setOnCheckedChangeListener { _, checked ->
            AppPrefs.hidePreviewInLandscape = checked
        }
        binding.switchShowMiniBadge.isChecked = AppPrefs.showMiniAppBadge
        binding.switchShowMiniBadge.setOnCheckedChangeListener { _, checked ->
            AppPrefs.showMiniAppBadge = checked
            CordBubbleApp.instance.notifyStyleChanged()
        }

        binding.switchCompactCss.isChecked = AppPrefs.isCompactCssEnabled
        binding.switchSafeMode.isChecked = AppPrefs.isSafeModeEnabled
        binding.switchNotifyOnlyDmPinned.isChecked = AppPrefs.notifyOnlyDmAndPinned
        binding.switchNotifyOnlyDmPinned.setOnCheckedChangeListener { _, checked ->
            AppPrefs.notifyOnlyDmAndPinned = checked
            CordBubbleApp.instance.notifyStyleChanged()
        }
        binding.switchDndBadge.isChecked = AppPrefs.isDndTitleBadgeEnabled

        binding.switchCompactCss.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isCompactCssEnabled = checked
            CordBubbleApp.instance.notifyStyleChanged()
        }
        binding.switchSafeMode.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isSafeModeEnabled = checked
            CordBubbleApp.instance.notifyStyleChanged()
        }
        binding.switchDndBadge.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isDndTitleBadgeEnabled = checked
        }

        binding.btnOpenOverlaySettings.setOnClickListener {
            OemCompatibilityHelper.openOverlayPermissionSettings(this)
        }
        binding.btnOpenOemSettings.setOnClickListener {
            OemCompatibilityHelper.openOemBackgroundSettings(this)
        }
        binding.btnReloadWeb.setOnClickListener {
            BubbleOverlayService.reloadWeb(this)
            Toast.makeText(this, R.string.msg_reloaded, Toast.LENGTH_SHORT).show()
        }
        binding.btnRelogin.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        binding.btnClearCache.setOnClickListener {
            // ONLY clears temp HTTP cache files — NEVER touches cookies or WebStorage/localStorage!
            BubbleOverlayService.clearTempCache(this)
            Toast.makeText(this, R.string.msg_cache_cleared, Toast.LENGTH_SHORT).show()
        }
        binding.btnLogoutDiscord.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_logout_title)
                .setMessage(R.string.dialog_logout_desc)
                .setPositiveButton(R.string.btn_logout_discord) { _, _ ->
                    WebViewSessionHelper.logoutAndClearSession()
                    BubbleOverlayService.reloadWeb(this)
                    Toast.makeText(this, R.string.msg_logged_out, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.btn_cancel, null)
                .show()
        }

        // If opened from update notification, prompt download immediately
        if (intent.getBooleanExtra(AppUpdateManager.EXTRA_AUTO_PROMPT_UPDATE, false)) {
            val cached = AppUpdateManager.getCachedUpdate()
            if (cached != null) {
                showUpdateBanner(cached)
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.update_banner_title, cached.versionName))
                    .setMessage(getString(R.string.update_banner_desc))
                    .setPositiveButton(R.string.btn_download_update) { _, _ ->
                        startUpdateDownload(cached)
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show()
            } else {
                triggerManualUpdateCheck()
            }
        }
    }

    override fun onStyleChanged() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
            }
        }
    }

    override fun onDestroy() {
        ramHandler.removeCallbacksAndMessages(null)
        CordBubbleApp.instance.unregisterStyleListener(this)
        super.onDestroy()
    }

    override fun onPause() {
        ramHandler.removeCallbacks(ramTickRunnable)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        ramHandler.removeCallbacks(ramTickRunnable)
        ramHandler.post(ramTickRunnable)
        val waitingApk = pendingInstallApk
        if (waitingApk != null && waitingApk.exists() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.canRequestPackageInstalls()
        ) {
            pendingInstallApk = null
            if (!AppUpdateManager.installApk(this, waitingApk)) {
                Toast.makeText(this, R.string.update_err_install, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun renderLiveRamCard() {
        val snap = com.cordbubble.app.core.perf.RamMonitor.sample(this, lastVerifiedJsHeapMb)
        binding.tvSettingsRamApp.text = getString(R.string.ram_detail_app, snap.totalPssMb)
        binding.tvSettingsRamSplit.text = getString(R.string.ram_detail_split, snap.dalvikPssMb, snap.nativeGraphicsPssMb)
        if (snap.jsHeapMb >= 0) {
            binding.tvSettingsRamJs.visibility = View.VISIBLE
            binding.tvSettingsRamJs.text = getString(R.string.ram_detail_js, snap.jsHeapMb)
        } else {
            binding.tvSettingsRamJs.visibility = View.GONE
        }
        val devStr = getString(R.string.ram_detail_device, snap.usedDeviceGb, snap.totalDeviceGb, snap.availDeviceMb)
        binding.tvSettingsRamDevice.text = if (snap.lowMemory) {
            "$devStr · ${getString(R.string.ram_detail_low_warn)}"
        } else {
            devStr
        }
        binding.ramDeviceProgress.progress = snap.usedDevicePercent
        val tint = when (snap.level) {
            com.cordbubble.app.core.perf.RamLevel.RED -> android.graphics.Color.parseColor("#E31B1B")
            com.cordbubble.app.core.perf.RamLevel.YELLOW -> android.graphics.Color.parseColor("#F59E0B")
            com.cordbubble.app.core.perf.RamLevel.GREEN -> android.graphics.Color.parseColor("#22C55E")
        }
        binding.ramDeviceProgress.progressTintList = android.content.res.ColorStateList.valueOf(tint)
    }

    private fun showWebViewVerifyDialog() {
        if (!CordBubbleApp.instance.isOverlayServiceRunning) {
            AlertDialog.Builder(this)
                .setTitle(R.string.verify_dialog_title)
                .setMessage(R.string.diag_not_running)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        CordBubbleApp.instance.requestCoreDiagnostics { diagRaw ->
            CordBubbleApp.instance.requestWebViewVerify { raw ->
                if (isFinishing || isDestroyed) return@requestWebViewVerify
                val msg = try {
                    val dObj = try { if (diagRaw.isNotBlank()) org.json.JSONObject(diagRaw) else org.json.JSONObject() } catch (_: Exception) { org.json.JSONObject() }
                    val obj = org.json.JSONObject(raw)
                    val err = obj.optString("error", "")
                    if (err.isNotBlank()) {
                        err
                    } else {
                        val heap = obj.optInt("jsHeapMb", -1)
                        if (heap >= 0) {
                            lastVerifiedJsHeapMb = heap
                            renderLiveRamCard()
                        }
                        val layers = mutableListOf<String>()
                        if (dObj.optBoolean("notifPolyfillReady")) layers.add("Notification Polyfill")
                        if (dObj.optBoolean("fluxReady")) layers.add("FluxDispatcher")
                        if (dObj.optBoolean("domObserverReady")) layers.add("Theo dõi DOM")
                        val layersText = if (layers.isEmpty()) "Chưa sẵn sàng" else layers.joinToString(" / ")
                        val brEvents = dObj.optInt("bridgeEventsReceived", CordBubbleApp.instance.bridgeEventsReceived)
                        val lastSrc = dObj.optString("lastNotifSource", CordBubbleApp.instance.lastNotifSource)
                        val lastTs = dObj.optLong("lastNotifTimeMs", CordBubbleApp.instance.lastNotifTimeMs)
                        val lastNotifLine = if (lastTs > 0L) {
                            val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(lastTs))
                            "$fmt (${lastSrc.ifBlank { "unknown" }})"
                        } else "Chưa nhận tin nào"

                        buildString {
                            appendLine("Trạng thái bắt tin: $layersText")
                            appendLine("Sự kiện cầu nối đã nhận: $brEvents")
                            appendLine("Tin thật gần nhất: $lastNotifLine")
                            appendLine()
                            appendLine("Ảnh nền: ${if (obj.optBoolean("wallEnabled")) "Bật" else "Tắt"} (${obj.optString("wallFetchStatus", "none")}, ${obj.optInt("wallBytes", 0)} byte)")
                            appendLine("Bị lớp con che nền: ${if (obj.optBoolean("blockedWallByChild")) "CÓ (LỖI)" else "Không"}")
                            appendLine("Họa tiết: ${obj.optString("pattern", "NONE")}")
                            appendLine("Biến --background-base-lower: ${obj.optString("bgBaseLowerVar", "-")}")
                            appendLine("Biến --background-primary: ${obj.optString("bgPrimaryVar", "-")}")
                            appendLine("Nền chat_: ${obj.optJSONObject("chat")?.optString("bgColor", "-") ?: "-"}")
                            appendLine("Nền messagesWrapper_: ${obj.optJSONObject("messagesWrapper")?.optString("bgColor", "-") ?: "-"}")
                            appendLine("Nền scroller_: ${obj.optJSONObject("scroller")?.optString("bgColor", "-") ?: "-"}")
                            if (heap >= 0) appendLine("JS Heap trang Discord: $heap MB")
                            append("Phông chữ tin nhắn: ${obj.optString("fontFamily", "-").take(40)}")
                        }
                    }
                } catch (_: Exception) {
                    raw.ifBlank { getString(R.string.diag_not_running) }
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.verify_dialog_title)
                    .setMessage(msg)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun setupUpdateControls() {
        val cached = AppUpdateManager.getCachedUpdate()
        if (cached != null) {
            showUpdateBanner(cached)
        }

        binding.updateBanner.btnUpdateAction.setOnClickListener {
            val info = availableUpdate ?: return@setOnClickListener
            val existing = AppUpdateManager.getExistingDownloadedApk(this, info)
            if (existing != null) {
                pendingInstallApk = existing
                AppUpdateManager.installApk(this, existing)
                return@setOnClickListener
            }
            startUpdateDownload(info)
        }
        binding.updateBanner.btnUpdateCancel.setOnClickListener {
            AppUpdateManager.cancelDownload()
        }

        binding.btnCheckUpdate.setOnClickListener {
            triggerManualUpdateCheck()
        }
    }

    private fun triggerManualUpdateCheck() {
        binding.btnCheckUpdate.isEnabled = false
        binding.tvUpdateCheckStatus.visibility = View.VISIBLE
        binding.tvUpdateCheckStatus.text = getString(R.string.update_checking)

        AppUpdateManager.checkForUpdates(this, force = true) { result ->
            if (isFinishing || isDestroyed) return@checkForUpdates
            binding.btnCheckUpdate.isEnabled = true
            when (result) {
                is AppUpdateManager.CheckResult.UpdateAvailable -> {
                    binding.tvUpdateCheckStatus.text = getString(R.string.update_banner_title, result.info.versionName)
                    showUpdateBanner(result.info)
                    binding.scrollBody.smoothScrollTo(0, 0)
                }
                is AppUpdateManager.CheckResult.UpToDate -> {
                    binding.updateBanner.root.visibility = View.GONE
                    binding.tvUpdateCheckStatus.text = getString(R.string.update_up_to_date)
                }
                is AppUpdateManager.CheckResult.Error -> {
                    binding.tvUpdateCheckStatus.text = result.message
                }
            }
        }
    }

    private fun showUpdateBanner(info: AppUpdateManager.UpdateInfo) {
        availableUpdate = info
        val banner = binding.updateBanner
        banner.root.visibility = View.VISIBLE
        banner.tvUpdateTitle.text = getString(R.string.update_banner_title, info.versionName)
        banner.tvUpdateDesc.text = if (info.sizeBytes > 0L) {
            val mb = info.sizeBytes / (1024.0 * 1024.0)
            "${getString(R.string.update_banner_desc)} (${getString(R.string.update_size_format, mb)})"
        } else {
            getString(R.string.update_banner_desc)
        }
        val readyFile = AppUpdateManager.getExistingDownloadedApk(this, info)
        banner.btnUpdateAction.text = getString(
            if (readyFile != null) R.string.btn_install_update_now else R.string.btn_download_update
        )
        if (!AppUpdateManager.isDownloadActive()) {
            banner.updateActionRow.visibility = View.VISIBLE
            banner.updateProgressRow.visibility = View.GONE
        }
    }

    private fun startUpdateDownload(info: AppUpdateManager.UpdateInfo) {
        val banner = binding.updateBanner
        banner.updateActionRow.visibility = View.GONE
        banner.updateProgressRow.visibility = View.VISIBLE
        banner.updateProgressBar.isIndeterminate = true
        banner.tvUpdateProgressText.text = getString(R.string.update_downloading_wait)

        AppUpdateManager.downloadApk(
            context = this,
            info = info,
            onProgress = { pct, _, _ ->
                if (isFinishing || isDestroyed) return@downloadApk
                if (pct >= 0) {
                    banner.updateProgressBar.isIndeterminate = false
                    banner.updateProgressBar.progress = pct
                    banner.tvUpdateProgressText.text = getString(R.string.update_downloading_percent, pct)
                }
            },
            onComplete = { apkFile ->
                if (isFinishing || isDestroyed) return@downloadApk
                banner.updateProgressRow.visibility = View.GONE
                banner.updateActionRow.visibility = View.VISIBLE
                banner.btnUpdateAction.text = getString(R.string.btn_install_update_now)
                pendingInstallApk = apkFile
                Toast.makeText(this, R.string.update_download_ready, Toast.LENGTH_SHORT).show()
                AppUpdateManager.installApk(this, apkFile)
            },
            onError = { msg ->
                if (isFinishing || isDestroyed) return@downloadApk
                banner.updateProgressRow.visibility = View.GONE
                banner.updateActionRow.visibility = View.VISIBLE
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            },
            onCancelled = {
                if (isFinishing || isDestroyed) return@downloadApk
                banner.updateProgressRow.visibility = View.GONE
                banner.updateActionRow.visibility = View.VISIBLE
                Toast.makeText(this, R.string.update_download_cancelled, Toast.LENGTH_SHORT).show()
            }
        )
    }
}
