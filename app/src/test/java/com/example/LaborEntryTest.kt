package com.example

import com.example.data.CloudLaborEntry
import com.example.data.LaborEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun savingARunningPunchCannotUndoAClockOut() {
        val open = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "u", workerName = "A", startedAt = hour, updatedAt = 9 * hour)
        assertFalse("endedAtMs" in CloudLaborEntry.updateMap("boss", open))
        assertEquals(0L, CloudLaborEntry.createMap("co", "u", open)["endedAtMs"])
        assertEquals(4 * hour, CloudLaborEntry.updateMap("boss", open.copy(endedAt = 4 * hour))["endedAtMs"])
        // The worker's clock-out lands even though the office fixed the start later, and an older copy doesn't
        assertTrue(CloudLaborEntry(localId = 5, endedAtMs = 8 * hour, clientUpdatedAtMs = 8 * hour).replaces(open))
        assertFalse(CloudLaborEntry(localId = 5, clientUpdatedAtMs = 8 * hour).replaces(open))
        assertFalse(CloudLaborEntry(localId = 5, endedAtMs = 7 * hour, clientUpdatedAtMs = 8 * hour).replaces(open.copy(endedAt = 8 * hour)))
    }

    @Test
    fun runningEntry_countsUpToNow_andCapsAt24h() {
        val e = LaborEntryEntity(estimateId = 1, workerUid = "u", workerName = "A", startedAt = 0L)
        assertTrue(e.isRunning)
        assertEquals(2.0, e.hours(nowMs = 2 * hour), 1e-9)
        assertEquals(24.0, e.hours(nowMs = 30 * hour), 1e-9)
    }
}
