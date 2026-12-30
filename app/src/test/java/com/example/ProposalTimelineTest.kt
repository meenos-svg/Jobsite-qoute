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
    fun phasesAddUpToTheTotalWhenTheLaborNeedsMoreDays() {
        // Phillip's basement bedroom: the phases came to 7 days, 120 hours of labor to 8
        assertEquals(listOf(1.0, 1.5, 3.0, 2.5), ProposalTimeline.spread(listOf(1.0, 1.5, 2.5, 2.0), 8))
        assertEquals(20.0, ProposalTimeline.spread(listOf(0.5, 1.0, 3.0), 20).sum(), 0.0)
        assertEquals(listOf(1.5, 2.0), ProposalTimeline.spread(listOf(1.5, 2.0), 4))
        assertEquals(emptyList<Double>(), ProposalTimeline.spread(emptyList(), 4))
        assertEquals(listOf("• A: 4 working days", "• B: 6 working days", "• Total: about 10 working days"), ProposalTimeline.lines(listOf(phase("A", 2.0), phase("B", 3.0)), 10))
        // A scope already saved shows it right too
        val saved = "ESTIMATED TIMELINE\n• Phase 1: Demo: 1 working day\n• Phase 2: Framing: 1.5 working days\n• Phase 3: Drywall: 2.5 working days\n• Phase 4: Paint: 2 working days\n• Total: about 8 working days\nDates can move."
        assertEquals(saved.replace("2.5 working", "3 working").replace("Paint: 2 working", "Paint: 2.5 working"), com.example.domain.ScopeFreshness.forDisplay(saved, 120.0))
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
