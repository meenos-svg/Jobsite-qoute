package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.data.InvoiceEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class PnlStatusFilter(val label: String) {
    ALL("All Estimates"),
    APPROVED_WON("Approved / Won"),
    PENDING("Pending Quotes")
}

enum class PnlTimeframeFilter(val label: String) {
    THIS_MONTH("This Month"),
    LAST_90_DAYS("Last 90 Days"),
    YEAR_TO_DATE("Year-to-Date"),
    ALL_TIME("All Time")
}

enum class PnlCostBasis(val label: String) {
    QUOTED("Quoted"),
    ACTUALS("Actuals")
}

enum class PnlChartMode(val label: String) {
    MONTHLY("Monthly"),
    BY_JOB("By Job")
}

enum class OverheadChartViewMode(val label: String) {
    BREAK_EVEN("Break-Even"),
    MONTHLY_TREND("Monthly Trend")
}

data class SavedMonthlyOverheadSnapshot(
    val yearMonthKey: String,
    val quotedProfit: BigDecimal,
    val monthlyOverhead: BigDecimal,
    val netAfterOverhead: BigDecimal,
    val jobCount: Int
)

data class MonthlyOverheadTrendPoint(
    val yearMonthKey: String,
    val monthLabel: String,
    val quotedProfit: BigDecimal,
    val monthlyOverhead: BigDecimal,
    val netAfterOverhead: BigDecimal,
    val jobCount: Int,
    val isFromSavedSnapshot: Boolean
) {
    val coveragePct: Double
        get() {
            if (monthlyOverhead.compareTo(BigDecimal.ZERO) <= 0) {
                return if (quotedProfit > BigDecimal.ZERO) 100.0 else 0.0
            }
            val raw = (quotedProfit.toDouble() / monthlyOverhead.toDouble()) * 100.0
            return BigDecimal.valueOf(raw.coerceAtLeast(0.0))
                .setScale(1, RoundingMode.HALF_UP)
                .toDouble()
        }

    val isBreakEvenReached: Boolean
        get() = monthlyOverhead.compareTo(BigDecimal.ZERO) > 0 && quotedProfit >= monthlyOverhead
}

data class OverheadBreakEvenProgress(
    val monthlyOverhead: BigDecimal,
    val currentNetProfit: BigDecimal,
    val progressFraction: Float,
    val coveragePct: Double,
    val remainingToBreakEven: BigDecimal,
    val surplusAboveOverhead: BigDecimal,
    val isConfigured: Boolean,
    val isBreakEvenReached: Boolean
)

