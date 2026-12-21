package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ceil

data class CalculatedLineItem(
    val item: EstimateLineItemEntity,
    val billedQty: Int,
    val lineMaterialCost: BigDecimal,
    val lineLaborCost: BigDecimal,
    val lineTotal: BigDecimal,
    val clientLineTotal: BigDecimal = lineTotal,
    /** Client-facing labor price for this line (labor cost + labor markup). */
    val clientLaborTotal: BigDecimal = BigDecimal.ZERO,
    /** Client-facing materials price; always clientLineTotal - clientLaborTotal so the two add up exactly. */
    val clientMaterialTotal: BigDecimal = clientLineTotal.subtract(clientLaborTotal)
)

data class CategoryGroupSummary(
    val category: String,
    val itemCount: Int,
    val totalLaborHours: Double,
    val materialSubtotal: BigDecimal,
    val laborSubtotal: BigDecimal,
    val groupTotal: BigDecimal,
    val clientGroupTotal: BigDecimal = groupTotal,
    val clientLaborTotal: BigDecimal = BigDecimal.ZERO
)

sealed interface ClientProposalRow {
    data class ItemizedRow(val line: CalculatedLineItem) : ClientProposalRow
    data class GroupedRollupRow(val group: CategoryGroupSummary) : ClientProposalRow
}

data class EstimateCalculation(
    val lines: List<CalculatedLineItem>,
    val categoryGroups: List<CategoryGroupSummary>,
    val clientProposalRows: List<ClientProposalRow> = emptyList(),
    val hiddenLineCount: Int = 0,
    val visibleLineCount: Int = 0,
    val verificationItems: List<EstimateLineItemEntity>,
    val totalLaborHours: Double,
    val effectiveHourlyRate: BigDecimal = BigDecimal.ZERO,
    val materialSubtotal: BigDecimal,
    val laborSubtotal: BigDecimal,
    val materialMarkupAmount: BigDecimal,
    val laborMarkupAmount: BigDecimal,
    val totalMarkup: BigDecimal,
    val subtotalBeforeTax: BigDecimal,
    val taxAmount: BigDecimal,
    val grandTotal: BigDecimal,
    val unpricedCount: Int,
    /** Sum of every line's client-facing labor price (included in subtotalBeforeTax). */
    val clientLaborTotal: BigDecimal = BigDecimal.ZERO,
    /** Client price of fee lines (permits, dumpsters...) left out of the taxable amount. See [TaxRules]. */
    val nonTaxableTotal: BigDecimal = BigDecimal.ZERO
)

/**
 * Strictly deterministic arithmetic engine for JobSite Quote.
 * All waste rounding up to whole units, subtotals, markups, and taxes happen in Kotlin BigDecimal.
 */
object EstimateCalculator {

    private val HUNDRED = BigDecimal("100")

    fun computeBilledQty(rawQty: Double, wastePct: Double): Int {
        if (rawQty <= 0.0 || rawQty.isNaN() || rawQty.isInfinite()) return 0
        val safeWaste = if (wastePct.isNaN() || wastePct.isInfinite() || wastePct < 0.0) 0.0 else wastePct
        val withWaste = rawQty * (1.0 + (safeWaste / 100.0))
        // Guard tiny IEEE-754 precision artifacts (e.g. 10.0 * 1.1 = 11.000000000000002 -> 11, not 12)
        val roundedPrecision = BigDecimal.valueOf(withWaste).setScale(6, RoundingMode.HALF_UP).toDouble()
        return ceil(roundedPrecision).toInt().coerceAtLeast(0)
    }

