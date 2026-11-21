package com.example

import com.example.data.CloudCompanyFinancialRecord
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.domain.MonthlyPnlPoint
import com.example.domain.PnlCostBasis
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.ProfitLossCalculator
import com.example.domain.SavedMonthlyOverheadSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar

class OverheadTrackingCalculatorTest {

    private fun millisFor(year: Int, monthZeroBased: Int, day: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun buildMonthlyOverheadTrend_mergesLiveJobsAndSavedSnapshotsWithPerMonthOverhead() {
        val liveSeries = listOf(
            MonthlyPnlPoint(
                yearMonthKey = "2026-09",
                monthLabel = "Sep 26",
                revenue = BigDecimal("12000.00"),
                cost = BigDecimal("9000.00"),
                netProfit = BigDecimal("3000.00"),
                jobCount = 2,
                quotedCost = BigDecimal("9000.00"),
                quotedNetProfit = BigDecimal("3000.00")
            ),
            MonthlyPnlPoint(
                yearMonthKey = "2026-10",
                monthLabel = "Oct 26",
                revenue = BigDecimal("18000.00"),
                cost = BigDecimal("12000.00"),
                netProfit = BigDecimal("6000.00"),
                jobCount = 3,
                quotedCost = BigDecimal("12000.00"),
                quotedNetProfit = BigDecimal("6000.00")
            )
        )

        val savedSnapshots = mapOf(
            // Earlier month only present in Firestore cloud snapshot
            "2026-08" to SavedMonthlyOverheadSnapshot(
                yearMonthKey = "2026-08",
                quotedProfit = BigDecimal("2200.00"),
                monthlyOverhead = BigDecimal("2500.00"),
                netAfterOverhead = BigDecimal("-300.00"),
                jobCount = 1
            ),
            // October has a saved snapshot with historical $3,200 overhead (different from current $4,000)
            "2026-10" to SavedMonthlyOverheadSnapshot(
                yearMonthKey = "2026-10",
                quotedProfit = BigDecimal("5000.00"),
                monthlyOverhead = BigDecimal("3200.00"),
                netAfterOverhead = BigDecimal("1800.00"),
                jobCount = 2
            )
        )

        val trend = ProfitLossCalculator.buildMonthlyOverheadTrend(
            monthlySeries = liveSeries,
            currentMonthlyOverhead = 4000.0,
            savedSnapshots = savedSnapshots,
            costBasis = PnlCostBasis.QUOTED
        )

        assertEquals(3, trend.size)

        // 2026-08: Snapshot-only month
        val aug = trend[0]
        assertEquals("2026-08", aug.yearMonthKey)
        assertTrue(aug.isFromSavedSnapshot)
        assertEquals(BigDecimal("2200.00"), aug.quotedProfit)
        assertEquals(BigDecimal("2500.00"), aug.monthlyOverhead)
        assertEquals(BigDecimal("-300.00"), aug.netAfterOverhead)
        assertFalse(aug.isBreakEvenReached)
        assertEquals(88.0, aug.coveragePct, 0.01)

        // 2026-09: Live jobs, no snapshot -> uses current $4,000 overhead
        val sep = trend[1]
        assertEquals("2026-09", sep.yearMonthKey)
        assertFalse(sep.isFromSavedSnapshot)
        assertEquals(BigDecimal("3000.00"), sep.quotedProfit)
        assertEquals(BigDecimal("4000.00"), sep.monthlyOverhead)
        assertEquals(BigDecimal("-1000.00"), sep.netAfterOverhead)
        assertFalse(sep.isBreakEvenReached)
        assertEquals(75.0, sep.coveragePct, 0.01)

        // 2026-10: Live jobs ($6,000 profit) + saved snapshot overhead ($3,200) -> $2,800 net surplus
        val oct = trend[2]
        assertEquals("2026-10", oct.yearMonthKey)
        assertTrue(oct.isFromSavedSnapshot)
        assertEquals(BigDecimal("6000.00"), oct.quotedProfit)
        assertEquals(BigDecimal("3200.00"), oct.monthlyOverhead)
        assertEquals(BigDecimal("2800.00"), oct.netAfterOverhead)
        assertTrue(oct.isBreakEvenReached)
        assertEquals(187.5, oct.coveragePct, 0.01)
    }

    @Test
    fun calculate_populatesAllTimeMonthlySeriesEvenUnderThisMonthFilter() {
        val nowMs = millisFor(2026, Calendar.NOVEMBER, 15)
        val sepMs = millisFor(2026, Calendar.SEPTEMBER, 10)
        val novMs = millisFor(2026, Calendar.NOVEMBER, 5)

        val settings = GlobalSettings(
            hourlyLaborRate = 100.0,
            materialMarkupPct = 25.0,
            laborMarkupPct = 25.0,
            taxRatePct = 6.0
        )
        val estimates = listOf(
            EstimateEntity(
                id = 1L,
                projectTitle = "Sept Deck",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                createdAt = sepMs,
                updatedAt = sepMs
            ),
            EstimateEntity(
                id = 2L,
                projectTitle = "Nov Kitchen",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                createdAt = novMs,
                updatedAt = novMs
            )
        )
        val lines = listOf(
            EstimateLineItemEntity(
                id = 10L,
                estimateId = 1L,
                category = "Decking",
                itemName = "Composite Boards",
                qty = 10.0,
                unit = "ea",
                wastePct = 0.0,
                unitMaterialCost = 100.0,
                laborHours = 10.0
            ),
            EstimateLineItemEntity(
                id = 11L,
                estimateId = 2L,
                category = "Kitchen",
                itemName = "Cabinets",
                qty = 10.0,
                unit = "ea",
                wastePct = 0.0,
                unitMaterialCost = 200.0,
                laborHours = 10.0
            )
        )

        val summary = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = lines,
            settings = settings,
            statusFilter = PnlStatusFilter.ALL,
            timeframeFilter = PnlTimeframeFilter.THIS_MONTH,
            nowMs = nowMs
        )

        // Top KPI / timeframe series only includes November
        assertEquals(1, summary.jobRows.size)
        assertEquals(1, summary.monthlySeries.size)
        assertEquals("2026-11", summary.monthlySeries.first().yearMonthKey)

        // All-time monthly series retains both September & November for Overhead Monthly Trend
        assertEquals(2, summary.allTimeMonthlySeries.size)
        assertEquals(listOf("2026-09", "2026-11"), summary.allTimeMonthlySeries.map { it.yearMonthKey })
    }

