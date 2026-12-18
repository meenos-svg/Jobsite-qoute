package com.example

import com.example.data.GroundingSource
import com.example.domain.LowesFirstLookup
import com.example.domain.RetailStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowesFirstLookupTest {

    private val lowesSource = GroundingSource(title = "lowes.com", uri = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/abc")
    private val depotSource = GroundingSource(title = "homedepot.com", uri = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/def")
    private val menardsSource = GroundingSource(title = "menards.com", uri = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/ghi")
    private val otherSource = GroundingSource(title = "supplyhouse.com", uri = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/jkl")

    @Test
    fun storeFrom_readsNamesAndLinks() {
        assertEquals(RetailStore.LOWES, LowesFirstLookup.storeFrom("Lowe's"))
        assertEquals(RetailStore.LOWES, LowesFirstLookup.storeFrom("https://www.lowes.com/pd/item/1000123"))
        assertEquals(RetailStore.HOME_DEPOT, LowesFirstLookup.storeFrom("The Home Depot"))
        assertEquals(RetailStore.HOME_DEPOT, LowesFirstLookup.storeFrom("homedepot.com"))
        assertEquals(RetailStore.MENARDS, LowesFirstLookup.storeFrom("Menards"))
        assertEquals(RetailStore.OTHER, LowesFirstLookup.storeFrom("SupplyHouse"))
        assertEquals(RetailStore.OTHER, LowesFirstLookup.storeFrom(""))
        assertEquals(RetailStore.OTHER, LowesFirstLookup.storeFrom(null))
    }

    @Test
    fun isLowesItemNumber_acceptsDigitsOnly_notUpcs() {
        assertTrue(LowesFirstLookup.isLowesItemNumber("00142891"))
        assertTrue(LowesFirstLookup.isLowesItemNumber("#1000123"))
        assertFalse(LowesFirstLookup.isLowesItemNumber("012345678905")) // 12-digit UPC
        assertFalse(LowesFirstLookup.isLowesItemNumber("CUSTOM-1A2B"))
        assertFalse(LowesFirstLookup.isLowesItemNumber(""))
        assertFalse(LowesFirstLookup.isLowesItemNumber(null))
    }

    @Test
    fun acceptLowesHit_needsLowesProof() {
        // AI says found with a real Lowe's # → accepted even without a Lowe's link
        assertTrue(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", 14.98, "12345", "", emptyList()))
        // Lowe's link in the search results → accepted
        assertTrue(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", 14.98, "", "", listOf(lowesSource)))
        // Lowe's product page → accepted
        assertTrue(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", 14.98, "", "https://www.lowes.com/pd/x/1", emptyList()))
        // Claimed Lowe's but only Home Depot pages were searched → rejected, go to other stores
        assertFalse(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", 14.98, "", "", listOf(depotSource)))
        // Not found, blank name, or no price → rejected
        assertFalse(LowesFirstLookup.acceptLowesHit(false, "Drywall 4x8", 14.98, "12345", "", listOf(lowesSource)))
        assertFalse(LowesFirstLookup.acceptLowesHit(true, "", 14.98, "12345", "", listOf(lowesSource)))
        assertFalse(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", 0.0, "12345", "", listOf(lowesSource)))
        assertFalse(LowesFirstLookup.acceptLowesHit(true, "Drywall 4x8", Double.NaN, "12345", "", listOf(lowesSource)))
    }

    @Test
    fun sortSourcesLowesFirst_putsLowesThenDepotThenMenardsThenOthers() {
        val sorted = LowesFirstLookup.sortSourcesLowesFirst(listOf(otherSource, menardsSource, depotSource, lowesSource, lowesSource))
        assertEquals(listOf(lowesSource, depotSource, menardsSource, otherSource), sorted)
    }

    @Test
    fun lowesSearchUrl_encodesQuery() {
        assertEquals(
            "https://www.lowes.com/search?searchTerm=1%2F2+in+drywall",
            LowesFirstLookup.lowesSearchUrl("  1/2   in drywall ")
        )
    }

    @Test
    fun cleanProductUrl_dropsNonLinks() {
        assertEquals("https://www.lowes.com/pd/1", LowesFirstLookup.cleanProductUrl(" https://www.lowes.com/pd/1 "))
        assertEquals("", LowesFirstLookup.cleanProductUrl("lowes.com/pd/1"))
        assertEquals("", LowesFirstLookup.cleanProductUrl("javascript:alert(1)"))
        assertEquals("", LowesFirstLookup.cleanProductUrl(null))
    }
}
