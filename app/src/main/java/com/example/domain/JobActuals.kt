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

    /**
     * What a quote's man-hours cost the company. [priced] is those hours at the rate the client is charged, which already
     * has profit in it, so it only stands in until a worker's cost is saved.
     */
    fun quotedLabor(priced: BigDecimal, hours: Double, crewCostPerHour: Double): BigDecimal =
        if (knowsCrewCost(crewCostPerHour)) crewCost(hours.coerceAtLeast(0.0), crewCostPerHour) else priced.setScale(2, RoundingMode.HALF_UP)

    fun knowsCrewCost(crewCostPerHour: Double): Boolean = crewCostPerHour.isFinite() && crewCostPerHour > 0.0

    fun crewCost(hours: Double, crewCostPerHour: Double): BigDecimal {
        val rate = if (crewCostPerHour.isFinite()) crewCostPerHour.coerceAtLeast(0.0) else 0.0
        return BigDecimal.valueOf(rate).multiply(BigDecimal.valueOf(hours)).setScale(2, RoundingMode.HALF_UP)
    }
}
