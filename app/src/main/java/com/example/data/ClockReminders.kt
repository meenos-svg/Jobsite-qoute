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

/**
 * "Still on the clock?" reminders: when someone starts a job clock, an alarm is set for
 * [REMINDER_AFTER_MS] later. Stopping the clock cancels it. Keeps forgotten clock-outs from
 * wrecking the P&L labor numbers.
 */
object ClockReminders {
    const val REMINDER_AFTER_MS = 10L * 60L * 60L * 1000L
    private const val CHANNEL_ID = "clock_reminders"
    internal const val EXTRA_ENTRY_ID = "entry_id"
    internal const val EXTRA_JOB_TITLE = "job_title"

    private fun pendingIntent(context: Context, entryId: Long, jobTitle: String): PendingIntent {
        val intent = Intent(context, ClockReminderReceiver::class.java).apply {
            putExtra(EXTRA_ENTRY_ID, entryId)
            putExtra(EXTRA_JOB_TITLE, jobTitle)
        }
        return PendingIntent.getBroadcast(
            context,
            (entryId % Int.MAX_VALUE).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Running clocks with a reminder set, so [rearm] can put the alarms back: entry id -> "start time|job title". */
    private fun saved(context: Context) = context.getSharedPreferences(CHANNEL_ID, Context.MODE_PRIVATE)

    fun schedule(context: Context, entryId: Long, jobTitle: String, startedAtMs: Long) {
        saved(context).edit().putString(entryId.toString(), "$startedAtMs|$jobTitle").apply()
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            // Inexact is fine (no special permission needed); a few minutes' drift doesn't matter here.
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                startedAtMs + REMINDER_AFTER_MS,
                pendingIntent(context, entryId, jobTitle)
            )
        }
    }

    /** After a restart or an app update alarms are gone; a reminder that came due meanwhile shows right away. */
    fun rearm(context: Context) {
        saved(context).all.forEach { (id, value) ->
            val (startedAt, jobTitle) = (value as? String)?.split("|", limit = 2)?.takeIf { it.size == 2 } ?: return@forEach
            schedule(context, id.toLongOrNull() ?: return@forEach, jobTitle, startedAt.toLongOrNull() ?: return@forEach)
        }
    }

    fun cancel(context: Context, entryId: Long) {
        saved(context).edit().remove(entryId.toString()).apply()
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { alarm.cancel(pendingIntent(context, entryId, "")) }
        NotificationManagerCompat.from(context).cancel((entryId % Int.MAX_VALUE).toInt())
    }

    internal fun reminderShown(context: Context, entryId: Long) =
        saved(context).edit().remove(entryId.toString()).apply()

    internal fun showReminder(context: Context, entryId: Long, jobTitle: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Clock reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Reminds you when a job clock has been running a long time"
                }
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Still on the clock?")
            .setContentText("Your clock at ${jobTitle.ifBlank { "a job" }} has been running 10 hours.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Your clock at ${jobTitle.ifBlank { "a job" }} has been running 10 hours. Tap to stop it, " +
                        "or open the job's Field tab to fix your time."
                )
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify((entryId % Int.MAX_VALUE).toInt(), notification) }
    }
}

class ClockReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryId = intent.getLongExtra(ClockReminders.EXTRA_ENTRY_ID, 0L)
        if (entryId == 0L) return
        ClockReminders.reminderShown(context, entryId)
        ClockReminders.showReminder(context, entryId, intent.getStringExtra(ClockReminders.EXTRA_JOB_TITLE).orEmpty())
    }
}
