package com.cordbubble.app.core.notify

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.cordbubble.app.CordBubbleApp
import com.cordbubble.app.R
import com.cordbubble.app.core.prefs.PinnedChannelStore
import com.cordbubble.app.service.BubbleOverlayService
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified high-priority Android Notification dispatcher (Layer 4) backing real Discord
 * messages arriving from Web Notification polyfill, FluxDispatcher, or DOM/title observer.
 * Enforces 3000ms deduplication across all 3 JS detection layers.
 */
object FloatCordNotifier {

    private const val DEDUP_WINDOW_MS = 3_000L
    private val recentSignatures = ConcurrentHashMap<String, Long>()

    fun shouldAccept(
        messageId: String,
        author: String,
        content: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        // Prune stale entries occasionally so memory stays bounded
        if (recentSignatures.size > 40) {
            recentSignatures.entries.removeIf { nowMs - it.value > DEDUP_WINDOW_MS * 2 }
        }
        val cleanAuthor = PinnedChannelStore.cleanTitle(author).lowercase()
        val cleanBody = content.trim().lowercase().take(120)
        val keys = mutableListOf<String>()
        if (messageId.isNotBlank()) keys.add("id:$messageId")
        if (cleanAuthor.isNotBlank() || cleanBody.isNotBlank()) keys.add("txt:$cleanAuthor|$cleanBody")
        if (keys.isEmpty()) return true

        for (k in keys) {
            val prev = recentSignatures[k]
            if (prev != null && (nowMs - prev) < DEDUP_WINDOW_MS) {
                return false
            }
        }
        for (k in keys) {
            recentSignatures[k] = nowMs
        }
        return true
    }

    fun postMessageNotification(
        context: Context,
        notifId: String,
        sender: String,
        body: String,
        channelPath: String,
        isMention: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val cleanSender = PinnedChannelStore.cleanTitle(sender)
        val cleanBody = body.trim().ifBlank { "Tin nhắn mới" }

        val openIntent = Intent(context, BubbleOverlayService::class.java).apply {
            action = BubbleOverlayService.ACTION_OPEN_CHANNEL
            if (notifId.isNotBlank()) putExtra(BubbleOverlayService.EXTRA_NOTIF_ID, notifId)
            if (channelPath.startsWith("/channels")) putExtra(BubbleOverlayService.EXTRA_CHANNEL_PATH, channelPath)
        }
        val reqCode = ((channelPath + cleanSender).hashCode() and 0x7FFF) + 4000
        val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context,
                reqCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                context,
                reqCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notif = NotificationCompat.Builder(context, CordBubbleApp.CHANNEL_MESSAGES_HIGH)
            .setSmallIcon(R.drawable.ic_notif_bubble)
            .setContentTitle(if (isMention) "@ $cleanSender" else cleanSender)
            .setContentText(cleanBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanBody))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pi)
            .build()

        val sysId = ((if (channelPath.isNotBlank()) channelPath else cleanSender).hashCode() and 0x7FFFFFFF)
            .let { if (it < 1000) it + 1000 else it }
        try {
            manager.notify(sysId, notif)
        } catch (_: Exception) {
        }
    }
}
