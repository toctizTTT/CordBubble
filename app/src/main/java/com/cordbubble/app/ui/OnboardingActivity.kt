package com.cordbubble.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.databinding.ActivityOnboardingBinding
import com.cordbubble.app.databinding.ItemPermissionCheckBinding
import com.cordbubble.app.service.BubbleOverlayService
import com.cordbubble.app.web.DiscordWebEngine

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding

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
            topView = binding.scrollRoot,
            bottomView = binding.scrollRoot
        )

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
        binding.cardSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUiState()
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
            iconRes = R.drawable.ic_layers,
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
            iconRes = R.drawable.ic_bell,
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
            iconRes = R.drawable.ic_battery,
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
            iconRes = R.drawable.ic_autostart,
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
        iconRes: Int,
        title: String,
        desc: String,
        granted: Boolean,
        optional: Boolean,
        actionText: String,
        showGuideNeutral: Boolean = false,
        onClick: () -> Unit
    ) {
        item.ivPermIcon.setImageResource(iconRes)
        item.tvPermTitle.text = title
        item.tvPermDesc.text = desc

        when {
            granted -> {
                item.tvPermStatus.text = getString(R.string.perm_status_done)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.brand_success))
                item.ivPermIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.brand_success)
                )
            }
            showGuideNeutral || optional -> {
                item.tvPermStatus.text = getString(R.string.perm_status_optional)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.brand_warning))
                item.ivPermIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.brand_primary)
                )
            }
            else -> {
                item.tvPermStatus.text = getString(R.string.perm_status_missing)
                item.tvPermStatus.setTextColor(ContextCompat.getColor(this, R.color.brand_danger))
                item.ivPermIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.brand_danger)
                )
            }
        }

        item.btnPermAction.text = if (granted) getString(R.string.perm_status_done) else actionText
        item.btnPermAction.isEnabled = !granted
        item.btnPermAction.setOnClickListener { onClick() }
    }
}
