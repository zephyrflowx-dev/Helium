package com.helium.assistant.actions

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.helium.assistant.accessibility.HeliumAccessibilityService
import com.helium.assistant.alerts.ReminderReceiver
import com.helium.assistant.data.HeliumDb
import com.helium.assistant.data.HeliumPrefs
import com.helium.assistant.notifications.HeliumNotificationListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class PendingConfirmation(
    val actionName: String,
    val summary: String,
    val rawJson: JSONObject
)

sealed class ActionOutcome {
    data class Executed(val spokenText: String, val actionLabel: String) : ActionOutcome()
    data class NeedsConfirmation(val pending: PendingConfirmation) : ActionOutcome()
    data class InvalidJson(val message: String) : ActionOutcome()
}

object ActionExecutor {

    val ALLOWED_ACTIONS = setOf(
        "call",
        "send_sms",
        "open_app",
        "set_alarm",
        "set_timer",
        "set_reminder",
        "flashlight",
        "volume",
        "brightness",
        "open_settings",
        "camera",
        "screenshot",
        "go_back",
        "go_home",
        "scroll",
        "tap_text",
        "youtube_search",
        "open_instagram",
        "read_notifications",
        "reply_notification",
        "weather",
        "briefing",
        "calculate",
        "save_note",
        "recall_notes"
    )

    private var torchEnabled = false

