package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateLineItemEntity
import kotlin.math.abs

/** How a trade category's real labor compares to what was estimated, across completed jobs. */
data class CategoryLaborInsight(
    val category: String,
    val jobCount: Int,
    val estimatedHours: Double,
    val actualHours: Double
) {
    /** Actual ÷ estimated (1.3 = took 30% longer than estimated). */
    val ratio: Double get() = if (estimatedHours > 0.0) actualHours / estimatedHours else 1.0
    val percentDiff: Int get() = Math.round((ratio - 1.0) * 100.0).toInt()
}

data class LaborInsightsSummary(
    val completedJobsWithTime: Int,
    val estimatedHours: Double,
    val actualHours: Double,
    val categories: List<CategoryLaborInsight>
)

/**
 * Time is clocked per job, not per line item, so each job's actual hours are spread across its
 * categories in proportion to their estimated labor. That's an approximation, so a category is only
 * reported once it has enough history and is off by more than [minDiffPct].
 */
object LaborInsightsCalculator {

    data class JobLine(val estimateId: Long, val category: String, val laborHours: Double)

    /**
     * The labor priced into each job: its quote lines plus its approved change orders. The crew clocks all of it to
     * the job, so leaving the change orders out makes a job look over its hours.
     */
    fun estimatedLabor(lines: List<EstimateLineItemEntity>, changeOrders: List<ChangeOrderEntity>): List<JobLine> =
        (lines.map { JobLine(it.estimateId, it.category, it.laborHours) } +
            changeOrders.filter { it.isApproved }.flatMap { co ->
                co.items().map { JobLine(co.estimateId, it.category, it.laborHours) }
            }).filter { it.laborHours.isFinite() && it.laborHours > 0.0 }

    fun calculate(
        completedJobIds: Set<Long>,
        lines: List<JobLine>,
        actualHoursByJob: Map<Long, Double>,
        minJobs: Int = 2,
        minEstimatedHours: Double = 8.0,
        minDiffPct: Int = 10
    ): LaborInsightsSummary {
        val estByCat = mutableMapOf<String, Double>()
        val actByCat = mutableMapOf<String, Double>()
        val jobsByCat = mutableMapOf<String, MutableSet<Long>>()
        var jobs = 0
        var totalEst = 0.0
        var totalAct = 0.0

        lines.filter { it.estimateId in completedJobIds && it.laborHours.isFinite() && it.laborHours > 0.0 }
            .groupBy { it.estimateId }
            .forEach { (jobId, jobLines) ->
                val actual = actualHoursByJob[jobId] ?: 0.0
                val estimated = jobLines.sumOf { it.laborHours }
                if (actual <= 0.0 || estimated <= 0.0) return@forEach
                jobs++
                totalEst += estimated
                totalAct += actual
                val ratio = actual / estimated
                jobLines.groupBy { it.category.trim().ifBlank { "General" } }.forEach { (cat, catLines) ->
                    val est = catLines.sumOf { it.laborHours }
                    estByCat[cat] = (estByCat[cat] ?: 0.0) + est
                    actByCat[cat] = (actByCat[cat] ?: 0.0) + est * ratio
                    jobsByCat.getOrPut(cat) { mutableSetOf() } += jobId
                }
            }

        val categories = estByCat.keys.map { cat ->
            CategoryLaborInsight(
                category = cat,
                jobCount = jobsByCat[cat]?.size ?: 0,
                estimatedHours = estByCat[cat] ?: 0.0,
                actualHours = actByCat[cat] ?: 0.0
            )
        }.filter { (it.jobCount >= minJobs || it.estimatedHours >= minEstimatedHours) && abs(it.percentDiff) > minDiffPct }
            .sortedByDescending { abs(it.ratio - 1.0) * it.estimatedHours }

        return LaborInsightsSummary(jobs, totalEst, totalAct, categories)
    }

    /** Multiplier to apply to Price Book labor, kept to a sane range. */
    fun safeAdjustment(ratio: Double): Double = ratio.coerceIn(0.5, 2.0)
}
