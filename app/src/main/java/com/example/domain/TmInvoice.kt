package com.example.domain

import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Choices the contractor makes on the invoice screen. */
data class TmInvoiceOptions(
    val invoiceNumber: String,
    val issuedAtMs: Long = System.currentTimeMillis(),
    val periodStartMs: Long? = null,
    val periodEndMs: Long? = null,
    val laborRatePerHour: Double,
    val materialMarkupPct: Double,
    /** For hours clocked to Plumbing; null = the same rate as everything else. */
    val plumbingRatePerHour: Double? = null,
    /** Bill time in 15-minute steps (each person-day rounded up). */
    val roundToQuarterHour: Boolean = true,
    val addSalesTax: Boolean = false,
    val taxRatePct: Double = 0.0,
    val taxMaterialsOnly: Boolean = true,
    val paymentsReceived: Double = 0.0,
    val terms: String = "Due on receipt",
    val notes: String = ""
)

data class TmLaborLine(val dateLabel: String, val worker: String, val hours: Double, val rate: BigDecimal, val amount: BigDecimal)
data class TmMaterialLine(val dateLabel: String, val vendor: String, val description: String, val cost: BigDecimal, val amount: BigDecimal)

data class TmInvoice(
    val options: TmInvoiceOptions,
    val laborLines: List<TmLaborLine>,
    val materialLines: List<TmMaterialLine>,
    val laborHours: Double,
    val laborTotal: BigDecimal,
    val materialCost: BigDecimal,
    val materialTotal: BigDecimal,
    val subtotal: BigDecimal,
    val tax: BigDecimal,
    val total: BigDecimal,
    val paymentsReceived: BigDecimal,
    val balanceDue: BigDecimal
) {
    val isEmpty: Boolean get() = laborLines.isEmpty() && materialLines.isEmpty()

    /** Same invoice crediting at least [amountPaid], so re-sharing it doesn't ask again for payments already recorded. */
    fun withPaymentsAtLeast(amountPaid: Double): TmInvoice {
        val paid = BigDecimal.valueOf(amountPaid).setScale(2, RoundingMode.HALF_UP).max(paymentsReceived)
        return copy(paymentsReceived = paid, balanceDue = total.subtract(paid))
    }
}

/**
 * Builds a Time & Materials invoice from clocked hours and job receipts.
 * Labor: hours per person per day × billing rate. Materials: receipt totals + material markup.
 */
object TmInvoiceCalculator {

    private fun money(v: Double): BigDecimal =
        BigDecimal.valueOf(if (v.isFinite()) v else 0.0).setScale(2, RoundingMode.HALF_UP)

    private fun inPeriod(ms: Long, o: TmInvoiceOptions): Boolean =
        (o.periodStartMs == null || ms >= o.periodStartMs) && (o.periodEndMs == null || ms <= o.periodEndMs)

    fun roundUpToQuarter(hours: Double): Double = Math.ceil(hours * 4.0 - 1e-9) / 4.0

    fun build(
        labor: List<LaborEntryEntity>,
        receipts: List<JobReceiptEntity>,
        options: TmInvoiceOptions,
        nowMs: Long = System.currentTimeMillis()
    ): TmInvoice {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayLabel = SimpleDateFormat("MMM d", Locale.US)
        val rate = money(options.laborRatePerHour.coerceAtLeast(0.0))

        val plumbingRate = options.plumbingRatePerHour?.let { money(it.coerceAtLeast(0.0)) }?.takeIf { it.compareTo(rate) != 0 }

        // Labor: finished entries in the period, grouped by day + person, with plumbing on its own line
        val laborLines = labor
            .filter { !it.isRunning && inPeriod(it.startedAt, options) }
            .groupBy { dayKey.format(Date(it.startedAt)) to Pair(it.workerName.ifBlank { "Crew" }, plumbingRate != null && PlumbingRate.isPlumbingPunch(it.note)) }
            .toSortedMap(compareBy({ it.first }, { it.second.first }, { it.second.second }))
            .map { (key, entries) ->
                val raw = entries.sumOf { it.hours(nowMs) }
                val hours = if (options.roundToQuarterHour) roundUpToQuarter(raw) else Math.round(raw * 100.0) / 100.0
                val (worker, plumbing) = key.second
                val lineRate = if (plumbing) plumbingRate!! else rate
                TmLaborLine(
                    dateLabel = dayLabel.format(Date(entries.minOf { it.startedAt })),
                    worker = if (plumbing) "$worker, plumbing" else worker,
                    hours = hours,
                    rate = lineRate,
                    amount = lineRate.multiply(BigDecimal.valueOf(hours)).setScale(2, RoundingMode.HALF_UP)
                )
            }
            .filter { it.hours > 0.0 }

        // Materials: each receipt's total plus markup
        val markup = BigDecimal.ONE.add(BigDecimal.valueOf(options.materialMarkupPct.coerceAtLeast(0.0) / 100.0))
        val materialLines = receipts
            .filter { it.totalAmount > 0.0 && inPeriod(it.createdAt, options) }
            .sortedBy { it.createdAt }
            .map { r ->
                val cost = money(r.totalAmount)
                TmMaterialLine(
                    dateLabel = r.receiptDate.ifBlank { dayLabel.format(Date(r.createdAt)) },
                    vendor = r.vendorName.ifBlank { "Materials" },
                    description = ReceiptWords.withoutMeanings(r.itemsSummary).ifBlank { r.notes }.ifBlank { "${r.itemCount} item(s)" },
                    cost = cost,
                    amount = cost.multiply(markup).setScale(2, RoundingMode.HALF_UP)
                )
            }

        val laborTotal = laborLines.fold(BigDecimal.ZERO) { a, l -> a.add(l.amount) }.setScale(2, RoundingMode.HALF_UP)
        val materialCost = materialLines.fold(BigDecimal.ZERO) { a, m -> a.add(m.cost) }.setScale(2, RoundingMode.HALF_UP)
        val materialTotal = materialLines.fold(BigDecimal.ZERO) { a, m -> a.add(m.amount) }.setScale(2, RoundingMode.HALF_UP)
        val subtotal = laborTotal.add(materialTotal)
        val taxBase = if (options.taxMaterialsOnly) materialTotal else subtotal
        val tax = if (options.addSalesTax && options.taxRatePct > 0.0) {
            taxBase.multiply(BigDecimal.valueOf(options.taxRatePct / 100.0)).setScale(2, RoundingMode.HALF_UP)
        } else BigDecimal.ZERO.setScale(2)
        val total = subtotal.add(tax)
        val paid = money(options.paymentsReceived.coerceAtLeast(0.0))
        return TmInvoice(
            options = options,
            laborLines = laborLines,
            materialLines = materialLines,
            laborHours = laborLines.sumOf { it.hours },
            laborTotal = laborTotal,
            materialCost = materialCost,
            materialTotal = materialTotal,
            subtotal = subtotal,
            tax = tax,
            total = total,
            paymentsReceived = paid,
            balanceDue = total.subtract(paid)
        )
    }

    fun defaultInvoiceNumber(estimateId: Long, nowMs: Long = System.currentTimeMillis()): String =
        "INV-" + SimpleDateFormat("yyMMdd", Locale.US).format(Date(nowMs)) + "-" + (estimateId % 1000).toString().padStart(3, '0')
}
