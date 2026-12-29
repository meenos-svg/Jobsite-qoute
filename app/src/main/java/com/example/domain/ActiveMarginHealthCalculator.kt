package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import java.math.BigDecimal
import java.math.RoundingMode

enum class MarginHealthBand(val label: String) {
    HEALTHY("Healthy"),
    WATCH("Watch"),
    AT_RISK("At Risk"),
    UNPRICED("Unpriced")
}

enum class ActiveMarginSort(val label: String) {
    LOWEST_FIRST("Lowest Margin"),
    HIGHEST_FIRST("Highest Margin"),
    HIGHEST_REVENUE("Largest Quote")
}

data class JobLabelSeed(
    val id: Long,
    val title: String,
    val clientName: String = ""
)

data class TargetMarginAdjustment(
    val targetMarginPct: Double,
    val requiredRevenue: BigDecimal,
    /** Positive = dollars to add to quote to reach target; Negative/Zero = dollar cushion above target. */
    val revenueDelta: BigDecimal
) {
    val needsPriceIncrease: Boolean
        get() = revenueDelta.compareTo(BigDecimal.ZERO) > 0

    val cushionAboveTarget: BigDecimal
        get() = if (revenueDelta.compareTo(BigDecimal.ZERO) < 0) {
            revenueDelta.abs().setScale(2, RoundingMode.HALF_UP)
        } else {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        }
}

data class MarginRemediationPlan(
    val targetMarginPct: Double,
    val currentMarginPct: Double,
    val currentRevenue: BigDecimal,
    val currentTotalCost: BigDecimal,
    val currentMaterialCost: BigDecimal,
    val currentLaborCost: BigDecimal,
    val currentLaborHours: Double,
    val impliedHourlyLaborRate: BigDecimal,
    /** Exact pre-tax price increase needed (matches revenueAdjustmentToHitTarget) keeping costs fixed. */
    val priceIncreaseNeeded: BigDecimal,
    /** Resulting pre-tax quote total after adding priceIncreaseNeeded. */
    val targetPreTaxQuoteTotal: BigDecimal,
    /** Exact total cost reduction needed to reach targetMarginPct without raising client price. */
    val costReductionNeeded: BigDecimal,
    /** Exact labor dollar reduction needed to reach targetMarginPct without raising client price. */
    val laborCostReductionNeeded: BigDecimal,
    /** Approximate labor hours to trim based on job labor line items / effective hourly rate. */
    val laborHoursReductionNeeded: Double,
    /** True if current labor cost alone covers the full cost reduction needed. */
    val canAchieveByLaborAlone: Boolean,
    /** Exact material dollar reduction needed to reach targetMarginPct without raising client price. */
    val materialCostReductionNeeded: BigDecimal,
    /** True if current material cost alone covers the full cost reduction needed. */
    val canAchieveByMaterialAlone: Boolean
) {
    val needsAction: Boolean
        get() = priceIncreaseNeeded.compareTo(BigDecimal.ZERO) > 0 ||
            costReductionNeeded.compareTo(BigDecimal.ZERO) > 0
}

data class ActiveEstimateMarginPoint(
    val estimateId: Long,
    val jobTitle: String,
    val shortLabel: String,
    val clientName: String,
    val status: EstimateStatus,
    val quotedRevenue: BigDecimal,
    val materialCost: BigDecimal,
    val laborCost: BigDecimal,
    val totalCost: BigDecimal,
    val projectedProfit: BigDecimal,
    val projectedMarginPct: Double,
    val varianceFromTargetPct: Double,
    val healthBand: MarginHealthBand,
    val itemCount: Int,
    val unpricedItemCount: Int,
    val requiredRevenueForTarget: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val revenueAdjustmentToHitTarget: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val hasActualReceipts: Boolean = false,
    val isOverBudget: Boolean = false,
    val overBudgetAmount: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val laborHours: Double = 0.0,
    val effectiveHourlyLaborRate: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
)

