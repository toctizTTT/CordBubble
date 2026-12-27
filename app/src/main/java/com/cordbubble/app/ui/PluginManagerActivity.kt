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
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val ok = CoreBridgeHelper.restoreFullBackupJson(raw)
            if (ok) {
                CordBubbleApp.instance.notifyStyleChanged()
                renderPluginList()
                Toast.makeText(this, R.string.msg_backup_restored, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.msg_backup_failed, Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.msg_backup_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val wallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val saved = AppPrefs.saveChatWallpaperFromUri(this, uri)
        if (saved != null) {
            AppPrefs.setPluginEnabled("CustomChatWallpaper", true)
            CordBubbleApp.instance.notifyStyleChanged()
            renderPluginList()
            Toast.makeText(this, R.string.msg_wallpaper_saved, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.msg_avatar_error, Toast.LENGTH_SHORT).show()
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
        binding.btnPluginDiagnostics.setOnClickListener { showDiagnosticsDialog() }
        binding.btnBackupExport.setOnClickListener {
            backupExportLauncher.launch("CordBubble-backup.json")
        }
        binding.btnBackupImport.setOnClickListener {
            backupImportLauncher.launch(arrayOf("application/json", "*/*"))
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
        renderPluginList()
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
        val colorOn = ContextCompat.getColor(this, R.color.brand_success)
        val colorOff = ContextCompat.getColor(this, R.color.text_muted)
        val colorSafe = ContextCompat.getColor(this, R.color.swiss_red)

        for (def in filtered) {
            val card = inflater.inflate(R.layout.item_plugin_card, container, false)
            val tvCat = card.findViewById<TextView>(R.id.tvPluginCategory)
            val tvStatus = card.findViewById<TextView>(R.id.tvPluginStatus)
            val tvName = card.findViewById<TextView>(R.id.tvPluginName)
            val tvDesc = card.findViewById<TextView>(R.id.tvPluginDesc)
            val btnConfig = card.findViewById<TextView>(R.id.btnPluginConfig)
            val sw = card.findViewById<MaterialSwitch>(R.id.switchPluginEnabled)

            val enabled = states[def.id] ?: def.defaultEnabled
            tvCat.text = def.category.labelVi
            tvName.text = def.name
            tvDesc.text = def.description
            btnConfig.visibility = if (def.hasSettings) View.VISIBLE else View.GONE
            btnConfig.setOnClickListener { showPluginSettingsDialog(def) }

            when {
                safeMode -> {
                    tvStatus.text = getString(R.string.plugins_status_safe)
                    tvStatus.setTextColor(colorSafe)
                }
                enabled -> {
                    tvStatus.text = getString(R.string.plugins_status_on)
                    tvStatus.setTextColor(colorOn)
                }
                else -> {
                    tvStatus.text = getString(R.string.plugins_status_off)
                    tvStatus.setTextColor(colorOff)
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
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 24, 40, 12)
                }
                val etFont = EditText(this).apply {
                    hint = "Phông chữ: system / sans / serif / mono"
                    setText(cur.optString("fontFamily", "system"))
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                val etRad = EditText(this).apply {
                    hint = "Độ bo góc (0 - 20 px)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(cur.optInt("messageRadiusPx", 8).toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                wrap.addView(etFont)
                wrap.addView(etRad)
                AlertDialog.Builder(this)
                    .setTitle(def.name)
                    .setView(wrap)
                    .setPositiveButton(R.string.btn_save) { _, _ ->
                        val fam = etFont.text.toString().trim().lowercase().takeIf { it in setOf("system", "sans", "serif", "mono") } ?: "system"
                        val rad = etRad.text.toString().toIntOrNull()?.coerceIn(0, 20) ?: 8
                        AppPrefs.updatePluginSettings {
                            it.put("fontFamily", fam)
                            it.put("messageRadiusPx", rad)
                        }
                        CordBubbleApp.instance.notifyStyleChanged()
                    }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show()
            }
            "CustomChatWallpaper" -> {
                val wrap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 24, 40, 12)
                }
                val etDim = EditText(this).apply {
                    hint = "Độ tối ảnh nền (0 - 90%)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(cur.optInt("wallpaperDimPercent", 55).toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                val etBlur = EditText(this).apply {
                    hint = "Độ mờ ảnh nền (0 - 16 px)"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText(cur.optInt("wallpaperBlurPx", 2).toString())
                    setTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_primary))
                    setHintTextColor(ContextCompat.getColor(this@PluginManagerActivity, R.color.text_muted))
                }
                wrap.addView(etDim)
                wrap.addView(etBlur)
                AlertDialog.Builder(this)
                    .setTitle(def.name)
                    .setView(wrap)
                    .setPositiveButton(R.string.btn_save) { _, _ ->
                        val dim = etDim.text.toString().toIntOrNull()?.coerceIn(0, 90) ?: 55
                        val blur = etBlur.text.toString().toIntOrNull()?.coerceIn(0, 16) ?: 2
                        AppPrefs.updatePluginSettings {
                            it.put("wallpaperDimPercent", dim)
                            it.put("wallpaperBlurPx", blur)
                        }
                        CordBubbleApp.instance.notifyStyleChanged()
                    }
                    .setNeutralButton("Chọn ảnh") { _, _ ->
                        wallpaperPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    .setNegativeButton("Xóa ảnh") { _, _ ->
                        AppPrefs.clearChatWallpaper()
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
            val text = try {
                if (rawJson.isBlank()) {
                    getString(R.string.diag_not_running)
                } else {
                    val obj = JSONObject(rawJson)
                    val statusObj = obj.optJSONObject("pluginStatus")
                    var matchedCount = 0
                    var missedCount = 0
                    if (statusObj != null) {
                        val keys = statusObj.keys()
                        while (keys.hasNext()) {
                            when (statusObj.optString(keys.next())) {
                                "matched" -> matchedCount++
                                "missed", "error" -> missedCount++
                            }
                        }
                    }
                    val stores = obj.optJSONArray("storesFound")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Đang chờ tải" }
                    val autoOff = obj.optJSONArray("autoDisabledPlugins")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Không có" }
                    val slots = obj.optJSONArray("mountedSlots")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { "Không có" }

                    buildString {
                        appendLine("Phiên bản cấu trúc: v${obj.optInt("schemaVersion", DiscordUiConfig.SCHEMA_VERSION)}")
                        appendLine("Bộ quy tắc hiện hành: v${obj.optInt("otaRulesVersion", 1)}")
                        appendLine("Chế độ an toàn: ${if (obj.optBoolean("safeMode")) "Đang bật" else "Tắt"}")
                        appendLine("Thời gian khởi động lõi: ${obj.optInt("bootTimeMs", 0)} ms")
                        appendLine("Số phần tử trên trang (DOM): ${obj.optInt("domNodes", 0)}")
                        appendLine("Trạng thái patch: $matchedCount khớp / $missedCount bỏ qua")
                        appendLine("Store Discord tìm thấy: $stores")
                        appendLine("Chunk / Mô-đun: ${obj.optInt("hookedChunks", 0)} / ${obj.optInt("seenModules", 0)}")
                        appendLine("Đã chặn đo lường (máy / trang): ${obj.optInt("nativeTelemetryBlocked", 0)} / ${obj.optInt("telemetryBlocked", 0)}")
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
}
