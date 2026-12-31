package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.VoiceMemoEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The daily log: one report for the office covering every job worked that day. Crew, hours, receipts, photos and notes
 * fill in on their own; the rest is a few questions per job, and it can't be sent until each one has an answer.
 * The only prices in it are receipt totals.
 */
object DailyLog {

    /** [none] is the button for "nothing to say", and what the report then prints. */
    enum class Question(val ask: String, val heading: String, val hint: String, val none: String) {
        WEATHER("What was the weather like?", "Weather", "Rained till noon, then cleared up", "Didn't matter, inside work"),
        CREW("Nobody clocked in on this job. Who was there, and for how long?", "Crew", "Mike and me, about 6 hours", "Nobody was there"),
        WORK("What got done today?", "Work done", "Hung the ceiling, started taping", "No work done"),
        MATERIALS("What materials got used?", "Materials used", "12 sheets of drywall, 2 buckets of mud", "None used"),
        DELIVERED("What got delivered or picked up?", "Delivered or picked up", "Lumber came at 9, short two 2x10s", "Nothing"),
        EXTRA("Any extra work that isn't in the quote?", "Extra work", "Client wants the outlet moved to the other wall", "No extra work"),
        PROBLEMS("Any problems or delays?", "Problems or delays", "Subfloor is soft by the drain", "None"),
        VISITORS("Any inspections or visitors?", "Inspections and visitors", "Rough-in passed", "None")
    }

    /** One saved answer. [day] is yyyy-MM-dd. A null [question] marks a job that was added to the day by hand. */
    data class Key(val day: String, val jobId: Long, val question: Question?) {
        fun encode() = "$day|$jobId|${question?.name ?: ADDED}"

        companion object {
            private const val ADDED = "ADDED"
            fun parse(raw: String): Key? {
                val (day, id, what) = raw.split("|").takeIf { it.size == 3 } ?: return null
                val question = Question.entries.firstOrNull { it.name == what }
                if (question == null && what != ADDED) return null
                return Key(day, id.toLongOrNull() ?: return null, question)
            }
        }
    }

    /** The saved answer when the "nothing" button was pressed. */
    const val NONE = "[none]"

    /** In front of weather the app looked up, so it's looked up again until the day is over or somebody types over it. */
    const val LOOKED_UP = "[auto]"

    fun answer(day: String, jobId: Long, q: Question, saved: Map<Key, String>) = saved[Key(day, jobId, q)].orEmpty().removePrefix(LOOKED_UP).trim()

    data class CrewLine(val name: String, val hours: Double, val onTheClock: Boolean, val uid: String = name)

    /** Somebody's office or yard time that day. It isn't a job, so it has no questions and can't hold up the log. */
    data class OffJob(val jobId: Long, val who: CrewLine, val note: String) {
        val text: String get() = "${lineText(who)}${if (note.isBlank()) "" else ", $note"}"
    }

    data class Job(
        val id: Long,
        val title: String,
        val address: String,
        val crew: List<CrewLine>,
        /** What the crew typed when they clocked out. */
        val crewNotes: List<String>,
        val receipts: List<JobReceiptEntity>,
        val photos: List<ProjectPhotoEntity>,
        val notes: List<String>,
        val checklistDone: List<String>,
        /** Extra work written up or decided on this day. The office decides on these. */
        val changeOrders: List<ChangeOrderEntity>,
        /** False on a time and material job, where everything is billed, and on one that's closed out. */
        val canFlagExtra: Boolean,
        val hoursSoFar: Double,
        val quotedHours: Double,
        val quote: List<MaterialUse.QuoteItem>,
        /** Put on the day by hand, with nothing logged on it. */
        val addedByHand: Boolean
    ) {
        val hours: Double get() = crew.sumOf { it.hours }
        val questions: List<Question> get() = Question.entries.filter {
            when (it) {
                Question.CREW -> crew.isEmpty()
                Question.EXTRA -> canFlagExtra
                else -> true
            }
        }
        /** With the crew's own notes already in the log, having nothing more to say is fine. */
        fun noneLabel(q: Question) = when {
            q == Question.WORK && crewNotes.isNotEmpty() -> "Nothing to add"
            q == Question.DELIVERED && receipts.isNotEmpty() -> "Nothing else"
            q == Question.EXTRA && changeOrders.isNotEmpty() -> "Nothing else extra"
            else -> q.none
        }
    }

    fun dayKey(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    fun dayStart(day: String): Long = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day)!!.time
    /** By the calendar, so a day with a clock change doesn't throw it off. */
    fun shift(day: String, days: Int): String =
        dayKey(Calendar.getInstance().apply { timeInMillis = dayStart(day); add(Calendar.DAY_OF_MONTH, days) }.timeInMillis)

