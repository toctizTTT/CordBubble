package com.cordbubble.app.ui

import android.content.Intent
import android.os.Bundle
import android.webkit.WebStorage
import android.widget.Toast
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

        when (AppPrefs.ramMode) {
            RamMode.ACTIVE -> binding.rbRamActive.isChecked = true
            RamMode.STANDBY -> binding.rbRamStandby.isChecked = true
            RamMode.HIBERNATED -> binding.rbRamHibernated.isChecked = true
        }
        binding.rgRamMode.setOnCheckedChangeListener { _, checkedId ->
            AppPrefs.ramMode = when (checkedId) {
                R.id.rbRamActive -> RamMode.ACTIVE
                R.id.rbRamHibernated -> RamMode.HIBERNATED
                else -> RamMode.STANDBY
            }
            CordBubbleApp.instance.notifyStyleChanged()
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
            BubbleOverlayService.reloadStyle(this)
        }

        binding.btnManagePinned.setOnClickListener {
            startActivity(Intent(this, PinnedChannelsActivity::class.java))
        }

        binding.switchCompactCss.isChecked = AppPrefs.isCompactCssEnabled
        binding.switchSafeMode.isChecked = AppPrefs.isSafeModeEnabled
        binding.switchDndBadge.isChecked = AppPrefs.isDndTitleBadgeEnabled

        binding.switchCompactCss.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isCompactCssEnabled = checked
            CordBubbleApp.instance.notifyStyleChanged()
            BubbleOverlayService.reloadStyle(this)
        }
        binding.switchSafeMode.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isSafeModeEnabled = checked
            CordBubbleApp.instance.notifyStyleChanged()
            BubbleOverlayService.reloadStyle(this)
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
            try {
                WebStorage.getInstance().deleteAllData()
                BubbleOverlayService.reloadWeb(this)
            } catch (_: Exception) {
            }
            Toast.makeText(this, R.string.msg_cache_cleared, Toast.LENGTH_SHORT).show()
        }
    }
}
