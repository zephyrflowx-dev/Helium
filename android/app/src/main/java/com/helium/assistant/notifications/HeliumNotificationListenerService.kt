package com.helium.assistant.notifications

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.helium.assistant.alerts.AlertHelper
import com.helium.assistant.data.HeliumPrefs

data class ReadableNotification(
    val appName: String,
    val title: String,
    val text: String,
    val key: String
)

class HeliumNotificationListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: HeliumNotificationListenerService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance == this) instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val n = sbn?.notification ?: return
        val prefs = HeliumPrefs(this)
        if (!prefs.missedCallAlertEnabled) return

        val pkg = sbn.packageName.lowercase()
        val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = "$title $text".lowercase()
        if ((pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("phone")) &&
            combined.contains("missed call")
        ) {
            AlertHelper.postMissedCallAlert(this, title.ifBlank { "Missed call" }, text)
        }
    }

    fun readNotifications(filter: String): List<ReadableNotification> {
        val list = activeNotifications ?: return emptyList()
        val pm = packageManager
        val f = filter.trim().lowercase()
        return list.mapNotNull { sbn ->
            if (sbn.packageName == packageName) return@mapNotNull null
            val extras = sbn.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            if (title.isBlank() && text.isBlank()) return@mapNotNull null

            val appName = try {
                val ai = pm.getApplicationInfo(sbn.packageName, 0)
                pm.getApplicationLabel(ai).toString()
            } catch (_: Exception) {
                sbn.packageName
            }

            if (f.isNotEmpty() && f != "all" && f != "unread") {
                if (!appName.lowercase().contains(f) && !sbn.packageName.lowercase().contains(f)) {
                    return@mapNotNull null
                }
            }
            ReadableNotification(appName = appName, title = title, text = text, key = sbn.key)
        }.take(8)
    }

    fun replyToNotification(target: String, message: String): Pair<Boolean, String> {
        val list = activeNotifications ?: return false to "No active notifications, sugar."
        val t = target.trim().lowercase()

        val candidates = list.filter { sbn ->
            if (sbn.packageName == packageName) return@filter false
            val actions = sbn.notification.actions ?: return@filter false
            actions.any { it.remoteInputs?.isNotEmpty() == true }
        }

        val matched = if (t.isEmpty() || t == "latest" || t == "them") {
            candidates.firstOrNull()
        } else {
            candidates.firstOrNull { sbn ->
                val title = sbn.notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = sbn.notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                title.lowercase().contains(t) || text.lowercase().contains(t)
            }
        } ?: return false to "I couldn't find a replyable notification for $target, hon."

        val replyAction = matched.notification.actions?.firstOrNull {
            it.remoteInputs?.isNotEmpty() == true
        } ?: return false to "That notification doesn't support quick reply, sugar."

        val remoteInputs = replyAction.remoteInputs ?: return false to "No reply input found."
        val intent = Intent()
        val bundle = Bundle()
        for (ri in remoteInputs) {
            bundle.putCharSequence(ri.resultKey, message)
        }
        RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
        return try {
            replyAction.actionIntent.send(this, 0, intent)
            val who = matched.notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: target
            true to "Sent your reply to $who, hon!"
        } catch (e: Exception) {
            false to "Couldn't send that reply: ${e.message}"
        }
    }
}
