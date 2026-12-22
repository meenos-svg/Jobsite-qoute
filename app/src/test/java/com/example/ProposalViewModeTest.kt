package com.example

import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.domain.ChangeOrderCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.ProposalExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class ProposalViewModeTest {

    private val settingsWithMargins = GlobalSettings(
        hourlyLaborRate = 115.0,
        materialMarkupPct = 22.5,
        laborMarkupPct = 15.0,
        taxRatePct = 8.25,
        taxMaterialsOnly = true,
        emergencyRateMultiplier = 1.5,
        contractorCompany = "Summit Ridge Builders",
        contractorPhone = "(555) 234-9876",
        contractorEmail = "bids@summitridge.example"
    )

    private val sampleEstimate = EstimateEntity(
        id = 42L,
        clientName = "Elena Alvarez",
        jobAddress = "815 Pinecrest Way",
        projectTitle = "Covered Cedar Patio & Lighting",
        scopeNotes = "Build 16x20 cedar pergola and add exterior weatherproof lighting.",
        proposalScopeNarrative = "Furnish and install pressure-treated framing, kiln-dried western red cedar decking, and UL-listed exterior lighting fixtures.",
        status = EstimateStatus.WON_IN_PROGRESS.wireValue,
        scopeStatus = "in_progress",
        updatedAt = 1_700_000_000_000L
    )

    private val multiCategoryItems = listOf(
        EstimateLineItemEntity(
            id = 1L,
            estimateId = 42L,
            category = "Carpentry",
            itemName = "Cedar 2x6 Joist Beam",
            qty = 14.0,
            unit = "each",
            wastePct = 10.0,
            unitMaterialCost = 33.33,
            laborHours = 6.5
        ),
        EstimateLineItemEntity(
            id = 2L,
            estimateId = 42L,
            category = "Carpentry",
            itemName = "Galvanized Joist Hangers",
            qty = 24.0,
            unit = "each",
            wastePct = 5.0,
            unitMaterialCost = 4.17,
            laborHours = 1.5,
            hiddenInClientProposal = true
        ),
        EstimateLineItemEntity(
            id = 3L,
            estimateId = 42L,
            category = "Electrical",
            itemName = "Exterior LED Sconce",
            qty = 4.0,
            unit = "fixture",
            wastePct = 0.0,
            unitMaterialCost = 89.95,
            laborHours = 3.25
        )
    )

    @Test
    fun clientGroupTotals_reconcileToExactPennyWithSubtotalBeforeTax() {
        val calc = EstimateCalculator.calculate(multiCategoryItems, settingsWithMargins)

        val summedGroupTotals = calc.categoryGroups
            .fold(BigDecimal.ZERO) { acc, group -> acc.add(group.clientGroupTotal) }
            .setScale(2, RoundingMode.HALF_UP)

        assertEquals(
            "Sum of client category group subtotals must match subtotalBeforeTax to the exact penny",
            calc.subtotalBeforeTax,
            summedGroupTotals
        )

        val summedLineTotals = calc.lines
            .fold(BigDecimal.ZERO) { acc, line -> acc.add(line.clientLineTotal) }
            .setScale(2, RoundingMode.HALF_UP)

        assertEquals(
            "Sum of client line totals must match subtotalBeforeTax to the exact penny",
            calc.subtotalBeforeTax,
            summedLineTotals
        )

        // Verify markups are silently baked in (clientGroupTotal > raw internal groupTotal)
        val rawGroupSum = calc.categoryGroups
            .fold(BigDecimal.ZERO) { acc, group -> acc.add(group.groupTotal) }
            .setScale(2, RoundingMode.HALF_UP)
        assertTrue(summedGroupTotals > rawGroupSum)
    }

    @Test
    fun buildPaymentSchedule_reconcilesOddCentsAndZeroCleanly() {
        val oddTotal = BigDecimal("1234.57")
        val schedule = ProposalExporter.buildPaymentSchedule(oddTotal)

        assertEquals(3, schedule.size)
        assertEquals("50%", schedule[0].percentLabel)
        assertEquals("25%", schedule[1].percentLabel)
        assertEquals("25%", schedule[2].percentLabel)
        assertEquals(BigDecimal("617.29"), schedule[0].amount)
        assertEquals(BigDecimal("308.64"), schedule[1].amount)
        assertEquals(BigDecimal("308.64"), schedule[2].amount)

        val sum = schedule.fold(BigDecimal.ZERO) { acc, m -> acc.add(m.amount) }
            .setScale(2, RoundingMode.HALF_UP)
        assertEquals(oddTotal, sum)

        val zeroSchedule = ProposalExporter.buildPaymentSchedule(BigDecimal("-50.00"))
        zeroSchedule.forEach { milestone ->
            assertEquals(BigDecimal("0.00"), milestone.amount)
        }
    }

    @Test
    fun summaryTotalModeCsv_showsNarrativeCategorySubtotalsAndTerms_hidesUnitPricesQuantitiesAndMargins() {
        val calc = EstimateCalculator.calculate(multiCategoryItems, settingsWithMargins)
        val csv = ProposalExporter.buildCsv(
            estimate = sampleEstimate,
            calculation = calc,
            settings = settingsWithMargins,
            groupedView = true,
            changeOrdersSummary = null
        )

        // Must include Summary Total mode header, narrative, category subtotals, payment schedule, and grand total
        assertTrue(csv.contains("Summary Total"))
        assertTrue(csv.contains("Build 16x20 cedar pergola"))
        assertTrue(csv.contains("kiln-dried western red cedar decking"))
        assertTrue(csv.contains("Carpentry (Scope Package)"))
        assertTrue(csv.contains("Electrical (Scope Package)"))
        calc.categoryGroups.forEach { group ->
            assertTrue(
                "Summary Total CSV should include client category subtotal ${group.clientGroupTotal}",
                csv.contains(group.clientGroupTotal.toPlainString())
            )
        }
        assertTrue(csv.contains("Payment Schedule & Terms"))
        assertTrue(csv.contains("Initial Deposit"))
        assertTrue(csv.contains("Progress Draw"))
        assertTrue(csv.contains("Final Balance"))
        assertTrue(csv.contains("Proposal valid for 14 days"))
        assertTrue(csv.contains("GRAND TOTAL,,${calc.grandTotal.toPlainString()}"))

        // Must strictly hide individual line items, unit prices, quantities, labor hours, hourly rates, and markups
        assertFalse(csv.contains("Cedar 2x6 Joist Beam"))
        assertFalse(csv.contains("Galvanized Joist Hangers"))
        assertFalse(csv.contains("Exterior LED Sconce"))
        assertFalse(csv.contains("33.33"))
        assertFalse(csv.contains("89.95"))
        assertFalse(csv.contains("Labor Hours"))
        assertFalse(csv.contains("Hourly Rate"))
        assertFalse(csv.contains("Markup"))
        assertFalse(csv.contains("Profit"))
        assertFalse(csv.contains("22.5%"))
        assertFalse(csv.contains("15.0%"))
        assertFalse(csv.contains("115.00"))
        assertFalse(csv.contains("172.50"))
    }

    @Test
    fun itemizedScopeModeCsv_showsItemsQuantitiesLaborAndApprovedCOs_hidesRatesAndMarkups() {
        val calc = EstimateCalculator.calculate(multiCategoryItems, settingsWithMargins)

        val approvedCoItems = listOf(
            ChangeOrderItem(
                category = "Electrical",
                itemName = "Ceiling Fan Weatherproof Box",
                qty = 2.0,
                unit = "each",
                wastePct = 0.0,
                unitMaterialCost = 45.0,
                laborHours = 2.0
            )
        )
        val pendingCoItems = listOf(
            ChangeOrderItem(
                category = "Carpentry",
                itemName = "Cedar Privacy Trellis",
                qty = 3.0,
                unit = "panel",
                wastePct = 0.0,
                unitMaterialCost = 120.0,
                laborHours = 3.0
            )
        )
        val changeOrders = listOf(
            ChangeOrderEntity(
                id = 101L,
                estimateId = 42L,
                coNumber = "CO-1",
                title = "Patio Ceiling Fan Rough-In",
                reasonNote = "Owner requested dual fan boxes in center beam",
                status = ChangeOrderStatus.APPROVED.wireValue,
                itemsJson = ChangeOrderItem.encodeListToJson(approvedCoItems),
                approvedAt = 1_700_000_500_000L
            ),
            ChangeOrderEntity(
                id = 102L,
                estimateId = 42L,
                coNumber = "CO-2",
                title = "Optional Privacy Trellis",
                reasonNote = "Pending owner sign-off",
                status = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
                itemsJson = ChangeOrderItem.encodeListToJson(pendingCoItems)
            )
        )
        val coSummary = ChangeOrderCalculator.summarizeJob(calc, changeOrders, settingsWithMargins)

        val csv = ProposalExporter.buildCsv(
            estimate = sampleEstimate,
            calculation = calc,
            settings = settingsWithMargins,
            groupedView = false,
            changeOrdersSummary = coSummary
        )

        // Itemized Scope must show visible item names, billed quantities, units, grouped rollup, and approved CO details
        assertTrue(csv.contains("Itemized Scope"))
        assertTrue(csv.contains("Carpentry,Cedar 2x6 Joist Beam,,16,each"))
        assertTrue(csv.contains("Exterior LED Sconce,,4,fixture"))
        assertTrue(csv.contains("Carpentry (Grouped Scope)"))
        assertFalse(csv.contains("Galvanized Joist Hangers"))

        assertTrue(csv.contains("Approved Change Orders"))
        assertTrue(csv.contains("CO-1"))
        assertTrue(csv.contains("Patio Ceiling Fan Rough-In"))
        assertTrue(csv.contains("Ceiling Fan Weatherproof Box (2 each)"))
        assertTrue(csv.contains("Original Bid,,${calc.grandTotal.toPlainString()}"))
        assertTrue(csv.contains("REVISED CONTRACT TOTAL,,${coSummary.revisedContractTotal.toPlainString()}"))

        // Pending CO must not appear on the client-facing quote
        assertFalse(csv.contains("CO-2"))
        assertFalse(csv.contains("Optional Privacy Trellis"))
        assertFalse(csv.contains("Cedar Privacy Trellis"))

        // Items carry no price of their own; materials and labor are lumped per section
        val beam = calc.lines.first { it.item.id == 1L }
        assertTrue(csv.contains("Section,Item Name,Item #,Quantity,Unit,Notes"))
        assertTrue(csv.contains("Cedar 2x6 Joist Beam,,16,each,\n"))
        assertFalse(csv.contains(beam.clientMaterialTotal.toPlainString()))
        val carpentry = calc.categoryGroups.first { it.category == "Carpentry" }
        assertTrue(
            csv.contains(
                "Carpentry,${carpentry.clientMaterialTotal.toPlainString()},8,${carpentry.clientLaborTotal.toPlainString()}," +
                    "${carpentry.clientGroupTotal.toPlainString()}\n"
            )
        )
        assertFalse(csv.contains(beam.clientLaborTotal.toPlainString()))

        // Internal unit material costs, hourly labor rates, and markup/profit percentages must stay hidden
        assertFalse(csv.contains("33.33"))
        assertFalse(csv.contains("89.95"))
        assertFalse(csv.contains("Hourly Rate"))
        assertFalse(csv.contains("Material Markup"))
        assertFalse(csv.contains("Labor Markup"))
        assertFalse(csv.contains("22.5%"))
        assertFalse(csv.contains("115.00"))
        assertFalse(csv.contains("172.50"))
    }

    @Test
    fun sectionsAddUpToTheSubtotal_oneMaterialsLumpPlusOneLaborLump() {
        val calc = EstimateCalculator.calculate(multiCategoryItems, settingsWithMargins)
        assertEquals(listOf("Carpentry", "Electrical"), calc.clientSections.map { it.group.category })
        calc.clientSections.forEach { s ->
            val lines = calc.lines.filter { it.item.category == s.group.category }
            assertEquals(lines.fold(BigDecimal.ZERO) { a, l -> a.add(l.clientMaterialTotal) }, s.group.clientMaterialTotal)
            assertEquals(lines.fold(BigDecimal.ZERO) { a, l -> a.add(l.clientLaborTotal) }, s.group.clientLaborTotal)
        }
        assertEquals(calc.subtotalBeforeTax, calc.clientSections.fold(BigDecimal.ZERO) { a, s -> a.add(s.group.clientGroupTotal) })
    }

    @Test
    fun clientItemNumber_showsStoreNumbersAndSkipsOurOwnCodes() {
        val item = multiCategoryItems.first()
        assertEquals("00142891", item.copy(matchedSkuCode = " 00142891 ").clientItemNumber)
        assertEquals(null, item.copy(matchedSkuCode = "CUSTOM-4F2A").clientItemNumber)
        assertEquals(null, item.copy(matchedSkuCode = "").clientItemNumber)
    }
}
