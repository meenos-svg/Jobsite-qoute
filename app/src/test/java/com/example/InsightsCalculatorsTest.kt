package com.example

import com.example.data.EstimateStatus
import com.example.domain.LaborInsightsCalculator
import com.example.domain.LaborInsightsCalculator.JobLine
import com.example.domain.WinRateCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar

class InsightsCalculatorsTest {

    @Test
    fun laborInsights_spreadJobOverrunAcrossCategories() {
        // Two completed jobs, each estimated 10h (6 demo + 4 tile), each took 13h (1.3x)
        val lines = listOf(
            JobLine(1, "Demo", 6.0), JobLine(1, "Tile", 4.0),
            JobLine(2, "Demo", 6.0), JobLine(2, "Tile", 4.0),
            JobLine(3, "Demo", 50.0) // not completed: ignored
        )
        val result = LaborInsightsCalculator.calculate(setOf(1L, 2L), lines, mapOf(1L to 13.0, 2L to 13.0, 3L to 5.0))
        assertEquals(2, result.completedJobsWithTime)
        assertEquals(20.0, result.estimatedHours, 1e-9)
        assertEquals(26.0, result.actualHours, 1e-9)
        val demo = result.categories.first { it.category == "Demo" }
        assertEquals(1.3, demo.ratio, 1e-9)
        assertEquals(30, demo.percentDiff)
    }

    @Test
    fun laborInsights_skipCategoriesWithinTenPercentOrTooLittleHistory() {
        val lines = listOf(JobLine(1, "Paint", 2.0))
        val result = LaborInsightsCalculator.calculate(setOf(1L), lines, mapOf(1L to 4.0))
        assertTrue(result.categories.isEmpty()) // 1 job, only 2 est hrs
        val close = LaborInsightsCalculator.calculate(
            setOf(1L, 2L), listOf(JobLine(1, "Trim", 5.0), JobLine(2, "Trim", 5.0)), mapOf(1L to 5.2, 2L to 5.2)
        )
        assertTrue(close.categories.isEmpty()) // only 4% off
        assertEquals(2.0, LaborInsightsCalculator.safeAdjustment(3.5), 0.0)
    }

    @Test
    fun winRate_countsByMonthAndCloseRate() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 15) }.timeInMillis
        val lastMonth = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 10) }.timeInMillis
        val quotes = listOf(
            WinRateCalculator.Quote(EstimateStatus.DRAFT, now, BigDecimal("100")),
            WinRateCalculator.Quote(EstimateStatus.PROPOSAL_SENT, now, BigDecimal("200")),
            WinRateCalculator.Quote(EstimateStatus.WON_IN_PROGRESS, now, BigDecimal("6000")),
            WinRateCalculator.Quote(EstimateStatus.COMPLETED, lastMonth, BigDecimal("4000")),
            WinRateCalculator.Quote(EstimateStatus.DENIED, lastMonth, BigDecimal("9000"))
        )
        val s = WinRateCalculator.calculate(quotes, monthsBack = 6, nowMs = now)
        assertEquals(6, s.months.size)
        assertEquals("Nov", s.months.last().label)
        assertEquals(2, s.months.last().sent)
        assertEquals(1, s.months.last().won)
        assertEquals(4, s.sentTotal)
        assertEquals(67, s.closeRatePct)
        assertEquals(BigDecimal("5000.00"), s.averageWonJob)
        assertNull(WinRateCalculator.calculate(emptyList(), nowMs = now).closeRatePct)
    }
}
