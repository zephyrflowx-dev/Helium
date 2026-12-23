package com.helium.assistant.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.core.app.NotificationCompat
import com.helium.assistant.R
import com.helium.assistant.data.HeliumPrefs

object AlertHelper {
    const val CHANNEL_ID = "helium_alerts"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Helium Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders, low battery, and missed call alerts from Helium"
            }
            nm.createNotificationChannel(ch)
        }
    }

    fun postLowBatteryAlert(context: Context, level: Int) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Battery's getting low, sugar!")
            .setContentText("Your Moto G35 is down to $level%. Better plug in soon, hon!")
            .setAutoCancel(true)
            .build()
        nm.notify(2001, n)
    }

    fun postMissedCallAlert(context: Context, title: String, text: String) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val body = if (text.isNotBlank()) text else "Someone tried to reach you, hon."
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Missed call, sugar: $title")
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() and 0x7FFF).toInt(), n)
    }

    fun postReminderAlert(context: Context, title: String) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Reminder from Helium, hon!")
            .setContentText(title)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() and 0x7FFF).toInt(), n)
    }
}

class BatteryAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BATTERY_LOW) return
        val prefs = HeliumPrefs(context)
        if (!prefs.lowBatteryAlertEnabled) return
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        AlertHelper.postLowBatteryAlert(context, level)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_TITLE = "extra_title"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Reminder"
        AlertHelper.postReminderAlert(context, title)
    }
}
