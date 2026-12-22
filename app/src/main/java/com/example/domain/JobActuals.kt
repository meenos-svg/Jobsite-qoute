package com.example.domain

import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.LaborEntryEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What a job really costs. While it's open the quote is the budget: receipts and clocked hours use it up, and the job
 * only costs more once they go past it. Once it's completed or closed out, what was actually spent is the cost.
 */
object JobActuals {
    fun isFinished(est: EstimateEntity): Boolean = est.isClosedOut || est.estimateStatus() == EstimateStatus.COMPLETED

    /** A finished job with nothing logged keeps the budget: no receipts means they weren't entered, not that it was free. */
    fun cost(est: EstimateEntity, budget: BigDecimal, spent: BigDecimal, anyLogged: Boolean): BigDecimal = when {
        !anyLogged -> budget
        isFinished(est) -> spent
        else -> spent.max(budget)
    }.setScale(2, RoundingMode.HALF_UP)

    /** Finished punches only; a clock that's still running isn't counted yet. */
    fun clockedHours(entries: List<LaborEntryEntity>, nowMs: Long): Double =
        entries.filter { !it.isRunning }.sumOf { it.hours(nowMs) }

    fun crewCost(hours: Double, crewCostPerHour: Double): BigDecimal {
        val rate = if (crewCostPerHour.isFinite()) crewCostPerHour.coerceAtLeast(0.0) else 0.0
        return BigDecimal.valueOf(rate).multiply(BigDecimal.valueOf(hours)).setScale(2, RoundingMode.HALF_UP)
    }
}
