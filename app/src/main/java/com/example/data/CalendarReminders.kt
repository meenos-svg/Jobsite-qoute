package com.example.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.domain.PlannedReminder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Calendar notifications (job starts + meetings). The app recomputes the list whenever jobs, meetings
 * or reminder settings change and calls [sync]; reminders that disappeared are cancelled. The list is
 * also saved so it can be re-armed after the phone restarts.
 */
object CalendarReminders {
    private const val CHANNEL_ID = "calendar_reminders"
    private const val PREFS = "calendar_reminders"
    private const val KEY_LIST = "scheduled"
    internal const val EXTRA_KEY = "key"
    internal const val EXTRA_TITLE = "title"
    internal const val EXTRA_TEXT = "text"

    private fun requestCode(key: String) = key.hashCode()

    private fun pendingIntent(context: Context, r: PlannedReminder): PendingIntent {
        val intent = Intent(context, CalendarReminderReceiver::class.java).apply {
            putExtra(EXTRA_KEY, r.key)
            putExtra(EXTRA_TITLE, r.title)
            putExtra(EXTRA_TEXT, r.text)
        }
        return PendingIntent.getBroadcast(
            context, requestCode(r.key), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun arm(context: Context, alarm: AlarmManager, r: PlannedReminder) {
        val pi = pendingIntent(context, r)
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()
            if (canExact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAtMs, pi)
            } else {
                // Without the exact-alarm permission Android may deliver this a few minutes late.
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAtMs, pi)
            }
        }
    }

    private fun load(context: Context): List<PlannedReminder> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PlannedReminder(o.getString("k"), o.getLong("t"), o.optString("ti"), o.optString("tx"))
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<PlannedReminder>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("k", it.key).put("t", it.triggerAtMs).put("ti", it.title).put("tx", it.text)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, arr.toString()).apply()
    }

    /** Makes the phone's scheduled reminders match [reminders] exactly. */
    fun sync(context: Context, reminders: List<PlannedReminder>) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val newKeys = reminders.map { it.key }.toSet()
        load(context).filter { it.key !in newKeys }.forEach { old ->
            runCatching { alarm.cancel(pendingIntent(context, old)) }
        }
        reminders.forEach { arm(context, alarm, it) }
        save(context, reminders)
    }

    /** After a restart alarms are gone; put back the ones still in the future. */
    fun rearm(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = System.currentTimeMillis()
        val keep = load(context).filter { it.triggerAtMs > now }
        keep.forEach { arm(context, alarm, it) }
        save(context, keep)
    }

    internal fun show(context: Context, key: String, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Calendar reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders before scheduled jobs and meetings"
                }
            )
        }
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title.ifBlank { "Reminder" })
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(requestCode(key), notification) }
    }
}

class CalendarReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(CalendarReminders.EXTRA_KEY) ?: return
        CalendarReminders.show(
            context,
            key,
            intent.getStringExtra(CalendarReminders.EXTRA_TITLE).orEmpty(),
            intent.getStringExtra(CalendarReminders.EXTRA_TEXT).orEmpty()
        )
    }
}

/** Re-arms calendar and time clock reminders after the phone restarts or the app is updated. */
class CalendarBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CalendarReminders.rearm(context)
            ClockReminders.rearm(context)
        }
    }
}
