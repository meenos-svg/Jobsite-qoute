package com.example

import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.domain.TmInvoiceCalculator
import com.example.domain.TmInvoiceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar

class TmInvoiceTest {

    private val hour = 3_600_000L
    private val day = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 24, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun entry(worker: String, startH: Double, endH: Double, dayOffset: Int = 0) = LaborEntryEntity(
        estimateId = 1, workerUid = worker, workerName = worker,
        startedAt = day + dayOffset * 24 * hour + (startH * hour).toLong(),
        endedAt = day + dayOffset * 24 * hour + (endH * hour).toLong()
    )

    @Test
    fun laborAndMaterials_withMarkupRoundingAndPayments() {
        val labor = listOf(
            entry("Phillip", 8.0, 12.1),   // 4.1h -> 4.25 rounded
            entry("Phillip", 13.0, 15.0),  // same day: total 6.1h -> 6.25
            entry("Mike", 8.0, 10.0, dayOffset = 1),
            LaborEntryEntity(estimateId = 1, workerUid = "x", workerName = "Running", startedAt = day) // running: excluded
        )
        val receipts = listOf(
            JobReceiptEntity(estimateId = 1, vendorName = "Lowe's", totalAmount = 200.0, itemsSummary = "1 ea × Valve ($40.00) = part that turns the water on", createdAt = day + hour),
            JobReceiptEntity(estimateId = 1, vendorName = "Zero", totalAmount = 0.0, createdAt = day)
        )
        val inv = TmInvoiceCalculator.build(
            labor, receipts,
            TmInvoiceOptions(
                invoiceNumber = "INV-1", laborRatePerHour = 80.0, materialMarkupPct = 15.0,
                addSalesTax = true, taxRatePct = 6.0, taxMaterialsOnly = true, paymentsReceived = 500.0
            ),
            nowMs = day + 72 * hour
        )
        assertEquals(2, inv.laborLines.size)
        assertEquals(6.25, inv.laborLines.first { it.worker == "Phillip" }.hours, 1e-9)
        assertEquals(BigDecimal("660.00"), inv.laborTotal)          // (6.25 + 2) x 80
        assertEquals(BigDecimal("230.00"), inv.materialTotal)        // 200 + 15%
        assertEquals(BigDecimal("13.80"), inv.tax)                   // 6% of materials
        assertEquals(BigDecimal("903.80"), inv.total)
        assertEquals(BigDecimal("403.80"), inv.balanceDue)
        assertEquals("1 ea × Valve ($40.00)", inv.materialLines.single().description)
    }

    @Test
    fun periodFilter_andQuarterRounding() {
        assertEquals(0.25, TmInvoiceCalculator.roundUpToQuarter(0.01), 1e-9)
        assertEquals(2.0, TmInvoiceCalculator.roundUpToQuarter(2.0), 1e-9)
        val inv = TmInvoiceCalculator.build(
            listOf(entry("A", 8.0, 10.0, dayOffset = 0), entry("A", 8.0, 9.0, dayOffset = 3)),
            emptyList(),
            TmInvoiceOptions(invoiceNumber = "X", laborRatePerHour = 100.0, materialMarkupPct = 0.0, periodStartMs = day + 2 * 24 * hour),
            nowMs = day + 5 * 24 * hour
        )
        assertEquals(1, inv.laborLines.size)
        assertEquals(BigDecimal("100.00"), inv.total)
        assertTrue(!inv.isEmpty)
    }
}

class TmPnlTest {
    @Test
    fun timeAndMaterialsJob_usesInvoicesReceiptsAndClockedHours() {
        val est = com.example.data.EstimateEntity(id = 7L, projectTitle = "Leak repair", isTimeAndMaterials = true)
        val start = 1_700_000_000_000L
        val summary = com.example.domain.ProfitLossCalculator.calculate(
            estimates = listOf(est),
            allLineItems = emptyList(),
            settings = com.example.data.GlobalSettings(),
            statusFilter = com.example.domain.PnlStatusFilter.ALL,
            timeframeFilter = com.example.domain.PnlTimeframeFilter.ALL_TIME,
            allReceipts = listOf(JobReceiptEntity(estimateId = 7L, vendorName = "Lowe's", totalAmount = 200.0)),
            allInvoices = listOf(
                com.example.data.InvoiceEntity(
                    estimateId = 7L, invoiceNumber = "INV-1",
                    subtotal = 1000.0, taxTotal = 60.0, total = 1060.0, amountPaid = 500.0
                )
            ),
            allLaborEntries = listOf(
                LaborEntryEntity(estimateId = 7L, workerUid = "a", workerName = "A", startedAt = start, endedAt = start + 5 * 3_600_000L)
            ),
            crewCostPerHour = 40.0
        )
        val row = summary.jobRows.single()
        assertTrue(row.isTimeAndMaterials)
        assertEquals(BigDecimal("1000.00"), row.quotedRevenue)
        assertEquals(BigDecimal("400.00"), row.actualJobCost)      // 200 receipts + 5h x 40
        assertEquals(BigDecimal("600.00"), row.actualNetProfit)
        assertEquals(BigDecimal("500.00"), summary.totalCollected)
        assertEquals(BigDecimal("560.00"), summary.totalOutstanding)
        assertTrue(!summary.missingCrewCost)
    }
}
