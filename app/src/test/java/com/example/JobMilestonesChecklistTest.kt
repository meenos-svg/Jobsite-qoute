package com.example

import com.example.data.ChecklistItemStatus
import com.example.data.CloudEstimate
import com.example.data.EstimateEntity
import com.example.data.JobChecklistManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobMilestonesChecklistTest {

    @Test
    fun parseOrDefault_prePopulatesSixStandardResidentialMilestones() {
        val defaults = JobChecklistManager.parseOrDefault("")
        assertEquals(6, defaults.size)
        assertEquals(
            listOf(
                "Site Measurements & Photos Verified",
                "Materials Ordered / Staged",
                "Permit Pulled (if required)",
                "Rough-In Inspection Passed",
                "Final Inspection Passed",
                "Final Walkthrough & Client Sign-Off"
            ),
            defaults.map { it.title }
        )
        assertTrue(defaults.all { it.statusEnum() == ChecklistItemStatus.PENDING && !it.isCustom })

        val progress = JobChecklistManager.computeProgress(defaults)
        assertEquals(0, progress.completedCount)
        assertEquals(6, progress.applicableCount)
        assertEquals(0, progress.naCount)
        assertEquals("0 of 6 Complete", progress.summaryLabel)
        assertEquals(0f, progress.progressFraction, 0.001f)
        assertFalse(progress.isAllDone)
    }

    @Test
    fun toggleCompleted_recordsTeamMemberAuditTrailAndUpdatesProgressLabel() {
        var items = JobChecklistManager.defaultItems()
        val t1 = 1_700_000_000_000L

        items = JobChecklistManager.toggleCompleted(items, "default_site_measurements", "uid_1", "Mike Rivera", t1)
        items = JobChecklistManager.toggleCompleted(items, "default_materials_ordered", "uid_2", "Sarah Chen", t1 + 1000L)
        items = JobChecklistManager.toggleCompleted(items, "default_permit_pulled", "uid_1", "Mike Rivera", t1 + 2000L)
        items = JobChecklistManager.toggleCompleted(items, "default_rough_in_inspection", "uid_2", "Sarah Chen", t1 + 3000L)

        val progress = JobChecklistManager.computeProgress(items)
        assertEquals(4, progress.completedCount)
        assertEquals(6, progress.applicableCount)
        assertEquals("4 of 6 Complete", progress.summaryLabel)
        assertEquals(4f / 6f, progress.progressFraction, 0.001f)

        val first = items.first { it.id == "default_site_measurements" }
        assertTrue(first.isCompleted)
        assertEquals("uid_1", first.completedByUid)
        assertEquals("Mike Rivera", first.completedByName)
        assertEquals(t1, first.completedAtMs)

        // Toggling again unchecks and clears audit metadata
        val unchecked = JobChecklistManager.toggleCompleted(items, "default_site_measurements", "uid_1", "Mike Rivera", t1 + 5000L)
        val firstAfter = unchecked.first { it.id == "default_site_measurements" }
        assertFalse(firstAfter.isCompleted)
        assertEquals("", firstAfter.completedByUid)
        assertEquals("", firstAfter.completedByName)
        assertNull(firstAfter.completedAtMs)
    }

    @Test
    fun toggleNotApplicable_excludesFromRequiredDenominatorAndRecordsActor() {
        var items = JobChecklistManager.defaultItems()
        val now = 1_700_000_123_000L

        // Mark Permit Pulled as N/A and check off 4 others
        items = JobChecklistManager.toggleNotApplicable(items, "default_permit_pulled", "uid_admin", "Alex Foreman", now)
        items = JobChecklistManager.toggleCompleted(items, "default_site_measurements", "uid_crew", "Sam Crew", now)
        items = JobChecklistManager.toggleCompleted(items, "default_materials_ordered", "uid_crew", "Sam Crew", now)
        items = JobChecklistManager.toggleCompleted(items, "default_rough_in_inspection", "uid_crew", "Sam Crew", now)
        items = JobChecklistManager.toggleCompleted(items, "default_final_inspection", "uid_crew", "Sam Crew", now)

        val progress = JobChecklistManager.computeProgress(items)
        assertEquals(4, progress.completedCount)
        assertEquals(5, progress.applicableCount)
        assertEquals(1, progress.naCount)
        assertEquals("4 of 5 Complete • 1 N/A", progress.summaryLabel)
        assertEquals(0.8f, progress.progressFraction, 0.001f)
        assertFalse(progress.isAllDone)

        val permitItem = items.first { it.id == "default_permit_pulled" }
        assertTrue(permitItem.isNotApplicable)
        assertEquals("Alex Foreman", permitItem.completedByName)
        assertEquals(now, permitItem.completedAtMs)

        // Complete the last remaining required item -> 100% done!
        items = JobChecklistManager.toggleCompleted(items, "default_final_walkthrough", "uid_admin", "Alex Foreman", now)
        val finalProgress = JobChecklistManager.computeProgress(items)
        assertTrue(finalProgress.isAllDone)
        assertEquals(1f, finalProgress.progressFraction, 0.001f)
    }

    @Test
    fun addAndDeleteCustomItems_protectsDefaultItemsAndRoundTripsViaJsonAndFirestore() {
        var items = JobChecklistManager.defaultItems()
        items = JobChecklistManager.addCustomItem(items, "Dumpster Delivered", "15-yard bin in driveway")
        assertEquals(7, items.size)
        val custom = items.last()
        assertTrue(custom.isCustom)
        assertEquals("Dumpster Delivered", custom.title)
        assertEquals("15-yard bin in driveway", custom.note)

        // Check off custom item
        val ts = 1_700_000_555_000L
        items = JobChecklistManager.toggleCompleted(items, custom.id, "uid_7", "Jordan Crew", ts)

        // JSON round-trip
        val json = JobChecklistManager.serialize(items)
        val restoredFromJson = JobChecklistManager.parseOrDefault(json)
        assertEquals(7, restoredFromJson.size)
        assertEquals("Jordan Crew", restoredFromJson.last().completedByName)
        assertEquals(ts, restoredFromJson.last().completedAtMs)

        // Firestore map round-trip via CloudEstimate.toLocalEntity
        val firestoreMaps = JobChecklistManager.toFirestoreMaps(items)
        val cloudEst = CloudEstimate(
            id = "est_5",
            companyId = "comp_1",
            localId = 5L,
            projectTitle = "Master Bath Remodel",
            checklistItems = firestoreMaps
        )
        val localEst: EstimateEntity = cloudEst.toLocalEntity()
        val fromCloud = localEst.checklistItems()
        assertEquals(7, fromCloud.size)
        assertEquals("Dumpster Delivered", fromCloud.last().title)
        assertEquals("15-yard bin in driveway", fromCloud.last().note)
        assertTrue(fromCloud.last().isCompleted)
        assertEquals("Jordan Crew", fromCloud.last().completedByName)

        // Default items cannot be deleted via deleteCustomItem; custom items can
        val afterDefaultAttempt = JobChecklistManager.deleteCustomItem(items, "default_permit_pulled")
        assertEquals(7, afterDefaultAttempt.size)
        val afterCustomDelete = JobChecklistManager.deleteCustomItem(items, custom.id)
        assertEquals(6, afterCustomDelete.size)
    }
}
