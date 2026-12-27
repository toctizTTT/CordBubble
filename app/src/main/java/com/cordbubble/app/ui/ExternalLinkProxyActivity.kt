package com.cordbubble.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.cordbubble.app.R

class ExternalLinkProxyActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawUrl = intent.getStringExtra(EXTRA_URL)
        if (!rawUrl.isNullOrBlank()) {
            try {
                val cleanedUrl = com.cordbubble.app.core.patcher.CoreBridgeHelper.cleanTrackingUrl(rawUrl)
                val uri = Uri.parse(cleanedUrl)
                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(viewIntent, getString(R.string.chooser_open_link)))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.msg_no_browser, Toast.LENGTH_SHORT).show()
            }
        }
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_URL = "extra_url"

        fun launch(context: Context, url: String) {
            val intent = Intent(context, ExternalLinkProxyActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                // Ignore if system blocks trampoline
            }
        }
    }
}
