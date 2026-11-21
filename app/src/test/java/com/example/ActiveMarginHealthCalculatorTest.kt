package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.ActiveMarginSort
import com.example.domain.MarginHealthBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveMarginHealthCalculatorTest {

    private val settings = GlobalSettings(
        hourlyLaborRate = 100.0,
        materialMarkupPct = 20.0,
        laborMarkupPct = 10.0,
        taxRatePct = 8.0,
        taxMaterialsOnly = true
    )

    @Test
    fun `excludes archived estimates and classifies active margin health bands accurately`() {
        val activeMatHeavy = EstimateEntity(
            id = 1,
            projectTitle = "Backyard Deck Framing",
            clientName = "Morgan",
            isArchived = false,
            status = EstimateStatus.WON_IN_PROGRESS.wireValue
        )
        val activeLaborHeavy = EstimateEntity(
            id = 2,
            projectTitle = "Drywall Patch & Paint",
            clientName = "Taylor",
            isArchived = false,
            status = EstimateStatus.PROPOSAL_SENT.wireValue
        )
        val activeUnpriced = EstimateEntity(
            id = 3,
            projectTitle = "Walkthrough Draft",
            clientName = "Casey",
            isArchived = false,
            status = EstimateStatus.DRAFT.wireValue
        )
        val archivedJob = EstimateEntity(
            id = 4,
            projectTitle = "Old Archived Roof",
            clientName = "Jordan",
            isArchived = true,
            status = EstimateStatus.COMPLETED.wireValue
        )

        val lineItems = listOf(
            // Estimate 1: $1000 materials (20% markup -> $1200 rev, $200 profit -> 16.7% margin)
            EstimateLineItemEntity(
                id = 11,
                estimateId = 1,
                category = "Decking",
                itemName = "Deck Boards",
                qty = 100.0,
                unit = "board",
                wastePct = 0.0,
                unitMaterialCost = 10.0,
                laborHours = 0.0
            ),
            // Estimate 2: 10 hrs labor @ $100 = $1000 cost (10% markup -> $1100 rev, $100 profit -> 9.1% margin)
            EstimateLineItemEntity(
                id = 12,
                estimateId = 2,
                category = "Drywall",
                itemName = "Labor Only Patch",
                qty = 1.0,
                unit = "each",
                wastePct = 0.0,
                unitMaterialCost = 0.0,
                laborHours = 10.0
            ),
            // Archived estimate 4 should be excluded
            EstimateLineItemEntity(
                id = 13,
                estimateId = 4,
                category = "Roofing",
                itemName = "Shingles",
                qty = 50.0,
                unit = "bundle",
                wastePct = 0.0,
                unitMaterialCost = 40.0,
                laborHours = 10.0
            )
        )

        val summary = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(activeMatHeavy, activeLaborHeavy, activeUnpriced, archivedJob),
            allLineItems = lineItems,
            settings = settings,
            targetMarginPct = 16.0,
            sortMode = ActiveMarginSort.LOWEST_FIRST
        )

        // Archived estimate 4 must not appear
        assertEquals(3, summary.activeJobCount)
        assertEquals(2, summary.pricedJobCount)
        assertTrue(summary.points.none { it.estimateId == 4L })

        // Verify health band counts: Est 1 = 16.7% (HEALTHY >= 16%), Est 2 = 9.1% (AT_RISK < 15%), Est 3 = UNPRICED
        assertEquals(1, summary.healthyCount)
        assertEquals(0, summary.watchCount)
        assertEquals(1, summary.atRiskCount)
        assertEquals(1, summary.unpricedCount)

        // LOWEST_FIRST puts lowest priced margin first (Est 2: 9.1%), then Est 1 (16.7%), then Unpriced (Est 3)
        assertEquals(listOf(2L, 1L, 3L), summary.points.map { it.estimateId })
        assertEquals(MarginHealthBand.AT_RISK, summary.points[0].healthBand)
        assertEquals(MarginHealthBand.HEALTHY, summary.points[1].healthBand)
        assertEquals(MarginHealthBand.UNPRICED, summary.points[2].healthBand)

        // Weighted avg margin = ($200 + $100) / ($1200 + $1100) = 300 / 2300 = 13.0%
        assertEquals(13.0, summary.weightedAvgMarginPct, 0.1)
        assertNotNull(summary.bestMarginJob)
        assertEquals(1L, summary.bestMarginJob!!.estimateId)
        assertNotNull(summary.lowestMarginJob)
        assertEquals(2L, summary.lowestMarginJob!!.estimateId)
    }

    @Test
    fun `adjusting target benchmark dynamically reclassifies jobs and computes variance`() {
        val highMarkupSettings = settings.copy(materialMarkupPct = 35.0, laborMarkupPct = 35.0)
        val est = EstimateEntity(id = 10, projectTitle = "Kitchen Remodel", isArchived = false)
        val items = listOf(
            EstimateLineItemEntity(
                id = 100,
                estimateId = 10,
                category = "Framing",
                itemName = "Cabinet Framing",
                qty = 10.0,
                unit = "board",
                wastePct = 0.0,
                unitMaterialCost = 100.0,
                laborHours = 0.0
            )
        )
        // Cost = $1000, Revenue = $1350, Profit = $350 -> Margin = 25.9%
        val at25Target = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(est),
            allLineItems = items,
            settings = highMarkupSettings,
            targetMarginPct = 25.0
        )
        assertEquals(MarginHealthBand.HEALTHY, at25Target.points.first().healthBand)
        assertEquals(0.9, at25Target.points.first().varianceFromTargetPct, 0.1)
        assertEquals("Strong Health", at25Target.overallHealthLabel)

        val at30Target = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(est),
            allLineItems = items,
            settings = highMarkupSettings,
            targetMarginPct = 30.0
        )
        assertEquals(MarginHealthBand.WATCH, at30Target.points.first().healthBand)
        assertEquals(-4.1, at30Target.points.first().varianceFromTargetPct, 0.1)
    }

    @Test
    fun `target margin adjustment computes exact dollars needed to hit target or cushion above target`() {
        // Cost = $1000, Revenue = $1200 -> 16.7% margin.
        // To hit 25% target: requiredRevenue = 1000 / 0.75 = $1333.33 -> Add +$133.33
        val adjBelow = ActiveMarginHealthCalculator.computeTargetQuoteAdjustment(
            revenue = java.math.BigDecimal("1200.00"),
            totalCost = java.math.BigDecimal("1000.00"),
            targetMarginPct = 25.0
        )
        assertEquals(java.math.BigDecimal("1333.33"), adjBelow.requiredRevenue)
        assertEquals(java.math.BigDecimal("133.33"), adjBelow.revenueDelta)
        assertTrue(adjBelow.needsPriceIncrease)
        assertEquals(java.math.BigDecimal("0.00"), adjBelow.cushionAboveTarget)

        // Already above target: Cost = $1000, Revenue = $1500 (33.3% margin), target = 25%
        // requiredRevenue = $1333.33 -> delta = -$166.67, cushion = $166.67
        val adjAbove = ActiveMarginHealthCalculator.computeTargetQuoteAdjustment(
            revenue = java.math.BigDecimal("1500.00"),
            totalCost = java.math.BigDecimal("1000.00"),
            targetMarginPct = 25.0
        )
        assertEquals(java.math.BigDecimal("1333.33"), adjAbove.requiredRevenue)
        assertEquals(java.math.BigDecimal("-166.67"), adjAbove.revenueDelta)
        assertTrue(!adjAbove.needsPriceIncrease)
        assertEquals(java.math.BigDecimal("166.67"), adjAbove.cushionAboveTarget)

        // Unpriced job returns zero cleanly
        val adjZero = ActiveMarginHealthCalculator.computeTargetQuoteAdjustment(
            revenue = java.math.BigDecimal.ZERO,
            totalCost = java.math.BigDecimal.ZERO,
            targetMarginPct = 25.0
        )
        assertEquals(java.math.BigDecimal("0.00"), adjZero.revenueDelta)
    }

    @Test
    fun `distinct short labels disambiguate identical prefixes and duplicate titles`() {
        val seeds = listOf(
            com.example.domain.JobLabelSeed(id = 1L, title = "Backyard Deck Rebuild", clientName = "Sarah Smith"),
            com.example.domain.JobLabelSeed(id = 2L, title = "Backyard Deck Stairs", clientName = "Marcus Jones"),
            com.example.domain.JobLabelSeed(id = 3L, title = "Bathroom Remodel", clientName = "Elena Vance"),
            com.example.domain.JobLabelSeed(id = 4L, title = "Bathroom Remodel", clientName = "David Park"),
            com.example.domain.JobLabelSeed(id = 5L, title = "Garage Drywall", clientName = ""),
            com.example.domain.JobLabelSeed(id = 6L, title = "Garage Drywall", clientName = "")
        )

        val labels = ActiveMarginHealthCalculator.buildDistinctShortLabels(seeds)
        assertEquals(6, labels.size)
        // Every single X-axis label must be strictly unique (case-insensitive) and compact (<= 12 chars)
        val normalizedSet = labels.values.map { it.lowercase() }.toSet()
        assertEquals(6, normalizedSet.size)
        assertTrue(labels.values.all { it.length <= 12 })
        // Distinct suffix words distinguish the Backyard Deck jobs
        assertEquals("Rebuild", labels[1L])
        assertEquals("Stairs", labels[2L])
        // Client names distinguish identical Bathroom Remodel titles
        assertTrue(labels[3L]!!.contains("Vance"))
        assertTrue(labels[4L]!!.contains("Park"))
        // Job IDs distinguish completely identical Garage Drywall jobs with no clients
        assertTrue(labels[5L]!!.contains("#5"))
        assertTrue(labels[6L]!!.contains("#6"))
    }

    @Test
    fun `quoted vs actuals cost basis switches totals monthly series and highlights over-budget jobs`() {
        val estOver = EstimateEntity(
            id = 21L,
            projectTitle = "Porch Framing",
            clientName = "Morgan",
            isArchived = false,
            status = EstimateStatus.WON_IN_PROGRESS.wireValue,
            createdAt = 1_763_000_000_000L,
            updatedAt = 1_763_000_000_000L
        )
        val items = listOf(
            // Quoted mat = $1000 (+20% -> $1200), labor = $0 => Quoted cost $1000, profit $200 (16.7%)
            EstimateLineItemEntity(
                id = 201L,
                estimateId = 21L,
                category = "Framing",
                itemName = "Lumber Package",
                qty = 100.0,
                unit = "board",
                wastePct = 0.0,
                unitMaterialCost = 10.0,
                laborHours = 0.0
            )
        )
        // Logged receipt spend = $1150 -> Over material budget by $150, Actual profit = $50 (4.17%)
        val receipts = listOf(
            com.example.data.JobReceiptEntity(
                id = 1L,
                estimateId = 21L,
                vendorName = "Lowe's",
                totalAmount = 1150.0
            )
        )

        val quotedSummary = com.example.domain.ProfitLossCalculator.calculate(
            estimates = listOf(estOver),
            allLineItems = items,
            settings = settings,
            statusFilter = com.example.domain.PnlStatusFilter.ALL,
            timeframeFilter = com.example.domain.PnlTimeframeFilter.ALL_TIME,
            allReceipts = receipts,
            costBasis = com.example.domain.PnlCostBasis.QUOTED
        )
        assertEquals(java.math.BigDecimal("1000.00"), quotedSummary.displayTotalCosts)
        assertEquals(java.math.BigDecimal("200.00"), quotedSummary.displayNetProfit)
        assertEquals(java.math.BigDecimal("1000.00"), quotedSummary.monthlySeries.single().cost)
        assertEquals(java.math.BigDecimal("200.00"), quotedSummary.monthlySeries.single().netProfit)

        val actualsSummary = com.example.domain.ProfitLossCalculator.calculate(
            estimates = listOf(estOver),
            allLineItems = items,
            settings = settings,
            statusFilter = com.example.domain.PnlStatusFilter.ALL,
            timeframeFilter = com.example.domain.PnlTimeframeFilter.ALL_TIME,
            allReceipts = receipts,
            costBasis = com.example.domain.PnlCostBasis.ACTUALS
        )
        assertEquals(java.math.BigDecimal("1150.00"), actualsSummary.displayTotalCosts)
        assertEquals(java.math.BigDecimal("50.00"), actualsSummary.displayNetProfit)
        assertEquals(1, actualsSummary.overBudgetJobCount)
        assertTrue(actualsSummary.jobRows.single().isOverBudget)
        assertEquals(java.math.BigDecimal("1150.00"), actualsSummary.monthlySeries.single().cost)
        assertEquals(java.math.BigDecimal("50.00"), actualsSummary.monthlySeries.single().netProfit)
        assertEquals(1, actualsSummary.monthlySeries.single().overBudgetJobCount)

        // ActiveMarginHealthCalculator also reacts to ACTUALS and flags over-budget job
        val actualsMargin = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(estOver),
            allLineItems = items,
            settings = settings,
            targetMarginPct = 25.0,
            allReceipts = receipts,
            costBasis = com.example.domain.PnlCostBasis.ACTUALS
        )
        assertEquals(1, actualsMargin.overBudgetCount)
        val pt = actualsMargin.points.single()
        assertTrue(pt.isOverBudget)
        assertEquals(java.math.BigDecimal("150.00"), pt.overBudgetAmount)
        assertEquals(MarginHealthBand.AT_RISK, pt.healthBand)
        assertEquals(4.2, pt.projectedMarginPct, 0.1)
    }

    @Test
    fun `overhead break-even progress handles unconfigured partial reached and negative profit states`() {
        val unconfigured = com.example.domain.ProfitLossCalculator.computeOverheadBreakEven(
            netProfit = java.math.BigDecimal("2500.00"),
            monthlyOverhead = 0.0
        )
        assertTrue(!unconfigured.isConfigured)
        assertEquals(0f, unconfigured.progressFraction, 0.001f)

        val partial = com.example.domain.ProfitLossCalculator.computeOverheadBreakEven(
            netProfit = java.math.BigDecimal("2000.00"),
            monthlyOverhead = 5000.0
        )
        assertTrue(partial.isConfigured)
        assertTrue(!partial.isBreakEvenReached)
        assertEquals(0.4f, partial.progressFraction, 0.001f)
        assertEquals(40.0, partial.coveragePct, 0.1)
        assertEquals(java.math.BigDecimal("3000.00"), partial.remainingToBreakEven)

        val exceeded = com.example.domain.ProfitLossCalculator.computeOverheadBreakEven(
            netProfit = java.math.BigDecimal("6250.00"),
            monthlyOverhead = 5000.0
        )
        assertTrue(exceeded.isBreakEvenReached)
        assertEquals(1.0f, exceeded.progressFraction, 0.001f)
        assertEquals(125.0, exceeded.coveragePct, 0.1)
        assertEquals(java.math.BigDecimal("0.00"), exceeded.remainingToBreakEven)
        assertEquals(java.math.BigDecimal("1250.00"), exceeded.surplusAboveOverhead)

        val loss = com.example.domain.ProfitLossCalculator.computeOverheadBreakEven(
            netProfit = java.math.BigDecimal("-400.00"),
            monthlyOverhead = 2000.0
        )
        assertTrue(!loss.isBreakEvenReached)
        assertEquals(0f, loss.progressFraction, 0.001f)
        assertEquals(0.0, loss.coveragePct, 0.1)
        assertEquals(java.math.BigDecimal("2400.00"), loss.remainingToBreakEven)
    }

    @Test
    fun `margin remediation plan computes exact price increase, labor cost and hours cut, and material cut`() {
        // Material = $600 (10% markup -> $660), Labor = 5 hrs @ $80/hr = $400 (10% markup -> $440)
        // Total cost = $1,000.00, Pre-tax quote = $1,100.00, Profit = $100.00, Margin = 9.1% (AT_RISK vs 25%)
        val settings = GlobalSettings(
            hourlyLaborRate = 80.0,
            materialMarkupPct = 10.0,
            laborMarkupPct = 10.0,
            taxRatePct = 6.0
        )
        val est = EstimateEntity(
            id = 50L,
            projectTitle = "Backyard Fence Repair",
            clientName = "Davis",
            status = EstimateStatus.WON_IN_PROGRESS.wireValue
        )
        val items = listOf(
            EstimateLineItemEntity(
                id = 1L,
                estimateId = 50L,
                category = "Fencing",
                itemName = "Cedar Panels & Posts",
                qty = 10.0,
                unit = "ea",
                wastePct = 0.0,
                unitMaterialCost = 60.0,
                laborHours = 5.0
            )
        )

        val summary = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(est),
            allLineItems = items,
            settings = settings,
            targetMarginPct = 25.0
        )
        val point = summary.points.single()
        assertEquals(MarginHealthBand.AT_RISK, point.healthBand)
        assertEquals(5.0, point.laborHours, 0.01)
        assertEquals(java.math.BigDecimal("80.00"), point.effectiveHourlyLaborRate)

        val plan = ActiveMarginHealthCalculator.computeMarginRemediationPlan(point, 25.0)
        assertTrue(plan.needsAction)

        // 1. Price increase must match the card's "Add +$X" gap exactly
        // Required pre-tax quote = $1,000.00 / 0.75 = $1,333.33 -> Add +$233.33
        assertEquals(point.revenueAdjustmentToHitTarget, plan.priceIncreaseNeeded)
        assertEquals(point.requiredRevenueForTarget, plan.targetPreTaxQuoteTotal)
        assertEquals(java.math.BigDecimal("233.33"), plan.priceIncreaseNeeded)
        assertEquals(java.math.BigDecimal("1333.33"), plan.targetPreTaxQuoteTotal)

        // 2 & 3. Keep client price at $1,100.00 -> max allowed cost = $1,100.00 * 0.75 = $825.00
        // Required cost reduction = $1,000.00 - $825.00 = $175.00 (new profit = $275.00 = 25.0% of $1,100)
        assertEquals(java.math.BigDecimal("175.00"), plan.costReductionNeeded)
        assertEquals(java.math.BigDecimal("175.00"), plan.laborCostReductionNeeded)
        assertEquals(java.math.BigDecimal("175.00"), plan.materialCostReductionNeeded)

        // Labor hours reduction = $175.00 / $80.00/hr = 2.1875 -> 2.2 hrs
        assertEquals(java.math.BigDecimal("80.00"), plan.impliedHourlyLaborRate)
        assertEquals(2.2, plan.laborHoursReductionNeeded, 0.05)

        // Both labor ($400 >= $175) and materials ($600 >= $175) can individually cover $175
        assertTrue(plan.canAchieveByLaborAlone)
        assertTrue(plan.canAchieveByMaterialAlone)
    }

    @Test
    fun `margin remediation plan flags when labor or material cost alone cannot cover required cut`() {
        // Material = $900 (5% markup -> $945), Labor = 1 hr @ $100/hr = $100 (5% markup -> $105)
        // Total cost = $1,000.00, Pre-tax quote = $1,050.00 -> maxAllowedCost @ 25% = $787.50 -> cut = $212.50
        val settings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 5.0,
            laborMarkupPct = 5.0,
            taxRatePct = 0.0
        )
        val est = EstimateEntity(
            id = 51L,
            projectTitle = "Custom Cabinet Order",
            status = EstimateStatus.DRAFT.wireValue
        )
        val items = listOf(
            EstimateLineItemEntity(
                id = 2L,
                estimateId = 51L,
                category = "Cabinetry",
                itemName = "Cabinet Package",
                qty = 1.0,
                unit = "lot",
                wastePct = 0.0,
                unitMaterialCost = 900.0,
                laborHours = 1.0
            )
        )

        val summary = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(est),
            allLineItems = items,
            settings = settings,
            targetMarginPct = 25.0
        )
        val plan = ActiveMarginHealthCalculator.computeMarginRemediationPlan(summary.points.single(), 25.0)
        assertEquals(java.math.BigDecimal("212.50"), plan.costReductionNeeded)
        assertEquals(2.1, plan.laborHoursReductionNeeded, 0.05)
        // Labor is only $100 < $212.50 -> cannot achieve by labor alone; materials ($900) can
        assertTrue(!plan.canAchieveByLaborAlone)
        assertTrue(plan.canAchieveByMaterialAlone)
    }
}


