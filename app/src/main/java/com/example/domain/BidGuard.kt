package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.InvoiceEntity
import com.example.data.LaborEntryEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The bid is the most a client can be billed, unless the office approves a change order. These catch extra work while it
 * can still be written up, and an invoice that asks for more than was agreed to. They warn and never block.
 */
object BidGuard {
    /** Ask about extra work once this many tenths of the quoted hours are used. */
    const val FIRST_ASK = 8

    /** A time and material job, including one started from the clock and not marked yet, bills whatever it takes. */
    fun hasBid(est: EstimateEntity): Boolean =
        !est.isTimeAndMaterials && !est.projectTitle.startsWith(EstimateEntity.TM_TITLE_PREFIX)

    /** Hours clocked onto a change order the office hasn't said yes to. */
    data class Unapproved(val coNumber: String, val hours: Double)

    data class HoursAlert(
        val estimateId: Long,
        val jobTitle: String,
        /** Hours on the bid and on approved change orders. Unapproved ones are kept apart. */
        val clocked: Double,
        val quoted: Double,
        /** True when the hours are close to the bid or past it, and nobody has said yet that it's all quoted work. */
        val askAboutExtra: Boolean,
        val unapproved: List<Unapproved>
    ) {
        val over: Double get() = clocked - quoted
        val tenthsUsed: Int get() = tenths(clocked, quoted)
    }

    private fun tenths(clocked: Double, quoted: Double): Int = Math.floor(clocked / quoted * 10.0 + 1e-9).toInt()

    /**
     * Won jobs that need a look. [quotedHours] counts approved change orders. [answered] is how many tenths of the hours
     * were used when somebody last said there's no extra work, so it asks again after each further tenth.
     */
    fun hoursAlerts(
        estimates: List<EstimateEntity>,
        labor: List<LaborEntryEntity>,
        changeOrders: List<ChangeOrderEntity>,
        quotedHours: Map<Long, Double>,
        answered: Map<Long, Int>,
        nowMs: Long
    ): List<HoursAlert> = estimates
        .filter { hasBid(it) && it.estimateStatus().isActiveJob && !it.isClosedOut && !it.isArchived }
        .mapNotNull { est ->
            val waiting = changeOrders.filter { it.estimateId == est.id && !it.isApproved }.map { it.coNumber.trim().uppercase() }.toSet()
            val (unapproved, onBid) = labor.filter { it.estimateId == est.id }.partition { ChangeOrderClock.coNumberOf(it.note) in waiting }
            val clocked = onBid.sumOf { it.hours(nowMs) }
            val quoted = quotedHours[est.id] ?: 0.0
            val used = if (quoted > 0.0) tenths(clocked, quoted) else 0
            val alert = HoursAlert(
                est.id, est.projectTitle.ifBlank { est.jobAddress.ifBlank { "Job" } }, clocked, quoted,
                askAboutExtra = used >= FIRST_ASK && used > (answered[est.id] ?: 0),
                unapproved = unapproved.groupBy { ChangeOrderClock.coNumberOf(it.note)!! }
                    .map { (co, list) -> Unapproved(co, list.sumOf { it.hours(nowMs) }) }
                    .filter { it.hours >= 0.01 }.sortedBy { it.coNumber }
            )
            alert.takeIf { it.askAboutExtra || it.unapproved.isNotEmpty() }
        }
        .sortedByDescending { if (it.quoted > 0.0) it.clocked / it.quoted else 0.0 }

    data class OverBid(
        val bid: BigDecimal,
        val approvedChangeOrders: BigDecimal,
        /** This invoice plus the earlier ones it doesn't already include. */
        val billed: BigDecimal,
        val pendingCount: Int,
        val pendingTotal: BigDecimal
    ) {
        val agreed: BigDecimal get() = bid.add(approvedChangeOrders)
        val over: BigDecimal get() = billed.subtract(agreed)
    }

    /** Null when the job has no bid, or when billing stays within the bid plus approved change orders. */
    fun overBid(est: EstimateEntity, invoice: TmInvoice, saved: List<InvoiceEntity>, agreed: JobChangeOrdersSummary): OverBid? {
        if (!hasBid(est) || agreed.originalBidTotal.signum() <= 0) return null
        val result = OverBid(
            agreed.originalBidTotal, agreed.approvedGrandTotalDelta, billedSoFar(est.id, invoice, saved),
            agreed.pendingCount, agreed.pendingGrandTotal
        )
        return result.takeIf { it.over.signum() > 0 }
    }

    /**
     * An "All time" invoice covers the whole job, so it stands in for everything billed before it. One for a shorter
     * period adds to the last "All time" invoice and whatever came after that.
     */
    private fun billedSoFar(estimateId: Long, invoice: TmInvoice, saved: List<InvoiceEntity>): BigDecimal {
        if (invoice.options.periodStartMs == null) return invoice.total
        val others = saved
            .filter { it.estimateId == estimateId && !it.invoiceNumber.trim().equals(invoice.options.invoiceNumber.trim(), ignoreCase = true) }
            .sortedBy { it.issuedAt }
        val lastWhole = others.indexOfLast { it.periodStartMs == null }.coerceAtLeast(0)
        return others.drop(lastWhole).fold(invoice.total) { sum, i -> sum.add(BigDecimal.valueOf(i.total)) }.setScale(2, RoundingMode.HALF_UP)
    }
}
