package com.example.domain

import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity

data class ProjectPhotoGalleryStats(
    val totalCount: Int = 0,
    val countsByCategory: Map<ProjectPhotoCategory, Int> = emptyMap(),
    val captionedCount: Int = 0
) {
    fun countFor(category: ProjectPhotoCategory): Int = countsByCategory[category] ?: 0

    val hasBeforeAndAfter: Boolean
        get() = countFor(ProjectPhotoCategory.BEFORE) > 0 && countFor(ProjectPhotoCategory.AFTER) > 0
}

data class ProjectPhotoPhaseGroup(
    val category: ProjectPhotoCategory,
    val photos: List<ProjectPhotoEntity>
)

data class BeforeAfterPhotoPair(
    val beforePhotos: List<ProjectPhotoEntity>,
    val afterPhotos: List<ProjectPhotoEntity>
)

/**
 * Pure-Kotlin helper for organizing per-estimate progress photos by phase category
 * (Before, During, After, Issue / Punch), filtering, and Before/After comparison pairing.
 */
object ProjectPhotoGalleryOrganizer {

    fun computeStats(photos: List<ProjectPhotoEntity>): ProjectPhotoGalleryStats {
        val counts = ProjectPhotoCategory.ALL.associateWith { cat ->
            photos.count { it.photoCategory() == cat }
        }
        return ProjectPhotoGalleryStats(
            totalCount = photos.size,
            countsByCategory = counts,
            captionedCount = photos.count { it.caption.isNotBlank() }
        )
    }

    fun filterPhotos(
        photos: List<ProjectPhotoEntity>,
        category: ProjectPhotoCategory?,
        query: String = ""
    ): List<ProjectPhotoEntity> {
        val trimmedQuery = query.trim().lowercase()
        return photos.filter { photo ->
            val matchesCategory = category == null || photo.photoCategory() == category
            val matchesQuery = trimmedQuery.isEmpty() ||
                photo.caption.lowercase().contains(trimmedQuery) ||
                photo.photoCategory().label.lowercase().contains(trimmedQuery) ||
                photo.lineItemName.lowercase().contains(trimmedQuery) ||
                photo.uploadedByName.lowercase().contains(trimmedQuery)
            matchesCategory && matchesQuery
        }
    }

    fun photosForLineItem(
        photos: List<ProjectPhotoEntity>,
        lineItemId: Long
    ): List<ProjectPhotoEntity> = photos.filter { it.lineItemId == lineItemId }

    fun jobOverviewPhotos(photos: List<ProjectPhotoEntity>): List<ProjectPhotoEntity> =
        photos.filter { it.lineItemId == null }

    fun groupByPhase(photos: List<ProjectPhotoEntity>): List<ProjectPhotoPhaseGroup> {
        val grouped = photos.groupBy { it.photoCategory() }
        return ProjectPhotoCategory.ALL.mapNotNull { category ->
            val items = grouped[category].orEmpty()
            if (items.isEmpty()) null else ProjectPhotoPhaseGroup(category, items)
        }
    }

    fun buildBeforeAfterPair(photos: List<ProjectPhotoEntity>): BeforeAfterPhotoPair? {
        val before = photos
            .filter { it.photoCategory() == ProjectPhotoCategory.BEFORE }
            .sortedByDescending { it.takenAt }
        val after = photos
            .filter { it.photoCategory() == ProjectPhotoCategory.AFTER }
            .sortedByDescending { it.takenAt }
        if (before.isEmpty() || after.isEmpty()) return null
        return BeforeAfterPhotoPair(beforePhotos = before, afterPhotos = after)
    }
}
