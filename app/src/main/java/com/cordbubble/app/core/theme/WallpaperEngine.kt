package com.cordbubble.app.core.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.cordbubble.app.config.AppPrefs
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * Lightweight wallpaper & procedural pattern engine (Android 9–15, zero realtime GPU blur!).
 * - Downscales picked images to max 1440px JPEG Q=80 in filesDir/wallpapers/.
 * - Runs pure Kotlin StackBlur ONCE during save onto a <=720px copy for Launcher wallpaper.
 * - PatternDrawable uses tiny repeating BitmapShader tiles (<4 KB RAM, 0 allocs in draw()).
 */
object WallpaperEngine {

    private const val DIR_NAME = "wallpapers"
    private const val FILE_LAUNCHER = "launcher_wallpaper.jpg"
    private const val FILE_LAUNCHER_BLUR = "launcher_wallpaper_blurred.jpg"
    private const val FILE_CHAT = "chat_wallpaper.jpg"
    private const val FILE_CHAT_BLUR = "chat_wallpaper_blurred.jpg"
    private const val MAX_DIM = 1440
    private const val MAX_BLUR_DIM = 720

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var cachedLauncherBmp: Bitmap? = null
    @Volatile
    private var cachedLauncherKey: String = ""

    private fun wallDir(filesDir: File): File = File(filesDir, DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    fun getChatWallpaperFile(filesDir: File, blurred: Boolean = false): File? {
        val dir = wallDir(filesDir)
        if (blurred) {
            val blurFile = File(dir, FILE_CHAT_BLUR)
            if (blurFile.exists() && blurFile.length() > 0L) return blurFile
        }
        return File(dir, FILE_CHAT).takeIf { it.exists() && it.length() > 0L }
    }

    fun getLauncherWallpaperFile(filesDir: File, blurred: Boolean): File? {
        val target = File(wallDir(filesDir), if (blurred) FILE_LAUNCHER_BLUR else FILE_LAUNCHER)
        if (target.exists() && target.length() > 0L) return target
        val fallback = File(wallDir(filesDir), FILE_LAUNCHER)
        return fallback.takeIf { it.exists() && it.length() > 0L }
    }

    fun saveLauncherWallpaperFromUri(
        context: Context,
        uri: Uri,
        blurPx: Int,
        syncToChat: Boolean = false,
        chatBlurPx: Int = blurPx
    ): String? {
        val filesDir = context.applicationContext.filesDir
        val bmp = decodeDownscaled(context, uri, MAX_DIM) ?: return null
        return try {
            val dir = wallDir(filesDir)
            val mainFile = File(dir, FILE_LAUNCHER)
            FileOutputStream(mainFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            }
            if (syncToChat) {
                val chatFile = File(dir, FILE_CHAT)
                mainFile.copyTo(chatFile, overwrite = true)
                writeBlurredCopy(bmp, File(dir, FILE_CHAT_BLUR), chatBlurPx)
                AppPrefs.chatWallpaperPath = chatFile.absolutePath
                AppPrefs.chatWallpaperVersion = System.currentTimeMillis()
            }
            writeBlurredCopy(bmp, File(dir, FILE_LAUNCHER_BLUR), blurPx)
            bmp.recycle()
            cachedLauncherBmp?.let { if (!it.isRecycled) it.recycle() }
            cachedLauncherBmp = null
            cachedLauncherKey = ""
            AppPrefs.launcherWallpaperVersion = System.currentTimeMillis()
            mainFile.absolutePath
        } catch (_: Exception) {
            if (!bmp.isRecycled) bmp.recycle()
            null
        }
    }

    fun saveChatWallpaperFromUri(context: Context, uri: Uri, blurPx: Int = 0): String? {
        val filesDir = context.applicationContext.filesDir
        val bmp = decodeDownscaled(context, uri, MAX_DIM) ?: return null
        return try {
            val dir = wallDir(filesDir)
            val chatFile = File(dir, FILE_CHAT)
            FileOutputStream(chatFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            }
            writeBlurredCopy(bmp, File(dir, FILE_CHAT_BLUR), blurPx)
            bmp.recycle()
            AppPrefs.chatWallpaperPath = chatFile.absolutePath
            AppPrefs.chatWallpaperVersion = System.currentTimeMillis()
            chatFile.absolutePath
        } catch (_: Exception) {
            if (!bmp.isRecycled) bmp.recycle()
            null
        }
    }

    fun reblurLauncherWallpaperAsync(context: Context, blurPx: Int, onDone: () -> Unit) {
        val filesDir = context.applicationContext.filesDir
        executor.execute {
            val srcFile = File(wallDir(filesDir), FILE_LAUNCHER)
            if (srcFile.exists() && srcFile.length() > 0L) {
                try {
                    val bmp = BitmapFactory.decodeFile(srcFile.absolutePath)
                    if (bmp != null) {
                        writeBlurredCopy(bmp, File(wallDir(filesDir), FILE_LAUNCHER_BLUR), blurPx)
                        bmp.recycle()
                        cachedLauncherBmp?.let { if (!it.isRecycled) it.recycle() }
                        cachedLauncherBmp = null
                        cachedLauncherKey = ""
                        AppPrefs.launcherWallpaperVersion = System.currentTimeMillis()
                    }
                } catch (_: Exception) {
                }
            }
            mainHandler.post(onDone)
        }
    }

    fun reblurChatWallpaperAsync(context: Context, blurPx: Int, onDone: () -> Unit) {
        val filesDir = context.applicationContext.filesDir
        executor.execute {
            val srcFile = File(wallDir(filesDir), FILE_CHAT)
            if (srcFile.exists() && srcFile.length() > 0L) {
                try {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(srcFile.absolutePath, opts)
                    var sample = 1
                    while (max(opts.outWidth / sample, opts.outHeight / sample) > MAX_BLUR_DIM * 2) {
                        sample *= 2
                    }
                    val bmp = BitmapFactory.decodeFile(
                        srcFile.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                    if (bmp != null) {
                        writeBlurredCopy(bmp, File(wallDir(filesDir), FILE_CHAT_BLUR), blurPx)
                        bmp.recycle()
                        AppPrefs.chatWallpaperVersion = System.currentTimeMillis()
                    }
                } catch (_: Exception) {
                }
            }
            mainHandler.post(onDone)
        }
    }

    fun clearLauncherWallpaper(filesDir: File) {
        val dir = wallDir(filesDir)
        File(dir, FILE_LAUNCHER).delete()
        File(dir, FILE_LAUNCHER_BLUR).delete()
        cachedLauncherBmp?.let { if (!it.isRecycled) it.recycle() }
        cachedLauncherBmp = null
        cachedLauncherKey = ""
        AppPrefs.launcherWallpaperVersion = System.currentTimeMillis()
    }

    fun clearChatWallpaper(contextFilesDir: File) {
        val dir = wallDir(contextFilesDir)
        File(dir, FILE_CHAT).delete()
        File(dir, FILE_CHAT_BLUR).delete()
        AppPrefs.chatWallpaperVersion = System.currentTimeMillis()
    }

    fun loadLauncherBitmapCached(context: Context, blurPx: Int): Bitmap? {
        val file = getLauncherWallpaperFile(context.applicationContext.filesDir, blurPx > 0) ?: return null
        val key = "${file.absolutePath}|${AppPrefs.launcherWallpaperVersion}|$blurPx"
        val cur = cachedLauncherBmp
        if (key == cachedLauncherKey && cur != null && !cur.isRecycled) return cur
        return try {
            val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            cachedLauncherBmp = decoded
            cachedLauncherKey = key
            decoded
        } catch (_: Exception) {
            null
        }
    }

    private fun writeBlurredCopy(source: Bitmap, blurFile: File, blurPx: Int) {
        if (blurPx <= 0) {
            blurFile.delete()
            return
        }
        val scale = minOf(1f, MAX_BLUR_DIM.toFloat() / max(source.width, source.height).toFloat())
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(16),
                (source.height * scale).toInt().coerceAtLeast(16),
                true
            )
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }
        val blurred = stackBlur(small, blurPx.coerceIn(1, 20))
        FileOutputStream(blurFile).use { out ->
            blurred.compress(Bitmap.CompressFormat.JPEG, 78, out)
        }
        if (blurred !== small && !blurred.isRecycled) blurred.recycle()
        if (small !== source && !small.isRecycled) small.recycle()
    }

