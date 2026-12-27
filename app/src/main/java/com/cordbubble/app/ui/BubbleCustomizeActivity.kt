package com.cordbubble.app.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.OemCompatibilityHelper
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.BubbleShape
import com.cordbubble.app.config.BubbleStyleConfig
import com.cordbubble.app.databinding.ActivityBubbleCustomizeBinding
import com.cordbubble.app.service.BubbleOverlayService

class BubbleCustomizeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBubbleCustomizeBinding
    private var currentConfig: BubbleStyleConfig = BubbleStyleConfig()
    private var isBindingControls = false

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

        currentConfig = AppPrefs.styleConfig

        binding.btnBack.setOnClickListener { finish() }
        binding.btnResetAll.setOnClickListener {
            currentConfig = BubbleStyleConfig(customAvatarPath = currentConfig.customAvatarPath)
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
                        .setDuration(260L)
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
        bindSwatch(binding.swatchDiscord, "#5865F2", "#00D2B4", "#5865F2")
        bindSwatch(binding.swatchZalo, "#0068FF", "#00B8D9", "#0068FF")
        bindSwatch(binding.swatchNeon, "#9B5DE5", "#F15BB5", "#5865F2")
        bindSwatch(binding.swatchEmerald, "#10B981", "#06B6D4", "#064E3B")
        bindSwatch(binding.swatchRose, "#F43F5E", "#FB923C", "#881337")
        bindSwatch(binding.swatchSlate, "#64748B", "#CBD5E1", "#334155")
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
        binding.sliderBubbleSize.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(sizeDp = value.toInt()) }
        }
        binding.sliderBorderWidth.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(borderWidthDp = value.toInt()) }
        }
        binding.sliderActiveAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(activeAlphaPercent = value.toInt()) }
        }
        binding.sliderIdleAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(idleAlphaPercent = value.toInt()) }
        }
        binding.sliderPanelWidth.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(panelWidthPercent = value.toInt()) }
        }
        binding.sliderPanelHeight.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(panelHeightPercent = value.toInt()) }
        }
        binding.sliderPanelAlpha.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) updateConfig { it.copy(panelAlphaPercent = value.toInt()) }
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

    private fun updateConfig(transform: (BubbleStyleConfig) -> BubbleStyleConfig) {
        currentConfig = transform(currentConfig).clamped()
        updateLabels()
        renderPreview()
        commitAndHotReload(showToast = false)
    }

    private fun syncControlsFromConfig() {
        isBindingControls = true
        val c = currentConfig.clamped()
        val chipId = when (c.shape) {
            BubbleShape.SQUIRCLE -> R.id.chipShapeSquircle
            BubbleShape.ROUNDED -> R.id.chipShapeRounded
            BubbleShape.HEXAGON -> R.id.chipShapeHexagon
            BubbleShape.CIRCLE -> R.id.chipShapeCircle
        }
        binding.chipGroupShape.check(chipId)

        binding.sliderBubbleSize.value = c.sizeDp.toFloat()
        binding.sliderBorderWidth.value = c.borderWidthDp.toFloat()
        binding.sliderActiveAlpha.value = c.activeAlphaPercent.toFloat()
        binding.sliderIdleAlpha.value = c.idleAlphaPercent.toFloat()
        binding.sliderPanelWidth.value = c.panelWidthPercent.toFloat()
        binding.sliderPanelHeight.value = c.panelHeightPercent.toFloat()
        binding.sliderPanelAlpha.value = c.panelAlphaPercent.toFloat()

        binding.switchSnapEdge.isChecked = c.snapToEdge
        binding.switchAutoDim.isChecked = c.autoDimWhenIdle
        binding.switchShadow.isChecked = c.showShadow
        binding.switchBadge.isChecked = c.showUnreadBadge
        binding.switchHaptic.isChecked = c.hapticFeedback

        isBindingControls = false
        updateLabels()
        renderPreview()
    }

    private fun updateLabels() {
        val c = currentConfig
        binding.tvBubbleSize.text = getString(R.string.label_bubble_size, c.sizeDp)
        binding.tvBorderWidth.text = getString(R.string.label_border_width, c.borderWidthDp)
        binding.tvActiveAlpha.text = getString(R.string.label_bubble_alpha, c.activeAlphaPercent)
        binding.tvIdleAlpha.text = getString(R.string.label_idle_alpha, c.idleAlphaPercent)
        binding.tvPanelWidth.text = getString(R.string.label_panel_width, c.panelWidthPercent)
        binding.tvPanelHeight.text = getString(R.string.label_panel_height, c.panelHeightPercent)
        binding.tvPanelAlpha.text = getString(R.string.label_panel_alpha, c.panelAlphaPercent)
    }

    private fun renderPreview() {
        val c = currentConfig
        val px = OemCompatibilityHelper.dpToPx(this, c.sizeDp + 10)
        val lp = binding.previewBubbleWrap.layoutParams
        lp.width = px
        lp.height = px
        binding.previewBubbleWrap.layoutParams = lp
        binding.previewBubbleWrap.alpha = c.activeAlphaPercent / 100f
        binding.previewBubble.applyStyle(c)
        binding.previewBadge.visibility = if (c.showUnreadBadge) View.VISIBLE else View.GONE
    }

    private fun commitAndHotReload(showToast: Boolean) {
        AppPrefs.styleConfig = currentConfig
        CordBubbleApp.instance.notifyStyleChanged()
        BubbleOverlayService.reloadStyle(this)
        if (showToast) {
            Toast.makeText(this, R.string.msg_style_applied, Toast.LENGTH_SHORT).show()
        }
    }
}