data class JobPnlRow(
    val estimate: EstimateEntity,
    val status: EstimateStatus,
    val quotedRevenue: BigDecimal,
    val quotedWithTax: BigDecimal,
    val jobCost: BigDecimal,
    val netProfit: BigDecimal,
    val marginPct: Double,
    val itemCount: Int,
    val estimatedMaterialCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val estimatedLaborCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val actualReceiptSpend: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val receiptCount: Int = 0,
    val actualJobCost: BigDecimal = jobCost,
    val actualNetProfit: BigDecimal = netProfit,
    val actualMarginPct: Double = marginPct,
    val approvedChangeOrderCount: Int = 0,
    val approvedChangeOrderRevenue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val approvedChangeOrderCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    /** Time & Materials job: revenue = invoiced (pre-tax) + approved change orders, cost = receipts + clocked hours × crew cost. */
    val isTimeAndMaterials: Boolean = false,
    val invoiceCount: Int = 0,
    val invoicedTotal: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val collected: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val outstanding: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val clockedHours: Double = 0.0,
    val clockedLaborCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val quotedHours: Double = 0.0,
    /** The margin the contractor is after; a job under it is flagged. */
    val targetMarginPct: Double = 20.0
) {
    val isLowMargin: Boolean
        get() = quotedRevenue.compareTo(BigDecimal.ZERO) > 0 && marginPct < targetMarginPct

    val isCriticalMargin: Boolean
        get() = quotedRevenue.compareTo(BigDecimal.ZERO) > 0 && marginPct < 10.0

    val hasReceipts: Boolean
        get() = receiptCount > 0

    /** Positive = under material budget (saved money); Negative = over material budget. */
    val materialVariance: BigDecimal
        get() = estimatedMaterialCost.subtract(actualReceiptSpend).setScale(2, RoundingMode.HALF_UP)

    val isOverMaterialBudget: Boolean
        get() = hasReceipts && actualReceiptSpend > estimatedMaterialCost

    /** True when receipts or clocked hours push total job cost above the quoted cost baseline. */
    val isOverBudget: Boolean
        get() = actualJobCost > jobCost

    /** Something real is logged, so the Actuals numbers are more than the quote. */
    val hasActuals: Boolean
        get() = hasReceipts || clockedLaborCost.signum() > 0

    /** Positive = under total budget; Negative = over total budget. */
    val budgetVariance: BigDecimal
        get() = jobCost.subtract(actualJobCost).setScale(2, RoundingMode.HALF_UP)

    fun costFor(basis: PnlCostBasis): BigDecimal =
        if (basis == PnlCostBasis.ACTUALS) actualJobCost else jobCost

    fun netProfitFor(basis: PnlCostBasis): BigDecimal =
        if (basis == PnlCostBasis.ACTUALS) actualNetProfit else netProfit

    fun marginPctFor(basis: PnlCostBasis): Double =
        if (basis == PnlCostBasis.ACTUALS) actualMarginPct else marginPct

    fun isLowMarginFor(basis: PnlCostBasis): Boolean =
        quotedRevenue.compareTo(BigDecimal.ZERO) > 0 && marginPctFor(basis) < targetMarginPct

    fun isCriticalMarginFor(basis: PnlCostBasis): Boolean =
        quotedRevenue.compareTo(BigDecimal.ZERO) > 0 && marginPctFor(basis) < 10.0
}

data class MonthlyPnlPoint(
    val yearMonthKey: String,
    val monthLabel: String,
    val revenue: BigDecimal,
    val cost: BigDecimal,
    val netProfit: BigDecimal,
    val jobCount: Int,
    val quotedCost: BigDecimal = cost,
    val quotedNetProfit: BigDecimal = netProfit,
    val actualCost: BigDecimal = cost,
    val actualNetProfit: BigDecimal = netProfit,
    val overBudgetJobCount: Int = 0
)

data class PnlDashboardSummary(
    val costBasis: PnlCostBasis = PnlCostBasis.QUOTED,
    val totalRevenue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalCosts: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val netProfit: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val profitMarginPct: Double = 0.0,
    val jobRows: List<JobPnlRow> = emptyList(),
    val monthlySeries: List<MonthlyPnlPoint> = emptyList(),
    val allTimeMonthlySeries: List<MonthlyPnlPoint> = monthlySeries,
    val lowMarginCount: Int = 0,
    val totalEstimatedMaterialCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalReceiptSpend: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalReceiptsCount: Int = 0,
    val totalActualCosts: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val actualNetProfit: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val actualProfitMarginPct: Double = 0.0,
    val totalApprovedChangeOrderCount: Int = 0,
    val totalApprovedChangeOrderRevenue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val timeAndMaterialsJobCount: Int = 0,
    val totalInvoiced: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalCollected: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalOutstanding: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    /** True when a job has man-hours but no worker's cost is saved: quoted labor counts at the charge rate and clocked hours not at all. */
    val missingCrewCost: Boolean = false,
    val targetMarginPct: Double = 20.0
) {
    val hasActualReceipts: Boolean
        get() = totalReceiptsCount > 0

    val displayTotalCosts: BigDecimal
        get() = if (costBasis == PnlCostBasis.ACTUALS) totalActualCosts else totalCosts

    val displayNetProfit: BigDecimal
        get() = if (costBasis == PnlCostBasis.ACTUALS) actualNetProfit else netProfit

    /** Net profit of the jobs won (or, for open quotes, written) this month, whatever timeframe is picked: what one month of overhead is held against. */
    fun currentMonthNetProfit(nowMs: Long = System.currentTimeMillis()): BigDecimal =
        allTimeMonthlySeries.firstOrNull { it.yearMonthKey == ProfitLossCalculator.currentYearMonthKey(nowMs) }
            ?.let { if (costBasis == PnlCostBasis.ACTUALS) it.actualNetProfit else it.quotedNetProfit }
            ?: BigDecimal.ZERO.setScale(2)

    val displayProfitMarginPct: Double
        get() = if (costBasis == PnlCostBasis.ACTUALS) actualProfitMarginPct else profitMarginPct

    val overBudgetJobCount: Int
        get() = jobRows.count { it.isOverBudget }

    val displayLowMarginCount: Int
        get() = jobRows.count { it.isLowMarginFor(costBasis) }
}

