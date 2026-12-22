package com.example

import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ClientEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.InvoiceEntity
import com.example.data.LaborEntryEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.CalendarItem
import com.example.domain.CalendarPlanner
import com.example.domain.ClientMetricsCalculator
import com.example.domain.DailyJobReport
import com.example.domain.LaborInsightsCalculator
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.PriceBookCsvImporter
import com.example.domain.ProfitLossCalculator
import com.example.domain.TmInvoiceCalculator
import com.example.domain.TmInvoiceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar

/** Features that didn't do what their own screen says, found going through the app one by one. */
class FeatureCheckFixesTest {
    private val hour = 3_600_000L
    private val day = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 24, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val plain = GlobalSettings(hourlyLaborRate = 100.0, materialMarkupPct = 0.0, laborMarkupPct = 0.0, taxRatePct = 0.0)

    private fun punch(startH: Int, endH: Int? = null, lunch: Int = 0) = LaborEntryEntity(
        estimateId = 1, workerUid = "a", workerName = "Sam", startedAt = day + startH * hour,
        endedAt = endH?.let { day + it * hour }, breakMinutes = lunch
    )

    private fun line(estimateId: Long, cost: Double, hours: Double = 0.0) = EstimateLineItemEntity(
        id = estimateId * 10, estimateId = estimateId, category = "Decking", itemName = "Deck", qty = 1.0, unit = "job",
        wastePct = 0.0, unitMaterialCost = cost, laborHours = hours
    )

    private fun changeOrder(status: String, cost: Double, hours: Double) = ChangeOrderEntity(
        estimateId = 1, coNumber = "CO-1", title = "Extra", status = status,
        itemsJson = ChangeOrderItem.encodeListToJson(listOf(ChangeOrderItem("Decking", "Steps", unitMaterialCost = cost, laborHours = hours)))
    )

    @Test
    fun lunchComesOutOfLongShiftsUnlessOneWasPicked() {
        assertEquals(7.5, punch(8).clockedOutAt(day + 16 * hour).hours(), 1e-9)
        assertEquals(8.0, punch(8).clockedOutAt(day + 16 * hour, breakMinutes = 0).hours(), 1e-9)
        assertEquals(4.0, punch(8).clockedOutAt(day + 12 * hour).hours(), 1e-9)
    }

    @Test
    fun dailyReportTakesLunchOutAndFlagsAClockLeftRunningOvernight() {
        fun report(vararg labor: LaborEntryEntity) = DailyJobReport.build(
            "", "Deck", "", labor.toList(), emptyList(), emptyList(), emptyList(), emptyList(), nowMs = day + 17 * hour
        )
        assertTrue(report(punch(8, 16, lunch = 30)).contains("Sam: 7.50 hrs"))
        assertTrue(report(punch(-10)).contains("still on the clock since Mon Nov 23, 2:00 PM"))
    }

    @Test
    fun approvedChangeOrderHoursCountAsEstimated() {
        val lines = listOf(line(1, 0.0, hours = 10.0))
        fun estimated(co: ChangeOrderEntity) = LaborInsightsCalculator.estimatedLabor(lines, listOf(co)).sumOf { it.laborHours }
        assertEquals(14.0, estimated(changeOrder("approved", 0.0, 4.0)), 1e-9)
        assertEquals(10.0, estimated(changeOrder("pending_approval", 0.0, 4.0)), 1e-9)
    }

    @Test
    fun clientTotalCountsApprovedChangeOrdersAndInvoices() {
        val won = EstimateStatus.WON_IN_PROGRESS.wireValue
        val summary = ClientMetricsCalculator.calculate(
            clients = listOf(ClientEntity(id = 5, name = "Client")),
            estimates = listOf(
                EstimateEntity(id = 1, clientId = 5, status = won),
                EstimateEntity(id = 2, clientId = 5, status = won, isTimeAndMaterials = true)
            ),
            allLineItems = listOf(line(1, 1000.0)),
            settings = plain,
            allChangeOrders = listOf(changeOrder("approved", 200.0, 0.0)),
            allInvoices = listOf(InvoiceEntity(estimateId = 2, invoiceNumber = "INV-1", subtotal = 300.0, total = 318.0))
        )
        assertEquals(BigDecimal("1518.00"), summary.totalLifetimeValue)
    }

    @Test
    fun overheadIsHeldAgainstOneMonthOfProfit() {
        val summary = ProfitLossCalculator.calculate(
            estimates = listOf(EstimateEntity(id = 1, createdAt = day), EstimateEntity(id = 2, createdAt = day - 60 * 24 * hour)),
            allLineItems = listOf(line(1, 1000.0), line(2, 9000.0)),
            settings = plain.copy(materialMarkupPct = 10.0),
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.ALL_TIME,
            nowMs = day
        )
        assertEquals(BigDecimal("1000.00"), summary.displayNetProfit)
        assertEquals(BigDecimal("100.00"), summary.currentMonthNetProfit(day))
        assertEquals(BigDecimal("0.00"), summary.currentMonthNetProfit(day + 40 * 24 * hour))
    }

    @Test
    fun expiredQuoteStaysOnTheDayItWentStale() {
        val sent = EstimateEntity(id = 1, status = EstimateStatus.PROPOSAL_SENT.wireValue, updatedAt = day)
        val expiry = day + EstimateEntity.PENDING_EXPIRY_MS
        val expired = sent.copy(isArchived = true, archivedAt = expiry, updatedAt = expiry + 5 * hour)
        listOf(sent, expired).forEach {
            assertEquals(expiry, (CalendarPlanner.items(listOf(it), emptyList(), 7).single() as CalendarItem.QuoteExpires).expiresAtMs)
        }
    }

    @Test
    fun resharedInvoiceCreditsPaymentsAlreadyRecorded() {
        val invoice = TmInvoiceCalculator.build(
            listOf(punch(8, 12)), emptyList(),
            TmInvoiceOptions(invoiceNumber = "INV-1", laborRatePerHour = 100.0, materialMarkupPct = 0.0, paymentsReceived = 50.0)
        )
        assertEquals(BigDecimal("250.00"), invoice.withPaymentsAtLeast(150.0).balanceDue)
        assertEquals(BigDecimal("350.00"), invoice.withPaymentsAtLeast(0.0).balanceDue)
    }

    @Test
    fun importWithoutAPriceKeepsYoursAndExportKeepsSmallNumbers() {
        val item = PriceBookItemEntity(
            lowes_item_number = "100", category = "Framing", itemName = "Stud", unit = "board",
            unitCost = 0.125, defaultLaborHrs = 0.018, lastUpdated = 5L
        )
        fun import(csv: String) = PriceBookCsvImporter.parseCsv(csv).let { table ->
            PriceBookCsvImporter.mapToPriceBookPreview(table, PriceBookCsvImporter.autoDetectMapping(table.headers), listOf(item))
                .validItems.first { it.lowes_item_number == "100" }
        }
        val blankPrice = import("lowes_item_number,item_name,unit_cost\n100,Stud,\n")
        assertEquals(0.125, blankPrice.unitCost, 0.0)
        assertEquals("the price is as old as it was", 5L, blankPrice.lastUpdated)
        assertEquals(2.0, import("lowes_item_number,item_name,unit_cost\n100,Stud,2\n").unitCost, 0.0)

        val roundTrip = import(PriceBookCsvImporter.exportToCsv(listOf(item)))
        assertEquals(0.125, roundTrip.unitCost, 0.0)
        assertEquals(0.018, roundTrip.defaultLaborHrs, 0.0)
    }
}
