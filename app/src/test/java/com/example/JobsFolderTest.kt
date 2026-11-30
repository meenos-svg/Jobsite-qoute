package com.example

import com.example.data.EstimateStatus
import com.example.ui.JobsFolder
import org.junit.Assert.assertEquals
import org.junit.Test

class JobsFolderTest {

    @Test
    fun everyStatusMapsToANonArchivedFolder() {
        assertEquals(JobsFolder.DRAFTS, JobsFolder.forStatus(EstimateStatus.DRAFT))
        assertEquals(JobsFolder.SENT, JobsFolder.forStatus(EstimateStatus.PROPOSAL_SENT))
        assertEquals(JobsFolder.APPROVED, JobsFolder.forStatus(EstimateStatus.WON_IN_PROGRESS))
        assertEquals(JobsFolder.CLOSED, JobsFolder.forStatus(EstimateStatus.COMPLETED))
        assertEquals(JobsFolder.CLOSED, JobsFolder.forStatus(EstimateStatus.DENIED))
        // No status may land in ARCHIVED by status alone (archiving is a separate flag)
        EstimateStatus.entries.forEach { status ->
            assert(JobsFolder.forStatus(status) != JobsFolder.ARCHIVED)
            assert(JobsFolder.forStatus(status) != JobsFolder.EXPIRED)
        }
    }
}