    fun parseActionJson(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            val obj = JSONObject(trimmed)
            val action = obj.optString("action", "")
            if (action in ALLOWED_ACTIONS) obj else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun execute(
        context: Context,
        db: HeliumDb,
        prefs: HeliumPrefs,
        json: JSONObject,
        confirmed: Boolean = false
    ): ActionOutcome {
        val action = json.optString("action", "")
        if (action !in ALLOWED_ACTIONS) {
            return ActionOutcome.InvalidJson(
                "Whoa there, sugar—I'm not allowed to run '$action'. Could you ask another way?"
            )
        }

        // Optional confirmation for call & send_sms
        if (!confirmed && prefs.confirmSensitiveActions && (action == "call" || action == "send_sms")) {
            val target = json.optString("target", "someone")
            val summary = if (action == "call") {
                "Call $target?"
            } else {
                val msg = json.optString("message", "")
                "Send SMS to $target: \"$msg\"?"
            }
            return ActionOutcome.NeedsConfirmation(PendingConfirmation(action, summary, json))
        }

        val defaultSay = json.optString("say", "Done, sugar!").ifBlank { "Done, sugar!" }

        val resultText: String = when (action) {
            "call" -> doCall(context, json.optString("target"), defaultSay)
            "send_sms" -> doSendSms(context, json.optString("target"), json.optString("message"), defaultSay)
            "open_app" -> doOpenApp(context, json.optString("target"), defaultSay)
            "set_alarm" -> doSetAlarm(context, json.optString("time"), json.optString("label"), defaultSay)
            "set_timer" -> doSetTimer(context, json.optInt("duration_seconds", 60), json.optString("label"), defaultSay)
            "set_reminder" -> doSetReminder(context, json.optString("title"), json.optString("time"), defaultSay)
            "flashlight" -> doFlashlight(context, json.optString("state", "toggle"), defaultSay)
            "volume" -> doVolume(context, json.optString("state"), json.optInt("level", -1), defaultSay)
            "brightness" -> doBrightness(context, json.optString("state"), json.optInt("level", -1), defaultSay)
            "open_settings" -> doOpenSettings(context, json.optString("panel", "main"), defaultSay)
            "camera" -> doCamera(context, json.optString("mode", "photo"), defaultSay)
            "screenshot" -> doAccessibility("screenshot", defaultSay) { it.takeScreenshotAction() }
            "go_back" -> doAccessibility("go_back", defaultSay) { it.goBack() }
            "go_home" -> doAccessibility("go_home", defaultSay) { it.goHome() }
            "scroll" -> doAccessibility("scroll", defaultSay) { it.scroll(json.optString("direction", "down")) }
            "tap_text" -> doAccessibility("tap_text", defaultSay) { it.tapText(json.optString("target")) }
            "youtube_search" -> doYouTubeSearch(context, json.optString("query"), defaultSay)
            "open_instagram" -> doOpenInstagram(context, json.optString("target", "home"), defaultSay)
            "read_notifications" -> doReadNotifications(json.optString("filter", "all"))
            "reply_notification" -> doReplyNotification(json.optString("target", "latest"), json.optString("message"))
            "weather" -> doWeather(context, json.optString("location", "current"))
            "briefing" -> doBriefing(context)
            "calculate" -> doCalculate(json.optString("expression"))
            "save_note" -> doSaveNote(db, json.optString("content"), defaultSay)
            "recall_notes" -> doRecallNotes(db, json.optString("query"))
            else -> defaultSay
        }

        return ActionOutcome.Executed(spokenText = resultText, actionLabel = action)
    }

    private fun hasPerm(context: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

    private fun lookupPhoneNumber(context: Context, contactName: String): String? {
        if (!hasPerm(context, Manifest.permission.READ_CONTACTS)) return null
        val q = contactName.trim()
        if (q.isEmpty()) return null
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$q%"),
            null
        )?.use { c ->
            if (c.moveToFirst()) return c.getString(1)
        }
        return null
    }

    private fun doCall(context: Context, target: String, say: String): String {
        val number = if (target.any { it.isDigit() }) target else lookupPhoneNumber(context, target)
        if (number.isNullOrBlank()) {
            return "I couldn't find a phone number for $target, sugar. Check your contacts permission or name!"
        }
        val canCall = hasPerm(context, Manifest.permission.CALL_PHONE)
        val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:${Uri.encode(number)}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return say
    }

    private fun doSendSms(context: Context, target: String, message: String, say: String): String {
        if (message.isBlank()) return "What do you want me to say in that text, hon?"
        val number = if (target.any { it.isDigit() }) target else lookupPhoneNumber(context, target)
        if (number.isNullOrBlank()) {
            return "I couldn't find a number for $target, sugar."
        }
        return if (hasPerm(context, Manifest.permission.SEND_SMS)) {
            try {
                val sms = context.getSystemService(SmsManager::class.java)
                sms.sendTextMessage(number, null, message, null, null)
                say
            } catch (e: Exception) {
                "Couldn't send that SMS: ${e.message}"
            }
        } else {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:${Uri.encode(number)}")
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened your messages app for $target, hon—just tap send!"
        }
    }

    private fun doOpenApp(context: Context, target: String, say: String): String {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val q = target.trim().lowercase()
        val match = apps.firstOrNull {
            it.loadLabel(pm).toString().equals(q, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase().contains(q)
        } ?: return "I couldn't find an app called $target on your phone, sugar."

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return "Couldn't launch $target, hon."
        context.startActivity(launch)
        return say
    }

    private fun doSetAlarm(context: Context, timeStr: String, label: String, say: String): String {
        val parts = Regex("""(\d{1,2}):(\d{2})""").find(timeStr)
        val hour = parts?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            say
        } catch (_: Exception) {
            "Couldn't open the Clock app to set that alarm, sugar."
        }
    }

    private fun doSetTimer(context: Context, seconds: Int, label: String, say: String): String {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            say
        } catch (_: Exception) {
            "Couldn't start that timer, hon."
        }
    }

