package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.ScopeFreshness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeFreshnessTest {

    private fun line(id: Long, name: String, qty: Double = 1.0, hours: Double = 1.0) = EstimateLineItemEntity(
        id = id, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = "each",
        wastePct = 0.0, unitMaterialCost = 10.0, laborHours = hours
    )

    private val items = listOf(line(1, "2x8x12"), line(2, "Joist hanger", qty = 20.0))
    private val scope = "PROJECT OVERVIEW\nBuild a deck.\n\nESTIMATED TIMELINE\n• Total: about 4 working days"

    @Test
    fun freshRightAfterStamping() {
        val stamped = ScopeFreshness.stamp(scope, items)
        assertFalse(ScopeFreshness.isStale(stamped, items))
        assertEquals(scope, ScopeFreshness.strip(stamped))
    }

    @Test
    fun staleWhenAnItemIsAddedOrChanged() {
        val stamped = ScopeFreshness.stamp(scope, items)
        assertTrue(ScopeFreshness.isStale(stamped, items + line(3, "Entry door")))
        assertTrue(ScopeFreshness.isStale(stamped, listOf(items[0], items[1].copy(qty = 24.0))))
    }

    @Test
    fun oldScopeWithoutFingerprintCountsAsStale() {
        assertNull(ScopeFreshness.savedFingerprint(scope))
        assertTrue(ScopeFreshness.isStale(scope, items))
    }

    @Test
    fun noScopeIsNeverStale() {
        assertFalse(ScopeFreshness.isStale("", items))
    }

    @Test
    fun restampingDoesNotStackMarkers() {
        val twice = ScopeFreshness.stamp(ScopeFreshness.stamp(scope, items), items)
        assertEquals(1, Regex("⟦items:").findAll(twice).count())
    }

    @Test
    fun displayRemovesMarkerAndRaisesShortTimeline() {
        val stamped = ScopeFreshness.stamp(scope, items)
        val shown = ScopeFreshness.forDisplay(stamped, totalLaborHours = 195.5) // 195.5 / 16 -> 13
        assertFalse(shown.contains("⟦"))
        assertTrue(shown.contains("• Total: about 13 working days"))
        val enough = ScopeFreshness.forDisplay(stamped, totalLaborHours = 40.0) // 3 days min, scope says 4
        assertTrue(enough.contains("• Total: about 4 working days"))
    }
}