data class ActiveMarginHealthSummary(
    val costBasis: PnlCostBasis = PnlCostBasis.QUOTED,
    val targetMarginPct: Double = 25.0,
    val sortMode: ActiveMarginSort = ActiveMarginSort.LOWEST_FIRST,
    val activeJobCount: Int = 0,
    val pricedJobCount: Int = 0,
    val weightedAvgMarginPct: Double = 0.0,
    val simpleAvgMarginPct: Double = 0.0,
    val totalActiveRevenue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalActiveCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalProjectedProfit: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val healthyCount: Int = 0,
    val watchCount: Int = 0,
    val atRiskCount: Int = 0,
    val unpricedCount: Int = 0,
    val overBudgetCount: Int = 0,
    val points: List<ActiveEstimateMarginPoint> = emptyList(),
    val bestMarginJob: ActiveEstimateMarginPoint? = null,
    val lowestMarginJob: ActiveEstimateMarginPoint? = null,
    val overallHealthLabel: String = "No Active Jobs"
)

/**
 * Pure-Kotlin aggregation engine computing projected or actual profit margins and financial
 * health indicators across all active (non-archived) estimates.
 *
 * Uses pre-tax quoted revenue (`subtotalBeforeTax`) minus direct material and crew labor costs
 * (or logged receipt actuals + estimated labor when [PnlCostBasis.ACTUALS] is selected)
 * so pass-through sales tax does not distort margin percentages.
 */
object ActiveMarginHealthCalculator {

    val TARGET_PRESETS = listOf(15.0, 20.0, 25.0, 30.0, 35.0)
    private const val CRITICAL_MARGIN_FLOOR_PCT = 15.0

    fun classifyHealthBand(
        revenue: BigDecimal,
        marginPct: Double,
        targetMarginPct: Double
    ): MarginHealthBand {
        val safeTarget = targetMarginPct.coerceIn(5.0, 75.0)
        val watchFloor = CRITICAL_MARGIN_FLOOR_PCT.coerceAtMost(safeTarget)
        return when {
            revenue.compareTo(BigDecimal.ZERO) <= 0 -> MarginHealthBand.UNPRICED
            marginPct >= safeTarget -> MarginHealthBand.HEALTHY
            marginPct >= watchFloor -> MarginHealthBand.WATCH
            else -> MarginHealthBand.AT_RISK
        }
    }

    /**
     * Calculates the exact pre-tax revenue adjustment needed to hit [targetMarginPct]
     * given [totalCost] and current [revenue]:
     *   requiredRevenue = totalCost / (1 - targetMarginPct / 100)
     *   revenueDelta = requiredRevenue - revenue
     */
    fun computeTargetQuoteAdjustment(
        revenue: BigDecimal,
        totalCost: BigDecimal,
        targetMarginPct: Double
    ): TargetMarginAdjustment {
        val safeTarget = targetMarginPct.coerceIn(5.0, 75.0)
        val zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        if (totalCost.compareTo(BigDecimal.ZERO) <= 0 && revenue.compareTo(BigDecimal.ZERO) <= 0) {
            return TargetMarginAdjustment(
                targetMarginPct = safeTarget,
                requiredRevenue = zero,
                revenueDelta = zero
            )
        }
        val costRatio = BigDecimal.ONE.subtract(
            BigDecimal.valueOf(safeTarget).divide(BigDecimal("100"), 6, RoundingMode.HALF_UP)
        )
        val requiredRevenue = totalCost.divide(costRatio, 2, RoundingMode.HALF_UP)
        val delta = requiredRevenue.subtract(revenue).setScale(2, RoundingMode.HALF_UP)
        return TargetMarginAdjustment(
            targetMarginPct = safeTarget,
            requiredRevenue = requiredRevenue,
            revenueDelta = delta
        )
    }