    private fun doSetReminder(context: Context, title: String, timeStr: String, say: String): String {
        val cleanTitle = title.ifBlank { "Reminder from Helium" }
        val triggerMs = parseReminderMillis(timeStr)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_TITLE, cleanTitle)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() and 0x7FFFFFFF).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
        return say
    }

    private fun parseReminderMillis(timeStr: String): Long {
        val now = Calendar.getInstance()
        val inMins = Regex("""(?i)in\s+(\d+)\s*min""").find(timeStr)
        if (inMins != null) {
            val mins = inMins.groupValues[1].toIntOrNull() ?: 10
            return System.currentTimeMillis() + mins * 60_000L
        }
        val hhmm = Regex("""(\d{1,2}):(\d{2})""").find(timeStr)
        if (hhmm != null) {
            val h = hhmm.groupValues[1].toIntOrNull() ?: 9
            val m = hhmm.groupValues[2].toIntOrNull() ?: 0
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h.coerceIn(0, 23))
                set(Calendar.MINUTE, m.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
            }
            if (target.timeInMillis <= now.timeInMillis) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            }
            return target.timeInMillis
        }
        return System.currentTimeMillis() + 30 * 60_000L
    }

    private fun doFlashlight(context: Context, state: String, say: String): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val camId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Looks like there's no camera flash available, sugar."

        val next = when (state.lowercase()) {
            "on" -> true
            "off" -> false
            else -> !torchEnabled
        }
        return try {
            cm.setTorchMode(camId, next)
            torchEnabled = next
            say
        } catch (e: Exception) {
            "Couldn't flip the flashlight: ${e.message}"
        }
    }

    private fun doVolume(context: Context, state: String, level: Int, say: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream)
        when {
            level in 0..100 -> {
                val target = (max * level / 100.0).toInt().coerceIn(0, max)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
            }
            state.equals("up", true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            state.equals("down", true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            state.equals("mute", true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            state.equals("unmute", true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
        }
        return say
    }

    private fun doBrightness(context: Context, state: String, level: Int, say: String): String {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return "I need 'Modify system settings' permission to adjust brightness, sugar—I opened it for you!"
        }
        val cur = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val next = when {
            level in 0..100 -> (level * 255 / 100).coerceIn(10, 255)
            state.equals("up", true) -> (cur + 50).coerceAtMost(255)
            state.equals("down", true) -> (cur - 50).coerceAtLeast(15)
            else -> cur
        }
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, next)
        return say
    }

    private fun doOpenSettings(context: Context, panel: String, say: String): String {
        val action = when (panel.lowercase()) {
            "wifi", "wi-fi" -> Settings.Panel.ACTION_WIFI
            "internet" -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.Panel.ACTION_VOLUME
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "network" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return say
    }

    private fun doCamera(context: Context, mode: String, say: String): String {
        val action = if (mode.equals("video", true)) {
            MediaStore.ACTION_VIDEO_CAPTURE
        } else {
            MediaStore.ACTION_IMAGE_CAPTURE
        }
        val intent = Intent(action).apply {
            if (mode.equals("selfie", true)) {
                putExtra("android.intent.extras.CAMERA_FACING", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            say
        } catch (_: Exception) {
            "Couldn't open the camera, sugar."
        }
    }

    private inline fun doAccessibility(
        actionName: String,
        say: String,
        block: (HeliumAccessibilityService) -> Boolean
    ): String {
        val svc = HeliumAccessibilityService.instance
            ?: return "My Accessibility Service isn't turned on yet, sugar. Open Settings in Helium for the quick setup!"
        return if (block(svc)) say else "Couldn't perform $actionName right there, hon."
    }

    private fun doYouTubeSearch(context: Context, query: String, say: String): String {
        val q = query.trim()
        val uri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return say
    }

    private fun doOpenInstagram(context: Context, target: String, say: String): String {
        // Strictly open & navigate only — never auto-like, follow, post, or DM.
        val uriStr = when (target.lowercase()) {
            "reels" -> "https://www.instagram.com/reels/"
            "explore" -> "https://www.instagram.com/explore/"
            "profile" -> "https://www.instagram.com/accounts/edit/"
            "notifications", "activity" -> "https://www.instagram.com/accounts/activity/"
            "direct" -> "https://www.instagram.com/direct/inbox/"
            else -> "https://www.instagram.com/"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
            setPackage("com.instagram.android")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            say
        } catch (_: Exception) {
            val fallback = context.packageManager.getLaunchIntentForPackage("com.instagram.android")
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (fallback != null) {
                context.startActivity(fallback)
                say
            } else {
                "Instagram isn't installed on this phone, sugar."
            }
        }
    }

    private fun doReadNotifications(filter: String): String {
        val svc = HeliumNotificationListenerService.instance
            ?: return "Notification access isn't turned on yet, sugar. Check Helium Settings to enable it!"
        val items = svc.readNotifications(filter)
        if (items.isEmpty()) return "All quiet on the western front, hon—no matching notifications!"
        return items.joinToString("\n") { n ->
            "• ${n.appName}: ${n.title} — ${n.text}".trim()
        }
    }

    private fun doReplyNotification(target: String, message: String): String {
        if (message.isBlank()) return "What should I reply with, sugar?"
        val svc = HeliumNotificationListenerService.instance
            ?: return "Notification access isn't turned on yet, hon."
        val (_, msg) = svc.replyToNotification(target, message)
        return msg
    }

    private suspend fun doWeather(context: Context, location: String): String {
        return WeatherService.fetchWeather(context, location).fold(
            onSuccess = { w ->
                "It's currently ${w.tempC.toInt()}°C (feels like ${w.apparentC.toInt()}°C) with ${w.condition} in ${w.placeLabel}, sugar!"
            },
            onFailure = { e ->
                e.message ?: "Couldn't reach the weather service right now, hon."
            }
        )
    }

    private suspend fun doBriefing(context: Context): String {
        val nowStr = SimpleDateFormat("EEEE, MMMM d 'at' h:mm a", Locale.US).format(Date())
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

        val events = withContext(Dispatchers.IO) { readTodayCalendar(context) }
        val weatherPart = WeatherService.fetchWeather(context, "current").fold(
            onSuccess = { w -> "Weather in ${w.placeLabel}: ${w.tempC.toInt()}°C and ${w.condition}." },
            onFailure = { "Weather couldn't be fetched right now." }
        )

        val calPart = if (events.isEmpty()) {
            "Your calendar looks clear today."
        } else {
            "On your calendar: ${events.joinToString("; ")}."
        }
        return "Good day, sugar! It's $nowStr. Battery is at $battery%. $weatherPart $calPart"
    }

    private fun readTodayCalendar(context: Context): List<String> {
        if (!hasPerm(context, Manifest.permission.READ_CALENDAR)) return emptyList()
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        }.timeInMillis
        val end = start + 24 * 60 * 60 * 1000L
        val list = mutableListOf<String>()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(start.toString())
            .appendPath(end.toString())
            .build()
        val fmt = SimpleDateFormat("h:mm a", Locale.US)
        context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { c ->
            while (c.moveToNext() && list.size < 5) {
                val title = c.getString(0) ?: "Event"
                val begin = c.getLong(1)
                list.add("$title at ${fmt.format(Date(begin))}")
            }
        }
        return list
    }

    private fun doCalculate(expression: String): String {
        return MathConverter.evaluate(expression).fold(
            onSuccess = { ans -> "That comes out to $ans, sugar!" },
            onFailure = { "I couldn't quite crunch '$expression', hon—try phrasing it like '15 * 24' or '100 km to miles'." }
        )
    }

    private fun doSaveNote(db: HeliumDb, content: String, say: String): String {
        if (content.isBlank()) return "What do you want me to remember, sugar?"
        db.saveNote(content)
        return say
    }

    private fun doRecallNotes(db: HeliumDb, query: String): String {
        val notes = db.searchNotes(query)
        if (notes.isEmpty()) {
            return if (query.isBlank()) {
                "You don't have any saved notes yet, sugar!"
            } else {
                "I didn't find any notes matching '$query', hon."
            }
        }
        return "Here's what I've got tucked away, sugar:\n" +
            notes.joinToString("\n") { "• ${it.content}" }
    }
}
