package com.example

import com.example.data.CloudJobPhoto
import com.example.data.PhotoSyncStatus
import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.domain.JobPhotoCompressor
import com.example.domain.ProjectPhotoGalleryOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobPhotoAttachmentsTest {

    @Test
    fun compressionConstants_enforce1024pxMaxLongestSide75QualityAnd250KbCap() {
        assertEquals(1024, JobPhotoCompressor.MAX_LONGEST_SIDE_PX)
        assertEquals(1024, JobPhotoCompressor.MAX_WIDTH_PX)
        assertEquals(75, JobPhotoCompressor.JPEG_QUALITY)
        assertEquals(250_000, JobPhotoCompressor.MAX_TARGET_BYTES_PER_PHOTO)
    }

    @Test
    fun computeScaledDimensions_scalesLargeLandscapeTo1024pxLongestSide() {
        val (w, h) = JobPhotoCompressor.computeScaledDimensions(4000, 3000)
        assertEquals(1024, w)
        assertEquals(768, h)
    }

    @Test
    fun computeScaledDimensions_scalesLargePortraitTo1024pxLongestSidePreservingAspectRatio() {
        val (w, h) = JobPhotoCompressor.computeScaledDimensions(2400, 3200)
        assertEquals(768, w)
        assertEquals(1024, h)
    }

    @Test
    fun computeScaledDimensions_doesNotUpscaleSmallImages() {
        val (w, h) = JobPhotoCompressor.computeScaledDimensions(800, 600)
        assertEquals(800, w)
        assertEquals(600, h)
    }

    @Test
    fun computeScaledDimensions_clampsExtremeVerticalPanoramaAndHandlesInvalid() {
        val (panoW, panoH) = JobPhotoCompressor.computeScaledDimensions(1000, 5000)
        assertTrue(panoW <= JobPhotoCompressor.MAX_LONGEST_SIDE_PX)
        assertEquals(JobPhotoCompressor.MAX_LONGEST_SIDE_PX, panoH)

        assertEquals(0 to 0, JobPhotoCompressor.computeScaledDimensions(0, 1200))
        assertEquals(0 to 0, JobPhotoCompressor.computeScaledDimensions(-50, 800))
    }

    @Test
    fun buildFirebaseStoragePath_matchesCompanyScopedJobsPhotosPattern() {
        val path = JobPhotoCompressor.buildFirebaseStoragePath(
            companyId = "comp_acme_123",
            estimateLocalId = 42L,
            photoDocId = "photo_abc987"
        )
        assertEquals("companies/comp_acme_123/jobs/job_42/photos/photo_abc987.jpg", path)
    }

    @Test
    fun buildFirebaseStoragePath_sanitizesUnexpectedPathCharacters() {
        val path = JobPhotoCompressor.buildFirebaseStoragePath(
            companyId = "comp/bad id",
            estimateLocalId = 7L,
            photoDocId = "../evil photo"
        )
        assertEquals("companies/comp_bad_id/jobs/job_7/photos/___evil_photo.jpg", path)
    }

    @Test
    fun organizerFiltersByLineItemJobOverviewUploaderAndCaption() {
        val photos = listOf(
            ProjectPhotoEntity(
                id = 1L,
                estimateId = 10L,
                filePath = "/tmp/p1.jpg",
                category = ProjectPhotoCategory.BEFORE.wireValue,
                caption = "Existing ledger rot behind deck",
                takenAt = 1000L,
                uploadedByName = "Mike Rivera"
            ),
            ProjectPhotoEntity(
                id = 2L,
                estimateId = 10L,
                filePath = "/tmp/p2.jpg",
                category = ProjectPhotoCategory.ISSUE.wireValue,
                caption = "Panel location in basement",
                takenAt = 2000L,
                lineItemId = 55L,
                lineItemName = "200A Subpanel Upgrade",
                uploadedByName = "Sarah Chen"
            ),
            ProjectPhotoEntity(
                id = 3L,
                estimateId = 10L,
                filePath = "/tmp/p3.jpg",
                category = ProjectPhotoCategory.DURING.wireValue,
                caption = "Ledger flashing installed",
                takenAt = 3000L,
                lineItemId = 88L,
                lineItemName = "2x10 PT Ledger Board",
                uploadedByName = "Mike Rivera"
            )
        )

        val jobOverview = ProjectPhotoGalleryOrganizer.jobOverviewPhotos(photos)
        assertEquals(1, jobOverview.size)
        assertEquals(1L, jobOverview.first().id)
        assertFalse(jobOverview.first().isLineItemAttachment)

        val panelPhotos = ProjectPhotoGalleryOrganizer.photosForLineItem(photos, 55L)
        assertEquals(1, panelPhotos.size)
        assertEquals(2L, panelPhotos.first().id)
        assertTrue(panelPhotos.first().isLineItemAttachment)

        // Search by uploader name
        val sarahMatches = ProjectPhotoGalleryOrganizer.filterPhotos(photos, null, "Sarah")
        assertEquals(1, sarahMatches.size)
        assertEquals(2L, sarahMatches.first().id)

        // Search by linked line item name
        val ledgerLineMatches = ProjectPhotoGalleryOrganizer.filterPhotos(photos, null, "2x10 PT")
        assertEquals(1, ledgerLineMatches.size)
        assertEquals(3L, ledgerLineMatches.first().id)
    }

    @Test
    fun cloudJobPhoto_toLocalEntity_preservesAttributionLineItemAndStorageMetadata() {
        val cloud = CloudJobPhoto(
            id = "photo_xyz",
            companyId = "comp_1",
            photoId = "photo_xyz",
            estimateLocalId = 12L,
            lineItemLocalId = 77L,
            lineItemName = "Composite Decking Boards",
            category = ProjectPhotoCategory.ISSUE.wireValue,
            caption = "Existing ledger rot behind deck",
            storagePath = "companies/comp_1/jobs/job_12/photos/photo_xyz.jpg",
            downloadUrl = "https://firebasestorage.googleapis.com/v0/b/test/o/photo_xyz.jpg",
            widthPx = 1200,
            heightPx = 900,
            sizeBytes = 245_760L,
            uploadedByUid = "uid_crew_1",
            uploadedByName = "Jordan Crew",
            takenAtMs = 1_700_000_000_000L
        )

        val local = cloud.toLocalEntity()
        assertEquals(12L, local.estimateId)
        assertEquals(77L, local.lineItemId)
        assertEquals("Composite Decking Boards", local.lineItemName)
        assertEquals("Existing ledger rot behind deck", local.caption)
        assertEquals("Jordan Crew", local.uploadedByName)
        assertEquals("uid_crew_1", local.uploadedByUid)
        assertEquals("companies/comp_1/jobs/job_12/photos/photo_xyz.jpg", local.storagePath)
        assertEquals(PhotoSyncStatus.SYNCED, local.photoSyncStatus())
        assertEquals(cloud.downloadUrl, JobPhotoCompressor.resolveImageModel(local))
    }

    @Test
    fun resolveImageModel_returnsNullWhenNoSourceExists_andFormatsFileSize() {
        val emptyPhoto = ProjectPhotoEntity(
            estimateId = 1L,
            filePath = "/nonexistent/path/missing.jpg"
        )
        assertNull(JobPhotoCompressor.resolveImageModel(emptyPhoto))
        assertEquals("240 KB", JobPhotoCompressor.formatFileSize(245_760L))
        assertEquals("1.5 MB", JobPhotoCompressor.formatFileSize(1_572_864L))
        assertEquals("", JobPhotoCompressor.formatFileSize(0L))
    }
}