    fun calculate(
        items: List<EstimateLineItemEntity>,
        settings: GlobalSettings
    ): EstimateCalculation {
        val baseHourlyRate = bd(settings.hourlyLaborRate.coerceAtLeast(0.0))
        val emergencyMult = bd(settings.safeEmergencyMultiplier)
        val hourlyRate = baseHourlyRate
            .multiply(emergencyMult)
            .setScale(2, RoundingMode.HALF_UP)
        val matMarkupPct = bd(settings.materialMarkupPct.coerceAtLeast(0.0))
        val labMarkupPct = bd(settings.laborMarkupPct.coerceAtLeast(0.0))
        val matMultiplier = BigDecimal.ONE.add(matMarkupPct.divide(HUNDRED, 6, RoundingMode.HALF_UP))
        val labMultiplier = BigDecimal.ONE.add(labMarkupPct.divide(HUNDRED, 6, RoundingMode.HALF_UP))
        val taxPct = bd(settings.taxRatePct.coerceAtLeast(0.0))

        var materialSub = BigDecimal.ZERO
        var laborSub = BigDecimal.ZERO
        var totalHours = 0.0
        var unpriced = 0

        val rawCalculatedLines = items.map { item ->
            val billedQty = computeBilledQty(item.qty, item.wastePct)
            val safeUnitCost = safeNonNegative(item.unitMaterialCost)
            val safeHours = safeNonNegative(item.laborHours)

            if (safeUnitCost <= 0.0 && billedQty > 0) {
                unpriced += 1
            }

            val lineMat = bd(billedQty.toDouble())
                .multiply(bd(safeUnitCost))
                .setScale(2, RoundingMode.HALF_UP)

            val lineLab = bd(safeHours)
                .multiply(hourlyRate)
                .setScale(2, RoundingMode.HALF_UP)

            val lineTot = lineMat.add(lineLab).setScale(2, RoundingMode.HALF_UP)
            val clientLineMat = lineMat.multiply(matMultiplier).setScale(2, RoundingMode.HALF_UP)
            val clientLineLab = lineLab.multiply(labMultiplier).setScale(2, RoundingMode.HALF_UP)
            val clientLineTot = clientLineMat.add(clientLineLab).setScale(2, RoundingMode.HALF_UP)

            materialSub = materialSub.add(lineMat)
            laborSub = laborSub.add(lineLab)
            totalHours += safeHours

            CalculatedLineItem(
                item = item,
                billedQty = billedQty,
                lineMaterialCost = lineMat,
                lineLaborCost = lineLab,
                lineTotal = lineTot,
                clientLineTotal = clientLineTot,
                clientLaborTotal = clientLineLab,
                clientMaterialTotal = clientLineMat
            )
        }

        materialSub = materialSub.setScale(2, RoundingMode.HALF_UP)
        laborSub = laborSub.setScale(2, RoundingMode.HALF_UP)

        val materialMarkup = materialSub
            .multiply(matMarkupPct)
            .divide(HUNDRED, 2, RoundingMode.HALF_UP)

        val laborMarkup = laborSub
            .multiply(labMarkupPct)
            .divide(HUNDRED, 2, RoundingMode.HALF_UP)

        val totalMarkup = materialMarkup.add(laborMarkup).setScale(2, RoundingMode.HALF_UP)
        val subtotalBeforeTax = materialSub.add(laborSub).add(totalMarkup).setScale(2, RoundingMode.HALF_UP)
        // Permits, inspection fees, dumpsters and landfill fees are not materials: no sales tax on them
        val nonTaxableLines = rawCalculatedLines.filter { TaxRules.isNonTaxable(it.item) }
        val nonTaxableMaterial = nonTaxableLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientMaterialTotal) }
        val nonTaxableTotal = nonTaxableLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLineTotal) }
            .setScale(2, RoundingMode.HALF_UP)
        val rawTaxableBase = if (settings.taxMaterialsOnly) {
            materialSub.add(materialMarkup).subtract(nonTaxableMaterial)
        } else {
            subtotalBeforeTax.subtract(nonTaxableTotal)
        }
        val taxableBase = rawTaxableBase.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val taxAmount = taxableBase
            .multiply(taxPct)
            .divide(HUNDRED, 2, RoundingMode.HALF_UP)
        val grandTotal = subtotalBeforeTax.add(taxAmount).setScale(2, RoundingMode.HALF_UP)

        // Penny-reconcile client-facing line totals so displayed client rows sum exactly to subtotalBeforeTax
        val calculatedLines = if (rawCalculatedLines.isNotEmpty()) {
            val rawClientSum = rawCalculatedLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLineTotal) }
                .setScale(2, RoundingMode.HALF_UP)
            val residual = subtotalBeforeTax.subtract(rawClientSum)
            if (residual.compareTo(BigDecimal.ZERO) != 0) {
                val targetIdx = rawCalculatedLines.indices.maxByOrNull { rawCalculatedLines[it].clientLineTotal } ?: 0
                rawCalculatedLines.mapIndexed { idx, line ->
                    if (idx == targetIdx) {
                        val adjusted = line.clientLineTotal.add(residual).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                        // Absorb the penny residual in materials; if that would go negative, take it from labor
                        val reconciledMaterial = adjusted.subtract(line.clientLaborTotal)
                        if (reconciledMaterial.signum() >= 0) {
                            line.copy(clientLineTotal = adjusted, clientMaterialTotal = reconciledMaterial)
                        } else {
                            line.copy(
                                clientLineTotal = adjusted,
                                clientLaborTotal = adjusted,
                                clientMaterialTotal = BigDecimal.ZERO.setScale(2)
                            )
                        }
                    } else {
                        line
                    }
                }
            } else {
                rawCalculatedLines
            }
        } else {
            rawCalculatedLines
        }

        val groups = calculatedLines
            .groupBy { it.item.category.ifBlank { "General" } }
            .map { (cat, linesInCat) ->
                val gMat = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.lineMaterialCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gLab = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.lineLaborCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gClient = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLineTotal) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gClientLabor = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLaborTotal) }
                    .setScale(2, RoundingMode.HALF_UP)
                CategoryGroupSummary(
                    category = cat,
                    itemCount = linesInCat.size,
                    totalLaborHours = linesInCat.sumOf { safeNonNegative(it.item.laborHours) },
                    materialSubtotal = gMat,
                    laborSubtotal = gLab,
                    groupTotal = gMat.add(gLab).setScale(2, RoundingMode.HALF_UP),
                    clientGroupTotal = gClient,
                    clientLaborTotal = gClientLabor
                )
            }

        val visibleLines = calculatedLines.filter { !it.item.hiddenInClientProposal }
        val hiddenLines = calculatedLines.filter { it.item.hiddenInClientProposal }
        val hiddenRollups = hiddenLines
            .groupBy { it.item.category.ifBlank { "General" } }
            .map { (cat, linesInCat) ->
                val gMat = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.lineMaterialCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gLab = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.lineLaborCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gClient = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLineTotal) }
                    .setScale(2, RoundingMode.HALF_UP)
                val gClientLabor = linesInCat.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLaborTotal) }
                    .setScale(2, RoundingMode.HALF_UP)
                ClientProposalRow.GroupedRollupRow(
                    CategoryGroupSummary(
                        category = cat,
                        itemCount = linesInCat.size,
                        totalLaborHours = linesInCat.sumOf { safeNonNegative(it.item.laborHours) },
                        materialSubtotal = gMat,
                        laborSubtotal = gLab,
                        groupTotal = gMat.add(gLab).setScale(2, RoundingMode.HALF_UP),
                        clientGroupTotal = gClient,
                        clientLaborTotal = gClientLabor
                    )
                )
            }
        val clientRows: List<ClientProposalRow> =
            visibleLines.map { ClientProposalRow.ItemizedRow(it) } + hiddenRollups

        val verifications = items.filter { it.needsVerification }

        return EstimateCalculation(
            lines = calculatedLines,
            categoryGroups = groups,
            clientProposalRows = clientRows,
            hiddenLineCount = hiddenLines.size,
            visibleLineCount = visibleLines.size,
            verificationItems = verifications,
            totalLaborHours = totalHours,
            effectiveHourlyRate = hourlyRate,
            materialSubtotal = materialSub,
            laborSubtotal = laborSub,
            materialMarkupAmount = materialMarkup,
            laborMarkupAmount = laborMarkup,
            totalMarkup = totalMarkup,
            subtotalBeforeTax = subtotalBeforeTax,
            taxAmount = taxAmount,
            grandTotal = grandTotal,
            unpricedCount = unpriced,
            clientLaborTotal = calculatedLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.clientLaborTotal) }
                .setScale(2, RoundingMode.HALF_UP),
            nonTaxableTotal = nonTaxableTotal
        )
    }

    /** NaN/Infinity-safe clamp: Double.NaN.coerceAtLeast(0.0) stays NaN, which would poison hour totals. */
    private fun safeNonNegative(value: Double): Double =
        if (value.isNaN() || value.isInfinite() || value < 0.0) 0.0 else value

    private fun bd(value: Double): BigDecimal =
        if (value.isNaN() || value.isInfinite()) BigDecimal.ZERO else BigDecimal.valueOf(value)

    fun formatCurrency(amount: BigDecimal): String {
        val formatter = NumberFormat.getCurrencyInstance(Locale.US)
        return formatter.format(amount)
    }

    fun formatCurrency(amount: Double): String = formatCurrency(bd(amount))

    fun formatDecimal(value: Double, maxDecimals: Int = 2): String {
        val bdVal = bd(value).setScale(maxDecimals, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (bdVal.compareTo(BigDecimal.ZERO) == 0) "0" else bdVal.toPlainString()
    }
}
