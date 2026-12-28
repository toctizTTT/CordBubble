package com.cordbubble.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class FilePickerProxyActivity : AppCompatActivity() {

    private val delivered = AtomicBoolean(false)
    private val watchdogHandler = Handler(Looper.getMainLooper())
    private var launchedPicker = false
    private var myRequestId: Long = 0L

    private val watchdogRunnable = Runnable {
        if (!launchedPicker || isFinishing) {
            finishWithResult(null)
        }
    }

    private val singleMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        copyToStableFileProviderUrisAndFinish(if (uri != null) listOf(uri) else emptyList())
    }

    private val multipleMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris: List<Uri> ->
        copyToStableFileProviderUrisAndFinish(uris)
    }

    private val openSingleDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        copyToStableFileProviderUrisAndFinish(if (uri != null) listOf(uri) else emptyList())
    }

    private val openMultipleDocsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        copyToStableFileProviderUrisAndFinish(uris)
    }

    private val legacyGetContentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK || result.data == null) {
            finishWithResult(null)
            return@registerForActivityResult
        }
        val data = result.data!!
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) {
            data.data?.let { uris.add(it) }
        }
        copyToStableFileProviderUrisAndFinish(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        myRequestId = intent.getLongExtra(EXTRA_REQUEST_ID, 0L)
        if (pendingCallback == null || myRequestId != activeRequestId) {
            if (myRequestId == activeRequestId) {
                CordBubbleApp.instance.notifyFilePickerClosed()
            }
            finish()
            return
        }

        // HyperOS/MIUI watchdog: prevent permanently hung WebView file chooser callback
        watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_TIMEOUT_MS)

        if (savedInstanceState == null) {
            launchPicker()
        } else {
            launchedPicker = savedInstanceState.getBoolean(KEY_LAUNCHED_PICKER, false)
            if (!launchedPicker) {
                finishWithResult(null)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED_PICKER, launchedPicker)
    }

    private fun launchPicker() {
        val acceptTypes = intent.getStringArrayExtra(EXTRA_ACCEPT_TYPES) ?: emptyArray()
        val allowMultiple = intent.getBooleanExtra(EXTRA_ALLOW_MULTIPLE, true)
        val normalizedTypes = acceptTypes
            .flatMap { it.split(',') }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        val wantsMediaOrEmpty = normalizedTypes.isEmpty() || normalizedTypes.all {
            it == "*/*" || it.startsWith("image/") || it.startsWith("video/")
        }

        try {
            launchedPicker = true
            if (wantsMediaOrEmpty && ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
                val mediaType = when {
                    normalizedTypes.isNotEmpty() && normalizedTypes.all { it.startsWith("image/") } ->
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    normalizedTypes.isNotEmpty() && normalizedTypes.all { it.startsWith("video/") } ->
                        ActivityResultContracts.PickVisualMedia.VideoOnly
                    else ->
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                }
                val req = PickVisualMediaRequest(mediaType)
                if (allowMultiple) {
                    multipleMediaLauncher.launch(req)
                } else {
                    singleMediaLauncher.launch(req)
                }
                return
            }

            if (wantsMediaOrEmpty) {
                launchLegacyGetContent(arrayOf("image/*", "video/*"), allowMultiple)
                return
            }

            val mimeFilter = normalizedTypes.filter { it.contains('/') }.ifEmpty { listOf("*/*") }
            try {
                if (allowMultiple) {
                    openMultipleDocsLauncher.launch(mimeFilter.toTypedArray())
                } else {
                    openSingleDocLauncher.launch(mimeFilter.toTypedArray())
                }
            } catch (_: Exception) {
                launchLegacyGetContent(mimeFilter.toTypedArray(), allowMultiple)
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.msg_picker_failed, Toast.LENGTH_SHORT).show()
            finishWithResult(null)
        }
    }

    private fun launchLegacyGetContent(mimeTypes: Array<String>, allowMultiple: Boolean) {
        val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (mimeTypes.size == 1) mimeTypes[0] else "*/*"
            if (mimeTypes.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        legacyGetContentLauncher.launch(
            Intent.createChooser(getContent, getString(R.string.chooser_pick_file))
        )
    }

    /**
     * Copies selected files into cacheDir/uploads/ on a background thread and wraps them
     * as FileProvider URIs so Android NEVER revokes read permission before Chromium finishes uploading.
     */
    private fun copyToStableFileProviderUrisAndFinish(pickedUris: List<Uri>) {
        if (pickedUris.isEmpty()) {
            finishWithResult(null)
            return
        }
        val appContext = applicationContext
        val authority = "${appContext.packageName}.fileprovider"

        copyExecutor.execute {
            val uploadDir = File(appContext.cacheDir, "uploads").apply {
                if (!exists()) mkdirs()
            }
            cleanupOldUploads(uploadDir)

            val stableUris = mutableListOf<Uri>()
            pickedUris.forEachIndexed { idx, sourceUri ->
                try {
                    val safeName = resolveSafeFileName(appContext, sourceUri, idx)
                    val destFile = File(uploadDir, "${System.currentTimeMillis()}_${idx}_$safeName")
                    appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    if (destFile.exists() && destFile.length() > 0L) {
                        val fpUri = FileProvider.getUriForFile(appContext, authority, destFile)
                        appContext.grantUriPermission(
                            appContext.packageName,
                            fpUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                        stableUris.add(fpUri)
                    }
                } catch (_: Exception) {
                    // Skip unreadable file safely
                }
            }

            watchdogHandler.post {
                if (stableUris.isEmpty()) {
                    Toast.makeText(appContext, R.string.msg_picker_failed, Toast.LENGTH_SHORT).show()
                    finishWithResult(null)
                } else {
                    finishWithResult(stableUris.toTypedArray())
                }
            }
        }
    }

    private fun cleanupOldUploads(dir: File) {
        val cutoff = System.currentTimeMillis() - UPLOAD_TTL_MS
        dir.listFiles()?.forEach { file ->
            try {
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun resolveSafeFileName(context: Context, uri: Uri, index: Int): String {
        var displayName: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) displayName = c.getString(col)
                }
            }
        } catch (_: Exception) {
        }

        val mime = try { context.contentResolver.getType(uri) } catch (_: Exception) { null }
        val extFromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        val cleaned = displayName.orEmpty()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .take(80)

        return when {
            cleaned.isNotBlank() && cleaned.contains('.') -> cleaned
            cleaned.isNotBlank() && !extFromMime.isNullOrBlank() -> "$cleaned.$extFromMime"
            cleaned.isNotBlank() -> cleaned
            !extFromMime.isNullOrBlank() -> "upload_$index.$extFromMime"
            else -> "upload_$index.bin"
        }
    }

    private fun finishWithResult(uris: Array<Uri>?) {
        watchdogHandler.removeCallbacks(watchdogRunnable)
        val isCurrentRequest = (myRequestId == activeRequestId)
        // Step 1: deliver callback exactly once on Main Thread
        if (delivered.compareAndSet(false, true) && isCurrentRequest) {
            val cb = pendingCallback
            pendingCallback = null
            try {
                cb?.onReceiveValue(uris)
            } catch (_: Exception) {
                // Ignore if WebView was destroyed while picker was open
            }
        }
        // Step 2: reopen floating chat panel BEFORE finishing so upload runs in foreground WebView
        if (isCurrentRequest && notifyOverlayOnClose) {
            CordBubbleApp.instance.notifyFilePickerClosed()
        }
        if (!isFinishing) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        watchdogHandler.removeCallbacks(watchdogRunnable)
        if (!isChangingConfigurations) {
            val isCurrentRequest = (myRequestId == activeRequestId)
            if (delivered.compareAndSet(false, true) && isCurrentRequest) {
                val cb = pendingCallback
                pendingCallback = null
                try {
                    cb?.onReceiveValue(null)
                } catch (_: Exception) {
                }
            }
            if (isCurrentRequest && notifyOverlayOnClose) {
                CordBubbleApp.instance.notifyFilePickerClosed()
            }
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ACCEPT_TYPES = "extra_accept_types"
        private const val EXTRA_ALLOW_MULTIPLE = "extra_allow_multiple"
        private const val EXTRA_REQUEST_ID = "extra_request_id"
        private const val KEY_LAUNCHED_PICKER = "state_launched_picker"
        private const val WATCHDOG_TIMEOUT_MS = 180_000L
        private const val UPLOAD_TTL_MS = 60L * 60L * 1000L

        private val copyExecutor = Executors.newSingleThreadExecutor()
        private val requestSeq = AtomicLong(0L)

        @Volatile
        private var activeRequestId: Long = 0L

        @Volatile
        private var notifyOverlayOnClose: Boolean = true

        @Volatile
        private var pendingCallback: ValueCallback<Array<Uri>>? = null

        fun cancelPendingCallback() {
            activeRequestId = requestSeq.incrementAndGet()
            val cb = pendingCallback
            pendingCallback = null
            if (cb != null) {
                try {
                    cb.onReceiveValue(null)
                } catch (_: Exception) {
                }
            }
        }

        fun launch(
            context: Context,
            acceptTypes: Array<String>,
            allowMultiple: Boolean,
            callback: ValueCallback<Array<Uri>>,
            notifyOverlay: Boolean = true
        ) {
            cancelPendingCallback()
            val reqId = requestSeq.incrementAndGet()
            activeRequestId = reqId
            notifyOverlayOnClose = notifyOverlay
            pendingCallback = callback

            val intent = Intent(context, FilePickerProxyActivity::class.java).apply {
                putExtra(EXTRA_ACCEPT_TYPES, acceptTypes)
                putExtra(EXTRA_ALLOW_MULTIPLE, allowMultiple)
                putExtra(EXTRA_REQUEST_ID, reqId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                if (activeRequestId == reqId) {
                    pendingCallback = null
                }
                try {
                    callback.onReceiveValue(null)
                } catch (_: Exception) {
                }
                if (notifyOverlay) {
                    CordBubbleApp.instance.notifyFilePickerClosed()
                }
            }
        }
    }
}
