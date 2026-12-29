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
import com.example.domain.QuoteLaborCheck
import com.example.ui.LaborCheckDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    @Test
    fun checkQuoteIsNamedForTheWholeJobAndItsButtonForTheTrade() {
        val fix = com.example.domain.ProposedScopeQuantityUpdate(lineItemId = 1, itemName = "Underlayment", category = "Underlayment", unit = "Underlayment", oldQty = 1.0, newQty = 1.0, oldLaborHours = 1.0, newLaborHours = 1.0)
        val result = com.example.domain.DeckCheckResult(updates = listOf(fix), labor = check, kind = com.example.domain.CheckKind.FLOOR)
        rule.setContent { com.example.ui.DeckCheckDialog(result, onApply = {}, onClose = {}) }
        rule.onNodeWithText("Check quote").assertExists()
        rule.onNodeWithText("Flooring check").assertExists()
        rule.onNodeWithText("Apply flooring fixes").assertExists()
    }
}