/**
 * Deterministic Profit & Loss (P&L) aggregation engine backed by all saved Room estimates
 * and linked internal job receipts.
 *
 * Quoted Revenue uses pre-tax customer-facing quoted totals (`subtotalBeforeTax`) so pass-through
 * sales tax does not artificially inflate net profit or profit margin.
 * Estimated Job Costs = direct material subtotal + man-hours × what a worker costs ([JobActuals.quotedLabor]).
 * Actual Job Costs come from receipts and clocked hours × crew cost, held against that budget ([JobActuals]),
 * enabling live Quoted vs. Actuals switching across KPIs, charts, and job breakdowns.
 */
object ProfitLossCalculator {

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun calculate(
        estimates: List<EstimateEntity>,
        allLineItems: List<EstimateLineItemEntity>,
        settings: GlobalSettings,
        statusFilter: PnlStatusFilter,
        timeframeFilter: PnlTimeframeFilter,
        allReceipts: List<JobReceiptEntity> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        allChangeOrders: List<ChangeOrderEntity> = emptyList(),
        costBasis: PnlCostBasis = PnlCostBasis.QUOTED,
        allInvoices: List<InvoiceEntity> = emptyList(),
        allLaborEntries: List<LaborEntryEntity> = emptyList(),
        crewCostPerHour: Double = 0.0,
        targetMarginPct: Double = 20.0
    ): PnlDashboardSummary {
        val linesByEstimate = allLineItems.groupBy { it.estimateId }
        val invoicesByEstimate = allInvoices.groupBy { it.estimateId }
        val laborByEstimate = allLaborEntries.groupBy { it.estimateId }
        val receiptsByEstimate = allReceipts.groupBy { it.estimateId }
        val changeOrdersByEstimate = allChangeOrders.groupBy { it.estimateId }
        val cutoffMs = computeTimeframeStartMs(timeframeFilter, nowMs)

        val statusMatchingEstimates = estimates.filter { est ->
            val st = est.estimateStatus()
            when (statusFilter) {
                PnlStatusFilter.ALL -> true
                PnlStatusFilter.APPROVED_WON -> st.isApprovedOrWon
                PnlStatusFilter.PENDING -> st.isOpenQuote
            }
        }

        val allStatusRows = statusMatchingEstimates.map { est ->
            val items = linesByEstimate[est.id].orEmpty()
            val jobReceipts = receiptsByEstimate[est.id].orEmpty()
            val jobCos = changeOrdersByEstimate[est.id].orEmpty()
            val calc = EstimateCalculator.calculate(items, est.ratesFor(settings))
            val coSummary = ChangeOrderCalculator.summarizeJob(calc, jobCos, est.ratesFor(settings))

            val coApprovedRevenue = coSummary.approvedPreTaxDelta.setScale(2, RoundingMode.HALF_UP)
            val coApprovedMat = coSummary.approvedMaterialCostDelta.setScale(2, RoundingMode.HALF_UP)
            val coApprovedLab = coSummary.approvedLaborCostDelta.setScale(2, RoundingMode.HALF_UP)
            val coApprovedCost = coApprovedMat.add(JobActuals.quotedLabor(coApprovedLab, coSummary.approvedLaborHoursDelta, crewCostPerHour)).setScale(2, RoundingMode.HALF_UP)

            val revenue = calc.subtotalBeforeTax.add(coApprovedRevenue).setScale(2, RoundingMode.HALF_UP)
            val estMat = calc.materialSubtotal.add(coApprovedMat).setScale(2, RoundingMode.HALF_UP)
            val quotedHours = calc.totalLaborHours + coSummary.approvedLaborHoursDelta
            val estLab = JobActuals.quotedLabor(calc.laborSubtotal.add(coApprovedLab), quotedHours, crewCostPerHour)
            val cost = estMat.add(estLab).setScale(2, RoundingMode.HALF_UP)
            val profit = revenue.subtract(cost).setScale(2, RoundingMode.HALF_UP)
            val margin = computeMarginPct(profit, revenue)

            val receiptSpend = jobReceipts
                .fold(BigDecimal.ZERO) { acc, r -> acc.add(BigDecimal.valueOf(r.totalAmount.coerceAtLeast(0.0))) }
                .setScale(2, RoundingMode.HALF_UP)
            val hours = JobActuals.clockedHours(laborByEstimate[est.id].orEmpty(), nowMs)
            val clockedCost = JobActuals.crewCost(hours, crewCostPerHour)
            val actualMat = JobActuals.cost(est, estMat, receiptSpend, anyLogged = jobReceipts.isNotEmpty())
            val actualLab = JobActuals.cost(est, estLab, clockedCost, anyLogged = clockedCost.signum() > 0)
            val actualCost = actualMat.add(actualLab).setScale(2, RoundingMode.HALF_UP)
            val actualProfit = revenue.subtract(actualCost).setScale(2, RoundingMode.HALF_UP)
            val actualMargin = computeMarginPct(actualProfit, revenue)
            val approvedCoItemsCount = coSummary.approvedChangeOrders.sumOf { it.itemCount }

            if (est.isTimeAndMaterials) {
                return@map timeAndMaterialsRow(
                    est = est,
                    invoices = invoicesByEstimate[est.id].orEmpty(),
                    labor = laborByEstimate[est.id].orEmpty(),
                    receiptSpend = receiptSpend,
                    receiptCount = jobReceipts.size,
                    crewCostPerHour = crewCostPerHour,
                    approvedChangeOrderCount = coSummary.approvedCount,
                    approvedChangeOrderRevenue = coApprovedRevenue,
                    nowMs = nowMs
                ).copy(targetMarginPct = targetMarginPct)
            }

            JobPnlRow(
                estimate = est,
                status = est.estimateStatus(),
                quotedRevenue = revenue,
                quotedWithTax = coSummary.revisedContractTotal.setScale(2, RoundingMode.HALF_UP),
                jobCost = cost,
                netProfit = profit,
                marginPct = margin,
                itemCount = items.size + approvedCoItemsCount,
                estimatedMaterialCost = estMat,
                estimatedLaborCost = estLab,
                actualReceiptSpend = receiptSpend,
                receiptCount = jobReceipts.size,
                actualJobCost = actualCost,
                actualNetProfit = actualProfit,
                actualMarginPct = actualMargin,
                approvedChangeOrderCount = coSummary.approvedCount,
                approvedChangeOrderRevenue = coApprovedRevenue,
                approvedChangeOrderCost = coApprovedCost,
                clockedHours = hours,
                clockedLaborCost = clockedCost,
                quotedHours = quotedHours,
                targetMarginPct = targetMarginPct
            )
        }.sortedByDescending { it.estimate.updatedAt }

        val jobRows = if (cutoffMs == null) {
            allStatusRows
        } else {
            allStatusRows.filter { it.estimate.pnlDateMs >= cutoffMs }
        }

        val totalRevenue = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.quotedRevenue) }
            .setScale(2, RoundingMode.HALF_UP)
        val totalCosts = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.jobCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val netProfit = totalRevenue.subtract(totalCosts).setScale(2, RoundingMode.HALF_UP)
        val overallMargin = computeMarginPct(netProfit, totalRevenue)

        val totalEstMat = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.estimatedMaterialCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val totalReceiptSpend = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.actualReceiptSpend) }
            .setScale(2, RoundingMode.HALF_UP)
        val totalReceiptsCount = jobRows.sumOf { it.receiptCount }
        val totalActualCosts = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.actualJobCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val actualNetProfit = totalRevenue.subtract(totalActualCosts).setScale(2, RoundingMode.HALF_UP)
        val actualOverallMargin = computeMarginPct(actualNetProfit, totalRevenue)

        val monthlySeries = aggregateMonthlySeries(jobRows, costBasis)
        val allTimeMonthlySeries = if (cutoffMs == null) {
            monthlySeries
        } else {
            aggregateMonthlySeries(allStatusRows, costBasis)
        }

        val totalApprovedCoCount = jobRows.sumOf { it.approvedChangeOrderCount }
        val totalApprovedCoRev = jobRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.approvedChangeOrderRevenue) }
            .setScale(2, RoundingMode.HALF_UP)

        val tmRows = jobRows.filter { it.isTimeAndMaterials }
        fun sumOf(rows: List<JobPnlRow>, pick: (JobPnlRow) -> BigDecimal) =
            rows.fold(BigDecimal.ZERO) { acc, r -> acc.add(pick(r)) }.setScale(2, RoundingMode.HALF_UP)

        return PnlDashboardSummary(
            timeAndMaterialsJobCount = tmRows.size,
            totalInvoiced = sumOf(tmRows) { it.invoicedTotal },
            totalCollected = sumOf(tmRows) { it.collected },
            totalOutstanding = sumOf(tmRows) { it.outstanding },
            missingCrewCost = !JobActuals.knowsCrewCost(crewCostPerHour) && jobRows.any { it.clockedHours > 0.0 || it.quotedHours > 0.0 },
            targetMarginPct = targetMarginPct,
            costBasis = costBasis,
            totalRevenue = totalRevenue,
            totalCosts = totalCosts,
            netProfit = netProfit,
            profitMarginPct = overallMargin,
            jobRows = jobRows,
            monthlySeries = monthlySeries,
            allTimeMonthlySeries = allTimeMonthlySeries,
            lowMarginCount = jobRows.count { it.isLowMargin },
            totalEstimatedMaterialCost = totalEstMat,
            totalReceiptSpend = totalReceiptSpend,
            totalReceiptsCount = totalReceiptsCount,
            totalActualCosts = totalActualCosts,
            actualNetProfit = actualNetProfit,
            actualProfitMarginPct = actualOverallMargin,
            totalApprovedChangeOrderCount = totalApprovedCoCount,
            totalApprovedChangeOrderRevenue = totalApprovedCoRev
        )
    }

    private fun timeAndMaterialsRow(
        est: EstimateEntity,
        invoices: List<InvoiceEntity>,
        labor: List<LaborEntryEntity>,
        receiptSpend: BigDecimal,
        receiptCount: Int,
        crewCostPerHour: Double,
        approvedChangeOrderCount: Int,
        approvedChangeOrderRevenue: BigDecimal,
        nowMs: Long
    ): JobPnlRow {
        fun money(v: Double) = BigDecimal.valueOf(if (v.isFinite()) v.coerceAtLeast(0.0) else 0.0)
        val revenue = invoices.fold(BigDecimal.ZERO) { a, i -> a.add(money(i.subtotal)) }
            .add(approvedChangeOrderRevenue).setScale(2, RoundingMode.HALF_UP)
        val invoiced = invoices.fold(BigDecimal.ZERO) { a, i -> a.add(money(i.total)) }.setScale(2, RoundingMode.HALF_UP)
        val collected = invoices.fold(BigDecimal.ZERO) { a, i -> a.add(money(minOf(i.amountPaid, i.total))) }.setScale(2, RoundingMode.HALF_UP)
        val hours = JobActuals.clockedHours(labor, nowMs)
        val laborCost = JobActuals.crewCost(hours, crewCostPerHour)
        val cost = receiptSpend.add(laborCost).setScale(2, RoundingMode.HALF_UP)
        val profit = revenue.subtract(cost).setScale(2, RoundingMode.HALF_UP)
        val margin = computeMarginPct(profit, revenue)
        return JobPnlRow(
            estimate = est,
            status = est.estimateStatus(),
            quotedRevenue = revenue,
            quotedWithTax = invoiced,
            // A T&M job has no quote to compare against: quoted and actual views show the same numbers
            jobCost = cost,
            netProfit = profit,
            marginPct = margin,
            itemCount = invoices.size,
            estimatedMaterialCost = receiptSpend,
            estimatedLaborCost = laborCost,
            actualReceiptSpend = receiptSpend,
            receiptCount = receiptCount,
            actualJobCost = cost,
            actualNetProfit = profit,
            actualMarginPct = margin,
            approvedChangeOrderCount = approvedChangeOrderCount,
            approvedChangeOrderRevenue = approvedChangeOrderRevenue,
            isTimeAndMaterials = true,
            invoiceCount = invoices.size,
            invoicedTotal = invoiced,
            collected = collected,
            outstanding = invoiced.subtract(collected).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
            clockedHours = hours,
            clockedLaborCost = laborCost
        )
    }

    private fun aggregateMonthlySeries(
        rows: List<JobPnlRow>,
        costBasis: PnlCostBasis
    ): List<MonthlyPnlPoint> {
        val keyFmt = SimpleDateFormat("yyyy-MM", Locale.US)
        val labelFmt = SimpleDateFormat("MMM yy", Locale.US)
        return rows
            .groupBy { row -> keyFmt.format(Date(row.estimate.pnlDateMs)) }
            .toSortedMap()
            .map { (ymKey, rowsInMonth) ->
                val mRev = rowsInMonth.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.quotedRevenue) }
                    .setScale(2, RoundingMode.HALF_UP)
                val mQuotedCost = rowsInMonth.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.jobCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val mQuotedProfit = mRev.subtract(mQuotedCost).setScale(2, RoundingMode.HALF_UP)
                val mActualCost = rowsInMonth.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.actualJobCost) }
                    .setScale(2, RoundingMode.HALF_UP)
                val mActualProfit = mRev.subtract(mActualCost).setScale(2, RoundingMode.HALF_UP)
                val effectiveCost = if (costBasis == PnlCostBasis.ACTUALS) mActualCost else mQuotedCost
                val effectiveProfit = if (costBasis == PnlCostBasis.ACTUALS) mActualProfit else mQuotedProfit
                val sampleDate = Date(rowsInMonth.first().estimate.pnlDateMs)
                MonthlyPnlPoint(
                    yearMonthKey = ymKey,
                    monthLabel = labelFmt.format(sampleDate),
                    revenue = mRev,
                    cost = effectiveCost,
                    netProfit = effectiveProfit,
                    jobCount = rowsInMonth.size,
                    quotedCost = mQuotedCost,
                    quotedNetProfit = mQuotedProfit,
                    actualCost = mActualCost,
                    actualNetProfit = mActualProfit,
                    overBudgetJobCount = rowsInMonth.count { it.isOverBudget }
                )
            }
    }

    fun currentYearMonthKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date(nowMs))

    fun formatYearMonthLabel(yearMonthKey: String): String {
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM", Locale.US).parse(yearMonthKey)
        }.getOrNull()
        return if (parsed != null) {
            SimpleDateFormat("MMM yy", Locale.US).format(parsed)
        } else {
            yearMonthKey
        }
    }

    /**
     * Builds the multi-month Overhead vs. Profit trend series by combining saved job dates
     * (`monthlySeries`) with Admin-only monthly snapshots saved in Firestore (`savedSnapshots`).
     * For months with a saved snapshot, that month's recorded overhead is preserved; otherwise
     * the current Monthly Overhead figure is applied as the baseline.
     */
    fun buildMonthlyOverheadTrend(
        monthlySeries: List<MonthlyPnlPoint>,
        currentMonthlyOverhead: Double,
        savedSnapshots: Map<String, SavedMonthlyOverheadSnapshot> = emptyMap(),
        costBasis: PnlCostBasis = PnlCostBasis.QUOTED,
        maxMonths: Int = 6
    ): List<MonthlyOverheadTrendPoint> {
        val liveByMonth = monthlySeries.associateBy { it.yearMonthKey }
        val fallbackOverhead = BigDecimal.valueOf(currentMonthlyOverhead.coerceAtLeast(0.0))
            .setScale(2, RoundingMode.HALF_UP)

        val allKeys = (liveByMonth.keys + savedSnapshots.keys)
            .sorted()
            .takeLast(maxMonths.coerceAtLeast(1))

        return allKeys.map { ymKey ->
            val live = liveByMonth[ymKey]
            val snap = savedSnapshots[ymKey]
            val profit = when {
                live != null -> if (costBasis == PnlCostBasis.ACTUALS) {
                    live.actualNetProfit
                } else {
                    live.quotedNetProfit
                }
                snap != null -> snap.quotedProfit
                else -> BigDecimal.ZERO
            }.setScale(2, RoundingMode.HALF_UP)

            val overhead = when {
                snap != null && snap.monthlyOverhead > BigDecimal.ZERO -> snap.monthlyOverhead
                fallbackOverhead > BigDecimal.ZERO -> fallbackOverhead
                snap != null -> snap.monthlyOverhead
                else -> BigDecimal.ZERO
            }.setScale(2, RoundingMode.HALF_UP)

            val netAfter = profit.subtract(overhead).setScale(2, RoundingMode.HALF_UP)
            val label = live?.monthLabel ?: formatYearMonthLabel(ymKey)
            val jobs = live?.jobCount ?: snap?.jobCount ?: 0

            MonthlyOverheadTrendPoint(
                yearMonthKey = ymKey,
                monthLabel = label,
                quotedProfit = profit,
                monthlyOverhead = overhead,
                netAfterOverhead = netAfter,
                jobCount = jobs,
                isFromSavedSnapshot = snap != null
            )
        }
    }

    /**
     * Computes live break-even progress comparing current Net Profit against saved Monthly Overhead.
     */
    fun computeOverheadBreakEven(
        netProfit: BigDecimal,
        monthlyOverhead: Double
    ): OverheadBreakEvenProgress {
        val safeOverhead = BigDecimal.valueOf(monthlyOverhead.coerceAtLeast(0.0))
            .setScale(2, RoundingMode.HALF_UP)
        val safeProfit = netProfit.setScale(2, RoundingMode.HALF_UP)
        val zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

        if (safeOverhead.compareTo(BigDecimal.ZERO) <= 0) {
            return OverheadBreakEvenProgress(
                monthlyOverhead = zero,
                currentNetProfit = safeProfit,
                progressFraction = 0f,
                coveragePct = 0.0,
                remainingToBreakEven = zero,
                surplusAboveOverhead = safeProfit.max(zero),
                isConfigured = false,
                isBreakEvenReached = false
            )
        }

        val rawRatio = safeProfit.toDouble() / safeOverhead.toDouble()
        val coveragePct = BigDecimal.valueOf((rawRatio * 100.0).coerceAtLeast(0.0))
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()
        val progressFraction = rawRatio.toFloat().coerceIn(0f, 1f)
        val reached = safeProfit >= safeOverhead
        val remaining = if (reached) zero else safeOverhead.subtract(safeProfit).setScale(2, RoundingMode.HALF_UP)
        val surplus = if (reached) safeProfit.subtract(safeOverhead).setScale(2, RoundingMode.HALF_UP) else zero

        return OverheadBreakEvenProgress(
            monthlyOverhead = safeOverhead,
            currentNetProfit = safeProfit,
            progressFraction = progressFraction,
            coveragePct = coveragePct,
            remainingToBreakEven = remaining,
            surplusAboveOverhead = surplus,
            isConfigured = true,
            isBreakEvenReached = reached
        )
    }

    private fun computeMarginPct(profit: BigDecimal, revenue: BigDecimal): Double {
        if (revenue.compareTo(BigDecimal.ZERO) <= 0) return 0.0
        return profit
            .multiply(BigDecimal("100"))
            .divide(revenue, 2, RoundingMode.HALF_UP)
            .toDouble()
    }

    private fun computeTimeframeStartMs(filter: PnlTimeframeFilter, nowMs: Long): Long? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return when (filter) {
            PnlTimeframeFilter.ALL_TIME -> null
            PnlTimeframeFilter.LAST_90_DAYS -> nowMs - (90L * DAY_MS)
            PnlTimeframeFilter.THIS_MONTH -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            PnlTimeframeFilter.YEAR_TO_DATE -> {
                cal.set(Calendar.MONTH, Calendar.JANUARY)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
        }
    }
}
