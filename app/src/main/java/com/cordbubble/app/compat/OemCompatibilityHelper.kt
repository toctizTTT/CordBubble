package com.cordbubble.app.compat

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowManager
import java.util.Locale

object OemCompatibilityHelper {

    enum class OemFamily(val displayName: String) {
        XIAOMI_HYPEROS("Xiaomi / HyperOS"),
        XIAOMI_MIUI("Xiaomi / MIUI"),
        SAMSUNG("Samsung OneUI"),
        OPPO_COLOROS("Oppo / Realme / OnePlus"),
        VIVO("Vivo / iQOO"),
        HUAWEI_HONOR("Huawei / Honor"),
        PIXEL("Google Pixel"),
        AOSP("Android")
    }

    data class SafeScreenBounds(
        val totalWidth: Int,
        val totalHeight: Int,
        val safeLeft: Int,
        val safeTop: Int,
        val safeRight: Int,
        val safeBottom: Int
    ) {
        val usableWidth: Int get() = (safeRight - safeLeft).coerceAtLeast(100)
        val usableHeight: Int get() = (safeBottom - safeTop).coerceAtLeast(100)
    }

    fun detectOem(): OemFamily {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
        val combined = "$manufacturer $brand"
        return when {
            combined.contains("xiaomi") || combined.contains("redmi") || combined.contains("poco") -> {
                val hyperOs = getSystemProperty("ro.mi.os.version.name")
                if (hyperOs.isNotBlank()) OemFamily.XIAOMI_HYPEROS else OemFamily.XIAOMI_MIUI
            }
            combined.contains("samsung") -> OemFamily.SAMSUNG
            combined.contains("oppo") || combined.contains("realme") || combined.contains("oneplus") -> OemFamily.OPPO_COLOROS
            combined.contains("vivo") || combined.contains("iqoo") -> OemFamily.VIVO
            combined.contains("huawei") || combined.contains("honor") -> OemFamily.HUAWEI_HONOR
            combined.contains("google") -> OemFamily.PIXEL
            else -> OemFamily.AOSP
        }
    }

    fun hasOverlayPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun getSafeScreenBounds(context: Context): SafeScreenBounds {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val bounds: Rect = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            SafeScreenBounds(
                totalWidth = bounds.width(),
                totalHeight = bounds.height(),
                safeLeft = insets.left,
                safeTop = insets.top,
                safeRight = bounds.width() - insets.right,
                safeBottom = bounds.height() - insets.bottom
            )
        } else {
            val point = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(point)
            val statusBarH = getInternalDimenPx(context, "status_bar_height")
            val navBarH = getInternalDimenPx(context, "navigation_bar_height")
            val isLandscape = point.x > point.y
            SafeScreenBounds(
                totalWidth = point.x,
                totalHeight = point.y,
                safeLeft = 0,
                safeTop = statusBarH,
                safeRight = point.x - (if (isLandscape) navBarH else 0),
                safeBottom = point.y - (if (isLandscape) 0 else navBarH)
            )
        }
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startSafely(context, intent) { openAppDetailsSettings(context) }
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startSafely(context, intent) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startSafely(context, fallback) { openAppDetailsSettings(context) }
        }
    }

    fun openOemBackgroundSettings(context: Context) {
        val pkg = context.packageName
        val candidates = when (detectOem()) {
            OemFamily.XIAOMI_HYPEROS, OemFamily.XIAOMI_MIUI -> listOf(
                Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                    putExtra("extra_pkgname", pkg)
                },
                Intent().setComponent(
                    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                )
            )
            OemFamily.OPPO_COLOROS -> listOf(
                Intent().setComponent(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
                ),
                Intent().setComponent(
                    ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")
                ),
                Intent().setComponent(
                    ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
                )
            )
            OemFamily.VIVO -> listOf(
                Intent().setComponent(
                    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
                ),
                Intent().setComponent(
                    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                )
            )
            OemFamily.HUAWEI_HONOR -> listOf(
                Intent().setComponent(
                    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                ),
                Intent().setComponent(
                    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
                )
            )
            OemFamily.SAMSUNG -> listOf(
                Intent().setComponent(
                    ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")
                ),
                Intent().setComponent(
                    ComponentName("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")
                )
            )
            OemFamily.PIXEL, OemFamily.AOSP -> emptyList()
        }

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    return
                }
            } catch (_: Exception) {
                // Try next OEM candidate
            }
        }
        openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startSafely(context, intent)
    }

    fun dpToPx(context: Context, dp: Number): Int =
        (dp.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun startSafely(context: Context, intent: Intent, onFailure: (() -> Unit)? = null) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            onFailure?.invoke()
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun getInternalDimenPx(context: Context, name: String): Int {
        val resId = context.resources.getIdentifier(name, "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
    }

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
