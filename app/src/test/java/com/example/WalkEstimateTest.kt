package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.data.EstimateLineItemEntity
import com.example.domain.ScopePriceSource
import com.example.domain.StagedScopeReviewItem
import com.example.domain.WalkBuilder
import com.example.domain.WalkEstimate
import com.example.ui.WalkQuestionsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The AI Estimate on a walk-through quote: his counts stand, blanks get filled, nothing is counted twice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class WalkEstimateTest {
    @get:Rule val rule = createComposeRule()

    private fun line(id: Long, name: String, qty: Double, note: String, cost: Double = 0.0, hours: Double = 0.0) =
        EstimateLineItemEntity(id = id, estimateId = 1, category = "Electrical", itemName = name, qty = qty, unit = "each", wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, verificationNote = note)
    private fun ai(name: String, qty: Double = 1.0, cost: Double = 0.0, hours: Double = 0.0) =
        StagedScopeReviewItem(draftId = name, category = "General", itemName = name, qty = qty, unit = "each", wastePct = 10.0, unitMaterialCost = cost, laborHours = hours, priceSource = if (cost > 0) ScopePriceSource.AI_ESTIMATE else ScopePriceSource.NONE)
    private val both = "${WalkBuilder.FROM} ${WalkBuilder.NO_PRICE} ${WalkBuilder.NO_HOURS}"

    @Test
    fun fillsBlanksAndKeepsHisCounts() {
        val lines = listOf(line(1, "New outlet", 4.0, both), line(2, "New switch", 2.0, WalkBuilder.FROM, cost = 3.0, hours = 1.0), line(3, "Labor: painting", 1.0, "${WalkBuilder.FROM} ${WalkBuilder.NO_HOURS}"),
            line(4, "Lintel for 38-in door opening, size not picked", 1.0, "${WalkBuilder.FROM} ${WalkBuilder.NO_PRICE}"))
        assertTrue(WalkEstimate.applies(lines))
        val out = WalkEstimate.sort(listOf(ai("new outlet", qty = 2.0, cost = 5.0, hours = 1.0), ai("New switch", cost = 9.0, hours = 9.0), ai("Labor: painting", hours = 6.0),
            ai(lines[3].itemName, cost = 80.0), ai("Wire nuts", cost = 4.0)), lines)
        assertEquals(listOf("New outlet", "Labor: painting", "Wire nuts"), out.map { it.itemName })
        out[0].let { assertEquals(4.0, it.qty, 0.0); assertEquals(2.0, it.laborHours, 0.0); assertEquals(1L, it.fillsLineId); assertEquals(0.0, it.wastePct, 0.0) }
        assertNull(out[2].fillsLineId)
        val done = WalkEstimate.fill(lines[0], out[0])
        assertEquals("New outlet", done.itemName); assertEquals(4.0, done.qty, 0.0); assertEquals(5.0, done.unitMaterialCost, 0.0); assertEquals(2.0, done.laborHours, 0.0)
        assertEquals("${WalkBuilder.FROM} AI price, check it. AI hours.", done.verificationNote)
        // a price he typed while the list was open isn't touched
        assertEquals(7.0, WalkEstimate.fill(lines[0].copy(unitMaterialCost = 7.0), out[0]).unitMaterialCost, 0.0)
        // filled once, a second estimate has nothing left to fill there
        assertTrue(WalkEstimate.sort(listOf(ai("New outlet", cost = 6.0, hours = 3.0)), listOf(done)).isEmpty())
        val prompt = WalkEstimate.promptBlock(lines)
        assertTrue(prompt, "- New outlet | 4 each | NEEDS estimated_unit_cost, NEEDS labor_hours" in prompt && "size not picked | 1 each\n" !in prompt && prompt.endsWith("size not picked | 1 each"))
    }

    @Test
    fun anotherNameForTheSameThingComesUnticked() {
        val lines = listOf(line(1, "32-in x 80-in Prehung Interior Door, left hand", 1.0, WalkBuilder.FROM))
        val out = WalkEstimate.sort(listOf(ai("Prehung Interior Door 32 x 80"), ai("Prehung Interior Door 30 x 80"), ai("Remove prehung interior door"), ai("Door casing")), lines)
        assertEquals(listOf(false, true, true, true), out.map { it.isIncluded })
        assertTrue("already on the quote" in out[0].verificationNote)
        assertFalse(WalkEstimate.alike("Drywall screws", "Drywall sheets"))
    }

    @Test
    fun skippedQuestionsGoUnderStillNeeded() {
        val one = WalkEstimate.putAnswers("Notes here", listOf("What's under the kitchen floor?" to "plank", "Any smoke detectors upstairs?" to " "))
        assertEquals("Notes here\n\nTakeoff details:\n- What's under the kitchen floor? plank\n\nStill needed (skipped at the estimate):\n- Any smoke detectors upstairs?", one)
        assertEquals("$one", WalkEstimate.putAnswers(one, listOf("Any smoke detectors upstairs?" to "")))
        val two = WalkEstimate.putAnswers(one, listOf("Any smoke detectors upstairs?" to "two"))
        assertTrue(two, "Still needed" !in two && two.endsWith("- Any smoke detectors upstairs? two") && "plank" in two && two.startsWith("Notes here"))
    }

    @Test
    fun everyRoomGetsAPicture() = assertEquals(listOf("k1", "h1", "b1", "k2", "k3"), WalkEstimate.spread(listOf("k1", "k2", "h1", "k3", "b1")) { it.take(1) })

    @Test
    fun answersOrSkipsThenBuilds() {
        var got = emptyList<Pair<String, String>>()
        rule.setContent { WalkQuestionsContent(listOf("Which way does the back door swing?", "Is the attic insulated?"), { got = it }, {}) }
        rule.onNodeWithText("Skip all and build it").assertIsDisplayed()
        rule.onNodeWithTag("walk_answer_0").performTextInput("right")
        rule.onNodeWithTag("walk_questions_build").performClick()
        assertEquals(listOf("Which way does the back door swing?" to "right", "Is the attic insulated?" to ""), got)
    }
}
