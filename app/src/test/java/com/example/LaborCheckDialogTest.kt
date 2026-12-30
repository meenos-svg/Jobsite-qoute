package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.PastJobs
import com.example.domain.QuoteLaborCheck
import com.example.ui.LaborCheckDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class LaborCheckDialogTest {
    @get:Rule val rule = createComposeRule()

    private val check = QuoteLaborCheck.check(
        listOf(EstimateLineItemEntity(id = 1, estimateId = 1, category = "Demo", itemName = "Tear out and dispose of drywall", qty = 550.0, unit = "sq ft", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 7.5)),
        GlobalSettings(hourlyLaborRate = 65.0, laborMarkupPct = 0.0), emptyList(), emptyMap(), 0.0
    )!!

    @Test
    fun asksForTheWorkerCostAndSends() {
        var saved = 0.0
        var sent = 0
        rule.setContent { LaborCheckDialog("Bath", check, showMoney = true, onSetCrewCost = { saved = it }, onSend = { sent++ }, onGoBack = {}) }
        rule.onNodeWithText("7.5 man-hours on the whole job").assertExists()
        rule.onNodeWithText("no line for the dump", substring = true).assertExists()
        rule.onNodeWithTag("labor_check_cost").performScrollTo().performTextInput("38")
        rule.onNodeWithTag("labor_check_save_cost").performClick()
        assertEquals(38.0, saved, 0.0)
        rule.onNodeWithText("Send anyway").performClick()
        assertEquals(1, sent)
    }

    @Test
    fun aWorkerCostAsHighAsTheRateIsFlaggedAndCanBeChangedHere() {
        var saved = 0.0
        val seen = androidx.compose.runtime.mutableStateOf(check.copy(crewCostPerHour = 75.0))
        rule.setContent {
            LaborCheckDialog("Bath", seen.value, showMoney = true, onSetCrewCost = { saved = it; seen.value = check.copy(crewCostPerHour = it) }, onSend = {}, onGoBack = {})
        }
        rule.onNodeWithTag("worker_cost_too_high").assertExists()
        rule.onNodeWithTag("change_worker_cost").performScrollTo().performClick()
        rule.onNodeWithTag("labor_check_cost").performScrollTo().performTextReplacement("50")
        rule.onNodeWithTag("labor_check_save_cost").performClick()
        assertEquals(50.0, saved, 0.0)
        rule.onNodeWithTag("worker_cost_too_high").assertDoesNotExist()
        rule.onNodeWithText("You charge $15.00 on top of that, which is 30%.").assertExists()
    }

    @Test
    fun crewSeeHoursButNoMoney() {
        rule.setContent { LaborCheckDialog("Bath", check.copy(crewCostPerHour = 80.0), showMoney = false, onSetCrewCost = {}, onSend = {}, onGoBack = {}) }
        rule.onNodeWithText("73 sq ft per man-hour", substring = true).assertExists()
        rule.onAllNodesWithText("$", substring = true).assertCountEquals(0)
    }

    @Test
    fun checkQuoteIsNamedForTheWholeJobAndItsButtonForTheTrade() {
        val fix = com.example.domain.ProposedScopeQuantityUpdate(lineItemId = 1, itemName = "Underlayment", category = "Underlayment", unit = "Underlayment", oldQty = 1.0, newQty = 1.0, oldLaborHours = 1.0, newLaborHours = 1.0)
        val result = com.example.domain.DeckCheckResult(updates = listOf(fix), labor = check, kind = com.example.domain.CheckKind.FLOOR)
        rule.setContent { com.example.ui.DeckCheckDialog(result, onApply = {}, onClose = {}) }
        rule.onNodeWithText("Check quote").assertExists()
        rule.onNodeWithText("Flooring check").assertExists()
        rule.onNodeWithText("Apply flooring fixes").assertExists()
    }

    private val past = PastJobs.Result(
        listOf(PastJobs.Job(2, "Smith bath", 10.0, 15.0, BigDecimal("400.00"), BigDecimal("455.10")), PastJobs.Job(3, "Jones", 20.0, 28.0, BigDecimal.ZERO, null)),
        mapOf(1L to PastJobs.LineHistory(11.0, listOf("Smith bath", "Jones"), measured = true))
    )

    @Test
    fun offersWhatPastJobsTook() {
        var used = 0.0
        val slow = check.copy(dump = null, past = past)
        assertTrue(slow.needsALook)
        rule.setContent { LaborCheckDialog("Bath", slow, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, onUseHours = { _, h -> used = h }) }
        rule.onNodeWithText("2 jobs like this took 43% more man-hours than quoted. At that pace this job takes 10.8, not 7.5.").assertExists()
        rule.onNodeWithText("receipts \$455.10", substring = true).assertExists()
        rule.onNodeWithText("Past pace: 11 hrs for this much (50 sq ft per man-hour), over 2 past jobs.").assertExists()
        rule.onNodeWithText("Use 11 hrs").performScrollTo().performClick()
        assertEquals(11.0, used, 0.0)
    }

    @Test
    fun saysSoWithNothingToGoBy() {
        rule.setContent { LaborCheckDialog("Bath", check.copy(past = PastJobs.Result()), showMoney = false, onSetCrewCost = {}, onSend = {}, onGoBack = {}, onUseHours = { _, _ -> }) }
        rule.onNodeWithText("Nothing to go by yet", substring = true).assertExists()
        rule.onAllNodesWithText("Use ", substring = true).assertCountEquals(0)
    }

    @Test
    fun eachFixShowsTheNewTotalAndWaitsForATap() {
        val rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 10.0, taxRatePct = 0.0)
        val sheets = EstimateLineItemEntity(id = 1, estimateId = 1, category = "Demo", itemName = "Tear out drywall", qty = 10.0, unit = "sheet", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 4.0, matchedSkuCode = "11")
        val book = com.example.data.PriceBookItemEntity(lowes_item_number = "11", category = "Demo", itemName = "Tear out drywall", unit = "sheet", unitCost = 0.0, defaultLaborHrs = 0.6)
        val short = QuoteLaborCheck.check(listOf(sheets), rates, listOf(book), emptyMap(), 0.0)!!
        val did = mutableListOf<String>()
        rule.setContent {
            LaborCheckDialog("Bath", short, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {},
                onUseHours = { _, h -> did += "hours $h" }, onAddDump = { _, fee, h -> did += "dump $fee $h" }, onSetRate = { r, m -> did += "rate $r $m" }, onOkayHours = { did += "okay ${it.id}" })
        }
        rule.onNodeWithText("Total goes from \$300.00 to \$450.00.").assertExists()
        rule.onNodeWithTag("dump_fee").performScrollTo().performTextInput("200")
        rule.onNodeWithTag("dump_hours").performScrollTo().performTextInput("2")
        rule.onNodeWithText("Total goes from \$300.00 to \$670.00.", substring = true).assertExists()
        rule.onNodeWithTag("change_rate").performScrollTo().performClick()
        rule.onNodeWithTag("check_rate").performScrollTo().performTextReplacement("65")
        rule.onNodeWithText("Total goes from \$300.00 to \$260.00. Changes every draft", substring = true).assertExists()
        assertEquals("nothing changes before a tap", emptyList<String>(), did)
        rule.onNodeWithTag("save_rate").performScrollTo().performClick()
        rule.onNodeWithTag("add_dump").performScrollTo().performClick()
        rule.onNodeWithText("Use 6 hrs").performScrollTo().performClick()
        rule.onNodeWithText("Second look: your Price Book baseline is 6 hrs for 10.").assertExists()
        rule.onNodeWithText("Hours are right").performScrollTo().performClick()
        assertEquals(listOf("rate 65.0 0.0", "dump 200.0 2.0", "hours 6.0", "okay 1"), did)
    }

    @Test
    fun showsBothHoursAndChangesTheCushion() {
        val rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 0.0, taxRatePct = 0.0, hoursCushion = com.example.data.HoursCushion(10.0, mapOf(2L to 20.0)))
        fun framing(id: Long, hours: Double) = EstimateLineItemEntity(id = id, estimateId = 1, category = "Framing", itemName = "Wall $id", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = hours)
        val bid = QuoteLaborCheck.check(listOf(framing(1, 80.0), framing(2, 20.0)), rates, emptyList(), emptyMap(), 0.0)!!.copy(usualCushionPct = 10.0)
        val did = mutableListOf<String>()
        rule.setContent { LaborCheckDialog("Bath", bid, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, onSetCushion = { pct, all -> did += "$pct $all" }) }
        rule.onNodeWithText("100 man-hours on the whole job").assertExists()
        rule.onNodeWithText("Plus 8 hrs of cushion (10%), so the client pays for 108.").assertExists()
        rule.onNodeWithText("1 line gets no cushion because you set the hours yourself.").assertExists()
        rule.onNodeWithTag("change_cushion").performScrollTo().performClick()
        rule.onNodeWithTag("cushion_pct").performScrollTo().performTextReplacement("15")
        rule.onNodeWithText("Total goes from \$8,100.00 to \$8,400.00.").assertExists()
        rule.onNodeWithTag("save_cushion_new").performScrollTo().performClick()
        rule.onNodeWithTag("change_cushion").performScrollTo().performClick()
        rule.onNodeWithTag("cushion_pct").performScrollTo().performTextReplacement("5")
        rule.onNodeWithTag("save_cushion").performScrollTo().performClick()
        assertEquals(listOf("15.0 true", "5.0 false"), did)
    }

    @Test
    fun asksTheAiOnlyWhenTappedAndOffersItsHours() {
        val wall = EstimateLineItemEntity(id = 1, estimateId = 1, category = "Framing", itemName = "Frame wall", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 4.0)
        val rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 0.0, taxRatePct = 0.0, hoursCushion = com.example.data.HoursCushion(10.0))
        val quote = QuoteLaborCheck.check(listOf(wall), rates, emptyList(), emptyMap(), 0.0)!!
        var shown by androidx.compose.runtime.mutableStateOf(quote)
        var asked = 0
        var used = 0.0
        rule.setContent { LaborCheckDialog("Bath", shown, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, onUseHours = { _, h -> used = h }, onAskAi = { asked++ }) }
        assertEquals(0, asked)
        rule.onNodeWithText("Ask AI about the hours").performScrollTo().performClick()
        assertEquals(1, asked)
        val answer = com.example.domain.AiHours.answer(listOf(wall), """{"lines":[{"line":1,"hours":6,"hours_low":5,"hours_high":9,"why":"12 ft wall"}]}""")
        shown = quote.withAi(com.example.domain.AiHours.State(answer = answer))
        rule.onNodeWithText("About 6 man-hours, somewhere from 5 to 9. You have 4 before the cushion.").assertExists()
        rule.onNodeWithText("AI guess: 6 hrs, from 5 to 9. 12 ft wall").assertExists()
        rule.onNodeWithText("Total goes from \$330.00 to \$495.00.").assertExists()
        rule.onNodeWithTag("use_ai_hours_1").performScrollTo().performClick()
        assertEquals(6.0, used, 0.0)
        shown = quote.withAi(com.example.domain.AiHours.State(problem = "You're offline."))
        rule.onNodeWithText("You're offline.").assertExists()
    }
}
