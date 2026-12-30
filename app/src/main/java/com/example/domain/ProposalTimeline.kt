package com.example.domain

import com.example.data.ProposalScopePhase
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Turns the AI's working days per phase into the proposal's timeline lines.
 *
 * The total is never shorter than the labor on the quote allows: total labor hours split
 * across a [CREW_SIZE]-person crew working [HOURS_PER_DAY]-hour days.
 */
object ProposalTimeline {
    const val CREW_SIZE = 2
    const val HOURS_PER_DAY = 8

    fun minimumWorkingDays(totalLaborHours: Double): Int {
        if (totalLaborHours.isNaN() || totalLaborHours <= 0.0) return 0
        return ceil(totalLaborHours / (CREW_SIZE * HOURS_PER_DAY)).toInt()
    }

    /** Total working days: the phase days added up (rounded up), but never under the labor minimum. */
    fun totalWorkingDays(phases: List<ProposalScopePhase>, minimumDays: Int): Int {
        val phaseSum = phases.sumOf { it.workingDays.coerceAtLeast(0.0) }
        return maxOf(ceil(phaseSum).toInt(), minimumDays)
    }

    /**
     * Phase days that add up to [total], in half days. The labor can need more days than the phases were given, so the
     * extra is shared out by how long each phase is. Days that already reach the total stay as they are.
     */
    fun spread(days: List<Double>, total: Int): List<Double> {
        val sum = days.sum()
        if (sum <= 0.0 || ceil(sum) >= total) return days
        val share = days.map { it * total / sum * 2 }
        val halves = share.map { floor(it + 1e-9).toInt() }.toMutableList()
        val left = (total * 2 - halves.sum()).coerceAtLeast(0)
        share.indices.sortedByDescending { share[it] - halves[it] }.take(left).forEach { halves[it]++ }
        return halves.map { it / 2.0 }
    }

    fun formatDays(days: Double): String {
        val shown = if (days % 1.0 == 0.0) days.toInt().toString() else days.toString()
        return if (days == 1.0) "1 working day" else "$shown working days"
    }

    /** Bullet lines for the ESTIMATED TIMELINE section; empty when the AI gave no days. */
    fun lines(phases: List<ProposalScopePhase>, minimumDays: Int): List<String> {
        val withDays = phases.filter { it.workingDays > 0.0 }
        if (withDays.isEmpty() && minimumDays <= 0) return emptyList()
        val total = totalWorkingDays(phases, minimumDays)
        val shown = spread(phases.map { it.workingDays.coerceAtLeast(0.0) }, total)
        return buildList {
            phases.forEachIndexed { index, phase ->
                if (phase.workingDays > 0.0) {
                    val title = phase.phaseTitle.trim().ifBlank { "Phase ${index + 1}" }
                    add("• $title: ${formatDays(shown[index])}")
                }
            }
            if (total > 0) add("• Total: about ${formatDays(total.toDouble())}")
        }
    }
}
