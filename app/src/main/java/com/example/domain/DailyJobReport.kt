package com.example.domain

import com.example.data.JobChecklistItem
import com.example.data.LaborEntryEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.VoiceMemoEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Plain-text end-of-day summary for one job (no prices), to share by text or email. */
object DailyJobReport {

    fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun build(
        companyName: String,
        jobTitle: String,
        jobAddress: String,
        labor: List<LaborEntryEntity>,
        photos: List<ProjectPhotoEntity>,
        quickNotes: List<OfflineQuickNoteEntity>,
        voiceMemos: List<VoiceMemoEntity>,
        checklist: List<JobChecklistItem>,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val dayStart = startOfDay(nowMs)
        val dayEnd = dayStart + 24L * 60L * 60L * 1000L
        fun today(ms: Long) = ms in dayStart until dayEnd
        val timeFmt = SimpleDateFormat("h:mm a", Locale.US)

        // Hours worked today (the part of each entry that falls within today), less lunch on the day the shift ended
        val hoursByPerson = linkedMapOf<String, Double>()
        labor.forEach { e ->
            val start = maxOf(e.startedAt, dayStart)
            val end = minOf(e.endedAt ?: nowMs, dayEnd, nowMs)
            if (end > start) {
                val name = e.workerName.ifBlank { "Crew" }
                val lunch = if ((e.endedAt ?: nowMs) <= dayEnd) e.breakMinutes.coerceAtLeast(0) / 60.0 else 0.0
                hoursByPerson[name] = (hoursByPerson[name] ?: 0.0) + ((end - start) / 3_600_000.0 - lunch).coerceAtLeast(0.0)
            }
        }
        val photosToday = photos.filter { today(it.takenAt) }
        val notesToday = quickNotes.filter { today(it.createdAt) }
        val memosToday = voiceMemos.filter { today(it.createdAt) }
        val doneToday = checklist.filter { it.isCompleted && (it.completedAtMs?.let(::today) == true) }
        val applicable = checklist.filter { !it.isNotApplicable }

        return buildString {
            appendLine("Daily job report • ${SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(Date(nowMs))}")
            appendLine(jobTitle.ifBlank { "Job" })
            if (jobAddress.isNotBlank() && jobAddress != jobTitle) appendLine(jobAddress)
            if (companyName.isNotBlank()) appendLine(companyName)
            appendLine()

            appendLine("HOURS")
            if (hoursByPerson.isEmpty()) appendLine("- No time logged today")
            hoursByPerson.forEach { (name, h) -> appendLine("- $name: ${fmt(h)} hrs") }
            if (hoursByPerson.size > 1) appendLine("- Total: ${fmt(hoursByPerson.values.sum())} hrs")
            labor.firstOrNull { it.isRunning }?.let {
                val sinceFmt = if (today(it.startedAt)) timeFmt else SimpleDateFormat("EEE MMM d, h:mm a", Locale.US)
                appendLine("  (${it.workerName.ifBlank { "Crew" }} still on the clock since ${sinceFmt.format(Date(it.startedAt))})")
            }
            appendLine()

            appendLine("PHOTOS")
            if (photosToday.isEmpty()) appendLine("- None today")
            else {
                appendLine("- ${photosToday.size} photo(s) taken")
                photosToday.filter { it.caption.isNotBlank() }.take(8).forEach { appendLine("  • ${it.caption.trim()}") }
            }
            appendLine()

            appendLine("NOTES")
            if (notesToday.isEmpty() && memosToday.isEmpty()) appendLine("- None today")
            notesToday.forEach { appendLine("- ${it.noteText.trim()}") }
            memosToday.forEach { m ->
                appendLine("- Voice memo: " + m.transcript.trim().ifBlank { "(not transcribed)" })
            }
            appendLine()

            appendLine("CHECKLIST")
            if (applicable.isEmpty()) appendLine("- No checklist")
            else {
                appendLine("- ${applicable.count { it.isCompleted }} of ${applicable.size} complete")
                doneToday.forEach { appendLine("  ✓ ${it.title}" + if (it.completedByName.isNotBlank()) " (${it.completedByName})" else "") }
                applicable.filter { !it.isCompleted }.take(3).takeIf { it.isNotEmpty() }?.let { next ->
                    appendLine("- Next up: " + next.joinToString(", ") { it.title })
                }
            }
        }.trim()
    }

    private fun fmt(h: Double) = String.format(Locale.US, "%.2f", h)
}
