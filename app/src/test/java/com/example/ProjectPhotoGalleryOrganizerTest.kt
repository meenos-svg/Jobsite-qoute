package com.example

import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.domain.ProjectPhotoGalleryOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectPhotoGalleryOrganizerTest {

    private fun samplePhotos(): List<ProjectPhotoEntity> = listOf(
        ProjectPhotoEntity(
            id = 1,
            estimateId = 10,
            filePath = "/tmp/p1.jpg",
            category = ProjectPhotoCategory.BEFORE.wireValue,
            caption = "Original rotted ledger board on rear deck",
            takenAt = 1_000L
        ),
        ProjectPhotoEntity(
            id = 2,
            estimateId = 10,
            filePath = "/tmp/p2.jpg",
            category = ProjectPhotoCategory.DURING.wireValue,
            caption = "New 2x10 ledger flashed and bolted",
            takenAt = 2_000L
        ),
        ProjectPhotoEntity(
            id = 3,
            estimateId = 10,
            filePath = "/tmp/p3.jpg",
            category = ProjectPhotoCategory.DURING.wireValue,
            caption = "",
            takenAt = 2_500L
        ),
        ProjectPhotoEntity(
            id = 4,
            estimateId = 10,
            filePath = "/tmp/p4.jpg",
            category = ProjectPhotoCategory.AFTER.wireValue,
            caption = "Finished 12x16 deck with composite railing",
            takenAt = 3_000L
        ),
        ProjectPhotoEntity(
            id = 5,
            estimateId = 10,
            filePath = "/tmp/p5.jpg",
            category = ProjectPhotoCategory.ISSUE.wireValue,
            caption = "Cracked downspout near north footing",
            takenAt = 1_500L
        )
    )

    @Test
    fun `category wire parsing maps aliases and defaults safely`() {
        assertEquals(ProjectPhotoCategory.BEFORE, ProjectPhotoCategory.fromWire("before"))
        assertEquals(ProjectPhotoCategory.DURING, ProjectPhotoCategory.fromWire("in_progress"))
        assertEquals(ProjectPhotoCategory.AFTER, ProjectPhotoCategory.fromWire("completed"))
        assertEquals(ProjectPhotoCategory.ISSUE, ProjectPhotoCategory.fromWire("punch_list"))
        assertEquals(ProjectPhotoCategory.BEFORE, ProjectPhotoCategory.fromWire("unknown"))
    }

    @Test
    fun `computeStats counts every category and captioned items accurately`() {
        val stats = ProjectPhotoGalleryOrganizer.computeStats(samplePhotos())
        assertEquals(5, stats.totalCount)
        assertEquals(1, stats.countFor(ProjectPhotoCategory.BEFORE))
        assertEquals(2, stats.countFor(ProjectPhotoCategory.DURING))
        assertEquals(1, stats.countFor(ProjectPhotoCategory.AFTER))
        assertEquals(1, stats.countFor(ProjectPhotoCategory.ISSUE))
        assertEquals(4, stats.captionedCount)
        assertTrue(stats.hasBeforeAndAfter)
    }

    @Test
    fun `filterPhotos filters by phase category and caption search`() {
        val photos = samplePhotos()

        val duringOnly = ProjectPhotoGalleryOrganizer.filterPhotos(photos, ProjectPhotoCategory.DURING)
        assertEquals(2, duringOnly.size)

        val ledgerSearch = ProjectPhotoGalleryOrganizer.filterPhotos(photos, null, "ledger")
        assertEquals(2, ledgerSearch.size)
        assertTrue(ledgerSearch.all { it.caption.contains("ledger", ignoreCase = true) })

        val scopedSearch = ProjectPhotoGalleryOrganizer.filterPhotos(photos, ProjectPhotoCategory.DURING, "flashed")
        assertEquals(1, scopedSearch.size)
        assertEquals(2L, scopedSearch.first().id)
    }

    @Test
    fun `groupByPhase preserves canonical Before During After Issue ordering`() {
        val groups = ProjectPhotoGalleryOrganizer.groupByPhase(samplePhotos().reversed())
        assertEquals(
            listOf(
                ProjectPhotoCategory.BEFORE,
                ProjectPhotoCategory.DURING,
                ProjectPhotoCategory.AFTER,
                ProjectPhotoCategory.ISSUE
            ),
            groups.map { it.category }
        )
    }

    @Test
    fun `buildBeforeAfterPair returns null unless both Before and After exist`() {
        val withoutAfter = samplePhotos().filter { it.photoCategory() != ProjectPhotoCategory.AFTER }
        assertNull(ProjectPhotoGalleryOrganizer.buildBeforeAfterPair(withoutAfter))
        assertFalse(ProjectPhotoGalleryOrganizer.computeStats(withoutAfter).hasBeforeAndAfter)

        val pair = ProjectPhotoGalleryOrganizer.buildBeforeAfterPair(samplePhotos())
        assertNotNull(pair)
        assertEquals(1, pair!!.beforePhotos.size)
        assertEquals(1, pair.afterPhotos.size)
        assertEquals(1L, pair.beforePhotos.first().id)
        assertEquals(4L, pair.afterPhotos.first().id)
    }
}
