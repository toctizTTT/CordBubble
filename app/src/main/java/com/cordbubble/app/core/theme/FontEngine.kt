package com.cordbubble.app.core.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import com.cordbubble.app.config.AppPrefs
import java.io.File
import java.io.FileOutputStream

/**
 * Local font engine supporting 4 built-in families + validated SAF .ttf / .otf imports.
 * Serves custom font to Discord Web over same-origin https://discord.com/__fc_local__/custom_font.<ext>
 * so CSP font-src 'self' never blocks it.
 */
object FontEngine {

    private const val DIR_NAME = "fonts"
    private const val MAX_FONT_BYTES = 8L * 1024L * 1024L

    @Volatile
    private var cachedTypeface: Typeface? = null
    @Volatile
    private var cachedKey: String = ""

    private fun fontDir(filesDir: File): File = File(filesDir, DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    fun getCustomFontFile(filesDir: File): File? {
        val ttf = File(fontDir(filesDir), "custom_font.ttf")
        if (ttf.exists() && ttf.length() > 0L) return ttf
        val otf = File(fontDir(filesDir), "custom_font.otf")
        if (otf.exists() && otf.length() > 0L) return otf
        return null
    }

    fun getCustomFontLocalUrl(filesDir: File): String? {
        val file = getCustomFontFile(filesDir) ?: return null
        val ver = AppPrefs.customFontVersion.takeIf { it > 0L } ?: file.lastModified()
        return "https://discord.com/__fc_local__/${file.name}?v=$ver"
    }

    fun hasCustomFont(filesDir: File): Boolean = getCustomFontFile(filesDir) != null

    fun getActiveTypeface(context: Context, family: String): Typeface {
        val key = "$family|${AppPrefs.customFontVersion}"
        val cur = cachedTypeface
        if (key == cachedKey && cur != null) return cur
        val tf = when (family.lowercase()) {
            "sans" -> Typeface.SANS_SERIF
            "serif" -> Typeface.SERIF
            "mono" -> Typeface.MONOSPACE
            "custom" -> {
                val f = getCustomFontFile(context.applicationContext.filesDir)
                if (f != null) {
                    try { Typeface.createFromFile(f) } catch (_: Exception) { Typeface.DEFAULT }
                } else {
                    Typeface.DEFAULT
                }
            }
            else -> Typeface.DEFAULT
        }
        cachedTypeface = tf
        cachedKey = key
        return tf
    }

    /**
     * Validates magic bytes, size (<=8 MB), and Typeface.createFromFile() before storing.
     */
    fun importFontFromUri(context: Context, uri: Uri): Boolean {
        val appContext = context.applicationContext
        val probe = File(appContext.cacheDir, "font_probe.tmp")
        return try {
            val mime = appContext.contentResolver.getType(uri).orEmpty().lowercase()
            var total = 0L
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(probe).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FONT_BYTES) throw IllegalArgumentException("too large")
                        out.write(buf, 0, n)
                    }
                }
            } ?: return false

            if (total < 16L) return false
            val header = ByteArray(4)
            probe.inputStream().use { it.read(header) }
            val isTtf = (header[0] == 0x00.toByte() && header[1] == 0x01.toByte() &&
                header[2] == 0x00.toByte() && header[3] == 0x00.toByte())
            val isTrue = (header[0] == 't'.code.toByte() && header[1] == 'r'.code.toByte() &&
                header[2] == 'u'.code.toByte() && header[3] == 'e'.code.toByte())
            val isOtf = (header[0] == 'O'.code.toByte() && header[1] == 'T'.code.toByte() &&
                header[2] == 'T'.code.toByte() && header[3] == 'O'.code.toByte())
            if (!isTtf && !isTrue && !isOtf) return false

            // Verify Android can actually parse the font before committing
            val parsed = Typeface.createFromFile(probe)
            if (parsed == null) return false

            val ext = if (isOtf || mime.contains("otf") || mime.contains("opentype")) "otf" else "ttf"
            val dir = fontDir(appContext.filesDir)
            File(dir, "custom_font.ttf").delete()
            File(dir, "custom_font.otf").delete()
            val dest = File(dir, "custom_font.$ext")
            probe.copyTo(dest, overwrite = true)
            AppPrefs.customFontExt = ext
            AppPrefs.customFontVersion = System.currentTimeMillis()
            cachedTypeface = parsed
            cachedKey = "custom|${AppPrefs.customFontVersion}"
            true
        } catch (_: Exception) {
            false
        } finally {
            probe.delete()
        }
    }

    fun clearCustomFont(filesDir: File) {
        val dir = fontDir(filesDir)
        File(dir, "custom_font.ttf").delete()
        File(dir, "custom_font.otf").delete()
        AppPrefs.customFontVersion = 0L
        cachedTypeface = null
        cachedKey = ""
    }
}
