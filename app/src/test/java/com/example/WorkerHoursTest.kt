package com.example

import com.example.data.CloudClockPunch
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import com.example.domain.WorkerHours
import com.google.firebase.Timestamp
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerHoursTest {
    private val zone = TimeZone.getTimeZone("America/New_York")
    private val hour = 3_600_000L

    private fun at(month: Int, day: Int, h: Int, min: Int = 0, year: Int = 2026): Long =
        Calendar.getInstance(zone).apply { clear(); set(year, month - 1, day, h, min) }.timeInMillis

    private fun punch(uid: String, name: String, job: Long, start: Long, hours: Double, lunch: Int = 0) = LaborEntryEntity(
        estimateId = job, workerUid = uid, workerName = name, startedAt = start, endedAt = start + (hours * hour).toLong(), breakMinutes = lunch
    )

    private val week = at(12, 27, 0)
    private val title: (Long) -> String = { if (it == 1L) "Deck, back yard" else "Bathroom" }

    @Test
    fun weekStartsSundayAndRunsAcrossNewYear() {
        assertEquals(week, WorkerHours.weekStart(at(12, 29, 12), zone = zone))
        assertEquals(week, WorkerHours.weekStart(at(12, 27, 0), zone = zone))
        assertEquals(week, WorkerHours.weekStart(at(1, 5, 9, year = 2027), weeks = -1, zone = zone))
    }

    /** Same numbers as the web copy's test in web/test/hours.test.mjs. */
    @Test
    fun aDayHasWhoIsOnTheClockFirstAndClocksLeftRunningFromBefore() {
        val day = at(12, 29, 0)
        val now = at(12, 29, 13)
        fun open(uid: String, name: String, start: Long) = LaborEntryEntity(estimateId = 1, workerUid = uid, workerName = name, startedAt = start)
        val all = listOf(
            punch("a", "Ann", 1, at(12, 29, 7), 3.0), punch("m", "Mike", 1, at(12, 29, 5, 30), 4.0, lunch = 30), open("m", "Mike", at(12, 29, 10)),
            open("z", "Zed", at(12, 28, 7)), punch("a", "Ann", 1, at(12, 28, 7), 8.0)
        )
        val today = WorkerHours.day(all, day, now, zone)
        assertEquals(listOf(Triple("Mike", 6.5, true), Triple("Zed", 24.0, true), Triple("Ann", 3.0, false)), today.map { Triple(it.name, it.total, it.running != null) })
        assertEquals(day..at(12, 29, 18), WorkerHours.dayWindow(today, day, now, zone))
        assertEquals(at(12, 29, 5)..at(12, 29, 18), WorkerHours.dayWindow(today.filter { it.name != "Zed" }, day, now, zone))
        // Yesterday has the clock that started then, and not today's
        assertEquals(listOf("Zed" to 1, "Ann" to 1), WorkerHours.day(all, WorkerHours.dayStart(day, -1, zone), now, zone).map { it.name to it.entries.size })
    }

    @Test
    fun addsUpByWorkerJobAndDay() {
        val entries = listOf(
            punch("a", "Mike", 1, at(12, 28, 7), 8.5, lunch = 30),
            punch("a", "Mike", 1, at(12, 29, 7), 4.0),
            punch("a", "Mike", 2, at(12, 29, 12), 3.0),
            punch("b", "Ann", 2, at(1, 2, 22, year = 2027), 4.0), // past Saturday midnight: counts on the day it started
            punch("b", "Ann", 2, at(12, 26, 23), 2.0), // the week before
            punch("b", "Ann", 2, at(1, 3, 0, year = 2027), 2.0), // the week after
            LaborEntryEntity(estimateId = 1, workerUid = "c", workerName = "Zed", startedAt = at(12, 29, 7))
        )
        val w = WorkerHours.week(entries, week, title, zone)
        assertEquals(listOf("Ann", "Mike", "Zed"), w.map { it.name })
        assertEquals(4.0, w[0].total, 1e-9)
        assertEquals(15.0, w[1].total, 1e-9)
        assertEquals(listOf(0.0, 8.0, 4.0, 0.0, 0.0, 0.0, 0.0), w[1].jobs.first { it.estimateId == 1L }.days)
        assertTrue(w[2].onTheClock)
        assertEquals(0.0, w[2].total, 1e-9)
        assertEquals(
            listOf(WorkerHours.JobTotals("Deck, back yard", 12.0, 12.0, 10.0, estimateId = 1), WorkerHours.JobTotals("Bathroom", 7.0, 11.0, 0.0, estimateId = 2)),
            WorkerHours.byJob(w, entries, mapOf(1L to 10.0))
        )
        // Billing by the hour puts the clocked hours on the job as a line, which isn't a quote to go over
        assertEquals(
            WorkerHours.JobTotals("Deck, back yard", 12.0, 12.0, 0.0, timeAndMaterial = true, estimateId = 1),
            WorkerHours.byJob(w, entries, mapOf(1L to 10.0), setOf(1L)).first()
        )
        assertTrue(WorkerHours.isTimeAndMaterial(EstimateEntity(id = 1, isTimeAndMaterials = true)))
        assertTrue(WorkerHours.isTimeAndMaterial(EstimateEntity(id = 1, projectTitle = "T&M – Ann")))
        assertFalse(WorkerHours.isTimeAndMaterial(EstimateEntity(id = 1, projectTitle = "Deck")))
    }

    @Test
    fun aWeekWithAClockChangeKeepsItsDays() {
        val start = at(3, 8, 0) // clocks go forward this Sunday
        val w = WorkerHours.week(listOf(punch("a", "Mike", 1, at(3, 9, 0, 15), 2.0), punch("a", "Mike", 1, at(3, 14, 23), 1.0)), start, title, zone)
        assertEquals(listOf(0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0), w.single().jobs.single().days)
    }

    @Test
    fun spreadsheetQuotesCommasAndDefusesFormulas() {
        val w = WorkerHours.week(listOf(punch("a", "=Mike", 1, at(12, 28, 7), 8.0)), week, title, zone)
        assertEquals(
            "Worker,Job,Sun 12/27,Mon 12/28,Tue 12/29,Wed 12/30,Thu 12/31,Fri 1/1,Sat 1/2,Total\r\n" +
                "'=Mike,\"Deck, back yard\",0.00,8.00,0.00,0.00,0.00,0.00,0.00,8.00\r\n",
            WorkerHours.csv(w, week, zone)
        )
    }

    @Test
    fun theSameNameIsTheSameWorker() {
        assertEquals(WorkerHours.workerIdForName("Mike  Smith "), WorkerHours.workerIdForName("mike smith"))
    }

    @Test
    fun typedHoursStayInsideTheirDayAndThePast() {
        val day = at(12, 29, 0)
        assertEquals(day + 7 * hour to day + 15 * hour, WorkerHours.typedSpan(day, 8.0, day + 48 * hour))
        assertEquals(day + 4 * hour to day + 12 * hour, WorkerHours.typedSpan(day, 8.0, day + 12 * hour))
        assertEquals(day + 4 * hour to day + 24 * hour, WorkerHours.typedSpan(day, 20.0, day + 48 * hour))
        assertNull(WorkerHours.typedSpan(day, 8.0, day + 5 * hour))
        assertNull(WorkerHours.typedSpan(day, 0.0, day + 48 * hour))
    }

    @Test
    fun punchNotesShowThePlaceTheAnswerAndChanges() {
        val start = at(12, 29, 7)
        val e = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = start, endedAt = start + 8 * hour)
        fun rec(kind: String, atMs: Long) = CloudClockPunch(
            laborLocalId = 5, estimateLocalId = 1, kind = kind, atMs = atMs, gps = "ok", lat = 39.63, lng = -79.95, address = "12 High St",
            jobMiles = 0.02, createdAt = Timestamp(Date(atMs + 5000))
        )
        val inRec = rec("in", start)
        val out = rec("out", start + 8 * hour)
        fun warnings(entry: LaborEntryEntity, vararg r: CloudClockPunch) = WorkerHours.punchNotes(entry, r.toList(), zone).filter { it.warn }.map { it.text }

        assertEquals(listOf("In: 12 High St", "Out: 12 High St"), WorkerHours.punchNotes(e, listOf(inRec, out), zone).map { it.text })
        assertEquals(listOf("Time changed: they clocked in at 7:00 AM"), warnings(e.copy(startedAt = start - hour), inRec, out))
        assertEquals(listOf("Job changed after they clocked in"), warnings(e.copy(estimateId = 2), inRec, out))
        assertEquals(listOf("3.2 mi from the job. They said: Picking up materials"), warnings(e, inRec.copy(jobMiles = 3.24, reason = "Picking up materials"), out))
        val wrongPlace = inRec.copy(jobMiles = 465.0, reason = "71 mechanics st")
        assertEquals(emptyList<String>(), warnings(e, wrongPlace, out))
        assertTrue(WorkerHours.punchNotes(e, listOf(wrongPlace, out), zone).single { it.checkJob }.text.startsWith("The map put this job 465 mi away"))
        assertEquals(listOf("Out: no location, typed in later"), warnings(e, inRec))
        assertTrue(warnings(e, inRec.copy(createdAt = Timestamp(Date(start + hour))), out).single().contains("60 min after"))
        assertTrue(warnings(e, inRec.copy(gps = "denied", lat = null, lng = null), out).single().contains("blocked"))
        assertEquals(listOf(false), WorkerHours.punchNotes(e, emptyList(), zone).map { it.warn })
    }

    @Test
    fun thirtyFiveMinutesCanBeTypedAsATime() {
        assertEquals(listOf(35L, 35L, 75L, 30L, 480L), listOf("0:35", ":35", "1:15", "0.5", "8").map { Math.round(WorkerHours.hoursTyped(it)!! * 60) })
        listOf("", "0:75", "1:2", "abc", "1:2:3").forEach { assertNull(it, WorkerHours.hoursTyped(it)) }
    }

    /** Same rules as the web copy's test in web/test/hours.test.mjs. */
    @Test
    fun atLunchOnlyFromALunchPunchUntilTheyClockBackIn() {
        val start = at(12, 30, 7)
        val first = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = start, endedAt = start + 5 * hour)
        val back = first.copy(id = 6, startedAt = start + 5 * hour + 30 * 60_000L, endedAt = null)
        fun out(reason: String, atMs: Long = start + 5 * hour) = listOf(CloudClockPunch(laborLocalId = 5, kind = "out", atMs = atMs, reason = reason, gps = "ok", lat = 39.6, lng = -79.9, jobMiles = 0.02))
        fun worker(vararg e: LaborEntryEntity) = WorkerHours.day(e.toList(), at(12, 30, 0), at(12, 30, 13), zone).single()

        assertEquals(first.endedAt, WorkerHours.lunchSince(worker(first), out("Lunch")))
        assertEquals(first.endedAt, WorkerHours.lunchSince(worker(first), out("Lunch. The GPS is wrong")))
        assertNull(WorkerHours.lunchSince(worker(first), out("")))
        assertNull(WorkerHours.lunchSince(worker(first), out("Lunch", start)))
        assertNull(WorkerHours.lunchSince(worker(first, back), out("Lunch")))
        assertEquals(listOf(WorkerHours.PunchNote("Out for lunch")), WorkerHours.punchNotes(first, out("Lunch"), zone).filter { "unch" in it.text })

        assertEquals(first, WorkerHours.atLunch(listOf(first), "a", 5, at(12, 30, 13), zone))
        assertNull(WorkerHours.atLunch(listOf(first), "a", 0, at(12, 30, 13), zone))
        assertNull(WorkerHours.atLunch(listOf(first, back), "a", 5, at(12, 30, 13), zone))
        assertNull(WorkerHours.atLunch(listOf(first), "a", 5, at(12, 31, 7), zone))
    }
}
