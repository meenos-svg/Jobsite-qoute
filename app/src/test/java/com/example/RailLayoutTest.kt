package com.example

import com.example.domain.RailLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RailLayoutTest {
    private val his = listOf(6, 8)

    @Test fun splitsTheDifference() {
        // Phillip: 19 ft isn't 8 + 8 + 3; it's three equal sections cut from 8 ft stock
        val b = RailLayout.bays(19.0, his)
        assertEquals(3, b.size)
        assertTrue(b.all { kotlin.math.abs(it.ft - 19.0 / 3) < 1e-9 && it.stockFt == 8 && it.cut })
    }

    @Test fun evenRunsNeedNoCuts() {
        assertEquals(listOf(8, 8), RailLayout.bays(16.0, his).map { it.stockFt })
        assertTrue(RailLayout.bays(16.0, his).none { it.cut })
        assertEquals(listOf(6, 6), RailLayout.bays(12.0, his).map { it.stockFt })
        assertTrue(RailLayout.bays(12.0, his).none { it.cut })
        assertEquals(listOf(8), RailLayout.bays(8.0, his).map { it.stockFt })
    }

    @Test fun cutSectionsAreEightFootCutDown() {
        val b = RailLayout.bays(5.0, his).single()
        assertEquals(8, b.stockFt); assertTrue(b.cut)
        assertEquals(0, RailLayout.bays(0.0, his).size)
    }
}
