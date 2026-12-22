package com.example.domain

import com.example.data.CalendarEventEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One reminder notification to schedule on this phone. */
data class PlannedReminder(val key: String, val triggerAtMs: Long, val title: String, val text: String)

/** What shows on a calendar day. */
sealed class CalendarItem {
    abstract val sortMs: Long

    /** A job scheduled to begin; [reminder] holds its start time + who gets notified, when set. */
    data class JobStart(val estimate: EstimateEntity, val startMs: Long, val reminder: CalendarEventEntity?) : CalendarItem() {
        override val sortMs: Long get() = startMs
    }

    data class Meeting(val event: CalendarEventEntity) : CalendarItem() {
        override val sortMs: Long get() = event.startMs
    }

    /** A sent quote's last valid day, coming up or already past. */
    data class QuoteExpires(val estimate: EstimateEntity, val expiresAtMs: Long) : CalendarItem() {
        override val sortMs: Long get() = expiresAtMs
    }
}

object CalendarPlanner {
    const val DAY_MS = 86_400_000L

    /** Lead-time choices for job start reminders (minutes; -1 = off). */
    val JOB_LEAD_OPTIONS: List<Pair<Int, String>> = listOf(
        -1 to "Off",
        0 to "At start time",
        60 to "1 hour before",
        120 to "2 hours before",
        720 to "Night before (12 hrs)",
        1440 to "1 day before",
        2880 to "2 days before",
        10080 to "1 week before"
    )

    /** Reminder choices for meetings. */
    val MEETING_REMINDER_OPTIONS: List<Pair<Int, String>> = listOf(
        -1 to "No reminder",
        0 to "At start time",
        10 to "10 minutes before",
        30 to "30 minutes before",
        60 to "1 hour before",
        120 to "2 hours before",
        1440 to "1 day before"
    )

    fun leadLabel(minutes: Int, options: List<Pair<Int, String>> = JOB_LEAD_OPTIONS): String =
        options.firstOrNull { it.first == minutes }?.second ?: "$minutes min before"

    /**
     * Scheduled dates are saved as UTC midnight of the picked day. Returns that same calendar day
     * at [startHour]:00 in the phone's time zone.
     */
    fun jobStartLocalMs(
        scheduledDateUtcMs: Long,
        startHour: Int,
        startMinute: Int = 0,
        zone: TimeZone = TimeZone.getDefault()
    ): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = scheduledDateUtcMs }
        return Calendar.getInstance(zone).apply {
            clear()
            set(
                utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH),
                startHour.coerceIn(0, 23), startMinute.coerceIn(0, 59), 0
            )
        }.timeInMillis
    }

    /** Start time for a job: its scheduled day at the reminder's time of day (or the default hour). */
    fun jobStartFor(estimate: EstimateEntity, reminder: CalendarEventEntity?, defaultStartHour: Int, zone: TimeZone = TimeZone.getDefault()): Long? {
        val date = estimate.scheduledDateMs ?: return null
        if (reminder == null) return jobStartLocalMs(date, defaultStartHour, 0, zone)
        val t = Calendar.getInstance(zone).apply { timeInMillis = reminder.startMs }
        return jobStartLocalMs(date, t.get(Calendar.HOUR_OF_DAY), t.get(Calendar.MINUTE), zone)
    }

    /** The job-reminder entry for each job (newest wins if there are duplicates). */
    fun jobRemindersByEstimate(events: List<CalendarEventEntity>): Map<Long, CalendarEventEntity> =
        events.filter { it.isJobReminder && it.estimateId > 0L }
            .groupBy { it.estimateId }
            .mapValues { (_, list) -> list.maxBy { it.updatedAt } }

    /** Local midnight that starts the day containing [ms]. */
    fun dayStart(ms: Long, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun isOpenForScheduling(e: EstimateEntity): Boolean {
        val st = e.estimateStatus()
        return !e.isArchived && st != EstimateStatus.COMPLETED && st != EstimateStatus.DENIED
    }

    /** Everything on the calendar: job starts, meetings and sent-quote expirations. */
    fun items(
        estimates: List<EstimateEntity>,
        events: List<CalendarEventEntity>,
        startHour: Int
    ): List<CalendarItem> {
        val reminders = jobRemindersByEstimate(events)
        val jobs = estimates.filter { it.scheduledDateMs != null && !it.isArchived }
            .map { e -> CalendarItem.JobStart(e, jobStartFor(e, reminders[e.id], startHour)!!, reminders[e.id]) }
        val meetings = events.filter { !it.isJobReminder }.map { CalendarItem.Meeting(it) }
        // A quote stays on the day it went stale after it moves to the Expired folder (archivedAt is that moment)
        val expiring = estimates.filter { it.estimateStatus() == EstimateStatus.PROPOSAL_SENT }
            .map { CalendarItem.QuoteExpires(it, it.archivedAt?.takeIf { _ -> it.isArchived } ?: (it.updatedAt + EstimateEntity.PENDING_EXPIRY_MS)) }
        return (jobs + meetings + expiring).sortedBy { it.sortMs }
    }

    fun itemsOnDay(all: List<CalendarItem>, dayStartMs: Long, zone: TimeZone = TimeZone.getDefault()): List<CalendarItem> {
        val end = Calendar.getInstance(zone).apply { timeInMillis = dayStartMs; add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        return all.filter { it.sortMs in dayStartMs until end }
    }

    private fun jobTitle(e: EstimateEntity) = e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } }

    /**
     * Notifications for THIS person ([myUid]) from now on (next [horizonDays] days): only jobs and
     * meetings where they were picked under "Notify".
     */
    fun plan(
        estimates: List<EstimateEntity>,
        events: List<CalendarEventEntity>,
        myUid: String,
        defaultStartHour: Int,
        nowMs: Long = System.currentTimeMillis(),
        horizonDays: Int = 60
    ): List<PlannedReminder> {
        val horizon = nowMs + horizonDays * DAY_MS
        val timeFmt = SimpleDateFormat("EEE MMM d 'at' h:mm a", Locale.US)
        val out = mutableListOf<PlannedReminder>()
        val estimatesById = estimates.associateBy { it.id }
        jobRemindersByEstimate(events).values
            .filter { it.reminderMinutes >= 0 && it.notifies(myUid) }
            .forEach { r ->
                val e = estimatesById[r.estimateId]?.takeIf { it.scheduledDateMs != null && isOpenForScheduling(it) } ?: return@forEach
                val start = jobStartFor(e, r, defaultStartHour) ?: return@forEach
                val trigger = start - r.reminderMinutes * 60_000L
                if (trigger in (nowMs + 1)..horizon) {
                    val where = e.jobAddress.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                    out += PlannedReminder(
                        key = "job_${e.id}",
                        triggerAtMs = trigger,
                        title = "Job starts: ${jobTitle(e)}",
                        text = "${timeFmt.format(Date(start))}$where"
                    )
                }
            }
        events.filter { !it.isJobReminder && it.reminderMinutes >= 0 && it.notifies(myUid) }.forEach { ev ->
            val trigger = ev.startMs - ev.reminderMinutes * 60_000L
            if (trigger in (nowMs + 1)..horizon) {
                val where = ev.location.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                out += PlannedReminder(
                    key = "evt_${ev.id}",
                    triggerAtMs = trigger,
                    title = if (ev.isWalkthrough) "Estimate walkthrough: ${ev.title.ifBlank { "client" }}" else ev.title.ifBlank { "Meeting" },
                    text = "${timeFmt.format(Date(ev.startMs))}$where"
                )
            }
        }
        return out.sortedBy { it.triggerAtMs }
    }
}
