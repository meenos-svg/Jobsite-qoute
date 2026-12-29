package com.example.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What a quote keeps after materials and the crew are paid, before sales tax. Overhead still has to come out of it.
 * Margin is that money as a share of the price; markup is what's added on top of a cost, so the two never match.
 */
data class QuoteMargin(val price: BigDecimal, val cost: BigDecimal, val knowsCost: Boolean) {
    val profit: BigDecimal get() = price.subtract(cost).setScale(2, RoundingMode.HALF_UP)
    val pct: Double
        get() = if (price.signum() <= 0) 0.0
        else profit.multiply(BigDecimal(100)).divide(price, 1, RoundingMode.HALF_UP).toDouble()

    companion object {
        /** [knowsCost] is false while the quote has man-hours and nobody has saved what a worker costs. */
        fun of(calc: EstimateCalculation, crewCostPerHour: Double, changeOrders: JobChangeOrdersSummary? = null): QuoteMargin {
            val hours = calc.totalLaborHours + (changeOrders?.approvedLaborHoursDelta ?: 0.0)
            val priced = calc.laborSubtotal.add(changeOrders?.approvedLaborCostDelta ?: BigDecimal.ZERO)
            val materials = calc.materialSubtotal.add(changeOrders?.approvedMaterialCostDelta ?: BigDecimal.ZERO)
            return QuoteMargin(
                price = calc.subtotalBeforeTax.add(changeOrders?.approvedPreTaxDelta ?: BigDecimal.ZERO),
                cost = materials.add(JobActuals.quotedLabor(priced, hours, crewCostPerHour)),
                knowsCost = hours <= 0.0 || JobActuals.knowsCrewCost(crewCostPerHour)
            )
        }
    }
}
