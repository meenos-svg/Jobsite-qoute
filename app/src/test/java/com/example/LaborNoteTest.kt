package com.example

import com.example.data.LaborEntryEntity
import com.example.ui.laborNote
import com.example.ui.laborTaskOf
import org.junit.Assert.assertEquals
import org.junit.Test

class LaborNoteTest {
    private fun entry(note: String) = LaborEntryEntity(estimateId = 1, workerUid = "u", workerName = "U", startedAt = 0, note = note)

    @Test
    fun taskSurvivesWrapUpDetails() {
        val note = laborNote("Drywall", "Hung 12 sheets in hall; Used: 12 sheets, 2 boxes screws")
        assertEquals("Drywall — Hung 12 sheets in hall; Used: 12 sheets, 2 boxes screws", note)
        assertEquals("Drywall", laborTaskOf(entry(note)))
        assertEquals("", laborTaskOf(entry("Added manually")))
        assertEquals("Hung trim", laborNote("", "Hung trim"))
        assertEquals(500, laborNote("Paint", "x".repeat(900)).length)
    }

    @Test
    fun lunchComesOutOfHours() {
        val start = 1_700_000_000_000L
        val e = LaborEntryEntity(estimateId = 1, workerUid = "u", workerName = "U", startedAt = start, endedAt = start + 8 * 3_600_000L, breakMinutes = 30)
        assertEquals(7.5, e.hours(), 1e-9)
        assertEquals(30, LaborEntryEntity.suggestedBreakMinutes(6.5))
        assertEquals(0, LaborEntryEntity.suggestedBreakMinutes(5.9))
    }
}
