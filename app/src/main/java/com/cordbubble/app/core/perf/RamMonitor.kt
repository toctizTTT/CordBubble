package com.cordbubble.app.core.perf

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import kotlin.math.roundToInt

enum class RamLevel {
    GREEN,
    YELLOW,
    RED
}

data class RamSnapshot(
    val totalPssMb: Int,
    val dalvikPssMb: Int,
    val nativeGraphicsPssMb: Int,
    val availDeviceMb: Int,
    val usedDeviceGb: Float,
    val totalDeviceGb: Float,
    val lowMemory: Boolean,
    val jsHeapMb: Int = -1
) {
    val level: RamLevel
        get() = when {
            lowMemory || totalPssMb > 280 -> RamLevel.RED
            totalPssMb >= 180 -> RamLevel.YELLOW
            else -> RamLevel.GREEN
        }

    val usedDevicePercent: Int
        get() = if (totalDeviceGb <= 0.01f) 0 else ((usedDeviceGb / totalDeviceGb) * 100f).roundToInt().coerceIn(0, 100)
}

/**
 * Real device & process RAM sampler (includes Chromium WebView shared memory via totalPss).
 * Never uses Runtime.getRuntime() as the primary metric.
 */
object RamMonitor {

    fun sample(context: Context, jsHeapMb: Int = -1): RamSnapshot {
        val mi = Debug.MemoryInfo()
        try {
            Debug.getMemoryInfo(mi)
        } catch (_: Exception) {
        }
        val totalPssMb = (mi.totalPss / 1024f).roundToInt().coerceAtLeast(0)
        val dalvikPssMb = (mi.dalvikPss / 1024f).roundToInt().coerceAtLeast(0)
        val graphicsKb = try {
            mi.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            0
        }
        val nativeGraphicsPssMb = ((mi.nativePss + graphicsKb) / 1024f).roundToInt().coerceAtLeast(0)

        var availMb = 0
        var totalGb = 0f
        var usedGb = 0f
        var lowMem = false
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                availMb = (info.availMem / (1024L * 1024L)).toInt().coerceAtLeast(0)
                val totalBytes = info.totalMem.coerceAtLeast(1L)
                totalGb = totalBytes / (1024f * 1024f * 1024f)
                usedGb = ((totalBytes - info.availMem).coerceAtLeast(0L)) / (1024f * 1024f * 1024f)
                lowMem = info.lowMemory
            }
        } catch (_: Exception) {
        }

        return RamSnapshot(
            totalPssMb = totalPssMb,
            dalvikPssMb = dalvikPssMb,
            nativeGraphicsPssMb = nativeGraphicsPssMb,
            availDeviceMb = availMb,
            usedDeviceGb = usedGb,
            totalDeviceGb = totalGb,
            lowMemory = lowMem,
            jsHeapMb = jsHeapMb
        )
    }
}