    private fun decodeDownscaled(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            val scale = minOf(1f, maxDim.toFloat() / max(raw.width, raw.height).toFloat())
            if (scale < 1f) {
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                raw.recycle()
                scaled
            } else {
                raw
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Fast two-pass StackBlur in pure Kotlin (downscales >720px to cut peak heap by ~75%). */
    private fun stackBlur(sentBitmap: Bitmap, radius: Int): Bitmap {
        val maxSide = max(sentBitmap.width, sentBitmap.height)
        val bitmap = if (maxSide > MAX_BLUR_DIM) {
            val ratio = MAX_BLUR_DIM.toFloat() / maxSide.toFloat()
            val scaled = Bitmap.createScaledBitmap(
                sentBitmap,
                (sentBitmap.width * ratio).toInt().coerceAtLeast(16),
                (sentBitmap.height * ratio).toInt().coerceAtLeast(16),
                true
            )
            if (scaled.isMutable && scaled.config == Bitmap.Config.ARGB_8888) {
                scaled
            } else {
                val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
                if (scaled !== sentBitmap) scaled.recycle()
                copy
            }
        } else if (sentBitmap.isMutable && sentBitmap.config == Bitmap.Config.ARGB_8888) {
            sentBitmap
        } else {
            sentBitmap.copy(Bitmap.Config.ARGB_8888, true)
        }
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1
        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi = 0
        var yw = 0
        val vmin = IntArray(max(w, h))
        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in dv.indices) dv[idx] = idx / divsum
        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + minOf(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs
                if (i > 0) { rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2] }
                else { routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2] }
                i++
            }
            stackpointer = radius
            x = 0
            while (x < w) {
                r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = minOf(x + radius + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi++; x++
            }
            yw += w; y++
        }
        x = 0
        while (x < w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                if (i > 0) { rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2] }
                else { routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2] }
                if (i < hm) yp += w
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (0xff000000.toInt()) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = minOf(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w; y++
            }
            x++
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
    }

    fun buildChatPatternCss(pattern: WallpaperPattern, tokens: ThemeTokens): String {
        val ink = if (tokens.isLight) "rgba(0,0,0,0.11)" else "rgba(255,255,255,0.09)"
        return when (pattern) {
            WallpaperPattern.NONE -> ""
            WallpaperPattern.DOT_GRID ->
                "background-image: radial-gradient($ink 1.1px, transparent 1.1px) !important; background-size: 16px 16px !important; background-repeat: repeat !important;"
            WallpaperPattern.FINE_GRID ->
                "background-image: linear-gradient(to right, $ink 1px, transparent 1px), linear-gradient(to bottom, $ink 1px, transparent 1px) !important; background-size: 20px 20px !important; background-repeat: repeat !important;"
            WallpaperPattern.SCANLINE ->
                "background-image: repeating-linear-gradient(to bottom, $ink 0px, $ink 1px, transparent 1px, transparent 4px) !important; background-repeat: repeat !important;"
        }
    }

    /** Zero-alloc repeating tile Drawable (~2–4 KB RAM) backing Launcher backgrounds & previews. */
    class PatternDrawable(
        density: Float,
        private val pattern: WallpaperPattern,
        private val baseColor: Int,
        inkColor: Int
    ) : Drawable() {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bgPaint = Paint().apply { color = baseColor }

        init {
            if (pattern != WallpaperPattern.NONE) {
                val tileDp = when (pattern) {
                    WallpaperPattern.DOT_GRID -> 16f
                    WallpaperPattern.FINE_GRID -> 20f
                    WallpaperPattern.SCANLINE -> 4f
                    WallpaperPattern.NONE -> 1f
                }
                val size = (tileDp * density).toInt().coerceAtLeast(4)
                val tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val c = Canvas(tile)
                val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(if (Color.luminance(baseColor) > 0.5f) 24 else 22, Color.red(inkColor), Color.green(inkColor), Color.blue(inkColor))
                    strokeWidth = maxOf(1f, density * 0.7f)
                }
                when (pattern) {
                    WallpaperPattern.DOT_GRID -> c.drawCircle(size / 2f, size / 2f, maxOf(1f, density * 0.9f), inkPaint)
                    WallpaperPattern.FINE_GRID -> {
                        c.drawLine(0f, 0f, size.toFloat(), 0f, inkPaint)
                        c.drawLine(0f, 0f, 0f, size.toFloat(), inkPaint)
                    }
                    WallpaperPattern.SCANLINE -> c.drawLine(0f, 0f, size.toFloat(), 0f, inkPaint)
                    WallpaperPattern.NONE -> Unit
                }
                paint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
        }

        override fun draw(canvas: Canvas) {
            canvas.drawRect(bounds, bgPaint)
            if (pattern != WallpaperPattern.NONE && paint.shader != null) {
                canvas.drawRect(bounds, paint)
            }
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            bgPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            bgPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }
}
