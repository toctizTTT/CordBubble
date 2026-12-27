package com.cordbubble.app.core.patcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cordbubble.app.config.AppPrefs
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads selector & patch rules with safe offline fallback:
 * 1. Cached remote rules from GitHub (patches/rules.json) if valid.
 * 2. Bundled assets/default_rules.json.
 */
object PatchRulesRepository {

    private const val REMOTE_RULES_URL =
        "https://raw.githubusercontent.com/toctizTTT/CordBubble/main/patches/rules.json"
    private const val ASSET_RULES_FILE = "default_rules.json"
    private const val CONNECT_TIMEOUT_MS = 7_000
    private const val READ_TIMEOUT_MS = 7_000

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isSyncing = AtomicBoolean(false)

    fun getActiveRulesJson(context: Context): String {
        val cached = AppPrefs.cachedOtaRulesJson
        if (isValidRulesJson(cached)) return cached!!
        return loadBundledRules(context)
    }

    fun getActiveRulesVersion(context: Context): Int {
        return try {
            JSONObject(getActiveRulesJson(context)).optInt("rulesVersion", 1)
        } catch (_: Exception) {
            1
        }
    }

    fun syncFromGitHub(
        context: Context,
        onResult: (ok: Boolean, version: Int, message: String) -> Unit
    ) {
        if (!isSyncing.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(REMOTE_RULES_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", "CordBubble-Android")
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (!isValidRulesJson(raw)) {
                    throw IllegalArgumentException("Invalid rules schema")
                }
                val ver = JSONObject(raw).optInt("rulesVersion", 1)
                AppPrefs.cachedOtaRulesJson = raw
                AppPrefs.lastOtaRulesSyncMs = System.currentTimeMillis()
                mainHandler.post {
                    onResult(true, ver, "Đã cập nhật bộ quy tắc mới (v$ver).")
                }
            } catch (_: Exception) {
                val fallbackVer = getActiveRulesVersion(appContext)
                mainHandler.post {
                    onResult(false, fallbackVer, "Không tải được quy tắc mới, tiếp tục dùng bản dự phòng (v$fallbackVer).")
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
                isSyncing.set(false)
            }
        }
    }

    fun isValidRulesJson(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw.length > 64_000) return false
        return try {
            val obj = JSONObject(raw)
            obj.has("rulesVersion") && obj.optJSONObject("selectors") != null
        } catch (_: Exception) {
            false
        }
    }

    private fun loadBundledRules(context: Context): String {
        return try {
            context.assets.open(ASSET_RULES_FILE).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            """{"rulesVersion":1,"selectors":{}}"""
        }
    }
}
