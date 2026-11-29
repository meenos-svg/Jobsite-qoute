package com.example

import com.example.data.LaborEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LaborEntryTest {

    private val hour = 3_600_000L

    @Test
    fun finishedEntry_countsItsSpan() {
        val e = LaborEntryEntity(estimateId = 1, workerUid = "u", workerName = "A", startedAt = 0L, endedAt = 3 * hour + hour / 2)
        assertEquals(3.5, e.hours(), 1e-9)
        assertTrue(!e.isRunning)
    }

    @Test
    fun runningEntry_countsUpToNow_andCapsAt24h() {
        val e = LaborEntryEntity(estimateId = 1, workerUid = "u", workerName = "A", startedAt = 0L)
        assertTrue(e.isRunning)
        assertEquals(2.0, e.hours(nowMs = 2 * hour), 1e-9)
        assertEquals(24.0, e.hours(nowMs = 30 * hour), 1e-9)
    }
}
