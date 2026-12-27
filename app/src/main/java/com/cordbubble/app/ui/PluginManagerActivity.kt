package com.cordbubble.app.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.compat.InsetUtils
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.config.DiscordUiConfig
import com.cordbubble.app.core.patcher.PatchRulesRepository
import com.cordbubble.app.core.patcher.PluginCatalog
import com.cordbubble.app.core.patcher.PluginCategory
import com.cordbubble.app.databinding.ActivityPluginManagerBinding
import com.cordbubble.app.overlay.SwissCollapsibleRail
import com.google.android.material.materialswitch.MaterialSwitch
import org.json.JSONObject

class PluginManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPluginManagerBinding
    private var selectedCategory: PluginCategory? = null
    private var searchQuery: String = ""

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
                R.id.chipCatUi -> PluginCategory.UI
                R.id.chipCatUtility -> PluginCategory.UTILITY
                R.id.chipCatSystem -> PluginCategory.SYSTEM
                else -> null
            }
            renderPluginList()
        }

        updateRulesMetaLabel()
        renderPluginList()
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
            val sw = card.findViewById<MaterialSwitch>(R.id.switchPluginEnabled)

            val enabled = states[def.id] ?: def.defaultEnabled
            tvCat.text = def.category.labelVi
            tvName.text = def.name
            tvDesc.text = def.description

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
