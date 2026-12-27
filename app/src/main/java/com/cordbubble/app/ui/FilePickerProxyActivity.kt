package com.cordbubble.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.ValueCallback
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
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

    private val multipleMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris: List<Uri> ->
        finishWithResult(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    private val openMultipleDocsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        finishWithResult(if (uris.isEmpty()) null else uris.toTypedArray())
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
        finishWithResult(if (uris.isEmpty()) null else uris.toTypedArray())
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
        }
    }

    private fun launchPicker() {
        val acceptTypes = intent.getStringArrayExtra(EXTRA_ACCEPT_TYPES) ?: emptyArray()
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
                multipleMediaLauncher.launch(PickVisualMediaRequest(mediaType))
                return
            }

            if (wantsMediaOrEmpty) {
                // Smooth gallery/content fallback on older Android 9–10 OEMs without Photo Picker
                launchLegacyGetContent(arrayOf("image/*", "video/*"))
                return
            }

            val mimeFilter = normalizedTypes.filter { it.contains('/') }.ifEmpty { listOf("*/*") }
            try {
                openMultipleDocsLauncher.launch(mimeFilter.toTypedArray())
            } catch (_: Exception) {
                launchLegacyGetContent(mimeFilter.toTypedArray())
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.msg_picker_failed, Toast.LENGTH_SHORT).show()
            finishWithResult(null)
        }
    }

    private fun launchLegacyGetContent(mimeTypes: Array<String>) {
        val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (mimeTypes.size == 1) mimeTypes[0] else "*/*"
            if (mimeTypes.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        legacyGetContentLauncher.launch(
            Intent.createChooser(getContent, getString(R.string.chooser_pick_file))
        )
    }

    private fun finishWithResult(uris: Array<Uri>?) {
        watchdogHandler.removeCallbacks(watchdogRunnable)
        val isCurrentRequest = (myRequestId == activeRequestId)
        // Step 1: deliver callback exactly once BEFORE closing activity / restoring overlay
        if (delivered.compareAndSet(false, true) && isCurrentRequest) {
            val cb = pendingCallback
            pendingCallback = null
            try {
                cb?.onReceiveValue(uris)
            } catch (_: Exception) {
                // Ignore if WebView was destroyed while picker was open
            }
        }
        // Step 2: immediately tell BubbleOverlayService to bring chat panel back up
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
        private const val WATCHDOG_TIMEOUT_MS = 180_000L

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