    /**
     * Pure local calculation of actionable ways to bring [point] up to [targetMarginPct]:
     * 1. Raise pre-tax quote price by [MarginRemediationPlan.priceIncreaseNeeded] (matches card gap).
     * 2. Reduce labor cost by [MarginRemediationPlan.laborCostReductionNeeded] (and approx hours)
     *    without raising the client's quote price.
     * 3. Reduce material cost by [MarginRemediationPlan.materialCostReductionNeeded] without raising
     *    the client's quote price.
     */
    fun computeMarginRemediationPlan(
        point: ActiveEstimateMarginPoint,
        targetMarginPct: Double
    ): MarginRemediationPlan {
        val safeTarget = targetMarginPct.coerceIn(5.0, 75.0)
        val zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        val revenue = point.quotedRevenue.max(zero).setScale(2, RoundingMode.HALF_UP)
        val totalCost = point.totalCost.max(zero).setScale(2, RoundingMode.HALF_UP)
        val materialCost = point.materialCost.max(zero).setScale(2, RoundingMode.HALF_UP)
        val laborCost = point.laborCost.max(zero).setScale(2, RoundingMode.HALF_UP)
        val laborHours = point.laborHours.coerceAtLeast(0.0)

        val adjustment = computeTargetQuoteAdjustment(revenue, totalCost, safeTarget)
        val priceIncreaseNeeded = adjustment.revenueDelta.max(zero).setScale(2, RoundingMode.HALF_UP)
        val targetPreTaxQuoteTotal = adjustment.requiredRevenue.setScale(2, RoundingMode.HALF_UP)

        val costRatio = BigDecimal.ONE.subtract(
            BigDecimal.valueOf(safeTarget).divide(BigDecimal("100"), 6, RoundingMode.HALF_UP)
        )
        val maxAllowedCost = revenue.multiply(costRatio).setScale(2, RoundingMode.HALF_UP)
        val costReductionNeeded = if (revenue.compareTo(BigDecimal.ZERO) > 0) {
            totalCost.subtract(maxAllowedCost).max(zero).setScale(2, RoundingMode.HALF_UP)
        } else {
            zero
        }

        val impliedHourlyRate = when {
            laborHours > 0.0 && laborCost.compareTo(BigDecimal.ZERO) > 0 ->
                laborCost.divide(BigDecimal.valueOf(laborHours), 2, RoundingMode.HALF_UP)
            point.effectiveHourlyLaborRate.compareTo(BigDecimal.ZERO) > 0 ->
                point.effectiveHourlyLaborRate.setScale(2, RoundingMode.HALF_UP)
            else -> zero
        }

        val laborHoursReduction = if (
            impliedHourlyRate.compareTo(BigDecimal.ZERO) > 0 &&
            costReductionNeeded.compareTo(BigDecimal.ZERO) > 0
        ) {
            costReductionNeeded.divide(impliedHourlyRate, 1, RoundingMode.HALF_UP).toDouble()
        } else {
            0.0
        }

        return MarginRemediationPlan(
            targetMarginPct = safeTarget,
            currentMarginPct = point.projectedMarginPct,
            currentRevenue = revenue,
            currentTotalCost = totalCost,
            currentMaterialCost = materialCost,
            currentLaborCost = laborCost,
            currentLaborHours = roundOneDecimal(laborHours),
            impliedHourlyLaborRate = impliedHourlyRate,
            priceIncreaseNeeded = priceIncreaseNeeded,
            targetPreTaxQuoteTotal = targetPreTaxQuoteTotal,
            costReductionNeeded = costReductionNeeded,
            laborCostReductionNeeded = costReductionNeeded,
            laborHoursReductionNeeded = laborHoursReduction,
            canAchieveByLaborAlone = laborCost.compareTo(costReductionNeeded) >= 0,
            materialCostReductionNeeded = costReductionNeeded,
            canAchieveByMaterialAlone = materialCost.compareTo(costReductionNeeded) >= 0
        )
    }

