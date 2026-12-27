package com.cordbubble.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.cordbubble.app.config.AppPrefs
import com.cordbubble.app.core.prefs.PinnedChannelStore
import java.util.concurrent.CopyOnWriteArraySet

class CordBubbleApp : Application() {

    fun interface StyleChangeListener {
        fun onStyleChanged()
    }

    interface FilePickerBridgeListener {
        fun onFilePickerOpened()
        fun onFilePickerClosed()
    }

    private val styleListeners = CopyOnWriteArraySet<StyleChangeListener>()

    @Volatile
    var isOverlayServiceRunning: Boolean = false

    @Volatile
    var activeFilePickerListener: FilePickerBridgeListener? = null

    @Volatile
    var activeDiagnosticsProvider: (((String) -> Unit) -> Unit)? = null

    @Volatile
    var activeInspectorTrigger: (() -> Unit)? = null

    @Volatile
    var activeVerifyProvider: (((String) -> Unit) -> Unit)? = null

    @Volatile
    var lastNotifSource: String = ""

    @Volatile
    var lastNotifTimeMs: Long = 0L

    @Volatile
    var lastRealtimeMode: String = "none"

    @Volatile
    var bridgeEventsReceived: Int = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppPrefs.init(this)
        PinnedChannelStore.init(this)
        com.cordbubble.app.core.theme.SafetyRollbackManager.recoverIfPendingOnStartup()
        createNotificationChannels()
    }

    fun registerStyleListener(listener: StyleChangeListener) {
        styleListeners.add(listener)
    }

    fun unregisterStyleListener(listener: StyleChangeListener) {
        styleListeners.remove(listener)
    }

    fun notifyStyleChanged() {
        for (listener in styleListeners) {
            listener.onStyleChanged()
        }
    }

    fun notifyFilePickerOpened() {
        activeFilePickerListener?.onFilePickerOpened()
    }

    fun notifyFilePickerClosed() {
        activeFilePickerListener?.onFilePickerClosed()
    }

    fun requestCoreDiagnostics(callback: (String) -> Unit) {
        val provider = activeDiagnosticsProvider
        if (provider != null) {
            provider(callback)
        } else {
            callback("")
        }
    }

    fun triggerElementInspector(): Boolean {
        val trigger = activeInspectorTrigger ?: return false
        trigger()
        return true
    }

    fun requestWebViewVerify(callback: (String) -> Unit) {
        val provider = activeVerifyProvider
        if (provider != null) {
            provider(callback)
        } else {
            callback("")
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                getString(R.string.notif_channel_service),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_service_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }

            val messageChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notif_channel_messages_desc)
                setShowBadge(true)
            }

            // Fresh high-importance channel so upgraded Android 8–15 devices receive real heads-up alerts
            val messageHighChannel = NotificationChannel(
                CHANNEL_MESSAGES_HIGH,
                getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notif_channel_messages_desc)
                setShowBadge(true)
                enableVibration(true)
                enableLights(true)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(messageChannel)
            manager.createNotificationChannel(messageHighChannel)
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "cordbubble_service"
        const val CHANNEL_MESSAGES = "cordbubble_messages"
        const val CHANNEL_MESSAGES_HIGH = "floatcord_messages_high"

        @Volatile
        lateinit var instance: CordBubbleApp
            private set
    }
}
