package com.example

import com.example.data.UniqueIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniqueIdsTest {

    @Test
    fun ids_areUniqueIncreasingAndFarFromSmallCounterValues() {
        val ids = List(5_000) { UniqueIds.next() }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.zipWithNext().all { (a, b) -> b > a })
        // Old per-phone counters start at 1; new ids must never land in that range
        assertTrue(ids.first() > 1_000_000_000L)
        // Stay within Firestore/JS exact-integer range
        assertTrue(ids.last() < 9_007_199_254_740_991L)
    }

    @Test
    fun orNew_keepsExplicitIdsAndReplacesZero() {
        assertEquals(42L, UniqueIds.orNew(42L))
        assertTrue(UniqueIds.orNew(0L) > 1_000_000_000L)
    }
}
