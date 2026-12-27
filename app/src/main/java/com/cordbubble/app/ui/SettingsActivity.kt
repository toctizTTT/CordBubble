package com.cordbubble.app.ui

import android.content.Intent
import android.os.Bundle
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
import com.cordbubble.app.databinding.ActivitySettingsBinding
import com.cordbubble.app.service.BubbleOverlayService
import com.cordbubble.app.web.WebViewSessionHelper

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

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
        binding.tvVersionFooter.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)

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
    }
}
