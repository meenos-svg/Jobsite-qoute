package com.example

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
        rule.onNodeWithText("dump fee", substring = true).assertExists()
        rule.onNodeWithTag("labor_check_cost").performScrollTo().performTextInput("38")
        rule.onNodeWithTag("labor_check_save_cost").performClick()
        assertEquals(38.0, saved, 0.0)
        rule.onNodeWithText("Send anyway").performClick()
        assertEquals(1, sent)
    }

    @Test
    fun crewSeeHoursButNoMoney() {
        rule.setContent { LaborCheckDialog("Bath", check.copy(crewCostPerHour = 80.0), showMoney = false, onSetCrewCost = {}, onSend = {}, onGoBack = {}) }
        rule.onNodeWithText("73 sq ft per man-hour", substring = true).assertExists()
        rule.onAllNodesWithText("$", substring = true).assertCountEquals(0)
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
}
