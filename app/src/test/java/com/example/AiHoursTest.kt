package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.AiHours
import com.example.domain.QuoteLaborCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiHoursTest {
    private fun line(id: Long, name: String, hours: Double, qty: Double = 10.0) = EstimateLineItemEntity(
        id = id, estimateId = 1, category = "Drywall", itemName = name, qty = qty, unit = "sheet", wastePct = 0.0, unitMaterialCost = 14.37, laborHours = hours)
    private val lines = listOf(line(11, "Hang drywall for Jane Miller", 3.25), line(12, "Tape and finish", 9.5), line(13, "Corner bead", 0.0))
    private val json = """{"lines":[{"line":1,"hours":6.04,"hours_low":4,"hours_high":8,"why":"10 sheets at 36 min"},
        {"line":2,"hours":8,"hours_low":9,"hours_high":7,"why":""},{"line":3,"hours":1,"hours_low":0.5,"hours_high":2},
        {"line":9,"hours":5},{"line":0,"hours":5},{"line":1,"hours":99}]}"""

    @Test
    fun sendsTheWorkAndNothingPrivate() {
        val text = AiHours.prompt(lines, EstimateEntity(projectTitle = "Miller bath", clientName = "Jane Miller", jobAddress = "412 Oak Hollow Rd, Romney, WV 26757", scopeNotes = "Redo bath at 412 Oak Hollow Rd. Call Jane 304-555-0188"))
        listOf("Jane", "Miller", "Oak Hollow", "26757", "0188", "14.37", "3.25", "9.5").forEach { assertFalse(it, it in text) }
        assertTrue("Tape and finish" in text)
        assertTrue("Redo bath" in text)
    }

    @Test
    fun readsTheAnswerAndDropsWhatDoesntFit() {
        val read = AiHours.parse(lines, json)
        assertEquals(AiHours.Guess(6.0, 4.0, 8.0, "10 sheets at 36 min"), read[11])
        assertEquals("a backwards range closes up", AiHours.Guess(8.0, 8.0, 8.0, ""), read[12])
        assertEquals(setOf(11L, 12L, 13L), read.keys)
        assertThrows(IllegalStateException::class.java) { AiHours.parse(lines, """{"lines":[]}""") }
    }

    @Test
    fun sitsNextToTheQuotesHoursWithoutHoldingItUp() {
        val check = QuoteLaborCheck.check(lines, GlobalSettings(), emptyList(), emptyMap(), 0.0)!!
        val asked = check.withAi(AiHours.State(answer = AiHours.answer(lines, json)))
        assertEquals(15.0, asked.aiTotal!!.hours, 1e-9)
        assertEquals(check.hours, asked.hours, 0.0)
        assertEquals("the bead has no hours, but the AI says it's work", 3, asked.lines.size)
        fun at(id: Long) = asked.lines.single { it.item.id == id }
        assertTrue(asked.underAi(at(11)) && asked.asksAbout(at(11)))
        assertFalse(asked.underAi(at(12)))
        assertEquals(check.needsALook, asked.needsALook)

        // Its answer is for 10 sheets, not 20
        val more = lines.map { if (it.id == 11L) it.copy(qty = 20.0) else it }
        val changed = QuoteLaborCheck.check(more, GlobalSettings(), emptyList(), emptyMap(), 0.0)!!.withAi(asked.ai)
        assertNull(changed.aiGuess(changed.lines.single { it.item.id == 11L }))
        assertEquals(listOf(11L), changed.aiMissed.map { it.item.id })
    }
}
