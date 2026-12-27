package com.cordbubble.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleShape
import com.cordbubble.app.config.BubbleStyleConfig
import com.cordbubble.app.config.DiscordInnerTheme
import com.cordbubble.app.config.DiscordUiConfig
import com.cordbubble.app.config.MessageDensity
import com.cordbubble.app.databinding.ActivityBubbleCustomizeBinding
import com.google.android.material.slider.Slider

class BubbleCustomizeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBubbleCustomizeBinding
    private var currentConfig: BubbleStyleConfig = BubbleStyleConfig()
    private var currentUiConfig: DiscordUiConfig = DiscordUiConfig()
    private var isBindingControls = false
    private val commitHandler = Handler(Looper.getMainLooper())
    private var hasPendingCommit = false
    private val debouncedCommitRunnable = Runnable {
        if (hasPendingCommit) {
            commitAndHotReload(showToast = false)
        }
    }

    private val pickAvatarLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        handlePickedAvatar(uri)
    }

    private val fallbackImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        handlePickedAvatar(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBubbleCustomizeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.topBar,
            bottomView = binding.scrollBody
        )

        currentConfig = AppPrefs.styleConfig
        currentUiConfig = AppPrefs.discordUiConfig

        binding.btnBack.setOnClickListener { finish() }
        binding.btnResetAll.setOnClickListener {
            currentConfig = BubbleStyleConfig(customAvatarPath = currentConfig.customAvatarPath)
            currentUiConfig = DiscordUiConfig()
            syncControlsFromConfig()
            commitAndHotReload(showToast = true)
        }
        binding.btnApplyNow.setOnClickListener {
            commitAndHotReload(showToast = true)
        }

        setupPreviewDrag()
        setupPresets()
        setupShapeChips()
        setupColorSwatches()
        setupAvatarButtons()
        setupSlidersAndSwitches()
        setupDiscordUiControls()
        syncControlsFromConfig()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPreviewDrag() {
        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        val wrap = binding.previewBubbleWrap
        wrap.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80L).start()
                    downX = event.rawX
                    downY = event.rawY
                    startTx = v.translationX
                    startTy = v.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val stage = binding.previewStage
                    val maxX = ((stage.width - v.width) / 2f - 12f).coerceAtLeast(20f)
                    val maxY = ((stage.height - v.height) / 2f - 20f).coerceAtLeast(20f)
                    v.translationX = (startTx + (event.rawX - downX)).coerceIn(-maxX, maxX)
                    v.translationY = (startTy + (event.rawY - downY)).coerceIn(-maxY, maxY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationX(0f)
                        .translationY(0f)
                        .setDuration(240L)
                        .start()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupPresets() {
        binding.btnPresetClassic.setOnClickListener {
            currentConfig = BubbleStyleConfig.presetClassic(currentConfig.customAvatarPath)
            syncControlsFromConfig()
            commitAndHotReload(showToast = false)
        }
        binding.btnPresetNeon.setOnClickListener {
            currentConfig = BubbleStyleConfig.presetNeon(currentConfig.customAvatarPath)
            syncControlsFromConfig()
            commitAndHotReload(showToast = false)
        }
        binding.btnPresetMinimal.setOnClickListener {
            currentConfig = BubbleStyleConfig.presetMinimal(currentConfig.customAvatarPath)
            syncControlsFromConfig()
            commitAndHotReload(showToast = false)
        }
        binding.btnPresetGaming.setOnClickListener {
            currentConfig = BubbleStyleConfig.presetGaming(currentConfig.customAvatarPath)
            currentUiConfig = currentUiConfig.copy(
                innerTheme = DiscordInnerTheme.AMOLED_BLACK,
                gamingLiteCss = true,
                focusChatOnly = true
            )
            syncControlsFromConfig()
            commitAndHotReload(showToast = false)
        }
    }

    private fun setupShapeChips() {
        binding.chipGroupShape.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val shape = when (checkedIds.first()) {
                R.id.chipShapeSquircle -> BubbleShape.SQUIRCLE
                R.id.chipShapeRounded -> BubbleShape.ROUNDED
                R.id.chipShapeHexagon -> BubbleShape.HEXAGON
                else -> BubbleShape.CIRCLE
            }
            updateConfig { it.copy(shape = shape) }
        }
    }

    private fun setupColorSwatches() {
        val bindSwatch: (View, String, String, String) -> Unit = { view, startHex, endHex, fillHex ->
            view.setOnClickListener {
                updateConfig {
                    it.copy(
                        borderColorStart = Color.parseColor(startHex),
                        borderColorEnd = Color.parseColor(endHex),
                        bubbleFillColor = Color.parseColor(fillHex)
                    )
                }
            }
        }
        bindSwatch(binding.swatchSlate, "#FFFFFF", "#FFFFFF", "#141414")
        bindSwatch(binding.swatchRose, "#E31B1B", "#E31B1B", "#E31B1B")
        bindSwatch(binding.swatchDiscord, "#5865F2", "#5865F2", "#5865F2")
        bindSwatch(binding.swatchZalo, "#0068FF", "#0068FF", "#0068FF")
        bindSwatch(binding.swatchEmerald, "#10B981", "#10B981", "#0A0A0A")
        bindSwatch(binding.swatchNeon, "#71717A", "#71717A", "#18181B")
    }

    private fun setupAvatarButtons() {
        binding.btnPickAvatar.setOnClickListener {
            if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
                pickAvatarLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } else {
                fallbackImageLauncher.launch("image/*")
            }
        }
        binding.btnResetAvatar.setOnClickListener {
            AppPrefs.clearCustomAvatar()
            currentConfig = currentConfig.copy(customAvatarPath = null)
            renderPreview()
            commitAndHotReload(showToast = false)
        }
    }

    private fun handlePickedAvatar(uri: Uri?) {
        if (uri == null) return
        val savedPath = AppPrefs.saveCustomAvatarFromUri(this, uri)
        if (savedPath != null) {
            currentConfig = currentConfig.copy(customAvatarPath = savedPath)
            renderPreview()
            commitAndHotReload(showToast = false)
            Toast.makeText(this, R.string.msg_avatar_saved, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupSlidersAndSwitches() {
        val flushOnStop = object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                if (hasPendingCommit) commitAndHotReload(showToast = false)
            }
        }
        listOf(
            binding.sliderBubbleSize,
            binding.sliderBorderWidth,
            binding.sliderActiveAlpha,
            binding.sliderIdleAlpha,
            binding.sliderEdgeTuck,
            binding.sliderPanelWidth,
            binding.sliderPanelHeight,
            binding.sliderPanelAlpha,
            binding.sliderFontScale
        ).forEach { it.addOnSliderTouchListener(flushOnStop) }

        binding.sliderBubbleSize.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(sizeDp = value.toInt()) }
        }
        binding.sliderBorderWidth.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(borderWidthDp = value.toInt()) }
        }
        binding.sliderActiveAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(activeAlphaPercent = value.toInt()) }
        }
        binding.sliderIdleAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(idleAlphaPercent = value.toInt()) }
        }
        binding.switchAutoTuck.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(autoTuckOnCollapse = checked) }
        }
        binding.sliderEdgeTuck.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(edgeTuckPercent = value.toInt()) }
        }
        binding.chipGroupDimDelay.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val delay = when (checkedIds.first()) {
                R.id.chipDim500 -> 500L
                R.id.chipDim2000 -> 2000L
                R.id.chipDim4000 -> 4000L
                R.id.chipDimOff -> -1L
                else -> 800L
            }
            updateConfig { it.copy(idleDimDelayMs = delay) }
        }

        binding.sliderPanelWidth.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(panelWidthPercent = value.toInt()) }
        }
        binding.sliderPanelHeight.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(panelHeightPercent = value.toInt()) }
        }
        binding.sliderPanelAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig(debounce = true) { it.copy(panelAlphaPercent = value.toInt()) }
        }

        binding.switchSnapEdge.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(snapToEdge = checked) }
        }
        binding.switchAutoDim.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(autoDimWhenIdle = checked) }
        }
        binding.switchShadow.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(showShadow = checked) }
        }
        binding.switchBadge.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(showUnreadBadge = checked) }
        }
        binding.switchHaptic.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateConfig { it.copy(hapticFeedback = checked) }
        }
    }

    private fun setupDiscordUiControls() {
        binding.chipGroupInnerTheme.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val theme = when (checkedIds.first()) {
                R.id.chipThemeAmoled -> DiscordInnerTheme.AMOLED_BLACK
                R.id.chipThemeSoftDark -> DiscordInnerTheme.SOFT_DARK
                R.id.chipThemeMidnight -> DiscordInnerTheme.MIDNIGHT
                else -> DiscordInnerTheme.DEFAULT
            }
            updateUiConfig { it.copy(innerTheme = theme) }
        }
        binding.sliderFontScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateUiConfig(debounce = true) { it.copy(messageFontScalePercent = value.toInt()) }
        }
        binding.chipGroupDensity.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val density = when (checkedIds.first()) {
                R.id.chipDensityCompact -> MessageDensity.COMPACT
                R.id.chipDensityComfortable -> MessageDensity.COMFORTABLE
                else -> MessageDensity.BALANCED
            }
            updateUiConfig { it.copy(messageDensity = density) }
        }
        binding.switchFocusChatOnly.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(focusChatOnly = checked) }
        }
        binding.switchHideDiscordHeader.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(hideDiscordHeader = checked) }
        }
        binding.switchHideMsgAvatars.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(hideMessageAvatars = checked) }
        }
        binding.switchCompactMedia.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(compactMediaEmbeds = checked) }
        }
        binding.switchGamingLiteCss.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(gamingLiteCss = checked) }
        }
        binding.switchSyncInputAccent.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(syncInputAccent = checked) }
        }
        binding.switchPatcherEnabled.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) updateUiConfig { it.copy(patcherEnabled = checked) }
        }
        binding.switchTelemetryBlock.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) {
                AppPrefs.setPluginEnabled("NoClientTelemetry", checked)
                updateUiConfig { it.copy(telemetryBlockEnabled = checked) }
            }
        }
        binding.switchQuickScrollPlugin.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) {
                AppPrefs.setPluginEnabled("NativeMarkAsRead", checked)
                updateUiConfig { it.copy(quickScrollPluginEnabled = checked) }
            }
        }
        binding.btnViewDiagnostics.setOnClickListener {
            showCoreDiagnosticsDialog()
        }
        binding.btnOpenPluginManager.setOnClickListener {
            startActivity(Intent(this, PluginManagerActivity::class.java))
        }
    }

    private fun showCoreDiagnosticsDialog() {
        if (!CordBubbleApp.instance.isOverlayServiceRunning) {
            AlertDialog.Builder(this)
                .setTitle(R.string.diag_dialog_title)
                .setMessage(R.string.diag_not_running)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        CordBubbleApp.instance.requestCoreDiagnostics { rawJson ->
            if (isFinishing || isDestroyed) return@requestCoreDiagnostics
            val text = try {
                if (rawJson.isBlank()) {
                    getString(R.string.diag_not_running)
                } else {
                    val obj = JSONObject(rawJson)
                    val active = obj.optJSONArray("activePlugins")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Không có" }
                    val autoOff = obj.optJSONArray("autoDisabledPlugins")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Không có" }
                    val slots = obj.optJSONArray("mountedSlots")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Không có" }
                    buildString {
                        appendLine("Phiên bản cấu trúc: v${obj.optInt("schemaVersion", DiscordUiConfig.SCHEMA_VERSION)}")
                        appendLine("Chế độ an toàn: ${if (obj.optBoolean("safeMode")) "Đang bật" else "Tắt"}")
                        appendLine("Chế độ lõi: ${obj.optString("cspMode", "export-wrapper")}")
                        appendLine("Số chunk đã móc: ${obj.optInt("hookedChunks", 0)}")
                        appendLine("Số mô-đun ghi nhận: ${obj.optInt("seenModules", 0)}")
                        appendLine("Đã chặn đo lường (máy / trang): ${obj.optInt("nativeTelemetryBlocked", 0)} / ${obj.optInt("telemetryBlocked", 0)}")
                        appendLine("Tiện ích đang bật: $active")
                        appendLine("Tiện ích tự ngắt lỗi: $autoOff")
                        appendLine("Vị trí giao diện gắn thêm: $slots")
                        append("Tổng lỗi ghi nhận: ${obj.optInt("errorCount", 0)}")
                    }
                }
            } catch (_: Exception) {
                rawJson
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.diag_dialog_title)
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun updateConfig(debounce: Boolean = false, transform: (BubbleStyleConfig) -> BubbleStyleConfig) {
        currentConfig = transform(currentConfig).clamped()
        updateLabels()
        renderPreview()
        if (debounce) scheduleDebouncedCommit() else commitAndHotReload(showToast = false)
    }

    private fun updateUiConfig(debounce: Boolean = false, transform: (DiscordUiConfig) -> DiscordUiConfig) {
        currentUiConfig = transform(currentUiConfig).clamped()
        updateLabels()
        renderInnerChatPreview()
        if (debounce) scheduleDebouncedCommit() else commitAndHotReload(showToast = false)
    }

    private fun scheduleDebouncedCommit() {
        hasPendingCommit = true
        commitHandler.removeCallbacks(debouncedCommitRunnable)
        commitHandler.postDelayed(debouncedCommitRunnable, 180L)
    }

    private fun syncControlsFromConfig() {
        isBindingControls = true
        val c = currentConfig.clamped()
        val u = currentUiConfig.clamped()

        binding.chipGroupShape.check(
            when (c.shape) {
                BubbleShape.SQUIRCLE -> R.id.chipShapeSquircle
                BubbleShape.ROUNDED -> R.id.chipShapeRounded
                BubbleShape.HEXAGON -> R.id.chipShapeHexagon
                BubbleShape.CIRCLE -> R.id.chipShapeCircle
            }
        )

        // Snap stepped values defensively so Material Slider never throws IllegalStateException
        val safeSize = (44 + ((c.sizeDp - 44) / 2) * 2).coerceIn(44, 88)
        val safeTuck = ((c.edgeTuckPercent / 5) * 5).coerceIn(0, 60)
        val safeFont = (80 + ((u.messageFontScalePercent - 80) / 5) * 5).coerceIn(80, 130)

        binding.sliderBubbleSize.value = safeSize.toFloat()
        binding.sliderBorderWidth.value = c.borderWidthDp.coerceIn(0, 8).toFloat()
        binding.sliderActiveAlpha.value = c.activeAlphaPercent.coerceIn(45, 100).toFloat()
        binding.sliderIdleAlpha.value = c.idleAlphaPercent.coerceIn(20, 100).toFloat()
        binding.switchAutoTuck.isChecked = c.autoTuckOnCollapse
        binding.sliderEdgeTuck.value = safeTuck.toFloat()
        binding.chipGroupDimDelay.check(
            when (c.idleDimDelayMs) {
                500L -> R.id.chipDim500
                2000L -> R.id.chipDim2000
                4000L -> R.id.chipDim4000
                -1L -> R.id.chipDimOff
                else -> R.id.chipDim800
            }
        )

        binding.sliderPanelWidth.value = c.panelWidthPercent.coerceIn(72, 98).toFloat()
        binding.sliderPanelHeight.value = c.panelHeightPercent.coerceIn(42, 86).toFloat()
        binding.sliderPanelAlpha.value = c.panelAlphaPercent.coerceIn(0, 100).toFloat()

        binding.switchSnapEdge.isChecked = c.snapToEdge
        binding.switchAutoDim.isChecked = c.autoDimWhenIdle
        binding.switchShadow.isChecked = c.showShadow
        binding.switchBadge.isChecked = c.showUnreadBadge
        binding.switchHaptic.isChecked = c.hapticFeedback

        // Discord inner UI controls
        binding.chipGroupInnerTheme.check(
            when (u.innerTheme) {
                DiscordInnerTheme.AMOLED_BLACK -> R.id.chipThemeAmoled
                DiscordInnerTheme.SOFT_DARK -> R.id.chipThemeSoftDark
                DiscordInnerTheme.MIDNIGHT -> R.id.chipThemeMidnight
                DiscordInnerTheme.DEFAULT -> R.id.chipThemeDefault
            }
        )
        binding.sliderFontScale.value = safeFont.toFloat()
        binding.chipGroupDensity.check(
            when (u.messageDensity) {
                MessageDensity.COMPACT -> R.id.chipDensityCompact
                MessageDensity.COMFORTABLE -> R.id.chipDensityComfortable
                MessageDensity.BALANCED -> R.id.chipDensityBalanced
            }
        )
        binding.switchFocusChatOnly.isChecked = u.focusChatOnly
        binding.switchHideDiscordHeader.isChecked = u.hideDiscordHeader
        binding.switchHideMsgAvatars.isChecked = u.hideMessageAvatars
        binding.switchCompactMedia.isChecked = u.compactMediaEmbeds
        binding.switchGamingLiteCss.isChecked = u.gamingLiteCss
        binding.switchSyncInputAccent.isChecked = u.syncInputAccent
        val pluginStates = AppPrefs.getEnabledPluginsMap()
        binding.switchPatcherEnabled.isChecked = u.patcherEnabled
        binding.switchTelemetryBlock.isChecked = pluginStates["NoClientTelemetry"] ?: u.telemetryBlockEnabled
        binding.switchQuickScrollPlugin.isChecked = pluginStates["NativeMarkAsRead"] ?: u.quickScrollPluginEnabled

        isBindingControls = false
        updateLabels()
        renderPreview()
        renderInnerChatPreview()
    }

    private fun updateLabels() {
        val c = currentConfig
        val u = currentUiConfig
        binding.tvBubbleSize.text = getString(R.string.label_bubble_size, c.sizeDp)
        binding.tvBorderWidth.text = getString(R.string.label_border_width, c.borderWidthDp)
        binding.tvActiveAlpha.text = getString(R.string.label_bubble_alpha, c.activeAlphaPercent)
        binding.tvIdleAlpha.text = getString(R.string.label_idle_alpha, c.idleAlphaPercent)
        binding.tvEdgeTuck.text = getString(R.string.label_edge_tuck, c.edgeTuckPercent)
        binding.tvPanelWidth.text = getString(R.string.label_panel_width, c.panelWidthPercent)
        binding.tvPanelHeight.text = getString(R.string.label_panel_height, c.panelHeightPercent)
        binding.tvPanelAlpha.text = getString(R.string.label_panel_alpha, c.panelAlphaPercent)
        binding.tvFontScale.text = getString(R.string.label_font_scale, u.messageFontScalePercent)
    }

    private fun renderPreview() {
        val c = currentConfig
        val px = OemCompatibilityHelper.dpToPx(this, c.sizeDp + 8)
        val lp = binding.previewBubbleWrap.layoutParams
        lp.width = px
        lp.height = px
        binding.previewBubbleWrap.layoutParams = lp
        binding.previewBubbleWrap.alpha = c.activeAlphaPercent / 100f
        binding.previewBubble.applyStyle(c)
        binding.previewBadge.visibility = if (c.showUnreadBadge) View.VISIBLE else View.GONE
        renderInnerChatPreview()
    }

    private fun renderInnerChatPreview() {
        val u = currentUiConfig
        val bgHex = when (u.innerTheme) {
            DiscordInnerTheme.AMOLED_BLACK -> "#000000"
            DiscordInnerTheme.SOFT_DARK -> "#18191C"
            DiscordInnerTheme.MIDNIGHT -> "#0F172A"
            DiscordInnerTheme.DEFAULT -> "#313338"
        }
        val inputHex = when (u.innerTheme) {
            DiscordInnerTheme.AMOLED_BLACK -> "#111214"
            DiscordInnerTheme.SOFT_DARK -> "#23252A"
            DiscordInnerTheme.MIDNIGHT -> "#1E293B"
            DiscordInnerTheme.DEFAULT -> "#383A40"
        }
        val radius = OemCompatibilityHelper.dpToPx(this, 8).toFloat()
        binding.innerChatPreviewBox.background = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radius
            setStroke(OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 1), Color.parseColor("#262626"))
        }
        binding.innerPreviewInput.background = GradientDrawable().apply {
            setColor(Color.parseColor(inputHex))
            cornerRadius = OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 4).toFloat()
            val strokeColor = if (u.syncInputAccent) currentConfig.borderColorStart else Color.parseColor("#262626")
            setStroke(OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 1), strokeColor)
        }
        binding.innerPreviewAvatar.visibility = if (u.hideMessageAvatars) View.GONE else View.VISIBLE
        binding.innerPreviewMessage.textSize = 13f * (u.messageFontScalePercent / 100f)
        val padV = when (u.messageDensity) {
            MessageDensity.COMPACT -> 0
            MessageDensity.BALANCED -> OemCompatibilityHelper.dpToPx(this, 3)
            MessageDensity.COMFORTABLE -> OemCompatibilityHelper.dpToPx(this, 7)
        }
        binding.innerPreviewMessage.setPadding(0, padV, 0, padV)
    }

    private fun commitAndHotReload(showToast: Boolean) {
        commitHandler.removeCallbacks(debouncedCommitRunnable)
        hasPendingCommit = false
        AppPrefs.styleConfig = currentConfig
        AppPrefs.discordUiConfig = currentUiConfig
        CordBubbleApp.instance.notifyStyleChanged()
        if (showToast) {
            Toast.makeText(this, R.string.msg_style_applied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        val pluginStates = AppPrefs.getEnabledPluginsMap()
        isBindingControls = true
        binding.switchTelemetryBlock.isChecked = pluginStates["NoClientTelemetry"] ?: currentUiConfig.telemetryBlockEnabled
        binding.switchQuickScrollPlugin.isChecked = pluginStates["NativeMarkAsRead"] ?: currentUiConfig.quickScrollPluginEnabled
        isBindingControls = false
    }

    override fun onPause() {
        if (hasPendingCommit) {
            commitAndHotReload(showToast = false)
        }
        super.onPause()
    }

    override fun onDestroy() {
        commitHandler.removeCallbacksAndMessages(null)
        binding.previewBubble.release()
        super.onDestroy()
    }
}
