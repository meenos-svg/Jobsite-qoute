package com.example

import com.example.data.CloudActiveJob
import com.example.data.CloudEstimate
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.ui.AppTab
import com.example.ui.EstimateListSummary
import com.example.ui.JobSiteUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class HubDashboardTest {

    @Test
    fun hubIsFirstTabAndDefaultSelectedTab() {
        assertEquals(AppTab.HUB, AppTab.entries.first())
        assertEquals(AppTab.ESTIMATE, AppTab.entries[1])
        assertEquals(AppTab.HUB, JobSiteUiState().selectedTab)
        assertTrue(AppTab.entries.contains(AppTab.PROFIT_LOSS))
    }

    @Test
    fun acceptedScheduledJobsFiltersToWonInProgressAndOrdersByScheduledDateAscending() {
        val scheduledLater = EstimateListSummary(
            estimate = EstimateEntity(
                id = 1L,
                projectTitle = "Deck Rebuild",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                scheduledDateMs = 2_000_000_000L,
                approvedAtMs = 500L,
                updatedAt = 500L
            ),
            itemCount = 5,
            grandTotal = BigDecimal("4500.00")
        )
        val scheduledSooner = EstimateListSummary(
            estimate = EstimateEntity(
                id = 2L,
                projectTitle = "Kitchen Rough-In",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                scheduledDateMs = 1_000_000_000L,
                approvedAtMs = 400L,
                updatedAt = 400L
            ),
            itemCount = 8,
            grandTotal = BigDecimal("9200.00")
        )
        val unscheduledNewerApproved = EstimateListSummary(
            estimate = EstimateEntity(
                id = 3L,
                projectTitle = "Bath Tile",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                scheduledDateMs = null,
                approvedAtMs = 900L,
                updatedAt = 700L
            ),
            itemCount = 3,
            grandTotal = BigDecimal("2100.00")
        )
        val unscheduledOlderApproved = EstimateListSummary(
            estimate = EstimateEntity(
                id = 4L,
                projectTitle = "Garage Drywall",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                scheduledDateMs = null,
                approvedAtMs = 200L,
                updatedAt = 800L
            ),
            itemCount = 4,
            grandTotal = BigDecimal("1800.00")
        )
        val draftEstimate = EstimateListSummary(
            estimate = EstimateEntity(
                id = 5L,
                projectTitle = "Draft Fence",
                status = EstimateStatus.DRAFT.wireValue,
                scheduledDateMs = 500_000_000L
            ),
            itemCount = 2,
            grandTotal = BigDecimal("1500.00")
        )
        val completedJob = EstimateListSummary(
            estimate = EstimateEntity(
                id = 6L,
                projectTitle = "Completed Roof",
                status = EstimateStatus.COMPLETED.wireValue,
                scheduledDateMs = 600_000_000L
            ),
            itemCount = 10,
            grandTotal = BigDecimal("12000.00")
        )
        val archivedWonJob = EstimateListSummary(
            estimate = EstimateEntity(
                id = 7L,
                projectTitle = "Archived Deck",
                status = EstimateStatus.WON_IN_PROGRESS.wireValue,
                isArchived = true,
                scheduledDateMs = 700_000_000L
            ),
            itemCount = 6,
            grandTotal = BigDecimal("5400.00")
        )

        val state = JobSiteUiState(
            allEstimateSummaries = listOf(
                unscheduledOlderApproved,
                draftEstimate,
                scheduledLater,
                completedJob,
                archivedWonJob,
                unscheduledNewerApproved,
                scheduledSooner
            )
        )

        val orderedIds = state.acceptedScheduledJobs.map { it.estimate.id }
        assertEquals(listOf(2L, 1L, 3L, 4L), orderedIds)
        assertFalse(orderedIds.contains(5L))
        assertFalse(orderedIds.contains(6L))
        assertFalse(orderedIds.contains(7L))
    }

    @Test
    fun scheduledDateAliasesResolveConsistentlyAcrossLocalAndCloudModels() {
        val targetMs = 1_780_000_000_000L
        val entity = EstimateEntity(id = 10L, scheduledDateMs = targetMs)
        assertEquals(targetMs, entity.scheduled_date)

        val cloudEstCanonical = CloudEstimate(scheduled_date = targetMs, scheduledDateMs = 123L)
        assertEquals(targetMs, cloudEstCanonical.resolvedScheduledDateMs())

        val cloudEstFallback = CloudEstimate(scheduled_date = null, scheduledDateMs = targetMs)
        assertEquals(targetMs, cloudEstFallback.resolvedScheduledDateMs())

        val cloudJobCanonical = CloudActiveJob(scheduled_date = targetMs, scheduledDateMs = 456L)
        assertEquals(targetMs, cloudJobCanonical.resolvedScheduledDateMs())

        val cloudJobFallback = CloudActiveJob(scheduled_date = null, scheduledDateMs = targetMs)
        assertEquals(targetMs, cloudJobFallback.resolvedScheduledDateMs())
    }
}
