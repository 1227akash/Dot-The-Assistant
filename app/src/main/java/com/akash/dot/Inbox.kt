package com.akash.dot

import android.app.Notification
import android.service.notification.NotificationListenerService

internal object Filter {
    private val secrets = Regex("""(?i)\b(otp|verification|passcode|password|bank|pin|payment|code|credit|debit)\b|\d{4,}|ओटीपी|बैंक""")
    fun mask(value: String) = if (secrets.containsMatchIn(value)) "[Private message]" else value.take(200)
    fun priority(title: String, names: String) = names.split(',').any { it.isNotBlank() && title.equals(it.trim(),true) }
}

class Inbox : NotificationListenerService() {
    companion object { internal var connected: Inbox? = null }
    override fun onListenerConnected() { connected = this }
    override fun onListenerDisconnected() { connected = null }
    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }
    // No collection in onNotificationPosted. Query only when the user opens the summary.
    fun summary(priority: String, all: Boolean): String {
        if(studio.getBoolean("private",false)) return "Private mode"
        val rows = activeNotifications.orEmpty().mapNotNull { item ->
            val n = item.notification
            if (!all && item.packageName !in setOf("com.whatsapp","com.whatsapp.w4b")) return@mapNotNull null
            if (n.category != Notification.CATEGORY_MESSAGE || n.visibility == Notification.VISIBILITY_SECRET ||
                n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return@mapNotNull null
            val name = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return@mapNotNull null
            val body = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return@mapNotNull null
            Filter.priority(name,priority) to Filter.mask("$name · $body")
        }.sortedByDescending { it.first }
        return rows.size.toString()+" active message alerts\n"+rows.take(12).joinToString("\n") { (if(it.first) "★ " else "") + it.second }
    }
}
