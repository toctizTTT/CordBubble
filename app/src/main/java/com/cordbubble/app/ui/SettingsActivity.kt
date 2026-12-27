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

        binding.btnFlushRam.setOnClickListener {
            BubbleOverlayService.flushRam(this)
            Toast.makeText(this, R.string.msg_ram_flushed, Toast.LENGTH_SHORT).show()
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
        CordBubbleApp.instance.unregisterStyleListener(this)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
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
