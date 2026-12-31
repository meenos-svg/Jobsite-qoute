package com.example.domain

import com.example.data.EstimateEntity
import com.example.domain.DailyLog.Key
import com.example.domain.DailyLog.Question
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The weekly log: the seven daily logs, Sunday to Saturday like the hours page, put together by job. Nothing to fill in, and the only prices are receipt totals. */
object WeeklyLog {

    /** The days of the week holding [day], as yyyy-MM-dd. */
    fun days(day: String): List<String> =
        DailyLog.dayKey(WorkerHours.weekStart(DailyLog.dayStart(day))).let { sunday -> (0..6).map { DailyLog.shift(sunday, it) } }

    data class JobWeek(val days: List<Pair<String, DailyLog.Job>>) {
        /** The last day on the job has its running totals through the week. */
        val latest: DailyLog.Job get() = days.last().second
        val hours: Double get() = days.sumOf { it.second.hours }
    }

    fun jobs(week: Map<String, List<DailyLog.Job>>): List<JobWeek> =
        week.toSortedMap().flatMap { (day, jobs) -> jobs.map { day to it } }.groupBy { it.second.id }.values.map(::JobWeek)
            .sortedBy { it.latest.title.lowercase(Locale.US) }

    /** Days with questions still open, and how many. The week can't go out until those days are finished. */
    fun unfinished(week: Map<String, List<DailyLog.Job>>, saved: Map<Key, String>): List<Pair<String, Int>> =
        week.toSortedMap().map { (day, jobs) -> day to DailyLog.unanswered(day, jobs, saved).size }.filter { it.second > 0 }

    fun canSend(week: Map<String, List<DailyLog.Job>>, saved: Map<Key, String>, offJob: Map<String, List<DailyLog.OffJob>> = emptyMap(), overhead: List<OverheadReceipt> = emptyList()) =
        (week.values.any { it.isNotEmpty() } || overhead.isNotEmpty() || offJob.values.any { it.isNotEmpty() }) && unfinished(week, saved).isEmpty()

    /** The week's office time, then yard time: what it's called, its hours, and a line for each person each day. */
    fun offJobLines(offJob: Map<String, List<DailyLog.OffJob>>): List<Triple<String, Double, List<String>>> = EstimateEntity.offJobs().mapNotNull { place ->
        val all = offJob.toSortedMap().flatMap { (day, list) -> list.filter { it.jobId == place.id }.map { day to it } }
        if (all.isEmpty()) null else Triple(place.projectTitle, all.sumOf { it.second.who.hours }, all.map { (day, o) -> "${shortDay(day)}: ${o.text}" })
    }

    /** The week's receipts that aren't for a job, oldest first. Two spaces in front marks a line under the one above it. */
    fun overheadLines(overhead: List<OverheadReceipt>): List<String> = overhead.sortedBy { it.id }.flatMap { r ->
        ReceiptWords.logLines(r).map { if (it.startsWith("  ")) it else "${shortDay(r.date)}: $it" }
    }

    fun crew(week: Map<String, List<DailyLog.Job>>, offJob: Map<String, List<DailyLog.OffJob>>) =
        week.values.flatten().flatMap { it.crew } + offJob.values.flatten().map { it.who }

    fun shortDay(day: String): String = SimpleDateFormat("EEE", Locale.US).format(Date(DailyLog.dayStart(day)))
    fun title(days: List<String>) = "${DailyLog.longDate(days.first()).substringBeforeLast(",")} to ${DailyLog.longDate(days.last())}"

    /** One job's week, line by line. Two spaces in front marks a line under the one above it. */
    fun lines(job: JobWeek, saved: Map<Key, String>): List<String> = buildList {
        val crew = job.days.flatMap { it.second.crew }.groupBy { it.name }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        if (crew.isNotEmpty()) add("Crew: " + crew.map { (name, days) -> "$name ${DailyLog.hrs(days.sumOf { it.hours })}" }.joinToString(", "))
        add("Hours this week: ${DailyLog.hrs(job.hours)}")
        add("Hours on the job so far: ${DailyLog.hoursText(job.latest)}")
        Question.entries.forEach { q ->
            // A change order shows up on the day it was written and the day it was decided, so it's listed once, as it stands now
            val said = if (q == Question.EXTRA) job.days.flatMap { it.second.changeOrders }.distinctBy { it.id }.map(DailyLog::extraLine)
            else job.days.flatMap { (day, j) ->
                (if (q in j.questions) DailyLog.entries(day, j, q, saved) else emptyList()).map { if (it.startsWith("  ")) "  $it" else "  ${shortDay(day)}: $it" }
            }
            if (said.isNotEmpty()) {
                add("${q.heading}:")
                addAll(if (q == Question.EXTRA) said.map { "  $it" } else said)
            } else if (q != Question.CREW && q != Question.WEATHER && job.days.any { q in it.second.questions }) add("${q.heading}: ${if (q == Question.WORK) q.none else "None"}")
            if (q == Question.MATERIALS) {
                // Later days have the bigger running count, so the last one for each item stands
                job.days.flatMap { (day, j) -> DailyLog.usedAgainstQuote(day, j, saved) }.associateBy { it.item.name to it.item.unit }.values
                    .forEach { add("  Against the quote: ${it.text()}") }
            }
        }
        val notes = job.days.flatMap { (day, j) -> j.notes.map { "  ${shortDay(day)}: $it" } }
        if (notes.isNotEmpty()) { add("Notes:"); addAll(notes) }
        job.days.sumOf { it.second.photos.size }.takeIf { it > 0 }?.let { add("Photos taken: $it") }
    }

    fun report(companyName: String, days: List<String>, week: Map<String, List<DailyLog.Job>>, saved: Map<Key, String>, offJob: Map<String, List<DailyLog.OffJob>> = emptyMap(), overhead: List<OverheadReceipt> = emptyList()): String = buildString {
        val jobs = jobs(week)
        val crew = crew(week, offJob)
        appendLine("Weekly log: ${title(days)}")
        if (companyName.isNotBlank()) appendLine(companyName.trim())
        appendLine("${jobs.size} job${if (jobs.size == 1) "" else "s"}, ${DailyLog.hrs(crew.sumOf { it.hours })} hours")
        if (crew.isNotEmpty()) appendLine(DailyLog.peopleText(crew))
        jobs.forEach { job ->
            appendLine()
            appendLine(job.latest.title.uppercase(Locale.US))
            if (job.latest.address.isNotBlank()) appendLine(job.latest.address)
            lines(job, saved).forEach { line ->
                val indent = line.length - line.trimStart().length
                appendLine(if (indent == 0) line else " ".repeat(indent - 2) + "- " + line.trimStart())
            }
        }
        offJobLines(offJob).forEach { (title, hours, lines) ->
            appendLine()
            appendLine("${title.uppercase(Locale.US)}: ${DailyLog.hrs(hours)} hours")
            lines.forEach { appendLine("- $it") }
        }
        if (overhead.isNotEmpty()) {
            appendLine()
            appendLine(DailyLog.OVERHEAD_TITLE.uppercase(Locale.US))
            overheadLines(overhead).forEach { appendLine(if (it.startsWith("  ")) "  - ${it.trim()}" else "- $it") }
        }
    }.trim()
}
