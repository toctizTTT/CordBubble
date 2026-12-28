package com.cordbubble.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.DiscordUiConfig
import com.cordbubble.app.core.patcher.CoreBridgeHelper
import com.cordbubble.app.core.patcher.PatchRulesRepository
import com.cordbubble.app.core.patcher.PluginCatalog
import com.cordbubble.app.core.patcher.PluginCategory
import com.cordbubble.app.core.patcher.PluginDefinition
import com.cordbubble.app.databinding.ActivityPluginManagerBinding
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.google.android.material.materialswitch.MaterialSwitch
import org.json.JSONObject

class PluginManagerActivity : AppCompatActivity(), CordBubbleApp.StyleChangeListener {

    private lateinit var binding: ActivityPluginManagerBinding
    private var selectedCategory: PluginCategory? = null
    private var searchQuery: String = ""
    private var livePluginStats: Map<String, JSONObject> = emptyMap()
    private var liveNativeTelemetryBlocked: Int = 0
    private var hasLiveStatsSnapshot: Boolean = false
    private var liveCoreBooted: Boolean = false
    private var liveBootErrors: String = ""
    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val backupExportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val payload = CoreBridgeHelper.buildFullBackupJson()
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, R.string.msg_backup_saved, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.msg_backup_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val backupImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        ioExecutor.execute {
            val raw = try {
                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            } catch (_: Exception) {
                ""
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (raw.isBlank()) {
                    Toast.makeText(this, R.string.msg_backup_failed, Toast.LENGTH_SHORT).show()
                    return@post
                }
                val res = CoreBridgeHelper.restoreFullBackupJsonWithScriptCheck(raw, allowUserScript = false)
                if (res.ok) {
                    CordBubbleApp.instance.notifyStyleChanged()
                    renderPluginList()
                    val pending = res.pendingUserScript
                    if (!pending.isNullOrBlank()) {
                        showBackupScriptWarningDialog(pending)
                    } else {
                        Toast.makeText(this, R.string.msg_backup_restored, Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this, R.string.msg_backup_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showBackupScriptWarningDialog(script: String) {
        val state = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
        val tokens = state.resolveTokens(this)
        val pad = com.cordbubble.app.compat.OemCompatibilityHelper.dpToPx(this, 16)
        val innerPad = com.cordbubble.app.compat.OemCompatibilityHelper.dpToPx(this, 10)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, innerPad, pad, innerPad)
            setBackgroundColor(tokens.canvas)
        }
        box.addView(TextView(this).apply {
            text = getString(R.string.dialog_script_warn_title)
            setTextColor(tokens.danger)
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = getString(R.string.dialog_script_warn_desc)
            setTextColor(tokens.textSecondary)
            textSize = 12.5f
            setPadding(0, innerPad / 2, 0, innerPad)
        })
        val codeText = if (script.length > 4000) script.take(4000) + "\n\n..." else script
        val codeView = TextView(this).apply {
            text = codeText
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 11f
            setTextColor(tokens.textPrimary)
            setPadding(innerPad, innerPad, innerPad, innerPad)
            background = com.cordbubble.app.core.theme.LauncherThemeApplier.roundedRect(
                tokens.surface,
                tokens.danger,
                com.cordbubble.app.compat.OemCompatibilityHelper.dpToPx(this@PluginManagerActivity, state.archetype.chipRadiusDp).toFloat(),
                com.cordbubble.app.compat.OemCompatibilityHelper.dpToPx(this@PluginManagerActivity, 1)
            )
        }
        box.addView(android.widget.ScrollView(this).apply {
            addView(codeView)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                com.cordbubble.app.compat.OemCompatibilityHelper.dpToPx(this@PluginManagerActivity, 180)
            )
        })
        val dialog = AlertDialog.Builder(this)
            .setView(box)
            .setCancelable(false)
            .setPositiveButton(R.string.btn_theme_only_skip_script) { _, _ ->
                Toast.makeText(this, R.string.msg_theme_script_skipped, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.btn_allow_run_script) { _, _ ->
                AppPrefs.userScriptText = script
                CordBubbleApp.instance.notifyStyleChanged()
                Toast.makeText(this, R.string.msg_theme_script_allowed, Toast.LENGTH_SHORT).show()
            }
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(tokens.textPrimary)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(tokens.danger)
    }

    private val wallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val curBlur = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent().wallpaper.chatBlurPx
        ioExecutor.execute {
            val saved = AppPrefs.saveChatWallpaperFromUri(this, uri, blurPx = curBlur)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (saved != null) {
                    AppPrefs.setPluginEnabled("CustomChatWallpaper", true)
                    CordBubbleApp.instance.notifyStyleChanged()
                    renderPluginList()
                    Toast.makeText(this, R.string.msg_wallpaper_saved, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPluginManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        InsetUtils.applySystemBarInsets(
            activity = this,
            topView = binding.pluginRoot,
            bottomView = binding.pluginRoot
        )

        setupRail()
        binding.btnBack.setOnClickListener { finish() }

        binding.switchPluginSafeMode.isChecked = AppPrefs.isSafeModeEnabled
        binding.switchPluginSafeMode.setOnCheckedChangeListener { _, checked ->
            AppPrefs.isSafeModeEnabled = checked
            if (!checked) {
                AppPrefs.coreBootCrashCount = 0
            }
            CordBubbleApp.instance.notifyStyleChanged()
            renderPluginList()
        }

        binding.btnQuickCss.setOnClickListener { showQuickCssDialog() }
        binding.btnSyncRules.setOnClickListener { syncRulesFromServer() }
        binding.btnPluginDiagnostics.setOnClickListener { refreshLiveStatsFromWebView(showAfter = true) }
        binding.btnBackupExport.setOnClickListener {
            backupExportLauncher.launch("FloatCord-backup.json")
        }
        binding.btnBackupImport.setOnClickListener {
            backupImportLauncher.launch(arrayOf("application/json", "*/*"))
        }
        binding.btnStartOverlayNow.setOnClickListener {
            if (android.provider.Settings.canDrawOverlays(this)) {
                com.cordbubble.app.service.BubbleOverlayService.start(this)
                binding.root.postDelayed({
                    if (!isFinishing && !isDestroyed) refreshLiveStatsFromWebView(showAfter = false)
                }, 1200L)
            } else {
                startActivity(Intent(this, OnboardingActivity::class.java))
            }
        }
        binding.btnDisableSafeModeNow.setOnClickListener {
            AppPrefs.isSafeModeEnabled = false
            AppPrefs.coreBootCrashCount = 0
            binding.switchPluginSafeMode.isChecked = false
            CordBubbleApp.instance.notifyStyleChanged()
            com.cordbubble.app.service.BubbleOverlayService.reloadWeb(this)
            binding.root.postDelayed({
                if (!isFinishing && !isDestroyed) refreshLiveStatsFromWebView(showAfter = false)
            }, 900L)
        }
        binding.btnReloadDiscordNow.setOnClickListener {
            liveBootErrors = ""
            com.cordbubble.app.service.BubbleOverlayService.reloadWeb(this)
            binding.root.postDelayed({
                if (!isFinishing && !isDestroyed) refreshLiveStatsFromWebView(showAfter = false)
            }, 1800L)
        }

        binding.etPluginSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString().orEmpty().trim().lowercase()
                renderPluginList()
            }
        })

        binding.chipGroupPluginCategory.setOnCheckedStateChangeListener { _, checkedIds ->
            if (checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            selectedCategory = when (checkedIds.first()) {
                R.id.chipCatPerformance -> PluginCategory.PERFORMANCE
                R.id.chipCatMessaging -> PluginCategory.MESSAGING
                R.id.chipCatUi -> PluginCategory.UI
                R.id.chipCatPrivacy -> PluginCategory.PRIVACY
                R.id.chipCatUtility -> PluginCategory.UTILITY
                R.id.chipCatSystem -> PluginCategory.SYSTEM
                else -> null
            }
            renderPluginList()
        }

        updateRulesMetaLabel()
        renderPluginList()
        CordBubbleApp.instance.registerStyleListener(this)
        com.cordbubble.app.core.theme.LauncherThemeApplier.apply(this, binding.root)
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
        binding.pluginRail.setSelected("plugins")
        binding.switchPluginSafeMode.isChecked = AppPrefs.isSafeModeEnabled
        updateRulesMetaLabel()
        refreshLiveStatsFromWebView(showAfter = false)
        renderPluginList()
    }

    private fun refreshLiveStatsFromWebView(showAfter: Boolean) {
        if (!CordBubbleApp.instance.isOverlayServiceRunning) {
            hasLiveStatsSnapshot = false
            liveCoreBooted = false
            liveBootErrors = ""
            livePluginStats = emptyMap()
            renderPluginList()
            if (showAfter) showDiagnosticsDialog()
            return
        }
        CordBubbleApp.instance.requestCoreDiagnostics { rawJson ->
            if (isFinishing || isDestroyed) return@requestCoreDiagnostics
            try {
                if (rawJson.isNotBlank()) {
                    val obj = JSONObject(rawJson)
                    liveNativeTelemetryBlocked = obj.optInt("nativeTelemetryBlocked", 0)
                    liveCoreBooted = obj.optBoolean("coreBooted", obj.has("pluginStats"))
                    val errArr = obj.optJSONArray("bootErrors")
                    liveBootErrors = if (errArr != null && errArr.length() > 0) {
                        (0 until errArr.length()).joinToString(" | ") { errArr.optString(it) }
                    } else ""
                    val statsObj = obj.optJSONObject("pluginStats")
                    val map = mutableMapOf<String, JSONObject>()
                    if (statsObj != null) {
                        val keys = statsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            statsObj.optJSONObject(k)?.let { map[k] = it }
                        }
                    }
                    livePluginStats = map
                    hasLiveStatsSnapshot = true
                }
            } catch (_: Exception) {
            }
            renderPluginList()
            if (showAfter) showDiagnosticsDialog()
        }
    }

    private fun setupRail() {
        binding.pluginRail.setDestinations(
            destinations = listOf(
                SwissCollapsibleRail.Destination("home", getString(R.string.rail_home), R.drawable.ic_home_swiss),
                SwissCollapsibleRail.Destination("pinned", getString(R.string.rail_pinned), R.drawable.ic_pin_outline),
                SwissCollapsibleRail.Destination("plugins", getString(R.string.rail_plugins), R.drawable.ic_grid_plugins),
                SwissCollapsibleRail.Destination("customize", getString(R.string.rail_customize), R.drawable.ic_palette),
                SwissCollapsibleRail.Destination("settings", getString(R.string.rail_settings), R.drawable.ic_settings)
            ),
            initialSelectedId = "plugins"
        ) { id ->
            when (id) {
                "home" -> {
                    startActivity(Intent(this, OnboardingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }
                "pinned" -> {
                    startActivity(Intent(this, PinnedChannelsActivity::class.java))
                    finish()
                }
                "plugins" -> Unit
                "customize" -> {
                    startActivity(Intent(this, BubbleCustomizeActivity::class.java))
                    finish()
                }
                "settings" -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    finish()
                }
            }
        }
    }

    private fun updateRulesMetaLabel() {
        val ver = PatchRulesRepository.getActiveRulesVersion(this)
        val enabledCount = AppPrefs.getEnabledPluginsMap().count { it.value }
        binding.tvRulesMeta.text = "Bộ quy tắc: v$ver  •  Tiện ích bật: $enabledCount/${PluginCatalog.ALL.size}"
    }

    private fun renderPluginList() {
        val container = binding.pluginListContainer
        container.removeAllViews()
        val states = AppPrefs.getEnabledPluginsMap()
        val safeMode = AppPrefs.isSafeModeEnabled
        val inflater = LayoutInflater.from(this)

        val filtered = PluginCatalog.ALL.filter { def ->
            val matchCat = (selectedCategory == null || def.category == selectedCategory)
            val matchSearch = searchQuery.isEmpty() ||
                def.name.lowercase().contains(searchQuery) ||
                def.description.lowercase().contains(searchQuery) ||
                def.id.lowercase().contains(searchQuery)
            matchCat && matchSearch
        }

        binding.tvPluginsEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        val overlayOnline = CordBubbleApp.instance.isOverlayServiceRunning
        binding.bannerOverlayOffline.visibility = if (!overlayOnline) View.VISIBLE else View.GONE
        binding.bannerSafeModeOn.visibility = if (safeMode) View.VISIBLE else View.GONE
        binding.bannerCoreNotBooted.visibility =
            if (overlayOnline && !safeMode && hasLiveStatsSnapshot && !liveCoreBooted) View.VISIBLE else View.GONE
        if (binding.bannerCoreNotBooted.visibility == View.VISIBLE) {
            binding.tvCoreBootErrorDetail.text = if (liveBootErrors.isNotBlank()) {
                "Lõi JS chưa nạp xong: $liveBootErrors"
            } else {
                "Khung chat đang tải trang Discord (chưa hoàn tất gắn lõi tối ưu). Bấm Nạp lại nếu chờ lâu."
            }
        }
        val colorOn = ContextCompat.getColor(this, R.color.brand_success)
        val colorOff = ContextCompat.getColor(this, R.color.text_muted)
        val colorSafe = ContextCompat.getColor(this, R.color.swiss_red)

        for (def in filtered) {
            val card = inflater.inflate(R.layout.item_plugin_card, container, false)
            val tvCat = card.findViewById<TextView>(R.id.tvPluginCategory)
            val tvStatus = card.findViewById<TextView>(R.id.tvPluginStatus)
            val tvName = card.findViewById<TextView>(R.id.tvPluginName)
            val tvDesc = card.findViewById<TextView>(R.id.tvPluginDesc)
            val tvProof = card.findViewById<TextView>(R.id.tvPluginRuntimeProof)
            val btnConfig = card.findViewById<TextView>(R.id.btnPluginConfig)
            val sw = card.findViewById<MaterialSwitch>(R.id.switchPluginEnabled)

            val enabled = states[def.id] ?: def.defaultEnabled
            tvCat.text = def.category.labelVi
            tvName.text = def.name
            tvDesc.text = def.description
            btnConfig.visibility = if (def.hasSettings) View.VISIBLE else View.GONE
            btnConfig.setOnClickListener { showPluginSettingsDialog(def) }

            val colorWarn = android.graphics.Color.parseColor("#F59E0B")
            when {
                safeMode -> {
                    tvStatus.text = getString(R.string.plugins_stat_pending_chat)
                    tvStatus.setTextColor(colorOff)
                    tvProof.visibility = View.VISIBLE
                    tvProof.text = getString(R.string.plugins_banner_safe_mode)
                    tvProof.setTextColor(colorOff)
                }
                !enabled -> {
                    tvStatus.text = getString(R.string.plugins_status_off)
                    tvStatus.setTextColor(colorOff)
                    tvProof.text = ""
                    tvProof.visibility = View.GONE
                }
                !hasLiveStatsSnapshot || !overlayOnline -> {
                    tvStatus.text = getString(R.string.plugins_stat_pending_chat)
                    tvStatus.setTextColor(colorOff)
                    tvProof.visibility = View.VISIBLE
                    tvProof.text = getString(R.string.plugins_stat_offline)
                    tvProof.setTextColor(colorOff)
                }
                !liveCoreBooted -> {
                    tvStatus.text = "Đang chờ nạp lõi"
                    tvStatus.setTextColor(colorWarn)
                    tvProof.visibility = View.VISIBLE
                    tvProof.text = if (liveBootErrors.isNotBlank()) liveBootErrors else "Trang Discord đang tải hoặc chưa đăng nhập"
                    tvProof.setTextColor(colorWarn)
                }
                else -> {
                    tvProof.visibility = View.VISIBLE
                    val st = livePluginStats[def.id]
                    val code = st?.optString("status", "FAILED") ?: "FAILED"
                    val hits = st?.optInt("hits", 0) ?: 0
                    val detail = st?.optString("detail", "").orEmpty()
                    val extraTel = if (def.id == "NoClientTelemetry" && liveNativeTelemetryBlocked > 0) {
                        " · Máy chặn $liveNativeTelemetryBlocked"
                    } else ""
                    when (code) {
                        "ACTIVE" -> {
                            tvStatus.text = "● ${getString(R.string.plugins_stat_active)}"
                            tvStatus.setTextColor(colorOn)
                            tvProof.text = if (detail.isNotBlank()) "$detail$extraTel" else "Đang chạy ($hits)$extraTel"
                            tvProof.setTextColor(colorOn)
                        }
                        "WAITING" -> {
                            tvStatus.text = "● ${getString(R.string.plugins_stat_waiting)}"
                            tvStatus.setTextColor(colorWarn)
                            tvProof.text = if (detail.isNotBlank()) detail else "Chưa khớp điều kiện trên trang này"
                            tvProof.setTextColor(colorWarn)
                        }
                        else -> {
                            tvStatus.text = "● ${getString(R.string.plugins_stat_failed)}"
                            tvStatus.setTextColor(colorSafe)
                            tvProof.text = if (detail.isNotBlank()) detail else "Không nạp được trong trang Discord hiện tại"
                            tvProof.setTextColor(colorSafe)
                        }
                    }
                }
            }

            sw.isChecked = enabled
            sw.isEnabled = !safeMode
            sw.setOnCheckedChangeListener { _, checked ->
                AppPrefs.setPluginEnabled(def.id, checked)
                if (def.id == "NoClientTelemetry") {
                    AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(telemetryBlockEnabled = checked)
                } else if (def.id == "NativeMarkAsRead") {
                    AppPrefs.discordUiConfig = AppPrefs.discordUiConfig.copy(quickScrollPluginEnabled = checked)
                } else if (def.id == "PrivacyBlurMode") {
                    AppPrefs.updatePluginSettings { it.put("privacyBlurActive", checked) }
                } else if (def.id == "ReadOnlyLock") {
                    AppPrefs.updatePluginSettings { it.put("readOnlyLockActive", checked) }
                }
                if (safeMode) {
                    tvStatus.text = getString(R.string.plugins_status_safe)
                    tvStatus.setTextColor(colorSafe)
                } else if (checked) {
                    tvStatus.text = getString(R.string.plugins_status_on)
                    tvStatus.setTextColor(colorOn)
                } else {
                    tvStatus.text = getString(R.string.plugins_status_off)
                    tvStatus.setTextColor(colorOff)
                }
                updateRulesMetaLabel()
                CordBubbleApp.instance.notifyStyleChanged()
                if (CordBubbleApp.instance.isOverlayServiceRunning) {
                    binding.root.postDelayed({
                        if (!isFinishing && !isDestroyed) refreshLiveStatsFromWebView(showAfter = false)
                    }, 350L)
                }
            }

            container.addView(card)
        }
        updateRulesMetaLabel()
    }

    private fun showPluginSettingsDialog(def: PluginDefinition) {
        val cur = AppPrefs.getPluginSettingsObject()
        when (def.id) {
            "DoubleTapAction" -> showSingleInputDialog(
                title = def.name,
                hint = "Emoji phản ứng nhanh (ví dụ: 👍, ❤️, 😂)",
                initial = cur.optString("quickReactEmoji", "👍")
            ) { v ->
                AppPrefs.updatePluginSettings { it.put("quickReactEmoji", v.trim().ifBlank { "👍" }) }
            }
            "NoReplyMention" -> showSingleInputDialog(
                title = def.name,
                hint = "Danh sách ngoại lệ cách nhau bằng dấu phẩy",
                initial = cur.optString("noReplyMentionExceptions", "")
            ) { v ->
                AppPrefs.updatePluginSettings { it.put("noReplyMentionExceptions", v.trim()) }
            }
            "QuickMacros" -> showSingleInputDialog(
                title = def.name,
                hint = "JSON phím tắt (ví dụ: {\";ok\":\"Ok bạn ơi!\"})",
                initial = cur.optString("quickMacros", "{}"),
                multiline = true
            ) { v ->
                try {
                    JSONObject(v)
                    AppPrefs.updatePluginSettings { it.put("quickMacros", v.trim()) }
                } catch (_: Exception) {
                    Toast.makeText(this, "Định dạng JSON chưa đúng.", Toast.LENGTH_SHORT).show()
                }
            }
            "KeywordHighlighter" -> showSingleInputDialog(
                title = def.name,
                hint = "Từ khóa cần báo (cách nhau bằng dấu phẩy)",
                initial = cur.optString("keywords", "")
            ) { v ->
                AppPrefs.updatePluginSettings { it.put("keywords", v.trim()) }
            }
            "HideBlockedMessages" -> showSingleInputDialog(
                title = def.name,
                hint = "Tên hoặc ID muốn ẩn riêng (cách nhau bằng dấu phẩy)",
                initial = cur.optString("softIgnoreList", "")
            ) { v ->
                AppPrefs.updatePluginSettings { it.put("softIgnoreList", v.trim()) }
            }
            "LocalNicknames" -> showSingleInputDialog(
                title = def.name,
                hint = "JSON biệt danh (ví dụ: {\"ten_cu\":\"Biệt danh\"})",
                initial = cur.optString("localNicknames", "{}"),
                multiline = true
            ) { v ->
                try {
                    JSONObject(v)
                    AppPrefs.updatePluginSettings { it.put("localNicknames", v.trim()) }
                } catch (_: Exception) {
                    Toast.makeText(this, "Định dạng JSON chưa đúng.", Toast.LENGTH_SHORT).show()
                }
            }
            "CustomTimestamps" -> {
                val labels = arrayOf("24 giờ (HH:mm DD/MM)", "Tương đối (5p trước, 2g trước)")
                val selected = if (cur.optString("timestampMode", "24h") == "relative") 1 else 0
                AlertDialog.Builder(this)
                    .setTitle(def.name)
                    .setSingleChoiceItems(labels, selected) { dlg, idx ->
                        AppPrefs.updatePluginSettings { it.put("timestampMode", if (idx == 1) "relative" else "24h") }
                        CordBubbleApp.instance.notifyStyleChanged()
                        dlg.dismiss()
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show()
            }
            "TypographyControl" -> {
                val curTheme = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
                val hasCustomFont = com.cordbubble.app.core.theme.FontEngine.hasCustomFont(AppPrefs.appFilesDir())
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 24, 40, 12)
                }
                val etFont = EditText(this).apply {
                    hint = if (hasCustomFont) "Phông chữ: system / sans / serif / mono / custom" else "Phông chữ: system / sans / serif / mono"
                    setText(curTheme.font.family)
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                val etRad = EditText(this).apply {
                    hint = "Độ bo góc (0 - 20 px)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(curTheme.font.messageRadiusPx.toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                wrap.addView(etFont)
                wrap.addView(etRad)
                AlertDialog.Builder(this)
                    .setTitle(def.name)
                    .setView(wrap)
                    .setPositiveButton(R.string.btn_save) { _, _ ->
                        val allowedFonts = if (hasCustomFont) {
                            setOf("system", "sans", "serif", "mono", "custom")
                        } else {
                            setOf("system", "sans", "serif", "mono")
                        }
                        val fam = etFont.text.toString().trim().lowercase().takeIf { it in allowedFonts } ?: "system"
                        val rad = etRad.text.toString().toIntOrNull()?.coerceIn(0, 20) ?: 8
                        val nextState = curTheme.copy(
                            font = curTheme.font.copy(family = fam, messageRadiusPx = rad).clamped()
                        )
                        com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(nextState)
                        CordBubbleApp.instance.notifyStyleChanged()
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show()
            }
            "CustomChatWallpaper" -> {
                val curTheme = com.cordbubble.app.core.theme.FloatCordThemeState.loadCurrent()
                val oldBlur = curTheme.wallpaper.chatBlurPx
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 24, 40, 12)
                }
                val etDim = EditText(this).apply {
                    hint = "Độ tối ảnh nền (0 - 85%)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(curTheme.wallpaper.chatDimPercent.toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                val etBlur = EditText(this).apply {
                    hint = "Độ mờ ảnh nền (0 - 16 px)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(oldBlur.toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                wrap.addView(etDim)
                wrap.addView(etBlur)
                AlertDialog.Builder(this)
                    .setTitle(def.name)
                    .setView(wrap)
                    .setPositiveButton(R.string.btn_save) { _, _ ->
                        val dim = etDim.text.toString().toIntOrNull()?.coerceIn(0, 85) ?: 60
                        val blur = etBlur.text.toString().toIntOrNull()?.coerceIn(0, 16) ?: 2
                        val nextState = curTheme.copy(
                            wallpaper = curTheme.wallpaper.copy(chatDimPercent = dim, chatBlurPx = blur).clamped()
                        )
                        com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(nextState)
                        if (blur != oldBlur) {
                            com.cordbubble.app.core.theme.WallpaperEngine.reblurChatWallpaperAsync(this, blur) {
                                CordBubbleApp.instance.notifyStyleChanged()
                            }
                        } else {
                            CordBubbleApp.instance.notifyStyleChanged()
                        }
                    }
                    .setNeutralButton("Chọn ảnh") { _, _ ->
                        wallpaperPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    .setNegativeButton("Xóa ảnh") { _, _ ->
                        AppPrefs.clearChatWallpaper()
                        val cleared = curTheme.copy(
                            wallpaper = curTheme.wallpaper.copy(chatBlurPx = 0).clamped()
                        )
                        com.cordbubble.app.core.theme.FloatCordThemeState.saveCurrent(cleared)
                        AppPrefs.setPluginEnabled("CustomChatWallpaper", false)
                        CordBubbleApp.instance.notifyStyleChanged()
                        renderPluginList()
                        Toast.makeText(this, R.string.msg_wallpaper_cleared, Toast.LENGTH_SHORT).show()
                    }
                    .show()
            }
        }
    }

    private fun showSingleInputDialog(
        title: String,
        hint: String,
        initial: String,
        multiline: Boolean = false,
        onSave: (String) -> Unit
    ) {
        val input = EditText(this).apply {
            setText(initial)
            this.hint = hint
            if (multiline) {
                minLines = 4
                maxLines = 10
            }
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
            setPadding(36, 28, 36, 28)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                onSave(input.text?.toString().orEmpty())
                CordBubbleApp.instance.notifyStyleChanged()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun showQuickCssDialog() {
        val input = EditText(this).apply {
            setText(AppPrefs.quickCssText)
            hint = getString(R.string.quick_css_hint)
            minLines = 6
            maxLines = 12
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
            setPadding(36, 28, 36, 28)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.quick_css_title)
            .setView(input)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                AppPrefs.quickCssText = input.text?.toString().orEmpty()
                CordBubbleApp.instance.notifyStyleChanged()
                Toast.makeText(this, R.string.quick_css_saved, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.btn_clear) { _, _ ->
                AppPrefs.quickCssText = ""
                CordBubbleApp.instance.notifyStyleChanged()
                Toast.makeText(this, R.string.quick_css_cleared, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun syncRulesFromServer() {
        binding.btnSyncRules.isEnabled = false
        Toast.makeText(this, R.string.ota_sync_loading, Toast.LENGTH_SHORT).show()
        PatchRulesRepository.syncFromGitHub(this) { ok, _, message ->
            if (isFinishing || isDestroyed) return@syncFromGitHub
            binding.btnSyncRules.isEnabled = true
            updateRulesMetaLabel()
            if (ok) CordBubbleApp.instance.notifyStyleChanged()
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDiagnosticsDialog() {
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
            CordBubbleApp.instance.requestWebViewVerify { verifyRaw ->
                if (isFinishing || isDestroyed) return@requestWebViewVerify
                val text = try {
                    if (rawJson.isBlank()) {
                        getString(R.string.diag_not_running)
                    } else {
                        val obj = JSONObject(rawJson)
                        val statsObj = obj.optJSONObject("pluginStats")
                        var activeCnt = 0
                        var waitingCnt = 0
                        var failedCnt = 0
                        if (statsObj != null) {
                            val keys = statsObj.keys()
                            while (keys.hasNext()) {
                                val st = statsObj.optJSONObject(keys.next())?.optString("status", "")
                                when (st) {
                                    "ACTIVE" -> activeCnt++
                                    "WAITING" -> waitingCnt++
                                    "FAILED" -> failedCnt++
                                }
                            }
                        }
                        val vObj = try { if (verifyRaw.isNotBlank()) JSONObject(verifyRaw) else JSONObject() } catch (_: Exception) { JSONObject() }
                        val stores = obj.optJSONArray("storesFound")?.let { arr ->
                            (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                        }.orEmpty().ifBlank { "Chưa tìm thấy" }
                        val autoOff = obj.optJSONArray("autoDisabledPlugins")?.let { arr ->
                            (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                        }.orEmpty().ifBlank { "Không có" }

                        val coreBooted = obj.optBoolean("coreBooted", obj.has("pluginStats"))
                        val errArr = obj.optJSONArray("bootErrors")
                        val bootErrText = if (errArr != null && errArr.length() > 0) {
                            (0 until errArr.length()).joinToString(" | ") { errArr.optString(it) }
                        } else ""
                        val rtRaw = obj.optString("realtimeMode", CordBubbleApp.instance.lastRealtimeMode)
                        val rtLabel = when (rtRaw) {
                            "flux" -> "FluxDispatcher"
                            "dom_observer" -> "Dự phòng DOM"
                            else -> "Chưa sẵn sàng"
                        }
                        val brEvents = obj.optInt("bridgeEventsReceived", CordBubbleApp.instance.bridgeEventsReceived)
                        val lastSrc = obj.optString("lastNotifSource", CordBubbleApp.instance.lastNotifSource)
                        val lastTs = obj.optLong("lastNotifTimeMs", CordBubbleApp.instance.lastNotifTimeMs)
                        val lastNotifLine = if (lastTs > 0L) {
                            val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(lastTs))
                            "$fmt (${lastSrc.ifBlank { "unknown" }})"
                        } else "Chưa nhận tin nào"

                        buildString {
                            appendLine("Lõi tối ưu JS: ${if (coreBooted) "Đã nạp" else "Chưa nạp"}${if (bootErrText.isNotBlank()) " ($bootErrText)" else ""}")
                            appendLine("Bắt tin nhắn thời gian thực: $rtLabel")
                            appendLine("Cầu nối JS → Ứng dụng: Hoạt động (đã nhận $brEvents sự kiện)")
                            appendLine("Thông báo tin thật gần nhất: $lastNotifLine")
                            appendLine("Tiện ích thực tế: $activeCnt chạy · $waitingCnt chờ · $failedCnt lỗi")
                            appendLine("Store Discord tìm thấy: $stores")
                            appendLine("Chặn đo lường (máy / JS): ${obj.optInt("nativeTelemetryBlocked", 0)} / ${obj.optInt("telemetryBlocked", 0)}")
                            appendLine("Tiện ích tự ngắt lỗi: $autoOff")
                            appendLine("Lỗi JS ghi nhận: ${obj.optInt("errorCount", 0)}")
                            appendLine()
                            appendLine("--- Kiểm tra ảnh nền & CSS thật ---")
                            val vErr = vObj.optString("error", "")
                            if (vErr.isNotBlank()) {
                                append("Lỗi đo: $vErr")
                            } else {
                                appendLine("Ảnh nền: ${if (vObj.optBoolean("wallEnabled")) "Bật" else "Tắt"} (${vObj.optString("wallFetchStatus", "none")}, ${vObj.optInt("wallBytes", 0)} byte)")
                                appendLine("Bị lớp con che nền: ${if (vObj.optBoolean("blockedWallByChild")) "CÓ (LỖI)" else "Không"}")
                                appendLine("Họa tiết: ${vObj.optString("pattern", "NONE")}")
                                appendLine("Biến --background-base-lower: ${vObj.optString("bgBaseLowerVar", "-")}")
                                appendLine("Biến --fc-canvas: ${vObj.optString("fcCanvasVar", "-")}")
                                appendLine("Nền chat_: ${vObj.optJSONObject("chat")?.optString("bgColor", "-") ?: "-"}")
                                appendLine("Nền messagesWrapper_: ${vObj.optJSONObject("messagesWrapper")?.optString("bgColor", "-") ?: "-"}")
                                appendLine("Nền scroller_: ${vObj.optJSONObject("scroller")?.optString("bgColor", "-") ?: "-"}")
                                val heap = vObj.optInt("jsHeapMb", -1)
                                if (heap >= 0) appendLine("JS Heap trang Discord: $heap MB")
                                append("Phông chữ tin nhắn: ${vObj.optString("fontFamily", "-").take(40)}")
                            }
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
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
