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
}
