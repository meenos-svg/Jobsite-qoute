package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import java.math.BigDecimal
import java.math.RoundingMode

data class ChangeOrderCalculation(
    val changeOrder: ChangeOrderEntity,
    val items: List<ChangeOrderItem>,
    val calculation: EstimateCalculation
) {
    val isApproved: Boolean get() = changeOrder.isApproved
    val itemCount: Int get() = items.size
    val totalLaborHours: Double get() = calculation.totalLaborHours
    val laborHours: Double get() = calculation.totalLaborHours
    val materialCost: BigDecimal get() = calculation.materialSubtotal
    val laborCost: BigDecimal get() = calculation.laborSubtotal
    val directCost: BigDecimal get() = calculation.materialSubtotal.add(calculation.laborSubtotal).setScale(2, RoundingMode.HALF_UP)
    val preTaxTotal: BigDecimal get() = calculation.subtotalBeforeTax
    val taxAmount: BigDecimal get() = calculation.taxAmount
    val grandTotal: BigDecimal get() = calculation.grandTotal
}

data class ChangeOrderShoppingItem(
    val key: String,
    val changeOrderId: Long,
    val coNumber: String,
    val coTitle: String,
    val item: ChangeOrderItem,
    val billedQty: Int,
    val lowesItemNumber: String
) {
    val resolvedLowesItemNumber: String get() = lowesItemNumber
}

data class JobChangeOrdersSummary(
    val allChangeOrders: List<ChangeOrderCalculation> = emptyList(),
    val approvedChangeOrders: List<ChangeOrderCalculation> = emptyList(),
    val pendingChangeOrders: List<ChangeOrderCalculation> = emptyList(),
    val originalBidPreTax: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val originalBidTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedPreTaxDelta: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedMaterialCostDelta: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedLaborCostDelta: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedLaborHoursDelta: Double = 0.0,
    val approvedTaxDelta: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedGrandTotalDelta: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val pendingGrandTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val revisedPreTaxTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val revisedContractTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedShoppingItems: List<ChangeOrderShoppingItem> = emptyList()
) {
    val calculations: List<ChangeOrderCalculation> get() = allChangeOrders
    val totalCount: Int get() = allChangeOrders.size
    val hasAnyChangeOrders: Boolean get() = allChangeOrders.isNotEmpty()
    val hasChangeOrders: Boolean get() = allChangeOrders.isNotEmpty()
    val hasApprovedChangeOrders: Boolean get() = approvedChangeOrders.isNotEmpty()
    val hasPendingChangeOrders: Boolean get() = pendingChangeOrders.isNotEmpty()
    val approvedCount: Int get() = approvedChangeOrders.size
    val pendingCount: Int get() = pendingChangeOrders.size
    val pendingGrandTotalDelta: BigDecimal get() = pendingGrandTotal
}

/**
 * Deterministic BigDecimal calculation and rollup engine for mid-job Change Orders.
 *
 * - `Pending Approval` change orders are priced and shown as proposed extras WITHOUT altering
 *   the active job's Revised Contract Total, Material Shopping List, or P&L baseline.
 * - `Approved` change orders automatically roll up into:
 *   1. The job's Material Shopping List (tagged with CO-1, CO-2, etc.)
 *   2. Client-facing Revised Contract Total (Original Bid + Approved Change Orders = Revised Total)
 *   3. Admin P&L revenue and direct cost (material + labor) baseline.
 */
object ChangeOrderCalculator {

    private val CO_NUMBER_REGEX = Regex("^CO-(\\d+)$", RegexOption.IGNORE_CASE)

    fun nextCoNumber(existingForEstimate: List<ChangeOrderEntity>): String {
        val maxNum = existingForEstimate.maxOfOrNull { co ->
            CO_NUMBER_REGEX.matchEntire(co.coNumber.trim())
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?: 0
        } ?: 0
        return "CO-${maxNum + 1}"
    }

    fun calculateItems(
        items: List<ChangeOrderItem>,
        settings: GlobalSettings
    ): EstimateCalculation {
        val syntheticLines = items.mapIndexed { idx, item ->
            item.toEstimateLineItemEntity(estimateId = 0L, syntheticId = (idx + 1).toLong())
        }
        // Extra work is priced on its own hours. The cushion was for the bid.
        return EstimateCalculator.calculate(syntheticLines, settings.copy(hoursCushion = com.example.data.HoursCushion.NONE))
    }

