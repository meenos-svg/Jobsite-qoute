package com.example

import com.example.data.CalendarEventEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.domain.CalendarItem
import com.example.domain.CalendarPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class CalendarPlannerTest {
    private val utcDec10 = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, Calendar.DECEMBER, 10) }.timeInMillis
    private fun local(h: Int, m: Int) = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 10, h, m) }.timeInMillis
    private val now = local(0, 0) - 3L * CalendarPlanner.DAY_MS

    private val job = EstimateEntity(id = 5, projectTitle = "Bath remodel", status = EstimateStatus.WON_IN_PROGRESS.wireValue, scheduledDateMs = utcDec10)

    @Test
    fun jobStart_usesScheduledDayAtChosenTime() {
        assertEquals(local(7, 30), CalendarPlanner.jobStartLocalMs(utcDec10, 7, 30))
    }

    @Test
    fun onlyPickedPeopleGetReminders() {
        val jobReminder = CalendarEventEntity(
            id = 1, kind = CalendarEventEntity.KIND_JOB, estimateId = 5, title = "Job start",
            startMs = local(7, 30) - 20 * CalendarPlanner.DAY_MS, // only the time of day matters
            reminderMinutes = 60, notifyUids = "alice"
        )
        val meeting = CalendarEventEntity(id = 2, title = "Site visit", startMs = local(14, 0), reminderMinutes = 30, notifyUids = "bob,alice")
        val forAlice = CalendarPlanner.plan(listOf(job), listOf(jobReminder, meeting), "alice", 7, now)
        val forBob = CalendarPlanner.plan(listOf(job), listOf(jobReminder, meeting), "bob", 7, now)
        val forCarl = CalendarPlanner.plan(listOf(job), listOf(jobReminder, meeting), "carl", 7, now)
        assertEquals(listOf("job_5", "evt_2"), forAlice.map { it.key })
        assertEquals(local(6, 30), forAlice.first().triggerAtMs)
        assertEquals(listOf("evt_2"), forBob.map { it.key })
        assertTrue(forCarl.isEmpty())
    }

    @Test
    fun calendarItems_includeJobsMeetingsAndExpiringQuotes() {
        val sent = EstimateEntity(id = 6, status = EstimateStatus.PROPOSAL_SENT.wireValue, updatedAt = now)
        val meeting = CalendarEventEntity(id = 2, title = "Site visit", startMs = local(14, 0))
        val items = CalendarPlanner.items(listOf(job, sent), listOf(meeting), 7)
        assertEquals(1, items.count { it is CalendarItem.JobStart })
        assertEquals(1, items.count { it is CalendarItem.Meeting })
        assertEquals(1, items.count { it is CalendarItem.QuoteExpires })
        assertEquals(local(7, 0), items.filterIsInstance<CalendarItem.JobStart>().single().startMs)
    }

    @Test
    fun walkthroughReminder_namesTheClient() {
        val walk = CalendarEventEntity(
            id = 3, kind = CalendarEventEntity.KIND_WALKTHROUGH, title = "Jane Smith", location = "12 Main St",
            startMs = local(10, 0), reminderMinutes = 60, notifyUids = "alice"
        )
        val planned = CalendarPlanner.plan(emptyList(), listOf(walk), "alice", 7, now).single()
        assertEquals("Estimate walkthrough: Jane Smith", planned.title)
        assertEquals(local(9, 0), planned.triggerAtMs)
        val items = CalendarPlanner.items(emptyList(), listOf(walk), 7)
        assertTrue((items.single() as CalendarItem.Meeting).event.isWalkthrough)
    }
}