    @Test
    fun cloudCompanyFinancialRecord_monthlySnapshotRoundTrip() {
        val docId = CloudCompanyFinancialRecord.monthlySnapshotDocId("2026-11")
        assertEquals("monthly_2026-11", docId)

        val snapshotRecord = CloudCompanyFinancialRecord(
            id = docId,
            companyId = "comp_1",
            recordType = CloudCompanyFinancialRecord.RECORD_TYPE_OVERHEAD,
            monthlyOverheadCost = 2800.0,
            totalNetProfit = 1450.0, // Net after overhead
            jobCount = 4
        )
        val parsed = snapshotRecord.toSavedMonthlyOverheadSnapshot()!!
        assertEquals("2026-11", parsed.yearMonthKey)
        assertEquals(BigDecimal("2800.00"), parsed.monthlyOverhead)
        assertEquals(BigDecimal("1450.00"), parsed.netAfterOverhead)
        assertEquals(BigDecimal("4250.00"), parsed.quotedProfit)
        assertEquals(4, parsed.jobCount)

        // Summary doc should NOT parse as a monthly snapshot
        val summaryRecord = CloudCompanyFinancialRecord(
            id = CloudCompanyFinancialRecord.FINANCIAL_SUMMARY_DOC_ID,
            recordType = CloudCompanyFinancialRecord.RECORD_TYPE_SUMMARY
        )
        assertNull(summaryRecord.toSavedMonthlyOverheadSnapshot())
    }
}
