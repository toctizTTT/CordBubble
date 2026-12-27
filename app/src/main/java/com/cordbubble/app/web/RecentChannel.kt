package com.cordbubble.app.web

data class RecentChannel(
    val path: String,
    val title: String,
    val channelId: String,
    val unreadCount: Int = 0,
    val hasUnreadDot: Boolean = false,
    val lastNotificationId: String? = null,
    val lastActiveMs: Long = System.currentTimeMillis()
)
