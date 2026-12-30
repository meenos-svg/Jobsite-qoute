package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.LaborEntryEntity
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.MarginHealthBand
import com.example.domain.PnlCostBasis
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.ProfitLossCalculator
import com.example.domain.QuoteMargin
import com.example.ui.QuoteMarginChip
import com.example.ui.WorkerCostCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 40 man-hours at a flat $75 and $1,000 of materials marked up 15%: a $4,150 price. A worker costs $55. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class QuoteMarginTest {
    @get:Rule val rule = createComposeRule()

    private val rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 15.0, taxRatePct = 6.0)
    private val job = EstimateEntity(id = 1, projectTitle = "Deck", status = EstimateStatus.WON_IN_PROGRESS.wireValue)
    private val lines = listOf(
        EstimateLineItemEntity(id = 1, estimateId = 1, category = "Deck", itemName = "Framing", qty = 1.0, unit = "job", wastePct = 0.0, unitMaterialCost = 1000.0, laborHours = 40.0)
    )
    private val calc = EstimateCalculator.calculate(lines, rates)

    private fun clocked(hours: Int) = List(hours) { LaborEntryEntity(estimateId = 1, workerUid = "a", workerName = "A", startedAt = 0, endedAt = 3_600_000L) }
    private fun pnl(crew: Double, target: Double = 15.0, hours: Int = 0) = ProfitLossCalculator.calculate(
        listOf(job), lines, rates, PnlStatusFilter.ALL, PnlTimeframeFilter.ALL_TIME, crewCostPerHour = crew, targetMarginPct = target,
        allLaborEntries = if (hours > 0) clocked(hours) else emptyList()
    )
    private fun health(crew: Double, target: Double = 15.0) = ActiveMarginHealthCalculator.calculate(listOf(job), lines, rates, targetMarginPct = target, crewCostPerHour = crew)

    @Test
    fun laborCountsAtWhatAWorkerCostsNotWhatTheClientPays() {
        val margin = QuoteMargin.of(calc, 55.0)
        assertEquals(950.0, margin.profit.toDouble(), 0.0)
        assertEquals(22.9, margin.pct, 0.0)

        val row = pnl(55.0).jobRows.single()
        assertEquals("the P&L agrees with the quote", 950.0, row.netProfit.toDouble(), 0.0)
        assertEquals(22.89, row.marginPct, 0.0)
        val point = health(55.0).points.single()
        assertEquals("and so does the target chart", 950.0, point.projectedProfit.toDouble(), 0.0)
        assertEquals(MarginHealthBand.HEALTHY, point.healthBand)
        assertEquals("cutting an hour saves what a worker costs", 55.0, point.effectiveHourlyLaborRate.toDouble(), 0.0)
    }

    @Test
    fun saysWhenItCantKnowTheMargin() {
        assertFalse(QuoteMargin.of(calc, 0.0).knowsCost)
        assertTrue(pnl(0.0).missingCrewCost)
        assertFalse(pnl(55.0).missingCrewCost)
        val materialsOnly = EstimateCalculator.calculate(lines.map { it.copy(laborHours = 0.0) }, rates)
        assertTrue(QuoteMargin.of(materialsOnly, 0.0).knowsCost)
        assertEquals("a 15% markup isn't a 15% margin", 13.0, QuoteMargin.of(materialsOnly, 0.0).pct, 0.0)
    }

    @Test
    fun jobsUnderTheTargetAreFlaggedAgainstThePickedTarget() {
        assertFalse(pnl(55.0, target = 15.0).jobRows.single().isLowMargin)
        assertTrue(pnl(55.0, target = 25.0).jobRows.single().isLowMargin)
        assertEquals(1, pnl(55.0, target = 25.0).lowMarginCount)
    }

    @Test
    fun hoursPastTheQuoteCutTheActualMarginRightAway() {
        // 45 hours x $55 = $2,475, still under the $3,000 the client pays for labor
        val row = pnl(55.0, hours = 45).jobRows.single()
        assertEquals(675.0, row.marginProfitActual(), 0.0)
        assertTrue(row.isOverBudget)
    }

    private fun com.example.domain.JobPnlRow.marginProfitActual() = netProfitFor(PnlCostBasis.ACTUALS).toDouble()

    @Test
    fun quoteBarAsksForTheCostThenShowsTheMargin() {
        var saved = 0.0
        rule.setContent { QuoteMarginChip(QuoteMargin.of(calc, 0.0), 15.0) { saved = it } }
        rule.onNodeWithTag("admin_estimate_margin_badge").performClick()
        rule.onNodeWithTag("labor_check_cost").performTextInput("55")
        rule.onNodeWithTag("labor_check_save_cost").performClick()
        assertEquals(55.0, saved, 0.0)
    }

    @Test
    fun tappingTheMarginChangesACostThatsAlreadySaved() {
        var saved = 0.0
        rule.setContent { QuoteMarginChip(QuoteMargin.of(calc, 75.0), 15.0, 75.0) { saved = it } }
        rule.onNodeWithTag("admin_estimate_margin_badge").performClick()
        rule.onNodeWithTag("labor_check_cost").assertTextContains("75")
        rule.onNodeWithTag("labor_check_cost").performTextReplacement("55")
        rule.onNodeWithTag("labor_check_save_cost").performClick()
        assertEquals(55.0, saved, 0.0)
    }

    @Test
    fun quoteBarSaysWhenItsUnderTheTarget() {
        rule.setContent {
            Column {
                QuoteMarginChip(QuoteMargin.of(calc, 55.0), 15.0) {}
                QuoteMarginChip(QuoteMargin.of(calc, 70.0), 15.0) {}
                WorkerCostCard(55.0) {}
            }
        }
        rule.onNodeWithText("Margin 22.9% ($950.00)").assertExists()
        rule.onNodeWithText("Margin 8.4% ($350.00), under your 15%").assertExists()
        rule.onNodeWithText("Your overhead still comes out of it.", substring = true).assertExists()
    }
}
