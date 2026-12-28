package com.cordbubble.app.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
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
import com.cordbubble.app.core.theme.CustomThemeColors
import com.cordbubble.app.core.theme.FloatCordThemeState
import com.cordbubble.app.core.theme.FontEngine
import com.cordbubble.app.core.theme.LauncherThemeApplier
import com.cordbubble.app.core.theme.SafetyRollbackManager
import com.cordbubble.app.core.theme.ThemeGroup
import com.cordbubble.app.core.theme.ThemePackCatalog
import com.cordbubble.app.core.theme.ThemeTokens
import com.cordbubble.app.core.theme.UiArchetype
import com.cordbubble.app.core.theme.WallpaperEngine
import com.cordbubble.app.core.theme.WallpaperPattern
import com.cordbubble.app.databinding.ActivityBubbleCustomizeBinding
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class BubbleCustomizeActivity : AppCompatActivity(), CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivityBubbleCustomizeBinding
    private var currentConfig: BubbleStyleConfig = BubbleStyleConfig()
    private var currentUiConfig: DiscordUiConfig = DiscordUiConfig()
    private var currentThemeState: FloatCordThemeState = FloatCordThemeState()

    private var activePaneId: String = PANE_THEME
    private var activeFilterGroup: ThemeGroup? = null
    private var isBindingControls = false
    private var isSelfNotifying = false
    private var hasPendingCommit = false
    private var pendingImageTarget: ImageTarget = ImageTarget.AVATAR

    private var previewChatBmp: Bitmap? = null
    private var previewChatBmpKey: String = ""
    private var pendingExportIncludeUserScript: Boolean = false

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val debouncedCommitRunnable = Runnable {
        if (hasPendingCommit) {
            commitAndHotReload(showToast = false)
        }
    }
    private val rollbackTickRunnable = object : Runnable {
        override fun run() {
            if (!SafetyRollbackManager.hasPendingRollback()) {
                binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
                return
            }
            val left = SafetyRollbackManager.remainingSeconds()
            if (left <= 0) {
                SafetyRollbackManager.revertNow()
                reloadLocalStateFromPrefs()
                binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
                Toast.makeText(
                    this@BubbleCustomizeActivity,
                    R.string.msg_rollback_reverted,
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            binding.rollbackBanner.rollbackBannerRoot.visibility = View.VISIBLE
            binding.rollbackBanner.tvRollbackCountdown.text =
                getString(R.string.rollback_banner_text, left)
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private enum class ImageTarget { AVATAR, LAUNCHER_WALL, CHAT_WALL }

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> handlePickedImage(uri) }

    private val fallbackImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> handlePickedImage(uri) }

    private val importFontLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> handleImportedFont(uri) }

    private val exportThemeLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? -> handleExportTheme(uri) }

    private val importThemeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> handleImportTheme(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBubbleCustomizeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.topBar,
            bottomView = binding.bottomBar
        )

        currentConfig = AppPrefs.styleConfig
        currentUiConfig = AppPrefs.discordUiConfig
        currentThemeState = FloatCordThemeState.loadCurrent()

        binding.btnBack.setOnClickListener { handleExitAttempt() }
        binding.btnResetAll.setOnClickListener { confirmResetAll() }
        binding.btnApplyNow.setOnClickListener {
            if (SafetyRollbackManager.hasPendingRollback()) {
                SafetyRollbackManager.confirmKeep()
                mainHandler.removeCallbacks(rollbackTickRunnable)
                binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
            }
            commitAndHotReload(showToast = true)
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleExitAttempt()
            }
        })

        setupRollbackBanner()
        setupRail()
        setupPreviewDrag()
        setupThemePane()
        setupStylePane()
        setupBackdropPane()
        setupStudioPane()

        syncControlsFromConfig()
        applyActiveTheme()
        refreshChatPreviewBitmapAsync()
        CordBubbleApp.instance.registerStyleListener(this)
    }

    override fun onStyleChanged() {
        if (isSelfNotifying || isFinishing || isDestroyed) return
        mainHandler.post {
            if (!isFinishing && !isDestroyed) {
                reloadLocalStateFromPrefs()
            }
        }
    }

    private fun reloadLocalStateFromPrefs() {
        currentConfig = AppPrefs.styleConfig
        currentUiConfig = AppPrefs.discordUiConfig
        currentThemeState = FloatCordThemeState.loadCurrent()
        syncControlsFromConfig()
        applyActiveTheme()
        refreshChatPreviewBitmapAsync()
    }

    private fun setupRollbackBanner() {
        binding.rollbackBanner.btnRollbackKeep.setOnClickListener {
            SafetyRollbackManager.confirmKeep()
            mainHandler.removeCallbacks(rollbackTickRunnable)
            binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
            Toast.makeText(this, R.string.msg_rollback_kept, Toast.LENGTH_SHORT).show()
        }
        binding.rollbackBanner.btnRollbackRevert.setOnClickListener {
            mainHandler.removeCallbacks(rollbackTickRunnable)
            SafetyRollbackManager.revertNow()
            reloadLocalStateFromPrefs()
            binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
            Toast.makeText(this, R.string.msg_rollback_reverted, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleExitAttempt() {
        if (!SafetyRollbackManager.hasPendingRollback()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_pending_rollback_title)
            .setMessage(R.string.dialog_pending_rollback_desc)
            .setPositiveButton(R.string.btn_keep_before_exit) { _, _ ->
                SafetyRollbackManager.confirmKeep()
                mainHandler.removeCallbacks(rollbackTickRunnable)
                binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
                finish()
            }
            .setNegativeButton(R.string.btn_revert_before_exit) { _, _ ->
                mainHandler.removeCallbacks(rollbackTickRunnable)
                SafetyRollbackManager.revertNow()
                finish()
            }
            .show()
    }

    private fun startRollbackCountdown(snapshotJson: String) {
        SafetyRollbackManager.beginPendingChange(snapshotJson)
        mainHandler.removeCallbacks(rollbackTickRunnable)
        mainHandler.post(rollbackTickRunnable)
    }

    private fun setupRail() {
        binding.customizeRail.setBorderOnLeft(false)
        binding.customizeRail.setDestinations(
            listOf(
                SwissCollapsibleRail.Destination(PANE_THEME, getString(R.string.rail_tab_theme), R.drawable.ic_palette),
                SwissCollapsibleRail.Destination(PANE_STYLE, getString(R.string.rail_tab_style), R.drawable.ic_layers),
                SwissCollapsibleRail.Destination(PANE_BACKDROP, getString(R.string.rail_tab_backdrop), R.drawable.ic_image_pick),
                SwissCollapsibleRail.Destination(PANE_STUDIO, getString(R.string.rail_tab_studio), R.drawable.ic_code_studio),
                SwissCollapsibleRail.Destination(NAV_PLUGINS, getString(R.string.rail_plugins), R.drawable.ic_grid_plugins),
                SwissCollapsibleRail.Destination(NAV_SETTINGS, getString(R.string.rail_settings), R.drawable.ic_settings)
            ),
            initialSelectedId = PANE_THEME
        ) { id ->
            when (id) {
                NAV_PLUGINS -> {
                    binding.customizeRail.setSelected(activePaneId)
                    startActivity(Intent(this, PluginManagerActivity::class.java))
                }
                NAV_SETTINGS -> {
                    binding.customizeRail.setSelected(activePaneId)
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                else -> switchPane(id)
            }
        }
        switchPane(PANE_THEME)
    }

    private fun switchPane(paneId: String) {
        activePaneId = paneId
        binding.paneTheme.visibility = if (paneId == PANE_THEME) View.VISIBLE else View.GONE
        binding.paneStyle.visibility = if (paneId == PANE_STYLE) View.VISIBLE else View.GONE
        binding.paneBackdrop.visibility = if (paneId == PANE_BACKDROP) View.VISIBLE else View.GONE
        binding.paneStudio.visibility = if (paneId == PANE_STUDIO) View.VISIBLE else View.GONE
        binding.customizeRail.setSelected(paneId)
        if (paneId == PANE_STUDIO && binding.etThemeJson.text.isNullOrBlank()) {
            refreshThemeJsonEditor()
        }
    }

    private fun confirmResetAll() {
        val snapshot = SafetyRollbackManager.captureSnapshot()
        currentConfig = BubbleStyleConfig(customAvatarPath = currentConfig.customAvatarPath)
        currentUiConfig = DiscordUiConfig()
        currentThemeState = FloatCordThemeState()
        syncControlsFromConfig()
        commitAndHotReload(showToast = false)
        startRollbackCountdown(snapshot)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPreviewDrag() {
        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        val wrap = binding.splitPreview.previewBubbleWrap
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
                    val stage = binding.splitPreview.previewLeftStage
                    val maxX = ((stage.width - v.width) / 2f - 6f).coerceAtLeast(16f)
                    val maxY = ((stage.height - v.height) / 2f - 8f).coerceAtLeast(16f)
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
                        .setDuration(220L)
                        .start()
                    true
                }
                else -> false
            }
        }
    }

    // ------------------------------------------------------------------------
    // PANE 1: THEME PACKS (16 presets + Material You + Custom Builder)
    // ------------------------------------------------------------------------

    private fun setupThemePane() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            binding.tvMaterialYouDesc.setText(R.string.theme_material_you_unavailable)
        }
        binding.cardMaterialYou.setOnClickListener {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                Toast.makeText(this, R.string.theme_material_you_unavailable, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            updateThemeState {
                it.copy(name = "Material You", themePackId = ThemePackCatalog.PACK_MATERIAL_YOU)
            }
        }
        binding.chipGroupThemeFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            activeFilterGroup = when (checkedIds.first()) {
                R.id.chipFilterOled -> ThemeGroup.OLED
                R.id.chipFilterSoftDark -> ThemeGroup.SOFT_DARK
                R.id.chipFilterLight -> ThemeGroup.LIGHT
                R.id.chipFilterCustom -> ThemeGroup.CUSTOM
                else -> null
            }
            renderThemePackGrid()
        }

        val contrastWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!isBindingControls) updateCustomContrastLabel()
            }
        }
        listOf(
            binding.etCustomCanvas,
            binding.etCustomSurface,
            binding.etCustomAccent,
            binding.etCustomText
        ).forEach { it.addTextChangedListener(contrastWatcher) }
        binding.switchCustomLight.setOnCheckedChangeListener { _, _ ->
            if (!isBindingControls) updateCustomContrastLabel()
        }

        binding.btnApplyCustomTheme.setOnClickListener {
            val canvasHex = binding.etCustomCanvas.text.toString().trim()
            val surfaceHex = binding.etCustomSurface.text.toString().trim()
            val accentHex = binding.etCustomAccent.text.toString().trim()
            val textHex = binding.etCustomText.text.toString().trim()
            if (!ThemeTokens.isValidHex(canvasHex) ||
                !ThemeTokens.isValidHex(surfaceHex) ||
                !ThemeTokens.isValidHex(accentHex) ||
                !ThemeTokens.isValidHex(textHex)
            ) {
                Toast.makeText(this, R.string.msg_theme_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val snapshot = SafetyRollbackManager.captureSnapshot()
            val custom = CustomThemeColors(
                isLight = binding.switchCustomLight.isChecked,
                canvasHex = canvasHex,
                surfaceHex = surfaceHex,
                accentHex = accentHex,
                textPrimaryHex = textHex
            )
            AppPrefs.setPluginEnabled("DynamicSystemTheme", false)
            updateThemeState {
                it.copy(
                    name = "Tự phối màu",
                    themePackId = ThemePackCatalog.PACK_CUSTOM,
                    customColors = custom
                )
            }
            startRollbackCountdown(snapshot)
        }
    }

    private fun updateCustomContrastLabel() {
        val tokens = currentThemeState.resolveTokens(this)
        val canvas = ThemeTokens.parseHex(binding.etCustomCanvas.text?.toString(), tokens.canvas)
        val text = ThemeTokens.parseHex(binding.etCustomText.text?.toString(), tokens.textPrimary)
        val ratio = ThemeTokens.contrastRatio(text, canvas)
        if (ratio >= 4.5) {
            binding.tvContrastStatus.text = getString(R.string.label_contrast_ok, ratio)
            binding.tvContrastStatus.setTextColor(tokens.textSecondary)
        } else {
            binding.tvContrastStatus.text = getString(R.string.label_contrast_low, ratio)
            binding.tvContrastStatus.setTextColor(tokens.danger)
        }
    }

    private fun renderThemePackGrid() {
        val container = binding.themePackGrid
        container.removeAllViews()
        val filter = activeFilterGroup
        val list = if (filter == null) {
            ThemePackCatalog.PRESETS
        } else {
            ThemePackCatalog.PRESETS.filter { it.group == filter }
        }
        binding.cardCustomColors.visibility =
            if (filter == null || filter == ThemeGroup.CUSTOM) View.VISIBLE else View.GONE
        binding.cardMaterialYou.visibility =
            if (filter == null || filter == ThemeGroup.CUSTOM) View.VISIBLE else View.GONE

        if (list.isEmpty()) return

        val activeTokens = currentThemeState.resolveTokens(this)
        val arch = currentThemeState.archetype
        val tf = FontEngine.getActiveTypeface(this, currentThemeState.font.family)
        val inflater = LayoutInflater.from(this)
        val density = resources.displayMetrics.density
        val gapPx = OemCompatibilityHelper.dpToPx(this, 8)
        val cardRad = arch.cardRadiusDp * density
        val swatchRad = minOf(4f, arch.chipRadiusDp.toFloat()) * density

        val rows = list.chunked(2)
        rows.forEachIndexed { rowIndex, pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIndex > 0) topMargin = gapPx
                }
            }
            pair.forEachIndexed { colIndex, pack ->
                val card = inflater.inflate(R.layout.item_theme_pack_card, row, false)
                val selected = (currentThemeState.themePackId == pack.id)
                val borderW = OemCompatibilityHelper.dpToPx(this, if (selected) 2 else 1)
                card.background = LauncherThemeApplier.roundedRect(
                    fill = pack.surface,
                    stroke = if (selected) activeTokens.accent else pack.border,
                    radiusPx = cardRad,
                    strokePx = borderW
                )
                card.findViewById<View>(R.id.swatchCanvas).background =
                    LauncherThemeApplier.roundedRect(pack.canvas, 0, swatchRad, 0)
                card.findViewById<View>(R.id.swatchSurface).background =
                    LauncherThemeApplier.roundedRect(pack.surfaceElevated, 0, swatchRad, 0)
                card.findViewById<View>(R.id.swatchAccent).background =
                    LauncherThemeApplier.roundedRect(pack.accent, 0, swatchRad, 0)
                val tvName = card.findViewById<TextView>(R.id.tvPackName)
                tvName.text = pack.displayName
                tvName.setTextColor(pack.textPrimary)
                tvName.typeface = tf
                val tvMeta = card.findViewById<TextView>(R.id.tvPackMeta)
                val modeTag = if (pack.isLight) "Sáng" else "Tối"
                tvMeta.text = String.format("%s • %.1f:1", modeTag, pack.textContrastRatio())
                tvMeta.setTextColor(pack.textSecondary)
                tvMeta.typeface = tf
                card.setOnClickListener {
                    if (pack.id != ThemePackCatalog.PACK_MATERIAL_YOU) {
                        AppPrefs.setPluginEnabled("DynamicSystemTheme", false)
                    }
                    updateThemeState {
                        it.copy(name = pack.displayName, themePackId = pack.id)
                    }
                }
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                if (colIndex == 1) lp.marginStart = gapPx
                card.layoutParams = lp
                row.addView(card)
            }
            if (pair.size == 1) {
                val spacer = View(this)
                spacer.layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                    marginStart = gapPx
                }
                row.addView(spacer)
            }
            container.addView(row)
        }

        // Highlight Material You card border when active
        val mySelected = currentThemeState.themePackId == ThemePackCatalog.PACK_MATERIAL_YOU
        binding.cardMaterialYou.background = LauncherThemeApplier.roundedRect(
            fill = activeTokens.surface,
            stroke = if (mySelected) activeTokens.accent else activeTokens.border,
            radiusPx = cardRad,
            strokePx = OemCompatibilityHelper.dpToPx(this, if (mySelected) 2 else maxOf(1, arch.borderWidthDp))
        )
    }

    // ------------------------------------------------------------------------
    // PANE 2: STYLE, ARCHETYPES, BUBBLE & DISCORD INNER UI
    // ------------------------------------------------------------------------

    private fun setupStylePane() {
        binding.chipGroupArchetype.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val arch = when (checkedIds.first()) {
                R.id.chipArchBento -> UiArchetype.SOFT_BENTO
                R.id.chipArchTactile -> UiArchetype.TACTILE_HARDWARE
                R.id.chipArchHud -> UiArchetype.GAMING_HUD_COMPACT
                R.id.chipArchZalo -> UiArchetype.ZALO_BUBBLE
                else -> UiArchetype.SWISS_GRID
            }
            updateThemeState { it.copy(archetype = arch) }
        }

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
            AppPrefs.setPluginEnabled("DynamicSystemTheme", false)
            currentThemeState = currentThemeState.copy(
                name = "AMOLED Pure",
                themePackId = "amoled_pure",
                archetype = UiArchetype.GAMING_HUD_COMPACT
            )
            syncControlsFromConfig()
            commitAndHotReload(showToast = false)
        }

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

        val bindSwatch: (View, String, String, String) -> Unit = { view, startHex, endHex, fillHex ->
            view.background = LauncherThemeApplier.roundedRect(
                Color.parseColor(fillHex),
                Color.parseColor(startHex),
                OemCompatibilityHelper.dpToPx(this, 6).toFloat(),
                OemCompatibilityHelper.dpToPx(this, 2)
            )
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

        binding.btnPickAvatar.setOnClickListener { launchImagePicker(ImageTarget.AVATAR) }
        binding.btnResetAvatar.setOnClickListener {
            AppPrefs.clearCustomAvatar()
            currentConfig = currentConfig.copy(customAvatarPath = null)
            renderSplitPreview()
            commitAndHotReload(showToast = false)
        }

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
            binding.sliderPanelAlpha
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
    }

    // ------------------------------------------------------------------------
    // PANE 3: WALLPAPER, PROCEDURAL PATTERNS & FONT ENGINE
    // ------------------------------------------------------------------------

    private fun setupBackdropPane() {
        binding.chipGroupPattern.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val pattern = when (checkedIds.first()) {
                R.id.chipPatternDot -> WallpaperPattern.DOT_GRID
                R.id.chipPatternGrid -> WallpaperPattern.FINE_GRID
                R.id.chipPatternScan -> WallpaperPattern.SCANLINE
                else -> WallpaperPattern.NONE
            }
            updateThemeState { it.copy(wallpaper = it.wallpaper.copy(pattern = pattern)) }
        }
        binding.switchSyncWallpaper.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) {
                updateThemeState { it.copy(wallpaper = it.wallpaper.copy(syncWallpaper = checked)) }
            }
        }
        binding.btnPickLauncherWall.setOnClickListener { launchImagePicker(ImageTarget.LAUNCHER_WALL) }
        binding.btnPickChatWall.setOnClickListener { launchImagePicker(ImageTarget.CHAT_WALL) }
        binding.btnClearWall.setOnClickListener {
            WallpaperEngine.clearLauncherWallpaper(AppPrefs.appFilesDir())
            AppPrefs.clearChatWallpaper()
            previewChatBmp?.let { if (!it.isRecycled) it.recycle() }
            previewChatBmp = null
            previewChatBmpKey = ""
            applyActiveTheme()
            commitAndHotReload(showToast = false)
            Toast.makeText(this, R.string.msg_wallpaper_cleared, Toast.LENGTH_SHORT).show()
        }

        val wallTouchFlush = object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                if (slider.id == R.id.sliderLauncherBlur) {
                    val blur = currentThemeState.wallpaper.launcherBlurPx
                    WallpaperEngine.reblurLauncherWallpaperAsync(this@BubbleCustomizeActivity, blur) {
                        if (!isFinishing && !isDestroyed) {
                            applyActiveTheme()
                            commitAndHotReload(showToast = false)
                        }
                    }
                } else if (slider.id == R.id.sliderChatBlur) {
                    val blur = currentThemeState.wallpaper.chatBlurPx
                    WallpaperEngine.reblurChatWallpaperAsync(this@BubbleCustomizeActivity, blur) {
                        if (!isFinishing && !isDestroyed) {
                            applyActiveTheme()
                            commitAndHotReload(showToast = false)
                        }
                    }
                } else if (hasPendingCommit) {
                    commitAndHotReload(showToast = false)
                }
            }
        }
        listOf(
            binding.sliderLauncherDim,
            binding.sliderLauncherBlur,
            binding.sliderChatDim,
            binding.sliderChatBlur,
            binding.sliderFontScale,
            binding.sliderMsgRadius
        ).forEach { it.addOnSliderTouchListener(wallTouchFlush) }

        binding.sliderLauncherDim.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                updateThemeState(debounce = true) {
                    it.copy(wallpaper = it.wallpaper.copy(launcherDimPercent = value.toInt()))
                }
            }
        }
        binding.sliderLauncherBlur.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                // Only update numeric state while dragging; static StackBlur runs once on release
                currentThemeState = currentThemeState.copy(
                    wallpaper = currentThemeState.wallpaper.copy(launcherBlurPx = value.toInt()).clamped()
                )
                updateLabels()
            }
        }
        binding.sliderChatDim.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                updateThemeState(debounce = true) {
                    it.copy(wallpaper = it.wallpaper.copy(chatDimPercent = value.toInt()))
                }
            }
        }
        binding.sliderChatBlur.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                updateThemeState(debounce = true) {
                    it.copy(wallpaper = it.wallpaper.copy(chatBlurPx = value.toInt()))
                }
            }
        }

        binding.chipGroupFont.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isBindingControls || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val family = when (checkedIds.first()) {
                R.id.chipFontSans -> "sans"
                R.id.chipFontSerif -> "serif"
                R.id.chipFontMono -> "mono"
                R.id.chipFontCustom -> "custom"
                else -> "system"
            }
            if (family == "custom" && !FontEngine.hasCustomFont(AppPrefs.appFilesDir())) {
                importFontLauncher.launch(arrayOf("*/*"))
                return@setOnCheckedStateChangeListener
            }
            updateThemeState { it.copy(font = it.font.copy(family = family)) }
        }
        binding.btnImportFont.setOnClickListener {
            importFontLauncher.launch(arrayOf("*/*"))
        }
        binding.btnResetFont.setOnClickListener {
            FontEngine.clearCustomFont(AppPrefs.appFilesDir())
            updateThemeState { it.copy(font = it.font.copy(family = "system")) }
            syncControlsFromConfig()
        }
        binding.sliderFontScale.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                val scale = value.toInt()
                currentUiConfig = currentUiConfig.copy(messageFontScalePercent = scale).clamped()
                updateThemeState(debounce = true) { it.copy(font = it.font.copy(scalePercent = scale)) }
            }
        }
        binding.sliderMsgRadius.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !isBindingControls) {
                updateThemeState(debounce = true) { it.copy(font = it.font.copy(messageRadiusPx = value.toInt())) }
            }
        }
    }

    // ------------------------------------------------------------------------
    // PANE 4: CODE STUDIO (.fctheme.json, QuickCSS, Inspector & UserScript)
    // ------------------------------------------------------------------------

    private fun setupStudioPane() {
        binding.chipGroupStudioTab.setOnCheckedStateChangeListener { _, checkedIds ->
            if (checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val tabId = checkedIds.first()
            binding.studioPaneJson.visibility = if (tabId == R.id.chipStudioJson) View.VISIBLE else View.GONE
            binding.studioPaneCss.visibility = if (tabId == R.id.chipStudioCss) View.VISIBLE else View.GONE
            binding.studioPaneScript.visibility = if (tabId == R.id.chipStudioScript) View.VISIBLE else View.GONE
            if (tabId == R.id.chipStudioJson) refreshThemeJsonEditor()
        }
        binding.chipGroupStudioTab.check(R.id.chipStudioJson)

        // Sub-tab 1: JSON
        binding.btnApplyThemeJson.setOnClickListener {
            val raw = binding.etThemeJson.text?.toString().orEmpty().trim()
            if (raw.isBlank()) {
                Toast.makeText(this, R.string.msg_theme_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val snapshot = SafetyRollbackManager.captureSnapshot()
            val result = FloatCordThemeState.importAndValidate(raw, allowUserScript = false)
            if (result.state == null) {
                Toast.makeText(this, result.error ?: getString(R.string.msg_theme_invalid), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            reloadLocalStateFromPrefs()
            CordBubbleApp.instance.notifyStyleChanged()
            startRollbackCountdown(snapshot)
            val pendingScript = result.pendingUserScript
            if (!pendingScript.isNullOrBlank()) {
                showQuarantinedUserScriptDialog(pendingScript, snapshot)
            } else {
                Toast.makeText(this, R.string.msg_theme_imported, Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnCopyJson.setOnClickListener {
            copyToClipboard("floatcord-theme", binding.etThemeJson.text?.toString().orEmpty())
            Toast.makeText(this, "Đã sao chép mã giao diện.", Toast.LENGTH_SHORT).show()
        }
        binding.btnPasteJson.setOnClickListener {
            val txt = readFromClipboard()
            if (txt.isNotBlank()) binding.etThemeJson.setText(txt)
        }
        binding.btnExportThemeFile.setOnClickListener {
            val scriptText = (binding.etUserScript.text?.toString() ?: AppPrefs.userScriptText).trim()
            if (scriptText.isEmpty()) {
                pendingExportIncludeUserScript = false
                exportThemeLauncher.launch("floatcord-theme.fctheme.json")
            } else {
                AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_export_script_title)
                    .setMessage(R.string.dialog_export_script_desc)
                    .setPositiveButton(R.string.btn_export_theme_safe) { _, _ ->
                        pendingExportIncludeUserScript = false
                        exportThemeLauncher.launch("floatcord-theme.fctheme.json")
                    }
                    .setNeutralButton(R.string.btn_export_include_script) { _, _ ->
                        pendingExportIncludeUserScript = true
                        exportThemeLauncher.launch("floatcord-theme.fctheme.json")
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show()
            }
        }
        binding.btnImportThemeFile.setOnClickListener {
            importThemeLauncher.launch(arrayOf("*/*"))
        }

        // Sub-tab 2: QuickCSS Live
        val varList = listOf("--fc-canvas", "--fc-surface", "--fc-accent", "--fc-radius", "--fc-font")
        val gap = OemCompatibilityHelper.dpToPx(this, 6)
        varList.forEach { cssVar ->
            val chip = Chip(this).apply {
                text = cssVar
                isCheckable = false
                textSize = 11f
                setEnsureMinTouchTargetSize(false)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 32)
                ).apply { marginEnd = gap }
                setOnClickListener { insertIntoEditor(binding.etQuickCss, "var($cssVar)") }
            }
            binding.cssVarsRow.addView(chip)
        }

        val snippets = listOf(
            "Ẩn nút gọi DM" to "/* An nut goi thoai/video */\n[aria-label*=\"Voice Call\"], [aria-label*=\"Video Call\"], [aria-label*=\"Cuộc gọi\"] { display: none !important; }",
            "Bo tròn ảnh chat" to "/* Bo tron anh trong tin nhan */\n[class*=\"imageWrapper_\"] img { border-radius: 14px !important; }",
            "Phóng to Emoji" to "/* Phong to bieu tuong cam xuc */\n.emoji.jumboable { width: 44px !important; height: 44px !important; }",
            "Gọn khung trả lời" to "/* Thu gon khoang trong khung tra loi */\n[class*=\"repliedMessage_\"] { margin-bottom: 1px !important; font-size: 11px !important; opacity: 0.85 !important; }",
            "Ẩn cột thành viên" to "/* An cot thanh vien ben phai */\n[class*=\"membersWrap_\"] { display: none !important; }"
        )
        snippets.forEach { (title, cssBody) ->
            val btn = com.google.android.material.button.MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "+ $title"
                tag = "fc_btn_secondary"
                textSize = 11.5f
                isAllCaps = false
                elevation = 0f
                minHeight = OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 38)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 38)
                ).apply { bottomMargin = OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 6) }
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener {
                    val existing = binding.etQuickCss.text?.toString().orEmpty()
                    val next = if (existing.isBlank()) cssBody else "$existing\n\n$cssBody"
                    binding.etQuickCss.setText(next)
                    binding.etQuickCss.setSelection(next.length)
                }
            }
            binding.cssSnippetsContainer.addView(btn)
        }

        binding.btnApplyQuickCss.setOnClickListener {
            val snapshot = SafetyRollbackManager.captureSnapshot()
            AppPrefs.quickCssText = binding.etQuickCss.text?.toString().orEmpty()
            CordBubbleApp.instance.notifyStyleChanged()
            startRollbackCountdown(snapshot)
        }

        // Sub-tab 3: Element Inspector & UserScript
        binding.btnInspectElement.setOnClickListener {
            if (CordBubbleApp.instance.triggerElementInspector()) {
                Toast.makeText(this, R.string.msg_inspector_armed, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.diag_not_running, Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnApplyUserScript.setOnClickListener {
            val snapshot = SafetyRollbackManager.captureSnapshot()
            AppPrefs.userScriptText = binding.etUserScript.text?.toString().orEmpty()
            CordBubbleApp.instance.notifyStyleChanged()
            startRollbackCountdown(snapshot)
        }
        binding.switchSafeModeStudio.setOnCheckedChangeListener { _, checked ->
            if (!isBindingControls) {
                AppPrefs.isSafeModeEnabled = checked
                CordBubbleApp.instance.notifyStyleChanged()
            }
        }
        binding.btnDisableAllCode.setOnClickListener {
            SafetyRollbackManager.confirmKeep()
            mainHandler.removeCallbacks(rollbackTickRunnable)
            binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
            AppPrefs.quickCssText = ""
            AppPrefs.userScriptText = ""
            AppPrefs.isSafeModeEnabled = true
            isBindingControls = true
            binding.etQuickCss.setText("")
            binding.etUserScript.setText("")
            binding.switchSafeModeStudio.isChecked = true
            isBindingControls = false
            CordBubbleApp.instance.notifyStyleChanged()
            Toast.makeText(this, R.string.msg_code_disabled, Toast.LENGTH_SHORT).show()
        }
        binding.btnViewDiagnostics.setOnClickListener { showCoreDiagnosticsDialog() }
    }

    private fun refreshThemeJsonEditor() {
        binding.etThemeJson.setText(
            currentThemeState.toExportJson(
                style = currentConfig,
                quickCss = AppPrefs.quickCssText,
                userScript = AppPrefs.userScriptText
            )
        )
    }

    private fun insertIntoEditor(editor: EditText, snippet: String) {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        editor.text.replace(minOf(start, end), maxOf(start, end), snippet, 0, snippet.length)
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun readFromClipboard(): String {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
    }

    // ------------------------------------------------------------------------
    // SAF PICKERS
    // ------------------------------------------------------------------------

    private fun launchImagePicker(target: ImageTarget) {
        pendingImageTarget = target
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
            pickMediaLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            fallbackImageLauncher.launch("image/*")
        }
    }

    private fun handlePickedImage(uri: Uri?) {
        if (uri == null) return
        val target = pendingImageTarget
        val blurPx = currentThemeState.wallpaper.launcherBlurPx
        val syncWall = currentThemeState.wallpaper.syncWallpaper
        ioExecutor.execute {
            when (target) {
                ImageTarget.AVATAR -> {
                    val saved = AppPrefs.saveCustomAvatarFromUri(this, uri)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (saved != null) {
                            currentConfig = currentConfig.copy(customAvatarPath = saved)
                            renderSplitPreview()
                            commitAndHotReload(showToast = false)
                            Toast.makeText(this, R.string.msg_avatar_saved, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                ImageTarget.LAUNCHER_WALL -> {
                    val chatBlur = currentThemeState.wallpaper.chatBlurPx
                    val saved = WallpaperEngine.saveLauncherWallpaperFromUri(
                        this,
                        uri,
                        blurPx,
                        syncToChat = syncWall,
                        chatBlurPx = chatBlur
                    )
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (saved != null) {
                            if (syncWall) {
                                AppPrefs.setPluginEnabled("CustomChatWallpaper", true)
                            }
                            refreshChatPreviewBitmapAsync()
                            applyActiveTheme()
                            commitAndHotReload(showToast = false)
                            Toast.makeText(this, R.string.msg_launcher_wall_saved, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                ImageTarget.CHAT_WALL -> {
                    val chatBlur = currentThemeState.wallpaper.chatBlurPx
                    val saved = AppPrefs.saveChatWallpaperFromUri(this, uri, blurPx = chatBlur)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (saved != null) {
                            AppPrefs.setPluginEnabled("CustomChatWallpaper", true)
                            refreshChatPreviewBitmapAsync()
                            commitAndHotReload(showToast = false)
                            Toast.makeText(this, R.string.msg_wallpaper_saved, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun handleImportedFont(uri: Uri?) {
        if (uri == null) return
        ioExecutor.execute {
            val ok = FontEngine.importFontFromUri(this, uri)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (ok) {
                    updateThemeState { it.copy(font = it.font.copy(family = "custom")) }
                    syncControlsFromConfig()
                    Toast.makeText(this, R.string.msg_font_saved, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.msg_font_invalid, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun handleExportTheme(uri: Uri?) {
        if (uri == null) return
        val includeScript = pendingExportIncludeUserScript
        pendingExportIncludeUserScript = false
        val json = currentThemeState.toExportJson(
            style = currentConfig,
            quickCss = binding.etQuickCss.text?.toString() ?: AppPrefs.quickCssText,
            userScript = binding.etUserScript.text?.toString() ?: AppPrefs.userScriptText,
            includeUserScript = includeScript
        )
        ioExecutor.execute {
            val ok = try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(StandardCharsets.UTF_8))
                }
                true
            } catch (_: Exception) {
                false
            }
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this,
                        if (ok) R.string.msg_theme_exported else R.string.msg_backup_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun handleImportTheme(uri: Uri?) {
        if (uri == null) return
        ioExecutor.execute {
            val raw = try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
                }
            } catch (_: Exception) {
                null
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (raw.isNullOrBlank()) {
                    Toast.makeText(this, R.string.msg_theme_invalid, Toast.LENGTH_SHORT).show()
                    return@post
                }
                val snapshot = SafetyRollbackManager.captureSnapshot()
                val result = FloatCordThemeState.importAndValidate(raw, allowUserScript = false)
                if (result.state == null) {
                    Toast.makeText(this, result.error ?: getString(R.string.msg_theme_invalid), Toast.LENGTH_SHORT).show()
                    return@post
                }
                reloadLocalStateFromPrefs()
                CordBubbleApp.instance.notifyStyleChanged()
                startRollbackCountdown(snapshot)
                val pendingScript = result.pendingUserScript
                if (!pendingScript.isNullOrBlank()) {
                    showQuarantinedUserScriptDialog(pendingScript, snapshot)
                } else {
                    Toast.makeText(this, R.string.msg_theme_imported, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showQuarantinedUserScriptDialog(script: String, snapshotJson: String) {
        val tokens = currentThemeState.resolveTokens(this)
        val arch = currentThemeState.archetype
        val pad = OemCompatibilityHelper.dpToPx(this, 16)
        val innerPad = OemCompatibilityHelper.dpToPx(this, 10)
        val strokePx = OemCompatibilityHelper.dpToPx(this, 1)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, innerPad, pad, innerPad)
            setBackgroundColor(tokens.canvas)
        }
        val titleView = TextView(this).apply {
            text = getString(R.string.dialog_script_warn_title)
            setTextColor(tokens.danger)
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val descView = TextView(this).apply {
            text = getString(R.string.dialog_script_warn_desc)
            setTextColor(tokens.textSecondary)
            textSize = 12.5f
            setPadding(0, OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 6), 0, innerPad)
        }
        val previewLimit = 4000
        val displayCode = if (script.length > previewLimit) {
            script.take(previewLimit) + "\n\n... (${script.length - previewLimit} ký tự nữa)"
        } else {
            script
        }
        val codeView = TextView(this).apply {
            text = displayCode
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 11f
            setTextColor(tokens.textPrimary)
            setPadding(innerPad, innerPad, innerPad, innerPad)
            setTextIsSelectable(true)
            background = LauncherThemeApplier.roundedRect(
                fill = tokens.surface,
                stroke = tokens.danger,
                radiusPx = OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, arch.chipRadiusDp).toFloat(),
                strokePx = strokePx
            )
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(codeView)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                OemCompatibilityHelper.dpToPx(this@BubbleCustomizeActivity, 190)
            )
        }
        container.addView(titleView)
        container.addView(descView)
        container.addView(scroll)

        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setCancelable(false)
            .setPositiveButton(R.string.btn_theme_only_skip_script) { _, _ ->
                Toast.makeText(this, R.string.msg_theme_script_skipped, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.btn_allow_run_script) { _, _ ->
                AppPrefs.userScriptText = script
                isBindingControls = true
                binding.etUserScript.setText(script)
                isBindingControls = false
                CordBubbleApp.instance.notifyStyleChanged()
                startRollbackCountdown(snapshotJson)
                Toast.makeText(this, R.string.msg_theme_script_allowed, Toast.LENGTH_SHORT).show()
            }
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(tokens.textPrimary)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(tokens.danger)
    }

    private fun refreshChatPreviewBitmapAsync() {
        val ver = AppPrefs.chatWallpaperVersion
        val wantBlurred = currentThemeState.wallpaper.chatBlurPx > 0
        val cacheKey = "$ver|$wantBlurred"
        if (cacheKey == previewChatBmpKey) {
            renderSplitPreview()
            return
        }
        val file = WallpaperEngine.getChatWallpaperFile(AppPrefs.appFilesDir(), blurred = wantBlurred)
        if (file == null) {
            previewChatBmp?.let { if (!it.isRecycled) it.recycle() }
            previewChatBmp = null
            previewChatBmpKey = cacheKey
            renderSplitPreview()
            return
        }
        ioExecutor.execute {
            val bmp = try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            } catch (_: Exception) {
                null
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) {
                    bmp?.let { if (!it.isRecycled) it.recycle() }
                    return@post
                }
                previewChatBmp?.let { if (it !== bmp && !it.isRecycled) it.recycle() }
                previewChatBmp = bmp
                previewChatBmpKey = cacheKey
                renderSplitPreview()
            }
        }
    }

    // ------------------------------------------------------------------------
    // DIAGNOSTICS, STATE SYNC & LIVE PREVIEW
    // ------------------------------------------------------------------------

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

    private fun updateThemeState(debounce: Boolean = false, transform: (FloatCordThemeState) -> FloatCordThemeState) {
        currentThemeState = transform(currentThemeState)
        updateLabels()
        applyActiveTheme()
        if (debounce) scheduleDebouncedCommit() else commitAndHotReload(showToast = false)
    }

    private fun updateConfig(debounce: Boolean = false, transform: (BubbleStyleConfig) -> BubbleStyleConfig) {
        currentConfig = transform(currentConfig).clamped()
        updateLabels()
        renderSplitPreview()
        if (debounce) scheduleDebouncedCommit() else commitAndHotReload(showToast = false)
    }

    private fun updateUiConfig(debounce: Boolean = false, transform: (DiscordUiConfig) -> DiscordUiConfig) {
        currentUiConfig = transform(currentUiConfig).clamped()
        updateLabels()
        renderSplitPreview()
        if (debounce) scheduleDebouncedCommit() else commitAndHotReload(showToast = false)
    }

    private fun scheduleDebouncedCommit() {
        hasPendingCommit = true
        mainHandler.removeCallbacks(debouncedCommitRunnable)
        mainHandler.postDelayed(debouncedCommitRunnable, 120L)
    }

    private fun applyActiveTheme() {
        LauncherThemeApplier.apply(this, binding.root, currentThemeState)
        renderThemePackGrid()
        updateCustomContrastLabel()
        renderSplitPreview()
    }

    private fun syncControlsFromConfig() {
        isBindingControls = true
        val c = currentConfig.clamped()
        val u = currentUiConfig.clamped()
        val t = currentThemeState

        binding.chipGroupThemeFilter.check(
            when (activeFilterGroup) {
                ThemeGroup.OLED -> R.id.chipFilterOled
                ThemeGroup.SOFT_DARK -> R.id.chipFilterSoftDark
                ThemeGroup.LIGHT -> R.id.chipFilterLight
                ThemeGroup.CUSTOM -> R.id.chipFilterCustom
                null -> R.id.chipFilterAll
            }
        )
        binding.switchCustomLight.isChecked = t.customColors.isLight
        binding.etCustomCanvas.setText(t.customColors.canvasHex)
        binding.etCustomSurface.setText(t.customColors.surfaceHex)
        binding.etCustomAccent.setText(t.customColors.accentHex)
        binding.etCustomText.setText(t.customColors.textPrimaryHex)

        binding.chipGroupArchetype.check(
            when (t.archetype) {
                UiArchetype.SOFT_BENTO -> R.id.chipArchBento
                UiArchetype.TACTILE_HARDWARE -> R.id.chipArchTactile
                UiArchetype.GAMING_HUD_COMPACT -> R.id.chipArchHud
                UiArchetype.ZALO_BUBBLE -> R.id.chipArchZalo
                UiArchetype.SWISS_GRID -> R.id.chipArchSwiss
            }
        )

        binding.chipGroupShape.check(
            when (c.shape) {
                BubbleShape.SQUIRCLE -> R.id.chipShapeSquircle
                BubbleShape.ROUNDED -> R.id.chipShapeRounded
                BubbleShape.HEXAGON -> R.id.chipShapeHexagon
                BubbleShape.CIRCLE -> R.id.chipShapeCircle
            }
        )

        val safeSize = (44 + ((c.sizeDp - 44) / 2) * 2).coerceIn(44, 88)
        val safeTuck = ((c.edgeTuckPercent / 5) * 5).coerceIn(0, 60)
        val safeFont = (80 + ((t.font.scalePercent - 80) / 5) * 5).coerceIn(80, 130)
        val safeLaunchDim = ((t.wallpaper.launcherDimPercent / 5) * 5).coerceIn(0, 85)
        val safeChatDim = ((t.wallpaper.chatDimPercent / 5) * 5).coerceIn(0, 85)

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

        binding.chipGroupPattern.check(
            when (t.wallpaper.pattern) {
                WallpaperPattern.DOT_GRID -> R.id.chipPatternDot
                WallpaperPattern.FINE_GRID -> R.id.chipPatternGrid
                WallpaperPattern.SCANLINE -> R.id.chipPatternScan
                WallpaperPattern.NONE -> R.id.chipPatternNone
            }
        )
        binding.switchSyncWallpaper.isChecked = t.wallpaper.syncWallpaper
        binding.sliderLauncherDim.value = safeLaunchDim.toFloat()
        binding.sliderLauncherBlur.value = t.wallpaper.launcherBlurPx.coerceIn(0, 16).toFloat()
        binding.sliderChatDim.value = safeChatDim.toFloat()
        binding.sliderChatBlur.value = t.wallpaper.chatBlurPx.coerceIn(0, 16).toFloat()

        binding.chipGroupFont.check(
            when (t.font.family) {
                "sans" -> R.id.chipFontSans
                "serif" -> R.id.chipFontSerif
                "mono" -> R.id.chipFontMono
                "custom" -> R.id.chipFontCustom
                else -> R.id.chipFontSystem
            }
        )
        binding.sliderFontScale.value = safeFont.toFloat()
        binding.sliderMsgRadius.value = t.font.messageRadiusPx.coerceIn(0, 20).toFloat()

        binding.etQuickCss.setText(AppPrefs.quickCssText)
        binding.etUserScript.setText(AppPrefs.userScriptText)
        binding.switchSafeModeStudio.isChecked = AppPrefs.isSafeModeEnabled
        refreshThemeJsonEditor()

        isBindingControls = false
        updateLabels()
    }

    private fun updateLabels() {
        val c = currentConfig
        val t = currentThemeState
        binding.tvBubbleSize.text = getString(R.string.label_bubble_size, c.sizeDp)
        binding.tvBorderWidth.text = getString(R.string.label_border_width, c.borderWidthDp)
        binding.tvActiveAlpha.text = getString(R.string.label_bubble_alpha, c.activeAlphaPercent)
        binding.tvIdleAlpha.text = getString(R.string.label_idle_alpha, c.idleAlphaPercent)
        binding.tvEdgeTuck.text = getString(R.string.label_edge_tuck, c.edgeTuckPercent)
        binding.tvPanelWidth.text = getString(R.string.label_panel_width, c.panelWidthPercent)
        binding.tvPanelHeight.text = getString(R.string.label_panel_height, c.panelHeightPercent)
        binding.tvPanelAlpha.text = getString(R.string.label_panel_alpha, c.panelAlphaPercent)
        binding.tvLauncherDim.text = getString(R.string.label_launcher_dim, t.wallpaper.launcherDimPercent)
        binding.tvLauncherBlur.text = getString(R.string.label_launcher_blur, t.wallpaper.launcherBlurPx)
        binding.tvChatDim.text = getString(R.string.label_chat_dim, t.wallpaper.chatDimPercent)
        binding.tvChatBlur.text = getString(R.string.label_chat_blur, t.wallpaper.chatBlurPx)
        binding.tvFontScale.text = getString(R.string.label_font_scale, t.font.scalePercent)
        binding.tvMsgRadius.text = getString(R.string.label_msg_radius, t.font.messageRadiusPx)
    }

    private fun renderSplitPreview() {
        val p = binding.splitPreview
        val c = currentConfig
        val t = currentThemeState
        val tokens = t.resolveTokens(this)
        val arch = t.archetype
        val tf = FontEngine.getActiveTypeface(this, t.font.family)
        val density = resources.displayMetrics.density

        p.previewDivider.setBackgroundColor(tokens.border)

        // Left Stage (Bubble + Chat Sample over Chat Wallpaper/Pattern)
        val chatBmp = previewChatBmp
        if (chatBmp != null && !chatBmp.isRecycled) {
            p.previewLeftStage.background = ColorDrawable(tokens.canvas)
            p.previewLeftWallpaper.visibility = View.VISIBLE
            p.previewLeftWallpaper.setImageBitmap(chatBmp)
            val dimA = (t.wallpaper.chatDimPercent.coerceIn(0, 85) * 255) / 100
            val base = if (tokens.isLight) Color.WHITE else Color.BLACK
            p.previewLeftDimOverlay.setBackgroundColor(Color.argb(dimA, Color.red(base), Color.green(base), Color.blue(base)))
        } else {
            p.previewLeftWallpaper.visibility = View.GONE
            p.previewLeftDimOverlay.setBackgroundColor(Color.TRANSPARENT)
            p.previewLeftStage.background = if (t.wallpaper.pattern != WallpaperPattern.NONE) {
                WallpaperEngine.PatternDrawable(density, t.wallpaper.pattern, tokens.canvas, tokens.textMuted)
            } else {
                ColorDrawable(tokens.canvas)
            }
        }

        val bubblePx = OemCompatibilityHelper.dpToPx(this, (c.sizeDp.coerceIn(44, 68)) + 8)
        p.previewBubbleWrap.layoutParams = p.previewBubbleWrap.layoutParams.apply {
            width = bubblePx
            height = bubblePx
        }
        p.previewBubbleWrap.alpha = c.activeAlphaPercent / 100f
        p.previewBubble.applyStyle(c)
        p.previewBadge.visibility = if (c.showUnreadBadge) View.VISIBLE else View.GONE
        p.previewBadge.backgroundTintList = android.content.res.ColorStateList.valueOf(tokens.danger)

        val msgRad = (if (arch.chatBubbleMode) 16 else t.font.messageRadiusPx) * density
        val msgScale = t.font.scalePercent / 100f
        p.previewChatOther.background = LauncherThemeApplier.roundedRect(tokens.chatOtherBg, tokens.border, msgRad, OemCompatibilityHelper.dpToPx(this, 1))
        p.previewChatOther.setTextColor(tokens.textPrimary)
        p.previewChatOther.textSize = 9.5f * msgScale
        p.previewChatOther.typeface = tf

        p.previewChatSelf.background = LauncherThemeApplier.roundedRect(tokens.chatSelfBg, tokens.accent, msgRad, OemCompatibilityHelper.dpToPx(this, 1))
        p.previewChatSelf.setTextColor(tokens.textPrimary)
        p.previewChatSelf.textSize = 9.5f * msgScale
        p.previewChatSelf.typeface = tf

        // Right Stage (Mini Launcher Card over Pre-Blurred Launcher Wallpaper/Pattern)
        val launchBmp = WallpaperEngine.loadLauncherBitmapCached(this, t.wallpaper.launcherBlurPx)
        if (launchBmp != null && !launchBmp.isRecycled) {
            val bmpD = BitmapDrawable(resources, launchBmp).apply { gravity = Gravity.FILL }
            val dimA = (t.wallpaper.launcherDimPercent.coerceIn(0, 85) * 255) / 100
            val base = if (tokens.isLight) Color.WHITE else Color.BLACK
            val scrim = ColorDrawable(Color.argb(dimA, Color.red(base), Color.green(base), Color.blue(base)))
            p.previewRightStage.background = LayerDrawable(arrayOf(bmpD, scrim))
            p.previewRightWallpaper.visibility = View.GONE
            p.previewRightDimOverlay.setBackgroundColor(Color.TRANSPARENT)
        } else {
            p.previewRightWallpaper.visibility = View.GONE
            p.previewRightDimOverlay.setBackgroundColor(Color.TRANSPARENT)
            p.previewRightStage.background = if (t.wallpaper.pattern != WallpaperPattern.NONE) {
                WallpaperEngine.PatternDrawable(density, t.wallpaper.pattern, tokens.canvas, tokens.textMuted)
            } else {
                ColorDrawable(tokens.canvas)
            }
        }

        val strokePx = if (arch.showBorders) OemCompatibilityHelper.dpToPx(this, arch.borderWidthDp) else 0
        p.previewLauncherCard.background = LauncherThemeApplier.roundedRect(tokens.surface, tokens.border, arch.cardRadiusDp * density, strokePx)
        p.previewLauncherTitle.setTextColor(tokens.textPrimary)
        p.previewLauncherTitle.typeface = tf
        p.previewLauncherSub.setTextColor(tokens.textSecondary)
        p.previewLauncherSub.typeface = tf

        p.previewLauncherBtn.background = LauncherThemeApplier.roundedRect(tokens.accent, 0, arch.buttonRadiusDp * density, 0)
        p.previewLauncherBtn.setTextColor(tokens.accentInk)
        p.previewLauncherBtn.typeface = tf

        p.previewLauncherChip.background = LauncherThemeApplier.roundedRect(tokens.surfaceElevated, tokens.border, arch.chipRadiusDp * density, OemCompatibilityHelper.dpToPx(this, 1))
        p.previewLauncherChip.setTextColor(tokens.textPrimary)
        p.previewLauncherChip.typeface = tf

        p.previewLauncherArchLabel.text = arch.labelVi
        p.previewLauncherArchLabel.setTextColor(tokens.textMuted)
        p.previewLauncherArchLabel.typeface = tf

        p.previewLauncherSwitchTrack.background = GradientDrawable().apply {
            setColor(tokens.accent)
            cornerRadius = 10f * density
        }
        p.previewLauncherSwitchThumb.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(tokens.accentInk)
        }
    }

    private fun commitAndHotReload(showToast: Boolean) {
        mainHandler.removeCallbacks(debouncedCommitRunnable)
        hasPendingCommit = false
        AppPrefs.styleConfig = currentConfig
        AppPrefs.discordUiConfig = currentUiConfig
        FloatCordThemeState.saveCurrent(currentThemeState)
        isSelfNotifying = true
        try {
            CordBubbleApp.instance.notifyStyleChanged()
        } finally {
            isSelfNotifying = false
        }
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
        binding.switchSafeModeStudio.isChecked = AppPrefs.isSafeModeEnabled
        isBindingControls = false
        if (SafetyRollbackManager.hasPendingRollback()) {
            mainHandler.removeCallbacks(rollbackTickRunnable)
            mainHandler.post(rollbackTickRunnable)
        } else {
            binding.rollbackBanner.rollbackBannerRoot.visibility = View.GONE
        }
    }

    override fun onPause() {
        if (hasPendingCommit) {
            commitAndHotReload(showToast = false)
        }
        super.onPause()
    }

    override fun onDestroy() {
        CordBubbleApp.instance.unregisterStyleListener(this)
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        previewChatBmp?.let { if (!it.isRecycled) it.recycle() }
        previewChatBmp = null
        super.onDestroy()
    }

    companion object {
        private const val PANE_THEME = "theme"
        private const val PANE_STYLE = "style"
        private const val PANE_BACKDROP = "backdrop"
        private const val PANE_STUDIO = "studio"
        private const val NAV_PLUGINS = "plugins"
        private const val NAV_SETTINGS = "settings"
    }
}
