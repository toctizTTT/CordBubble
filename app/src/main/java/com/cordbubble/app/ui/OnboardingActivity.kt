package com.cordbubble.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.core.theme.LauncherThemeApplier
import com.cordbubble.app.core.update.AppUpdateManager
import com.cordbubble.app.databinding.ActivityOnboardingBinding
import com.cordbubble.app.databinding.ItemPermissionCheckBinding
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.cordbubble.app.service.BubbleOverlayService
import com.cordbubble.app.web.DiscordWebEngine
import java.io.File

class OnboardingActivity : AppCompatActivity(), CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivityOnboardingBinding
    private var availableUpdate: AppUpdateManager.UpdateInfo? = null
    private var pendingInstallApk: File? = null

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshUiState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.onboardingRoot,
            bottomView = binding.onboardingRoot
        )

        setupRail()
        CordBubbleApp.instance.registerStyleListener(this)
        LauncherThemeApplier.apply(this, binding.root)

        val oem = OemCompatibilityHelper.detectOem()
        binding.tvSubtitle.text = getString(R.string.onboarding_subtitle, oem.displayName)
        binding.tvDeviceInfo.text = getString(
            R.string.info_device_format,
            "${Build.MANUFACTURER} ${Build.MODEL}",
            Build.VERSION.RELEASE.orEmpty(),
            Build.VERSION.SDK_INT,
            DiscordWebEngine.getWebViewVersionLabel(this)
        )

        binding.btnToggleBubble.setOnClickListener { onToggleBubbleClicked() }
        binding.btnLoginDiscord.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        binding.cardCustomize.setOnClickListener {
            startActivity(Intent(this, BubbleCustomizeActivity::class.java))
        }
        binding.cardPinned.setOnClickListener {
            startActivity(Intent(this, PinnedChannelsActivity::class.java))
        }
        binding.cardPlugins.setOnClickListener {
            startActivity(Intent(this, PluginManagerActivity::class.java))
        }
        binding.cardSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        setupUpdateBanner()
        AppUpdateManager.checkForUpdates(this, force = false) { result ->
            if (!isFinishing && !isDestroyed && result is AppUpdateManager.CheckResult.UpdateAvailable) {
                showUpdateBanner(result.info)
            }
        }
    }

    override fun onStyleChanged() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                LauncherThemeApplier.apply(this, binding.root)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        LauncherThemeApplier.apply(this, binding.root)
        binding.onboardingRail.setSelected("home")
        refreshUiState()
        val cached = AppUpdateManager.getCachedUpdate()
        if (cached != null) {
            showUpdateBanner(cached)
        } else if (!AppUpdateManager.isDownloadActive()) {
            binding.updateBanner.root.visibility = View.GONE
        }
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

    private fun setupRail() {
        binding.onboardingRail.setDestinations(
            destinations = listOf(
                SwissCollapsibleRail.Destination("home", getString(R.string.rail_home), R.drawable.ic_home_swiss),
                SwissCollapsibleRail.Destination("pinned", getString(R.string.rail_pinned), R.drawable.ic_pin_outline),
                SwissCollapsibleRail.Destination("plugins", getString(R.string.rail_plugins), R.drawable.ic_grid_plugins),
                SwissCollapsibleRail.Destination("customize", getString(R.string.rail_customize), R.drawable.ic_palette),
                SwissCollapsibleRail.Destination("settings", getString(R.string.rail_settings), R.drawable.ic_settings)
            ),
            initialSelectedId = "home"
        ) { id ->
            when (id) {
                "home" -> Unit
                "pinned" -> startActivity(Intent(this, PinnedChannelsActivity::class.java))
                "plugins" -> startActivity(Intent(this, PluginManagerActivity::class.java))
                "customize" -> startActivity(Intent(this, BubbleCustomizeActivity::class.java))
                "settings" -> startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    private fun setupUpdateBanner() {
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
                if (!AppUpdateManager.installApk(this, apkFile)) {
                    // Waiting for user to grant install permission if needed
                }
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

    private fun onToggleBubbleClicked() {
        if (!OemCompatibilityHelper.hasOverlayPermission(this)) {
            Toast.makeText(this, R.string.msg_overlay_required, Toast.LENGTH_SHORT).show()
            OemCompatibilityHelper.openOverlayPermissionSettings(this)
            return
        }

        if (CordBubbleApp.instance.isOverlayServiceRunning) {
            BubbleOverlayService.stop(this)
            binding.btnToggleBubble.text = getString(R.string.btn_start_bubble)
        } else {
            BubbleOverlayService.start(this)
            binding.btnToggleBubble.text = getString(R.string.btn_stop_bubble)
            moveTaskToBack(true)
        }
    }

    private fun refreshUiState() {
        binding.ivHeroBubble.applyStyle(AppPrefs.styleConfig)
        val running = CordBubbleApp.instance.isOverlayServiceRunning
        binding.btnToggleBubble.text = getString(
            if (running) R.string.btn_stop_bubble else R.string.btn_start_bubble
        )

        val hasOverlay = OemCompatibilityHelper.hasOverlayPermission(this)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val hasBattery = OemCompatibilityHelper.isIgnoringBatteryOptimizations(this)
        val oem = OemCompatibilityHelper.detectOem()

        bindPermissionItem(
            item = binding.itemPermOverlay,
            title = getString(R.string.perm_overlay_title),
            desc = getString(R.string.perm_overlay_desc),
            granted = hasOverlay,
            optional = false,
            actionText = getString(R.string.btn_grant)
        ) {
            OemCompatibilityHelper.openOverlayPermissionSettings(this)
        }

        bindPermissionItem(
            item = binding.itemPermNotif,
            title = getString(R.string.perm_notif_title),
            desc = getString(R.string.perm_notif_desc),
            granted = hasNotif,
            optional = false,
            actionText = getString(R.string.btn_grant)
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        bindPermissionItem(
            item = binding.itemPermBattery,
            title = getString(R.string.perm_battery_title),
            desc = getString(R.string.perm_battery_desc),
            granted = hasBattery,
            optional = true,
            actionText = getString(R.string.btn_grant)
        ) {
            OemCompatibilityHelper.openBatteryOptimizationSettings(this)
        }

        bindPermissionItem(
            item = binding.itemPermOem,
            title = getString(R.string.perm_oem_title, oem.displayName),
            desc = getString(R.string.perm_oem_desc),
            granted = false,
            optional = true,
            actionText = getString(R.string.btn_open_guide),
            showGuideNeutral = true
        ) {
            OemCompatibilityHelper.openOemBackgroundSettings(this)
        }
    }

    private fun bindPermissionItem(
        item: ItemPermissionCheckBinding,
        title: String,
        desc: String,
        granted: Boolean,
        optional: Boolean,
        actionText: String,
        showGuideNeutral: Boolean = false,
        onClick: () -> Unit
    ) {
        item.tvPermTitle.text = title
        item.tvPermDesc.text = desc

        when {
            granted -> {
                item.tvPermStatus.text = getString(R.string.perm_status_done)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.brand_success))
            }
            showGuideNeutral || optional -> {
                item.tvPermStatus.text = getString(R.string.perm_status_optional)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
            else -> {
                item.tvPermStatus.text = getString(R.string.perm_status_missing)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.swiss_red))
            }
        }

        item.btnPermAction.text = if (granted) getString(R.string.perm_status_done) else actionText
        item.btnPermAction.isEnabled = !granted
        item.btnPermAction.setOnClickListener { onClick() }
    }

    override fun onDestroy() {
        CordBubbleApp.instance.unregisterStyleListener(this)
        binding.ivHeroBubble.release()
        super.onDestroy()
    }
}
