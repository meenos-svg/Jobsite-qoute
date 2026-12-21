package com.example

import com.example.data.ProposalScopeDraft
import com.example.data.ProposalScopePhase
import com.example.domain.ProposalTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProposalTimelineTest {

    private fun phase(title: String, days: Double) =
        ProposalScopePhase(phaseTitle = title, summary = "", tasks = listOf("work"), workingDays = days)

    @Test
    fun minimumDaysComesFromLaborOnTwoPersonCrew() {
        assertEquals(10, ProposalTimeline.minimumWorkingDays(152.0)) // 152 / 16 = 9.5 -> 10
        assertEquals(1, ProposalTimeline.minimumWorkingDays(4.0))
        assertEquals(0, ProposalTimeline.minimumWorkingDays(0.0))
    }

    @Test
    fun totalIsNeverUnderTheLaborMinimum() {
        val phases = listOf(phase("Phase 1: Demo", 2.0), phase("Phase 2: Framing", 3.0))
        assertEquals(10, ProposalTimeline.totalWorkingDays(phases, minimumDays = 10))
        assertEquals(5, ProposalTimeline.totalWorkingDays(phases, minimumDays = 3))
    }

    @Test
    fun halfDaysRoundTheTotalUp() {
        val phases = listOf(phase("A", 1.5), phase("B", 2.0))
        assertEquals(4, ProposalTimeline.totalWorkingDays(phases, minimumDays = 0))
    }

    @Test
    fun linesListEachPhaseAndTheTotal() {
        val phases = listOf(phase("Phase 1: Demo", 1.0), phase("Phase 2: Framing", 2.5))
        val lines = ProposalTimeline.lines(phases, minimumDays = 0)
        assertEquals(
            listOf(
                "• Phase 1: Demo: 1 working day",
                "• Phase 2: Framing: 2.5 working days",
                "• Total: about 4 working days"
            ),
            lines
        )
    }

    @Test
    fun narrativeShowsTimelineSection() {
        val draft = ProposalScopeDraft(
            polishedProjectTitle = "Deck",
            projectOverview = "",
            phases = listOf(phase("Phase 1: Demo", 2.0)),
            siteProtectionAndCleanup = "",
            estimatedScheduleNote = "Weather and inspections can move dates.",
            assumptionsAndExclusions = emptyList(),
            minimumWorkingDays = 10
        )
        val text = draft.toFormattedNarrative()
        assertTrue(text.contains("ESTIMATED TIMELINE"))
        assertTrue(text.contains("• Total: about 10 working days"))
        assertTrue(text.contains("Weather and inspections can move dates."))
    }
}