    /**
     * Generates concise, distinct short X-axis labels (<= 12 chars) so jobs sharing identical
     * prefixes (e.g., "Backyard Deck - Smith" vs "Backyard Deck - Jones") never collide.
     */
    fun buildDistinctShortLabels(jobs: List<JobLabelSeed>): Map<Long, String> {
        if (jobs.isEmpty()) return emptyMap()
        val initialById = jobs.associate { seed ->
            seed.id to abbreviateLabel(seed.title.trim().ifBlank { "Job #${seed.id}" })
        }.toMutableMap()

        // Group colliding labels (case-insensitive)
        val groups = jobs.groupBy { (initialById[it.id] ?: "").lowercase() }
        val usedLower = initialById.values.map { it.lowercase() }.toMutableSet()

        groups.values.filter { it.size > 1 }.forEach { colliding ->
            val tokenized = colliding.associate { seed ->
                val clean = seed.title.trim().ifBlank { "Job #${seed.id}" }
                seed.id to clean.split(Regex("[\\s\\-–—:/()]+")).filter { it.isNotBlank() }
            }
            // Find length of common leading word prefix across the colliding group
            val minWords = tokenized.values.minOfOrNull { it.size } ?: 0
            var commonPrefixLen = 0
            while (commonPrefixLen < minWords) {
                val firstWord = tokenized.values.first()[commonPrefixLen]
                if (tokenized.values.all { it[commonPrefixLen].equals(firstWord, ignoreCase = true) }) {
                    commonPrefixLen++
                } else {
                    break
                }
            }

            // Remove old colliding placeholder from used set while assigning new distinct tags
            val groupNewLabels = mutableMapOf<Long, String>()
            val groupUsed = mutableSetOf<String>()

            colliding.forEach { seed ->
                val words = tokenized[seed.id].orEmpty()
                val distinctSuffixWords = if (commonPrefixLen in 1 until words.size) {
                    words.drop(commonPrefixLen)
                } else {
                    emptyList()
                }
                val clientTokens = seed.clientName.trim()
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                val clientTag = when {
                    clientTokens.size >= 2 -> clientTokens.last().take(6)
                    clientTokens.size == 1 -> clientTokens.first().take(6)
                    else -> ""
                }
                val prefixHint = words.firstOrNull()?.take(4).orEmpty()

                val candidates = buildList {
                    if (distinctSuffixWords.isNotEmpty()) {
                        val suffixCombined = distinctSuffixWords.joinToString(" ")
                        if (suffixCombined.length <= 11) {
                            add(suffixCombined)
                        } else {
                            add("${distinctSuffixWords.first().take(10)}…")
                        }
                        if (prefixHint.isNotBlank()) {
                            add("$prefixHint·${distinctSuffixWords.first().take(6)}")
                        }
                    }
                    if (clientTag.isNotBlank()) {
                        if (prefixHint.isNotBlank() && "$prefixHint·$clientTag".length <= 11) {
                            add("$prefixHint·$clientTag")
                        }
                        add(clientTag)
                    }
                    // Final guaranteed-unique fallback with job ID
                    val idSuffix = "#${seed.id}"
                    val baseRoom = (11 - idSuffix.length - 1).coerceAtLeast(3)
                    val baseWord = (distinctSuffixWords.firstOrNull() ?: words.firstOrNull() ?: "Job").take(baseRoom)
                    add("$baseWord $idSuffix")
                }

                val chosen = candidates.firstOrNull { cand ->
                    val low = cand.lowercase()
                    low !in groupUsed && (low !in usedLower || low == (initialById[seed.id] ?: "").lowercase())
                } ?: "Job #${seed.id}"

                groupNewLabels[seed.id] = chosen
                groupUsed.add(chosen.lowercase())
            }

            groupNewLabels.forEach { (id, label) ->
                initialById[id] = label
                usedLower.add(label.lowercase())
            }
        }

        return initialById
    }

