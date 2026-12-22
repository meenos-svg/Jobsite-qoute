package com.example

import com.example.data.JobChecklistItem
import com.example.data.LaborEntryEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.domain.DailyJobReport
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class DailyJobReportTest {

    @Test
    fun report_includesTodaysHoursNotesAndChecklist_withoutPrices() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 28, 17, 0, 0) }.timeInMillis
        val day = DailyJobReport.startOfDay(now)
        val hour = 3_600_000L
        val report = DailyJobReport.build(
            companyName = "PPM Construction LLC",
            jobTitle = "shower replacement",
            jobAddress = "7 Sample Rd",
            labor = listOf(
                LaborEntryEntity(estimateId = 1, workerUid = "a", workerName = "Phillip", startedAt = day + 8 * hour, endedAt = day + 12 * hour),
                LaborEntryEntity(estimateId = 1, workerUid = "b", workerName = "Mike", startedAt = day + 9 * hour, endedAt = day + 11 * hour),
                LaborEntryEntity(estimateId = 1, workerUid = "a", workerName = "Phillip", startedAt = day - 20 * hour, endedAt = day - 18 * hour)
            ),
            photos = emptyList(),
            quickNotes = listOf(OfflineQuickNoteEntity(estimateId = 1, noteText = "Subfloor soft by drain", createdAt = day + 10 * hour)),
            voiceMemos = emptyList(),
            checklist = listOf(
                JobChecklistItem(id = "1", title = "Demo", status = "completed", completedAtMs = day + 11 * hour, completedByName = "Mike"),
                JobChecklistItem(id = "2", title = "Inspection", status = "pending")
            ),
            nowMs = now
        )
        assertTrue(report.contains("Phillip: 4.00 hrs"))
        assertTrue(report.contains("Mike: 2.00 hrs"))
        assertTrue(report.contains("Total: 6.00 hrs"))
        assertTrue(report.contains("Subfloor soft by drain"))
        assertTrue(report.contains("1 of 2 complete"))
        assertTrue(report.contains("✓ Demo (Mike)"))
        assertTrue(report.contains("Next up: Inspection"))
        assertTrue(!report.contains("$"))
    }
}