    fun calculateChangeOrder(
        changeOrder: ChangeOrderEntity,
        settings: GlobalSettings
    ): ChangeOrderCalculation {
        val parsedItems = changeOrder.items()
        val calc = calculateItems(parsedItems, settings)
        return ChangeOrderCalculation(
            changeOrder = changeOrder,
            items = parsedItems,
            calculation = calc
        )
    }

    fun summarizeJob(
        baseCalculation: EstimateCalculation,
        changeOrders: List<ChangeOrderEntity>,
        settings: GlobalSettings,
        priceBook: List<PriceBookItemEntity> = emptyList()
    ): JobChangeOrdersSummary {
        val sortedCos = changeOrders.sortedWith(
            compareBy<ChangeOrderEntity> { parseCoSequence(it.coNumber) }
                .thenBy { it.createdAt }
                .thenBy { it.id }
        )
        val calculatedAll = sortedCos.map { calculateChangeOrder(it, settings) }
        val approved = calculatedAll.filter { it.changeOrder.isApproved }
        val pending = calculatedAll.filter { it.changeOrder.isPendingApproval }

        val originalPreTax = baseCalculation.subtotalBeforeTax.setScale(2, RoundingMode.HALF_UP)
        val originalTotal = baseCalculation.grandTotal.setScale(2, RoundingMode.HALF_UP)

        val approvedPreTaxDelta = approved.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.preTaxTotal) }
            .setScale(2, RoundingMode.HALF_UP)
        val approvedMatDelta = approved.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.materialCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val approvedLabDelta = approved.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.laborCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val approvedLabHoursDelta = approved.sumOf { it.totalLaborHours }
        val approvedTaxDelta = approved.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.taxAmount) }
            .setScale(2, RoundingMode.HALF_UP)
        val approvedGrandDelta = approved.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.grandTotal) }
            .setScale(2, RoundingMode.HALF_UP)

        val pendingGrandTotal = pending.fold(BigDecimal.ZERO) { acc, co -> acc.add(co.grandTotal) }
            .setScale(2, RoundingMode.HALF_UP)

        val revisedPreTax = originalPreTax.add(approvedPreTaxDelta).setScale(2, RoundingMode.HALF_UP)
        val revisedTotal = originalTotal.add(approvedGrandDelta).setScale(2, RoundingMode.HALF_UP)

        val pbById = priceBook.associateBy { com.example.data.PriceBookIdNormalizer.normalize(it.lowes_item_number) }
        val shoppingItems = buildList {
            approved.forEach { coCalc ->
                val co = coCalc.changeOrder
                coCalc.calculation.lines.forEachIndexed { idx, calcLine ->
                    val rawItem = coCalc.items.getOrNull(idx) ?: return@forEachIndexed
                    val normalizedRef = com.example.data.PriceBookIdNormalizer.normalize(rawItem.lowesItemNumber)
                        .ifBlank { com.example.data.PriceBookIdNormalizer.normalize(rawItem.matchedSkuCode) }
                    val lowesNum = normalizedRef.takeIf { it.isNotBlank() }
                        ?.let { pbById[it]?.lowes_item_number ?: it }
                        .orEmpty()
                    add(
                        ChangeOrderShoppingItem(
                            key = "co_${co.id}_$idx",
                            changeOrderId = co.id,
                            coNumber = co.coNumber,
                            coTitle = co.title,
                            item = rawItem,
                            billedQty = calcLine.billedQty,
                            lowesItemNumber = lowesNum
                        )
                    )
                }
            }
        }

        return JobChangeOrdersSummary(
            allChangeOrders = calculatedAll,
            approvedChangeOrders = approved,
            pendingChangeOrders = pending,
            originalBidPreTax = originalPreTax,
            originalBidTotal = originalTotal,
            approvedPreTaxDelta = approvedPreTaxDelta,
            approvedMaterialCostDelta = approvedMatDelta,
            approvedLaborCostDelta = approvedLabDelta,
            approvedLaborHoursDelta = approvedLabHoursDelta,
            approvedTaxDelta = approvedTaxDelta,
            approvedGrandTotalDelta = approvedGrandDelta,
            pendingGrandTotal = pendingGrandTotal,
            revisedPreTaxTotal = revisedPreTax,
            revisedContractTotal = revisedTotal,
            approvedShoppingItems = shoppingItems
        )
    }

    private fun parseCoSequence(coNumber: String): Int =
        CO_NUMBER_REGEX.matchEntire(coNumber.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Int.MAX_VALUE
}