    fun calculate(
        estimates: List<EstimateEntity>,
        allLineItems: List<EstimateLineItemEntity>,
        settings: GlobalSettings,
        targetMarginPct: Double = 25.0,
        sortMode: ActiveMarginSort = ActiveMarginSort.LOWEST_FIRST,
        allChangeOrders: List<ChangeOrderEntity> = emptyList(),
        allReceipts: List<JobReceiptEntity> = emptyList(),
        costBasis: PnlCostBasis = PnlCostBasis.QUOTED,
        allLaborEntries: List<LaborEntryEntity> = emptyList(),
        crewCostPerHour: Double = 0.0,
        nowMs: Long = System.currentTimeMillis()
    ): ActiveMarginHealthSummary {
        val safeTarget = targetMarginPct.coerceIn(5.0, 75.0)
        val watchFloor = CRITICAL_MARGIN_FLOOR_PCT.coerceAtMost(safeTarget)
        val linesByEstimate = allLineItems.groupBy { it.estimateId }
        val changeOrdersByEstimate = allChangeOrders.groupBy { it.estimateId }
        val receiptsByEstimate = allReceipts.groupBy { it.estimateId }
        val laborByEstimate = allLaborEntries.groupBy { it.estimateId }

        val activeEstimates = estimates.filter { !it.isArchived }
        if (activeEstimates.isEmpty()) {
            return ActiveMarginHealthSummary(
                costBasis = costBasis,
                targetMarginPct = safeTarget,
                sortMode = sortMode,
                overallHealthLabel = "No Active Jobs"
            )
        }

        val distinctLabels = buildDistinctShortLabels(
            activeEstimates.map { est ->
                JobLabelSeed(
                    id = est.id,
                    title = est.projectTitle.trim().ifBlank { "Estimate #${est.id}" },
                    clientName = est.clientName.trim()
                )
            }
        )

        val unsortedPoints = activeEstimates.map { est ->
            val items = linesByEstimate[est.id].orEmpty()
            val jobCos = changeOrdersByEstimate[est.id].orEmpty()
            val jobReceipts = receiptsByEstimate[est.id].orEmpty()
            val calc = EstimateCalculator.calculate(items, est.ratesFor(settings))
            val coSummary = ChangeOrderCalculator.summarizeJob(calc, jobCos, est.ratesFor(settings))

            val revenue = calc.subtotalBeforeTax.add(coSummary.approvedPreTaxDelta).setScale(2, RoundingMode.HALF_UP)
            val quotedMaterialCost = calc.materialSubtotal.add(coSummary.approvedMaterialCostDelta).setScale(2, RoundingMode.HALF_UP)
            val quotedLaborCost = JobActuals.quotedLabor(
                calc.laborSubtotal.add(coSummary.approvedLaborCostDelta),
                calc.totalLaborHours + coSummary.approvedLaborHoursDelta, crewCostPerHour
            )
            val receiptSpend = jobReceipts
                .fold(BigDecimal.ZERO) { acc, r -> acc.add(BigDecimal.valueOf(r.totalAmount.coerceAtLeast(0.0))) }
                .setScale(2, RoundingMode.HALF_UP)

            val hasReceipts = jobReceipts.isNotEmpty()
            val isOverBudget = hasReceipts && receiptSpend > quotedMaterialCost
            val overBudgetAmount = if (isOverBudget) {
                receiptSpend.subtract(quotedMaterialCost).setScale(2, RoundingMode.HALF_UP)
            } else {
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
            }

            // Same rule as the P&L, so the two screens agree
            val actuals = costBasis == PnlCostBasis.ACTUALS
            val clockedCost = JobActuals.crewCost(
                JobActuals.clockedHours(laborByEstimate[est.id].orEmpty(), nowMs), crewCostPerHour
            )
            val effectiveMaterialCost = JobActuals.cost(est, quotedMaterialCost, receiptSpend, anyLogged = actuals && hasReceipts)
            val laborCost = JobActuals.cost(est, quotedLaborCost, clockedCost, anyLogged = actuals && clockedCost.signum() > 0)
            val totalCost = effectiveMaterialCost.add(laborCost).setScale(2, RoundingMode.HALF_UP)
            val profit = revenue.subtract(totalCost).setScale(2, RoundingMode.HALF_UP)
            val marginPct = computeMarginPct(profit, revenue)
            val approvedCoItemsCount = coSummary.approvedChangeOrders.sumOf { it.itemCount }

            val band = classifyHealthBand(revenue, marginPct, safeTarget)
            val adjustment = computeTargetQuoteAdjustment(revenue, totalCost, safeTarget)

            val totalLaborHours = BigDecimal
                .valueOf((calc.totalLaborHours + coSummary.approvedLaborHoursDelta).coerceAtLeast(0.0))
                .setScale(2, RoundingMode.HALF_UP)
                .toDouble()

            val displayTitle = est.projectTitle.trim().ifBlank { "Estimate #${est.id}" }
            ActiveEstimateMarginPoint(
                estimateId = est.id,
                jobTitle = displayTitle,
                shortLabel = distinctLabels[est.id] ?: abbreviateLabel(displayTitle),
                clientName = est.clientName.trim(),
                status = est.estimateStatus(),
                quotedRevenue = revenue,
                materialCost = effectiveMaterialCost,
                laborCost = laborCost,
                totalCost = totalCost,
                projectedProfit = profit,
                projectedMarginPct = marginPct,
                varianceFromTargetPct = roundOneDecimal(marginPct - safeTarget),
                healthBand = band,
                itemCount = items.size + approvedCoItemsCount,
                unpricedItemCount = calc.unpricedCount,
                requiredRevenueForTarget = adjustment.requiredRevenue,
                revenueAdjustmentToHitTarget = adjustment.revenueDelta,
                hasActualReceipts = hasReceipts,
                isOverBudget = isOverBudget,
                overBudgetAmount = overBudgetAmount,
                laborHours = totalLaborHours,
                effectiveHourlyLaborRate = JobActuals.quotedLabor(calc.effectiveHourlyRate, 1.0, crewCostPerHour)
            )
        }

        val sortedPoints = when (sortMode) {
            ActiveMarginSort.LOWEST_FIRST -> unsortedPoints.sortedWith(
                compareBy<ActiveEstimateMarginPoint> { it.healthBand == MarginHealthBand.UNPRICED }
                    .thenBy { it.projectedMarginPct }
                    .thenByDescending { it.quotedRevenue }
            )
            ActiveMarginSort.HIGHEST_FIRST -> unsortedPoints.sortedWith(
                compareBy<ActiveEstimateMarginPoint> { it.healthBand == MarginHealthBand.UNPRICED }
                    .thenByDescending { it.projectedMarginPct }
                    .thenByDescending { it.quotedRevenue }
            )
            ActiveMarginSort.HIGHEST_REVENUE -> unsortedPoints.sortedWith(
                compareByDescending<ActiveEstimateMarginPoint> { it.quotedRevenue }
                    .thenByDescending { it.projectedMarginPct }
            )
        }

        val pricedPoints = unsortedPoints.filter { it.healthBand != MarginHealthBand.UNPRICED }
        val totalRevenue = unsortedPoints.fold(BigDecimal.ZERO) { acc, pt -> acc.add(pt.quotedRevenue) }
            .setScale(2, RoundingMode.HALF_UP)
        val totalCost = unsortedPoints.fold(BigDecimal.ZERO) { acc, pt -> acc.add(pt.totalCost) }
            .setScale(2, RoundingMode.HALF_UP)
        val totalProfit = totalRevenue.subtract(totalCost).setScale(2, RoundingMode.HALF_UP)

        val weightedAvg = computeMarginPct(totalProfit, totalRevenue)
        val simpleAvg = if (pricedPoints.isEmpty()) {
            0.0
        } else {
            roundOneDecimal(pricedPoints.sumOf { it.projectedMarginPct } / pricedPoints.size.toDouble())
        }

        val healthyCount = unsortedPoints.count { it.healthBand == MarginHealthBand.HEALTHY }
        val watchCount = unsortedPoints.count { it.healthBand == MarginHealthBand.WATCH }
        val atRiskCount = unsortedPoints.count { it.healthBand == MarginHealthBand.AT_RISK }
        val unpricedCount = unsortedPoints.count { it.healthBand == MarginHealthBand.UNPRICED }
        val overBudgetCount = unsortedPoints.count { it.isOverBudget }

        val overallHealthLabel = when {
            pricedPoints.isEmpty() -> "Needs Pricing"
            weightedAvg >= safeTarget && atRiskCount == 0 -> "Strong Health"
            weightedAvg >= watchFloor -> "Moderate Health"
            else -> "Thin Margins"
        }

        return ActiveMarginHealthSummary(
            costBasis = costBasis,
            targetMarginPct = safeTarget,
            sortMode = sortMode,
            activeJobCount = unsortedPoints.size,
            pricedJobCount = pricedPoints.size,
            weightedAvgMarginPct = weightedAvg,
            simpleAvgMarginPct = simpleAvg,
            totalActiveRevenue = totalRevenue,
            totalActiveCost = totalCost,
            totalProjectedProfit = totalProfit,
            healthyCount = healthyCount,
            watchCount = watchCount,
            atRiskCount = atRiskCount,
            unpricedCount = unpricedCount,
            overBudgetCount = overBudgetCount,
            points = sortedPoints,
            bestMarginJob = pricedPoints.maxByOrNull { it.projectedMarginPct },
            lowestMarginJob = pricedPoints.minByOrNull { it.projectedMarginPct },
            overallHealthLabel = overallHealthLabel
        )
    }

    private fun computeMarginPct(profit: BigDecimal, revenue: BigDecimal): Double {
        if (revenue.compareTo(BigDecimal.ZERO) <= 0) return 0.0
        return profit
            .multiply(BigDecimal("100"))
            .divide(revenue, 1, RoundingMode.HALF_UP)
            .toDouble()
    }

    private fun roundOneDecimal(value: Double): Double =
        BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()

    private fun abbreviateLabel(title: String): String {
        val clean = title.trim()
        if (clean.length <= 12) return clean
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size >= 2) {
            val twoWord = "${words[0]} ${words[1]}"
            if (twoWord.length <= 12) return twoWord
            return "${words[0].take(8)}…"
        }
        return "${clean.take(11)}…"
    }
}