    fun jobTitle(e: EstimateEntity) = e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } }

    /** A receipt goes on the day printed on it, or the day it was logged when that can't be read. */
    fun receiptDay(r: JobReceiptEntity): String {
        val printed = r.receiptDate.trim()
        val pattern = when {
            Regex("""\d{4}-\d{1,2}-\d{1,2}""").matches(printed) -> "yyyy-MM-dd"
            Regex("""\d{1,2}/\d{1,2}/\d{4}""").matches(printed) -> "MM/dd/yyyy"
            Regex("""\d{1,2}/\d{1,2}/\d{2}""").matches(printed) -> "MM/dd/yy"
            else -> return dayKey(r.createdAt)
        }
        val date = runCatching { SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(printed) }.getOrNull()
        return dayKey(date?.time ?: r.createdAt)
    }

    /**
     * The jobs on [day]: anything with hours or a receipt, won jobs with photos or notes, and jobs added by hand.
     * Photos and notes alone don't count on a quote that isn't won yet, because that's a walk-through.
     */
    fun jobs(
        day: String,
        estimates: List<EstimateEntity>,
        labor: List<LaborEntryEntity>,
        lines: List<EstimateLineItemEntity>,
        changeOrders: List<ChangeOrderEntity>,
        receipts: List<JobReceiptEntity>,
        photos: List<ProjectPhotoEntity>,
        quickNotes: List<OfflineQuickNoteEntity>,
        voiceMemos: List<VoiceMemoEntity>,
        quotedHours: Map<Long, Double>,
        saved: Map<Key, String>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Job> {
        val start = dayStart(day)
        val end = dayStart(shift(day, 1))
        fun onDay(ms: Long) = ms in start until end
        return estimates.mapNotNull { e ->
            val jobLabor = labor.filter { it.estimateId == e.id }
            val punches = jobLabor.filter { it.touches(start, end, nowMs) }
            val jobReceipts = receipts.filter { it.estimateId == e.id && receiptDay(it) == day }
            val jobPhotos = photos.filter { it.estimateId == e.id && onDay(it.takenAt) }.sortedBy { it.takenAt }
            val notes = quickNotes.filter { it.estimateId == e.id && onDay(it.createdAt) }.map { it.noteText.trim() } +
                voiceMemos.filter { it.estimateId == e.id && onDay(it.createdAt) && it.transcript.isNotBlank() }.map { it.transcript.trim() }
            val extras = changeOrders.filter { it.estimateId == e.id && (onDay(it.createdAt) || decidedAt(it)?.let(::onDay) == true) }.sortedBy { it.createdAt }
            val byTheHour = e.isTimeAndMaterials
            val logged = punches.isNotEmpty() || jobReceipts.isNotEmpty() || extras.isNotEmpty() ||
                (e.estimateStatus() == EstimateStatus.WON_IN_PROGRESS && (jobPhotos.isNotEmpty() || notes.isNotEmpty()))
            if (!logged && Key(day, e.id, null) !in saved) return@mapNotNull null
            Job(
                id = e.id,
                title = jobTitle(e),
                address = e.jobAddress.trim().takeIf { it != jobTitle(e) }.orEmpty(),
                crew = crew(punches, start, end, nowMs),
                crewNotes = punches.sortedBy { it.startedAt }.filter { it.saysWhat() }
                    .map { "${it.workerName.ifBlank { "Crew" }}: ${it.note.trim()}" }.distinct(),
                receipts = jobReceipts,
                photos = jobPhotos,
                notes = notes,
                checklistDone = e.checklistItems().filter { it.isCompleted && it.completedAtMs?.let(::onDay) == true }.map { it.title },
                changeOrders = extras,
                canFlagExtra = !byTheHour && !e.isClosedOut,
                hoursSoFar = jobLabor.filter { it.startedAt < end }.sumOf { it.hours(nowMs) },
                quotedHours = if (byTheHour) 0.0 else quotedHours[e.id] ?: 0.0,
                quote = if (byTheHour) emptyList() else MaterialUse.quoteItems(lines.filter { it.estimateId == e.id }, changeOrders.filter { it.estimateId == e.id }),
                addedByHand = !logged
            )
        }.sortedBy { it.title.lowercase(Locale.US) }
    }

    /** Office time on [day], then yard time, a line for each person with what they were doing. */
    fun offJob(day: String, labor: List<LaborEntryEntity>, nowMs: Long = System.currentTimeMillis()): List<OffJob> {
        val start = dayStart(day)
        val end = dayStart(shift(day, 1))
        return EstimateEntity.offJobs().flatMap { place ->
            val punches = labor.filter { it.estimateId == place.id && it.touches(start, end, nowMs) }.sortedBy { it.startedAt }
            crew(punches, start, end, nowMs).map { who ->
                OffJob(place.id, who, punches.filter { it.workerUid == who.uid && it.saysWhat() }.map { it.note.trim().replace(" — ", ": ") }.distinct().joinToString("; "))
            }
        }
    }

    private fun LaborEntryEntity.touches(start: Long, end: Long, nowMs: Long) = startedAt < end && startedAt <= nowMs && (endedAt ?: nowMs) > start
    private fun LaborEntryEntity.saysWhat() = note.isNotBlank() && !note.trim().equals(WorkerHours.ADDED_NOTE, ignoreCase = true)

    /** Everybody's hours put together from the jobs, the office and the yard: "Hours by person: Mike 8.58, Sam 7.50". Blank when nobody clocked in. */
    fun peopleText(all: List<CrewLine>): String {
        if (all.isEmpty()) return ""
        val people = all.groupBy { it.uid }.values.map { mine -> mine.first().name to mine.sumOf { it.hours } }.sortedBy { it.first.lowercase(Locale.US) }
        return "Hours by person: " + people.joinToString(", ") { (name, hours) -> "$name ${hrs(hours)}" }
    }

    /** Hours by person, counting only the part of a punch inside the day. Lunch comes out on the day the punch ended. */
    private fun crew(punches: List<LaborEntryEntity>, start: Long, end: Long, nowMs: Long): List<CrewLine> =
        punches.groupBy { it.workerUid }.values.map { mine ->
            val hours = mine.sumOf { p ->
                val stop = p.endedAt ?: nowMs
                val lunch = if (stop <= end) p.breakMinutes.coerceAtLeast(0) / 60.0 else 0.0
                ((minOf(stop, end) - maxOf(p.startedAt, start)) / 3_600_000.0 - lunch).coerceAtLeast(0.0)
            }
            CrewLine(mine.first().workerName.ifBlank { "Crew" }, hours, mine.any { it.isRunning }, mine.first().workerUid)
        }.sortedBy { it.name.lowercase(Locale.US) }

    /** Extra work only typed in isn't answered yet: it has to be flagged for the office, which files it and leaves [NONE] here. */
    fun isAnswered(day: String, job: Job, q: Question, saved: Map<Key, String>): Boolean =
        answer(day, job.id, q, saved).let { if (q == Question.EXTRA) it == NONE else it.isNotBlank() }

    /** A no has no date of its own, so it's the last time the change order was touched. */
    private fun decidedAt(co: ChangeOrderEntity) = if (co.isDeclined) co.updatedAt else co.approvedAt

    fun extraText(co: ChangeOrderEntity) = "${co.coNumber} ${co.title.trim()}: " + when {
        co.isApproved -> "approved"
        co.isDeclined -> "the office said no"
        else -> "needs a yes or no from the office"
    }

    /** Every question still waiting for an answer, in the order they're asked. */
    fun unanswered(day: String, jobs: List<Job>, saved: Map<Key, String>): List<Pair<Job, Question>> =
        jobs.flatMap { j -> j.questions.filter { !isAnswered(day, j, it, saved) }.map { j to it } }

    fun canSend(day: String, jobs: List<Job>, saved: Map<Key, String>, offJob: List<OffJob> = emptyList(), overhead: List<OverheadReceipt> = emptyList()) =
        (jobs.isNotEmpty() || offJob.isNotEmpty() || overhead.isNotEmpty()) && unanswered(day, jobs, saved).isEmpty()

    /** What the materials answers up to and including [day] add up to, for the items used on [day]. */
    fun usedAgainstQuote(day: String, job: Job, saved: Map<Key, String>): List<MaterialUse.Used> {
        fun counts(d: String) = MaterialUse.counts(answer(d, job.id, Question.MATERIALS, saved), job.quote)
        val today = counts(day)
        val days = saved.keys.filter { it.jobId == job.id && it.question == Question.MATERIALS && it.day <= day }.map { it.day }
        val soFar = days.map(::counts)
        return today.keys.map { item -> MaterialUse.Used(item, soFar.sumOf { it[item] ?: 0.0 }) }
    }

    /** "2 ea × 2x4x8 stud ($3.98)" without the price. */
    fun withoutPrices(items: String): List<String> =
        items.lines().map { it.replace(Regex("""\s*\(?\$\s?[\d,]+(\.\d+)?\)?"""), "").trim() }.filter { it.isNotBlank() }

    fun weatherText(w: DailyWeatherForecast) = "${w.conditionLabel}, high ${Math.round(w.highTempF)}, low ${Math.round(w.lowTempF)}" +
        if (w.precipInches >= 0.05) ", ${num(w.precipInches)} in. of rain or snow" else ""

    fun num(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.2f", v)
    fun hrs(v: Double): String = String.format(Locale.US, "%.2f", v)
    fun longDate(day: String): String = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(Date(dayStart(day)))

    private fun lineText(who: CrewLine) = "${who.name} ${hrs(who.hours)}${if (who.onTheClock) " (still on the clock)" else ""}"
    fun crewText(job: Job) = job.crew.joinToString(", ", transform = ::lineText)

    fun hoursText(job: Job) = if (job.quotedHours > 0.0) {
        "${hrs(job.hoursSoFar)} of ${hrs(job.quotedHours)} quoted" +
            if (job.hoursSoFar > job.quotedHours) " (${hrs(job.hoursSoFar - job.quotedHours)} over)" else ""
    } else hrs(job.hoursSoFar)

    /** Everything the log has under [q]: what filled in on its own, then what was typed. Two spaces in front marks a line under the one above it. */
    fun entries(day: String, job: Job, q: Question, saved: Map<Key, String>): List<String> {
        val answer = answer(day, job.id, q, saved)
        val typed = if (answer == NONE) emptyList() else answer.lines().map { it.trim() }.filter { it.isNotBlank() }
        return when (q) {
            Question.WORK -> job.crewNotes + job.checklistDone.map { "Finished: $it" }
            Question.DELIVERED -> job.receipts.flatMap(ReceiptWords::logLines)
            Question.EXTRA -> job.changeOrders.map(::extraLine)
            else -> emptyList()
        } + typed
    }

    fun extraLine(co: ChangeOrderEntity) =
        extraText(co) + co.reasonNote.trim().takeIf { it.isNotBlank() && it != co.title.trim() }?.let { " ($it)" }.orEmpty()

    /** What the receipts that aren't for a job go under. */
    const val OVERHEAD_TITLE = "Not for a job"

    fun report(
        companyName: String, day: String, jobs: List<Job>, saved: Map<Key, String>, offJob: List<OffJob> = emptyList(),
        /** Receipts bought that day for the business and not a job. */
        overhead: List<OverheadReceipt> = emptyList()
    ): String = buildString {
        appendLine("Daily log: ${longDate(day)}")
        if (companyName.isNotBlank()) appendLine(companyName.trim())
        val crew = jobs.flatMap { it.crew } + offJob.map { it.who }
        appendLine("${jobs.size} job${if (jobs.size == 1) "" else "s"}, ${crew.distinctBy { it.uid }.size} on the clock, ${hrs(crew.sumOf { it.hours })} hours")
        if (crew.isNotEmpty()) appendLine(peopleText(crew))
        jobs.forEach { job ->
            appendLine()
            appendLine(job.title.uppercase(Locale.US))
            if (job.address.isNotBlank()) appendLine(job.address)
            job.questions.forEach { q ->
                if (q == Question.WORK && job.crew.isNotEmpty()) {
                    appendLine("Crew: ${crewText(job)}")
                    appendLine("Hours on the job so far: ${hoursText(job)}")
                }
                val all = entries(day, job, q, saved)
                if (all.size == 1 && !all[0].startsWith("Receipt")) appendLine("${q.heading}: ${all[0]}")
                else if (all.isEmpty()) appendLine("${q.heading}: ${job.noneLabel(q)}")
                else {
                    appendLine("${q.heading}:")
                    all.forEach { appendLine(bullet(it)) }
                }
                if (q == Question.MATERIALS) {
                    usedAgainstQuote(day, job, saved).forEach { appendLine("- Against the quote: ${it.text()}") }
                }
            }
            if (job.notes.isNotEmpty()) {
                appendLine("Notes:")
                job.notes.forEach { appendLine("- $it") }
            }
            if (job.photos.isNotEmpty()) {
                val captions = job.photos.map { it.caption.trim() }.filter { it.isNotBlank() }
                appendLine("Photos taken: ${job.photos.size}" + if (captions.isEmpty()) "" else " (${captions.joinToString("; ")})")
            }
        }
        EstimateEntity.offJobs().forEach { place ->
            val lines = offJob.filter { it.jobId == place.id }
            if (lines.isNotEmpty()) {
                appendLine()
                appendLine(place.projectTitle.uppercase(Locale.US))
                lines.forEach { appendLine("- ${it.text}") }
            }
        }
        if (overhead.isNotEmpty()) {
            appendLine()
            appendLine(OVERHEAD_TITLE.uppercase(Locale.US))
            overhead.flatMap(ReceiptWords::logLines).forEach { appendLine(bullet(it)) }
        }
    }.trim()

    private fun bullet(line: String) = if (line.startsWith("  ")) "  - ${line.trim()}" else "- $line"
}
