package com.example

import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.ChangeOrderCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.ProfitLossCalculator
import com.example.domain.ProposalExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class ChangeOrderCalculatorTest {

    private val testSettings = GlobalSettings(
        hourlyLaborRate = 100.0,
        materialMarkupPct = 20.0,
        laborMarkupPct = 10.0,
        taxRatePct = 10.0,
        taxMaterialsOnly = true,
        contractorCompany = "Apex Field Builders"
    )

    private val activeJobEstimate = EstimateEntity(
        id = 10L,
        clientName = "Jordan Miller",
        jobAddress = "1420 Oak Ridge Dr",
        projectTitle = "Backyard Cedar Deck",
        status = EstimateStatus.WON_IN_PROGRESS.wireValue,
        scopeStatus = "in_progress",
        updatedAt = System.currentTimeMillis()
    )

    private val baseLineItems = listOf(
        EstimateLineItemEntity(
            id = 1L,
            estimateId = 10L,
            category = "Decking",
            itemName = "Cedar Deck Board",
            qty = 10.0,
            unit = "board",
            wastePct = 0.0,
            unitMaterialCost = 20.0,
            laborHours = 4.0,
            matchedSkuCode = "00142891"
        )
    )

    private val priceBook = listOf(
        PriceBookItemEntity(
            lowes_item_number = "00482190",
            itemName = "4x8 Cedar Lattice Panel",
            category = "Decking",
            unit = "panel",
            unitCost = 50.0,
            defaultLaborHrs = 2.0
        )
    )

    @Test
    fun nextCoNumber_incrementsSequentially() {
        assertEquals("CO-1", ChangeOrderCalculator.nextCoNumber(emptyList()))

        val co1 = ChangeOrderEntity(id = 1L, estimateId = 10L, coNumber = "CO-1", title = "Extra stairs")
        assertEquals("CO-2", ChangeOrderCalculator.nextCoNumber(listOf(co1)))

        val co2 = ChangeOrderEntity(id = 2L, estimateId = 10L, coNumber = "CO-2", title = "Lattice")
        assertEquals("CO-3", ChangeOrderCalculator.nextCoNumber(listOf(co1, co2)))
    }

    @Test
    fun changeOrderItem_jsonRoundTrip_preservesAllFields() {
        val items = listOf(
            ChangeOrderItem(
                category = "Electrical",
                itemName = "GFCI Exterior \"Weatherproof\" Outlet",
                qty = 2.5,
                unit = "each",
                wastePct = 10.0,
                unitMaterialCost = 28.5,
                laborHours = 1.75,
                matchedSkuCode = "ELC-GFCI-20A",
                lowesItemNumber = "901234"
            ),
            ChangeOrderItem(
                category = "Decking",
                itemName = "Post Cap Solar Light",
                qty = 6.0,
                unit = "each",
                wastePct = 0.0,
                unitMaterialCost = 14.0,
                laborHours = 0.5,
                matchedSkuCode = null,
                lowesItemNumber = ""
            )
        )

        val encoded = ChangeOrderItem.encodeListToJson(items)
        val decoded = ChangeOrderItem.decodeListFromJson(encoded)

        assertEquals(2, decoded.size)
        assertEquals(items[0].category, decoded[0].category)
        assertEquals(items[0].itemName, decoded[0].itemName)
        assertEquals(items[0].qty, decoded[0].qty, 0.0001)
        assertEquals(items[0].unit, decoded[0].unit)
        assertEquals(items[0].wastePct, decoded[0].wastePct, 0.0001)
        assertEquals(items[0].unitMaterialCost, decoded[0].unitMaterialCost, 0.0001)
        assertEquals(items[0].laborHours, decoded[0].laborHours, 0.0001)
        assertEquals(items[0].matchedSkuCode, decoded[0].matchedSkuCode)
        assertEquals(items[0].lowesItemNumber, decoded[0].lowesItemNumber)
        assertEquals(items[1].itemName, decoded[1].itemName)
        assertEquals(null, decoded[1].matchedSkuCode)
    }

    @Test
    fun pendingApprovalChangeOrder_staysVisibleWithoutAlteringTotalShoppingListOrPnl() {
        val baseCalc = EstimateCalculator.calculate(baseLineItems, testSettings)
        val pendingItem = ChangeOrderItem(
            category = "Decking",
            itemName = "4x8 Cedar Lattice Panel",
            qty = 3.0,
            unit = "panel",
            wastePct = 0.0,
            unitMaterialCost = 50.0,
            laborHours = 2.0,
            matchedSkuCode = "00482190"
        )
        val pendingCo = ChangeOrderEntity(
            id = 101L,
            estimateId = 10L,
            coNumber = "CO-1",
            title = "Privacy Lattice Screen",
            reasonNote = "Owner considering privacy screen",
            status = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(listOf(pendingItem)),
            createdBy = "Alice Admin"
        )

        val summary = ChangeOrderCalculator.summarizeJob(
            baseCalculation = baseCalc,
            changeOrders = listOf(pendingCo),
            settings = testSettings,
            priceBook = priceBook
        )

        assertEquals(1, summary.allChangeOrders.size)
        assertEquals(1, summary.pendingCount)
        assertEquals(0, summary.approvedCount)
        assertFalse(summary.hasApprovedChangeOrders)
        assertTrue(summary.pendingGrandTotal > BigDecimal.ZERO)
        // Active total and shopping list MUST remain untouched while pending
        assertEquals(baseCalc.grandTotal.setScale(2, RoundingMode.HALF_UP), summary.revisedContractTotal)
        assertEquals(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), summary.approvedGrandTotalDelta)
        assertTrue(summary.approvedShoppingItems.isEmpty())

        // P&L baseline MUST ignore pending change orders
        val pnlWithoutCos = ProfitLossCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME
        )
        val pnlWithPendingCo = ProfitLossCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            allChangeOrders = listOf(pendingCo)
        )
        assertEquals(pnlWithoutCos.totalRevenue, pnlWithPendingCo.totalRevenue)
        assertEquals(pnlWithoutCos.totalCosts, pnlWithPendingCo.totalCosts)
        assertEquals(pnlWithoutCos.netProfit, pnlWithPendingCo.netProfit)
        assertEquals(0, pnlWithPendingCo.totalApprovedChangeOrderCount)

        // Active margin health MUST ignore pending change orders
        val marginWithoutCos = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings
        )
        val marginWithPendingCo = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            allChangeOrders = listOf(pendingCo)
        )
        assertEquals(marginWithoutCos.totalActiveRevenue, marginWithPendingCo.totalActiveRevenue)
        assertEquals(marginWithoutCos.totalActiveCost, marginWithPendingCo.totalActiveCost)
    }

    @Test
    fun approvedChangeOrder_rollsIntoShoppingListRevisedTotalPnlAndProposalCsv() {
        val baseCalc = EstimateCalculator.calculate(baseLineItems, testSettings)
        val approvedItem = ChangeOrderItem(
            category = "Decking",
            itemName = "4x8 Cedar Lattice Panel",
            qty = 3.0,
            unit = "panel",
            wastePct = 10.0, // billedQty = ceil(3.3) = 4 -> mat = 4 * $50 = $200
            unitMaterialCost = 50.0,
            laborHours = 2.0, // labor = 2 * $100 = $200
            matchedSkuCode = "00482190"
        )
        val pendingItem = ChangeOrderItem(
            category = "Lighting",
            itemName = "Step LED Kit",
            qty = 1.0,
            unit = "kit",
            wastePct = 0.0,
            unitMaterialCost = 120.0,
            laborHours = 1.5
        )
        val approvedCo = ChangeOrderEntity(
            id = 201L,
            estimateId = 10L,
            coNumber = "CO-1",
            title = "Privacy Lattice Screen",
            reasonNote = "Approved on site by homeowner",
            status = ChangeOrderStatus.APPROVED.wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(listOf(approvedItem)),
            createdBy = "Alice Admin",
            approvedAt = System.currentTimeMillis()
        )
        val pendingCo = ChangeOrderEntity(
            id = 202L,
            estimateId = 10L,
            coNumber = "CO-2",
            title = "Optional Step Lighting",
            reasonNote = "Waiting on owner decision",
            status = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(listOf(pendingItem)),
            createdBy = "Bob Crew"
        )

        val summary = ChangeOrderCalculator.summarizeJob(
            baseCalculation = baseCalc,
            changeOrders = listOf(approvedCo, pendingCo),
            settings = testSettings,
            priceBook = priceBook
        )

        // Verify CO-1 shopping list rollup & Lowe's item enrichment from Price Book
        assertEquals(1, summary.approvedCount)
        assertEquals(1, summary.pendingCount)
        assertEquals(1, summary.approvedShoppingItems.size)
        val shopItem = summary.approvedShoppingItems.first()
        assertEquals("CO-1", shopItem.coNumber)
        assertEquals("4x8 Cedar Lattice Panel", shopItem.item.itemName)
        assertEquals(4, shopItem.billedQty)
        assertEquals("00482190", shopItem.lowesItemNumber)

        // Verify Original Bid + Approved Change Orders = Revised Contract Total
        // CO-1: mat = $200 (20% markup -> $240), labor = $200 (10% markup -> $220) => preTax = $460
        // Tax on materials only (10% of $240) = $24 => CO-1 grandTotal = $484.00
        assertEquals(BigDecimal("200.00"), summary.approvedMaterialCostDelta)
        assertEquals(BigDecimal("200.00"), summary.approvedLaborCostDelta)
        assertEquals(BigDecimal("460.00"), summary.approvedPreTaxDelta)
        assertEquals(BigDecimal("484.00"), summary.approvedGrandTotalDelta)
        assertEquals(
            summary.originalBidTotal.add(BigDecimal("484.00")).setScale(2, RoundingMode.HALF_UP),
            summary.revisedContractTotal
        )

        // Verify Admin P&L includes CO-1 revenue ($460) and direct cost ($400) while excluding CO-2
        val basePnl = ProfitLossCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME
        )
        val revisedPnl = ProfitLossCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            allChangeOrders = listOf(approvedCo, pendingCo)
        )
        assertEquals(1, revisedPnl.totalApprovedChangeOrderCount)
        assertEquals(BigDecimal("460.00"), revisedPnl.totalApprovedChangeOrderRevenue)
        assertEquals(
            basePnl.totalRevenue.add(BigDecimal("460.00")).setScale(2, RoundingMode.HALF_UP),
            revisedPnl.totalRevenue
        )
        assertEquals(
            basePnl.totalCosts.add(BigDecimal("400.00")).setScale(2, RoundingMode.HALF_UP),
            revisedPnl.totalCosts
        )
        assertEquals(
            basePnl.netProfit.add(BigDecimal("60.00")).setScale(2, RoundingMode.HALF_UP),
            revisedPnl.netProfit
        )

        // Verify Active Margin Health includes approved CO-1 revenue and direct cost
        val baseMargin = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings
        )
        val revisedMargin = ActiveMarginHealthCalculator.calculate(
            estimates = listOf(activeJobEstimate),
            allLineItems = baseLineItems,
            settings = testSettings,
            allChangeOrders = listOf(approvedCo, pendingCo)
        )
        assertEquals(
            baseMargin.totalActiveRevenue.add(BigDecimal("460.00")).setScale(2, RoundingMode.HALF_UP),
            revisedMargin.totalActiveRevenue
        )
        assertEquals(
            baseMargin.totalActiveCost.add(BigDecimal("400.00")).setScale(2, RoundingMode.HALF_UP),
            revisedMargin.totalActiveCost
        )

        // Verify Proposal CSV includes Approved Change Orders + Revised Contract Total, excludes Pending CO-2
        val csv = ProposalExporter.buildCsv(
            estimate = activeJobEstimate,
            calculation = baseCalc,
            settings = testSettings,
            groupedView = false,
            changeOrdersSummary = summary
        )
        assertTrue(csv.contains("Approved Change Orders"))
        assertTrue(csv.contains("CO-1"))
        assertTrue(csv.contains("Privacy Lattice Screen"))
        assertTrue(csv.contains("Original Bid"))
        assertTrue(csv.contains("REVISED CONTRACT TOTAL"))
        assertTrue(csv.contains(summary.revisedContractTotal.toPlainString()))
        assertFalse(csv.contains("Optional Step Lighting"))
        // Estimate items show their store item number; change orders list name and quantity only
        assertTrue(csv.contains("00142891"))
        assertFalse(csv.contains("00482190"))
    }

    @Test
    fun changeOrderPhotoIds_jsonRoundTrip_deduplicatesAndHandlesMalformedInput() {
        val encoded = ChangeOrderEntity.encodePhotoIdsJson(
            listOf("pho_001", "  pho_002  ", "pho_001", "", "   ", "local_42")
        )
        val decoded = ChangeOrderEntity.decodePhotoIdsJson(encoded)
        assertEquals(listOf("pho_001", "pho_002", "local_42"), decoded)

        val entity = ChangeOrderEntity(
            id = 55L,
            estimateId = 10L,
            coNumber = "CO-3",
            title = "Ledger rot repair",
            photoIdsJson = encoded
        )
        assertEquals(listOf("pho_001", "pho_002", "local_42"), entity.photoIds())

        // Malformed / blank payloads safely decode to empty list
        assertEquals(emptyList<String>(), ChangeOrderEntity.decodePhotoIdsJson(""))
        assertEquals(emptyList<String>(), ChangeOrderEntity.decodePhotoIdsJson("not-json"))
    }

    @Test
    fun crewPendingChangeOrderRequest_withNoItemsYet_safelyPreservesTotalsUntilAdminPricesAndApproves() {
        val baseCalc = EstimateCalculator.calculate(baseLineItems, testSettings)
        val crewRequest = ChangeOrderEntity(
            id = 301L,
            estimateId = 10L,
            coNumber = "CO-1",
            title = "Unexpected rim joist rot",
            reasonNote = "Crew uncovered hidden rot behind ledger board; attached site photo",
            status = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
            itemsJson = "[]",
            photoIdsJson = ChangeOrderEntity.encodePhotoIdsJson(listOf("pho_rot_1")),
            createdBy = "Bob Crew"
        )

        val pendingSummary = ChangeOrderCalculator.summarizeJob(
            baseCalculation = baseCalc,
            changeOrders = listOf(crewRequest),
            settings = testSettings,
            priceBook = priceBook
        )

        assertEquals(1, pendingSummary.pendingCount)
        assertEquals(0, pendingSummary.approvedCount)
        assertEquals(BigDecimal("0.00"), pendingSummary.pendingGrandTotal)
        assertEquals(
            baseCalc.grandTotal.setScale(2, RoundingMode.HALF_UP),
            pendingSummary.revisedContractTotal
        )
        assertTrue(pendingSummary.approvedShoppingItems.isEmpty())

        // Admin reviews request, adds priced materials & labor, and approves
        val adminApproved = crewRequest.copy(
            status = ChangeOrderStatus.APPROVED.wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(
                listOf(
                    ChangeOrderItem(
                        category = "Framing",
                        itemName = "2x10x12 PT Rim Joist",
                        qty = 2.0,
                        unit = "board",
                        wastePct = 0.0,
                        unitMaterialCost = 25.0,
                        laborHours = 2.0
                    )
                )
            ),
            approvedAt = System.currentTimeMillis()
        )
        val approvedSummary = ChangeOrderCalculator.summarizeJob(
            baseCalculation = baseCalc,
            changeOrders = listOf(adminApproved),
            settings = testSettings,
            priceBook = priceBook
        )

        assertEquals(0, approvedSummary.pendingCount)
        assertEquals(1, approvedSummary.approvedCount)
        assertEquals(1, approvedSummary.approvedShoppingItems.size)
        // mat = 2 * $25 = $50 -> +20% = $60; labor = 2 * $100 = $200 -> +10% = $220 => preTax $280; tax 10% on $60 mat = $6 => $286.00
        assertEquals(BigDecimal("286.00"), approvedSummary.approvedGrandTotalDelta)
        assertEquals(
            baseCalc.grandTotal.add(BigDecimal("286.00")).setScale(2, RoundingMode.HALF_UP),
            approvedSummary.revisedContractTotal
        )
    }
}

