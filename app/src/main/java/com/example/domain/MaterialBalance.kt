package com.example.domain

import com.example.data.JobReceiptEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A job's material money as a running tab: what the estimate has for materials (before markup, approved change orders
 * included), minus every receipt, in the order they were logged. It starts before markup so that going below zero
 * means the markup is being spent. A Time & Materials job has nothing to subtract from, so it only adds up.
 */
data class MaterialBalance(
    val budget: BigDecimal,
    val markup: BigDecimal,
    val used: BigDecimal,
    /** Receipt id -> what was left right after it. Empty when there's no budget. */
    val leftAfter: Map<Long, BigDecimal>,
    val isTimeAndMaterials: Boolean
) {
    val hasBudget: Boolean get() = !isTimeAndMaterials && budget.signum() > 0
    val left: BigDecimal get() = budget.subtract(used)
    val isOver: Boolean get() = hasBudget && left.signum() < 0

    /** 15% or less to go, but not over yet. */
    val isLow: Boolean get() = hasBudget && !isOver && left <= budget.multiply(LOW_SHARE)

    /** One line to say after a receipt is saved. Null when there's nothing to compare to. */
    fun shortStatus(): String? = when {
        !hasBudget -> null
        isOver -> "Materials are over by ${EstimateCalculator.formatCurrency(left.abs())}."
        else -> "${EstimateCalculator.formatCurrency(left)} left for materials."
    }

    /** What going over costs, in terms of the markup. Null when not over. */
    fun overNote(): String? = when {
        !isOver -> null
        markup.signum() <= 0 -> "This is coming out of the job's profit."
        left.abs() <= markup -> "This is coming out of your ${EstimateCalculator.formatCurrency(markup)} material markup."
        else -> "This used up your whole ${EstimateCalculator.formatCurrency(markup)} material markup and more."
    }

    companion object {
        private val LOW_SHARE = BigDecimal("0.15")

        fun of(
            estimate: EstimateCalculation,
            changeOrders: JobChangeOrdersSummary,
            receipts: List<JobReceiptEntity>,
            isTimeAndMaterials: Boolean
        ): MaterialBalance {
            val approvedMarkup = changeOrders.approvedChangeOrders
                .fold(BigDecimal.ZERO) { acc, co -> acc.add(co.calculation.materialMarkupAmount) }
            return of(
                budget = estimate.materialSubtotal.add(changeOrders.approvedMaterialCostDelta),
                markup = estimate.materialMarkupAmount.add(approvedMarkup),
                receipts = receipts,
                isTimeAndMaterials = isTimeAndMaterials
            )
        }

        fun of(
            budget: BigDecimal,
            markup: BigDecimal,
            receipts: List<JobReceiptEntity>,
            isTimeAndMaterials: Boolean = false
        ): MaterialBalance {
            val start = budget.setScale(2, RoundingMode.HALF_UP)
            var used = BigDecimal.ZERO.setScale(2)
            val after = receipts.sortedWith(compareBy({ it.createdAt }, { it.id })).associate { r ->
                used = used.add(money(r.totalAmount))
                r.id to start.subtract(used)
            }
            return MaterialBalance(
                budget = start,
                markup = markup.setScale(2, RoundingMode.HALF_UP),
                used = used,
                leftAfter = if (isTimeAndMaterials || start.signum() <= 0) emptyMap() else after,
                isTimeAndMaterials = isTimeAndMaterials
            )
        }

        private fun money(v: Double): BigDecimal =
            BigDecimal.valueOf(if (v.isFinite()) v.coerceAtLeast(0.0) else 0.0).setScale(2, RoundingMode.HALF_UP)
    }
}
