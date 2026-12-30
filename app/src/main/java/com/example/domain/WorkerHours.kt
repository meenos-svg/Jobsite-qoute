package com.example.domain

import com.example.data.CloudClockPunch
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One person's finished hours on one job in a week; [days] is Sunday to Saturday. */
data class WorkerJobHours(val estimateId: Long, val jobTitle: String, val days: List<Double>, val entries: List<LaborEntryEntity>) {
    val total: Double get() = days.sum()
}

data class WorkerWeek(val workerUid: String, val name: String, val jobs: List<WorkerJobHours>, val onTheClock: Boolean) {
    val total: Double get() = jobs.sumOf { it.total }
}

/** One person's punches on a day, first to last. [total] counts a running clock up to now. */
data class WorkerDay(val workerUid: String, val name: String, val entries: List<LaborEntryEntity>, val total: Double) {
    val running: LaborEntryEntity? get() = entries.lastOrNull { it.isRunning }
}

/**
 * Everyone's hours for one week, by worker and job. Web copy: weekHours in web/js/calc.js. A punch counts on the day it
 * started, and a clock that's still running isn't counted until it stops.
 */
object WorkerHours {
    private const val HOUR_MS = 3_600_000L
    const val ADDED_NOTE = "Added manually"

    /** Midnight on the Sunday [weeks] away from the week holding [ms]. */
    fun weekStart(ms: Long, weeks: Int = 0, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, -(get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY) + weeks * 7)
    }.timeInMillis

    /** The seven midnights of the week, plus the one that ends it. Clock changes make some days 23 or 25 hours. */
    fun dayStarts(weekStartMs: Long, zone: TimeZone = TimeZone.getDefault()): List<Long> = (0..7).map { d ->
        Calendar.getInstance(zone).apply { timeInMillis = weekStartMs; add(Calendar.DAY_OF_MONTH, d) }.timeInMillis
    }

    fun week(
        entries: List<LaborEntryEntity>,
        weekStartMs: Long,
        jobTitle: (Long) -> String,
        zone: TimeZone = TimeZone.getDefault()
    ): List<WorkerWeek> {
        val days = dayStarts(weekStartMs, zone)
        return entries
            .filter { it.startedAt >= days.first() && it.startedAt < days.last() }
            .groupBy { it.workerUid }
            .map { (uid, mine) ->
                val jobs = mine.filter { !it.isRunning }.groupBy { it.estimateId }.map { (jobId, onJob) ->
                    WorkerJobHours(
                        jobId, jobTitle(jobId),
                        (0..6).map { d -> onJob.filter { it.startedAt >= days[d] && it.startedAt < days[d + 1] }.sumOf { it.hours() } },
                        onJob.sortedBy { it.startedAt }
                    )
                }.sortedBy { it.jobTitle.lowercase() }
                WorkerWeek(uid, mine.maxBy { it.startedAt }.workerName.ifBlank { "Crew" }, jobs, mine.any { it.isRunning })
            }
            .sortedBy { it.name.lowercase() }
    }

    /** Midnight [days] away from the day holding [ms]. */
    fun dayStart(ms: Long, days: Int = 0, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, days)
    }.timeInMillis

    /**
     * Who worked a day, whoever is on the clock first. Punches go with the day they started, and today also has any clock
     * left running from before, since somebody has to fix it. Web copy: dayHours.
     */
    fun day(entries: List<LaborEntryEntity>, dayStartMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): List<WorkerDay> {
        val next = dayStart(dayStartMs, 1, zone)
        val isToday = nowMs in dayStartMs until next
        return entries
            .filter { it.startedAt in dayStartMs until next || (isToday && it.isRunning && it.startedAt < dayStartMs) }
            .groupBy { it.workerUid }
            .map { (uid, mine) ->
                val sorted = mine.sortedBy { it.startedAt }
                WorkerDay(uid, sorted.last().workerName.ifBlank { "Crew" }, sorted, sorted.sumOf { it.hours(nowMs) })
            }
            .sortedWith(compareBy<WorkerDay> { it.running == null }.thenBy { it.name.lowercase() })
    }

    /** What the day chart covers: 6 AM to 6 PM, or wider on the hour when somebody worked outside that. Web copy: dayWindow. */
    fun dayWindow(day: List<WorkerDay>, dayStartMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): LongRange {
        val next = dayStart(dayStartMs, 1, zone)
        val all = day.flatMap { it.entries }
        val first = minOf(dayStartMs + 6 * HOUR_MS, all.minOfOrNull { it.startedAt } ?: Long.MAX_VALUE).coerceAtLeast(dayStartMs)
        val last = maxOf(dayStartMs + 18 * HOUR_MS, all.maxOfOrNull { it.endedAt ?: nowMs } ?: 0L).coerceAtMost(next)
        val from = dayStartMs + (first - dayStartMs) / HOUR_MS * HOUR_MS
        return from..minOf(next, dayStartMs + (last - dayStartMs + HOUR_MS - 1) / HOUR_MS * HOUR_MS)
    }

    /**
     * A job's hours this week and since it started, everyone together, next to the hours in its quote (0 when it has none).
     * A time and material job bills whatever it takes, so it has no quote to go over.
     */
    data class JobTotals(val jobTitle: String, val thisWeek: Double, val soFar: Double, val quoted: Double, val timeAndMaterial: Boolean = false)

    /** Marked Time & Materials, or started from the clock and not marked yet (only an admin's phone can mark it). */
    fun isTimeAndMaterial(job: EstimateEntity): Boolean =
        job.isTimeAndMaterials || job.projectTitle.startsWith(EstimateEntity.TM_TITLE_PREFIX)

    /** The week's jobs, most hours first. [entries] is every punch there is, not only this week's. */
    fun byJob(week: List<WorkerWeek>, entries: List<LaborEntryEntity>, quotedHours: Map<Long, Double>, timeAndMaterialJobs: Set<Long> = emptySet()): List<JobTotals> {
        val soFar = entries.filter { !it.isRunning }.groupBy { it.estimateId }.mapValues { (_, list) -> list.sumOf { it.hours() } }
        return week.flatMap { it.jobs }.groupBy { it.estimateId }
            .map { (id, rows) ->
                val hourly = id in timeAndMaterialJobs
                JobTotals(rows.first().jobTitle, rows.sumOf { it.total }, soFar[id] ?: 0.0, if (hourly) 0.0 else quotedHours[id] ?: 0.0, hourly)
            }
            .sortedByDescending { it.thisWeek }
    }

    /** Opens in Excel or Google Sheets: one row per worker and job, a column per day. */
    fun csv(week: List<WorkerWeek>, weekStartMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val dayFmt = SimpleDateFormat("EEE M/d", Locale.US).apply { timeZone = zone }
        val head = listOf("Worker", "Job") + dayStarts(weekStartMs, zone).take(7).map { dayFmt.format(Date(it)) } + "Total"
        val rows = week.flatMap { w -> w.jobs.map { j -> listOf(w.name, j.jobTitle) + j.days.map(::num) + num(j.total) } }
        return (listOf(head) + rows).joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",", transform = ::cell) }
    }

    private fun num(h: Double) = String.format(Locale.US, "%.2f", h)

    /** Quoted when needed. A leading = + - @ would run as a formula in Excel, so it gets an apostrophe. */
    private fun cell(raw: String): String {
        val v = if (raw.firstOrNull() in listOf('=', '+', '-', '@')) "'$raw" else raw
        return if (v.any { it in ",\"\r\n" }) "\"${v.replace("\"", "\"\"")}\"" else v
    }

    /**
     * Who a punch belongs to when the person has no account. Built from the name, so "Mike" typed twice, on the phone or
     * the office page, is one worker. Web copy: workerIdForName.
     */
    fun workerIdForName(name: String): String = "name:" + name.trim().lowercase().replace(Regex("\\s+"), " ").take(100)

    /**
     * Start and end for hours typed in for a day: from 7 AM, or earlier when that would run past [nowMs] or past
     * midnight. Null when the day hasn't had that many hours yet. Web copy: typedSpan.
     */
    fun typedSpan(dayStartMs: Long, hours: Double, nowMs: Long): Pair<Long, Long>? {
        if (!hours.isFinite() || hours <= 0.0 || hours > 24.0) return null
        val length = (hours * HOUR_MS).toLong()
        val latestEnd = minOf(dayStartMs + 24 * HOUR_MS, nowMs)
        val start = minOf(dayStartMs + 7 * HOUR_MS, latestEnd - length)
        return if (start < dayStartMs) null else start to start + length
    }

    /** Something the office should know about a punch. [warn] marks the ones worth a question; [lat]/[lng] open on a map. */
    data class PunchNote(val text: String, val warn: Boolean = false, val lat: Double? = null, val lng: Double? = null)

    /**
     * Where a punch was made and what doesn't add up, from the clock-in page's records. Workers can't change those, so a
     * time or job that was changed afterward shows here. Web copy: punchNotes in web/js/hours.js.
     */
    fun punchNotes(entry: LaborEntryEntity, records: List<CloudClockPunch>, zone: TimeZone = TimeZone.getDefault()): List<PunchNote> {
        val mine = records.filter { it.laborLocalId == entry.id }
        if (mine.isEmpty()) return listOf(PunchNote("No location: not made on the clock-in page"))
        val clock = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = zone }
        return listOf(Triple("in", "In", entry.startedAt), Triple("out", "Out", entry.endedAt)).flatMap { (kind, label, time) ->
            val r = mine.firstOrNull { it.kind == kind }
                ?: return@flatMap if (time != null) listOf(PunchNote("$label: no location, typed in later", warn = true)) else emptyList()
            buildList {
                val located = r.lat != null && r.lng != null
                if (located) add(PunchNote("$label: ${r.address.ifBlank { "location saved" }}", lat = r.lat, lng = r.lng))
                else add(PunchNote("$label: ${if (r.gps == "denied") "location was blocked on the phone" else "the phone couldn't get a location"}", warn = true))
                if (r.reason.isNotBlank()) {
                    val away = if (!located) "" else r.jobMiles?.let { "${formatMiles(it)} from the job. " } ?: "Not at the job. "
                    add(PunchNote("${away}They said: ${r.reason}", warn = true))
                } else if (located && r.jobMiles == null) add(PunchNote("$label: not checked against the job's address"))
                if (Math.abs((time ?: 0L) - r.atMs) > 60_000L) {
                    add(PunchNote("Time changed: they clocked $kind at ${clock.format(Date(r.atMs))}", warn = true))
                }
                if (kind == "in" && r.estimateLocalId != entry.estimateId) add(PunchNote("Job changed after they clocked in", warn = true))
                val late = r.createdAt?.let { Math.round((it.toDate().time - r.atMs) / 60_000.0) } ?: 0L
                if (Math.abs(late) > 10) {
                    val gap = if (late > 0) "$late min after" else "${-late} min before"
                    add(PunchNote("$label: reached the office $gap the time on it (no signal, or the phone's clock is off)", warn = true))
                }
            }
        }
    }

    private fun formatMiles(m: Double): String = when {
        m < 0.1 -> "under 0.1 mi"
        m < 10 -> String.format(Locale.US, "%.1f mi", m)
        else -> "${Math.round(m)} mi"
    }
}
