package com.example.domain

import com.example.data.ProposalScopePhase
import kotlin.math.ceil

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

    fun formatDays(days: Double): String {
        val shown = if (days % 1.0 == 0.0) days.toInt().toString() else days.toString()
        return if (days == 1.0) "1 working day" else "$shown working days"
    }

    /** Bullet lines for the ESTIMATED TIMELINE section; empty when the AI gave no days. */
    fun lines(phases: List<ProposalScopePhase>, minimumDays: Int): List<String> {
        val withDays = phases.filter { it.workingDays > 0.0 }
        if (withDays.isEmpty() && minimumDays <= 0) return emptyList()
        return buildList {
            phases.forEachIndexed { index, phase ->
                if (phase.workingDays > 0.0) {
                    val title = phase.phaseTitle.trim().ifBlank { "Phase ${index + 1}" }
                    add("• $title: ${formatDays(phase.workingDays)}")
                }
            }
            val total = totalWorkingDays(phases, minimumDays)
            if (total > 0) add("• Total: about ${formatDays(total.toDouble())}")
        }
    }
}
