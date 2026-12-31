package com.example

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.data.ScannedReceiptItem
import com.example.domain.DailyLog
import com.example.domain.DailyLog.Key
import com.example.domain.DailyLog.Question
import com.example.domain.MaterialUse
import com.example.domain.OverheadReceipts
import com.example.domain.ReceiptWords
import com.example.domain.WeeklyLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyLogTest {
    private val hour = 3_600_000L
    private val day = "2026-12-29"
    private val start = DailyLog.dayStart(day)
    private val deck = EstimateEntity(id = 1, projectTitle = "Back deck", jobAddress = "7 Sample Rd", status = "won_in_progress")
    private val bath = EstimateEntity(id = 2, projectTitle = "Bathroom", status = "won_in_progress")
    private val walk = EstimateEntity(id = 3, projectTitle = "Kitchen quote", status = "draft")
    private val drywall = EstimateLineItemEntity(estimateId = 1, category = "Drywall", itemName = "Drywall 1/2 4x8", qty = 20.0, unit = "sheet", wastePct = 0.0, unitMaterialCost = 15.0, laborHours = 0.0)
    private val screws = drywall.copy(itemName = "Drywall screws", qty = 2.0, unit = "box")
    private val labor = drywall.copy(itemName = "Hang drywall", qty = 1.0, unit = "job", unitMaterialCost = 0.0, laborHours = 8.0)
    private val stud = drywall.copy(itemName = "2x4x8 stud", qty = 50.0, unit = "each")
    private val lines = listOf(drywall, screws, labor, stud)

    private fun punch(who: String, job: Long, from: Double, to: Double?, note: String = "", lunch: Int = 0) = LaborEntryEntity(
        estimateId = job, workerUid = who, workerName = who, startedAt = start + (from * hour).toLong(),
        endedAt = to?.let { start + (it * hour).toLong() }, note = note, breakMinutes = lunch
    )

    private fun jobs(
        punches: List<LaborEntryEntity> = emptyList(), receipts: List<JobReceiptEntity> = emptyList(), notes: List<OfflineQuickNoteEntity> = emptyList(),
        saved: Map<Key, String> = emptyMap(), on: String = day
    ) = DailyLog.jobs(on, listOf(bath, deck, walk), punches, lines, emptyList(), receipts, emptyList(), notes, emptyList(), mapOf(1L to 10.0), saved, start + 17 * hour)

    @Test
    fun everyJobWorkedThatDayIsInTheLogAndOnlyThose() {
        val note = OfflineQuickNoteEntity(estimateId = 3, noteText = "Measured the kitchen", createdAt = start + 9 * hour)
        assertEquals(listOf("Back deck", "Bathroom"), jobs(listOf(punch("Mike", 1, 8.0, 12.0), punch("Mike", 2, 13.0, 16.0)), notes = listOf(note)).map { it.title })
        assertEquals(emptyList<String>(), jobs(listOf(punch("Mike", 1, -20.0, -16.0))).map { it.title })
        assertEquals(listOf("Bathroom"), jobs(saved = mapOf(Key(day, 2, null) to "1")).map { it.title })
        assertEquals(listOf("Bathroom"), jobs(notes = listOf(note.copy(estimateId = 2))).map { it.title })
    }

    @Test
    fun hoursTakeLunchOutAndStopAtMidnight() {
        val job = jobs(listOf(punch("Sam", 1, 8.0, 16.0, lunch = 30), punch("Ann", 1, -2.0, 1.0), punch("Joe", 1, 15.0, null))).single()
        assertEquals("Ann 1.00, Joe 2.00 (still on the clock), Sam 7.50", DailyLog.crewText(job))
        assertEquals("12.50 of 10.00 quoted (2.50 over)", DailyLog.hoursText(job))
    }

    @Test
    fun itCantBeSentUntilEveryQuestionHasAnAnswer() {
        val worked = jobs(listOf(punch("Mike", 1, 8.0, 12.0)))
        val saved = mutableMapOf<Key, String>()
        assertFalse(DailyLog.canSend(day, emptyList(), saved))
        // Mike clocked in, so nobody is asked who was there
        assertEquals(Question.entries - Question.CREW, DailyLog.unanswered(day, worked, saved).map { it.second })
        worked[0].questions.dropLast(1).forEach { saved[Key(day, 1, it)] = DailyLog.NONE }
        saved[Key(day, 1, Question.VISITORS)] = "  "
        saved[Key(day, 1, Question.EXTRA)] = DailyLog.NONE
        assertFalse(DailyLog.canSend(day, worked, saved))
        saved[Key(day, 1, Question.VISITORS)] = "Rough-in passed"
        assertTrue(DailyLog.canSend(day, worked, saved))
        // Another job on the day has its own questions, and this one has to ask who was there
        val both = jobs(listOf(punch("Mike", 1, 8.0, 12.0)), saved = mapOf(Key(day, 2, null) to "1"))
        assertEquals(Question.entries.toList(), DailyLog.unanswered(day, both, saved).map { it.second })
    }

    @Test
    fun reportHasTheAnswersAndOnlyTheReceiptTotal() {
        val receipt = JobReceiptEntity(estimateId = 1, vendorName = "Lowe's", receiptDate = day, totalAmount = 1234.5, itemsSummary = "20 sheet × Drywall 1/2 4x8 ($15.00)\n2 box × Screws ($1,009.98)")
        val punches = listOf(punch("Mike", 1, 8.0, 12.0, note = "Drywall — hung the ceiling"), punch("Mike", 2, 13.0, 15.0, note = "Added manually"))
        val saved = mapOf(
            Key("2026-12-28", 1, Question.MATERIALS) to "9 sheets of drywall", Key("2026-12-30", 1, Question.MATERIALS) to "9 sheets of 1/2 drywall",
            Key(day, 1, Question.MATERIALS) to "12 sheets of 1/2 drywall", Key(day, 1, Question.WEATHER) to DailyLog.LOOKED_UP + "Rain, high 41, low 33",
            Key(day, 1, Question.WORK) to DailyLog.NONE, Key(day, 1, Question.PROBLEMS) to "Soft subfloor", Key(day, 2, Question.WORK) to DailyLog.NONE
        ).let { it + (Key("2026-12-28", 1, Question.MATERIALS) to "9 sheets of 1/2 drywall") }
        val text = DailyLog.report("PPM Construction LLC", day, jobs(punches, listOf(receipt)), saved)
        listOf(
            "Daily log: Tue, Dec 29, 2026", "2 jobs, 1 on the clock, 6.00 hours", "BACK DECK\n7 Sample Rd\nWeather: Rain, high 41, low 33\nCrew: Mike 4.00",
            "Work done: Mike: Drywall — hung the ceiling", "- Against the quote: Drywall 1/2 4x8: 21 of 20 sheet used so far, 1 over",
            "- Receipt from Lowe's, $1,234.50 total\n  - 20 sheet × Drywall 1/2 4x8\n  - 2 box × Screws", "Problems or delays: Soft subfloor", "Work done: No work done"
        ).forEach { assertTrue("Missing \"$it\" in:\n$text", text.contains(it)) }
        assertEquals(1, text.count { it == '$' })
        assertFalse(text.contains("[none]") || text.contains("[auto]") || text.contains("Added manually"))
    }

    @Test
    fun receiptsSayInPlainWordsWhatWasBought() {
        fun item(name: String, unit: String, cost: Double, plain: String) = ScannedReceiptItem("", name, "General", 2.0, unit, cost, plainWords = plain)
        val screws = item("GRK R4 9x3-1/8", "box", 1035.98, "screws for\nwood framing.")
        assertEquals("2 box × GRK R4 9x3-1/8 ($1,035.98) = screws for wood framing", ReceiptWords.line(screws))
        val items = listOf(screws, item("Tarp", "", 9.0, "tarp"), item("2x6x8 PT", "board", 8.5, "")).joinToString("\n", transform = ReceiptWords::line)
        assertEquals("2 box × GRK R4 9x3-1/8 ($1,035.98)\n2 ea × Tarp ($9.00)\n2 board × 2x6x8 PT ($8.50)", ReceiptWords.withoutMeanings(items))
        val receipt = JobReceiptEntity(estimateId = 1, vendorName = "Lowe's", receiptDate = day, totalAmount = 90.0, itemsSummary = items, notes = "Screws and lumber for the deck frame, $90.00")
        val blades = OverheadReceipts.list(listOf(OverheadReceipts.record("Harbor Freight", day, 20.0, "Saw blades\n" + ReceiptWords.overheadLine(item("Diablo D0760", "ea", 10.0, "blade for cutting wood")), 5L)))
        val text = DailyLog.report("PPM", day, jobs(receipts = listOf(receipt)), emptyMap(), overhead = blades)
        assertTrue(text, text.contains("- Receipt from Lowe's, $90.00 total: Screws and lumber for the deck frame,\n  - 2 box × GRK R4 9x3-1/8 = screws for wood framing\n  - 2 ea × Tarp\n  - 2 board × 2x6x8 PT\n"))
        assertTrue(text, text.endsWith("NOT FOR A JOB\n- Receipt from Harbor Freight, $20.00 total\n  - Saw blades\n  - 2 × Diablo D0760 = blade for cutting wood"))
        assertEquals(2, text.count { it == '$' })
        val week = WeeklyLog.report("PPM", WeeklyLog.days(day), emptyMap(), emptyMap(), overhead = blades)
        assertTrue(week, week.contains("NOT FOR A JOB\n- Tue: Receipt from Harbor Freight, $20.00 total\n  - Saw blades"))
        // A day with nothing but a receipt for the shop can still go out
        assertTrue(DailyLog.canSend(day, emptyList(), emptyMap(), overhead = blades))
        assertFalse(DailyLog.canSend(day, emptyList(), emptyMap()))
    }

    @Test
    fun extraWorkCountsOnlyOnceItsFlaggedForTheOffice() {
        val co = ChangeOrderEntity(id = 4, estimateId = 1, coNumber = "CO-1", title = "Move the outlet", reasonNote = "Move the outlet", createdAt = start + 10 * hour)
        fun day(vararg cos: ChangeOrderEntity, tm: Boolean = false) = DailyLog.jobs(
            day, listOf(deck.copy(isTimeAndMaterials = tm)), listOf(punch("Mike", 1, 8.0, 12.0)), lines, cos.toList(), emptyList(), emptyList(), emptyList(), emptyList(), mapOf(1L to 10.0), emptyMap(), start + 17 * hour
        ).single()
        val key = Key(day, 1, Question.EXTRA)
        assertFalse(DailyLog.isAnswered(day, day(), Question.EXTRA, mapOf(key to "Move the outlet")))
        assertTrue(DailyLog.isAnswered(day, day(co), Question.EXTRA, mapOf(key to DailyLog.NONE)))
        fun report(vararg cos: ChangeOrderEntity) = DailyLog.report("", day, listOf(day(*cos)), mapOf(key to DailyLog.NONE))
        assertTrue(report(co).contains("Extra work: CO-1 Move the outlet: needs a yes or no from the office\n"))
        assertTrue(report(co.copy(status = "approved")).contains("Extra work: CO-1 Move the outlet: approved\n"))
        // A no shows up on the day it was given, too
        val no = co.copy(status = "declined", createdAt = start - 30 * hour, updatedAt = start + 11 * hour)
        assertTrue(report(no).contains("Extra work: CO-1 Move the outlet: the office said no\n"))
        assertTrue(report().contains("Extra work: No extra work"))
        // Time and material: nothing is extra and there's no quote to go over
        val tm = day(tm = true)
        assertFalse(Question.EXTRA in tm.questions)
        assertEquals("4.00", DailyLog.hoursText(tm))
        assertTrue(tm.quote.isEmpty())
    }

    @Test
    fun theWeekAddsUpItsDaysByJob() {
        val monday = "2026-12-28"
        val co = ChangeOrderEntity(id = 4, estimateId = 1, coNumber = "CO-1", title = "Move the outlet", createdAt = start - 14 * hour, updatedAt = start + 9 * hour, status = "declined")
        val receipt = JobReceiptEntity(estimateId = 1, vendorName = "Lowe's", receiptDate = monday, itemsSummary = "2 box × Screws ($9.98)")
        val punches = listOf(punch("Mike", 1, -16.0, -8.0, note = "Framing"), punch("Mike", 1, 8.0, 12.0), punch("Sam", 2, 8.0, 12.0), punch("Sam", 1, -100.0, -99.0))
        val days = WeeklyLog.days(day)
        assertEquals("2026-12-27" to "2027-01-02", days.first() to days.last())
        val saved = mutableMapOf(Key(monday, 1, Question.MATERIALS) to "12 sheets of 1/2 drywall", Key(day, 1, Question.MATERIALS) to "9 sheets of 1/2 drywall", Key(day, 1, Question.PROBLEMS) to "Soft subfloor")
        fun week() = days.associateWith { d -> DailyLog.jobs(d, listOf(bath, deck, walk), punches, lines, listOf(co), listOf(receipt), emptyList(), emptyList(), emptyList(), mapOf(1L to 10.0), saved, start + 17 * hour) }
        assertEquals(listOf(monday to 6, day to 12), WeeklyLog.unfinished(week(), saved))
        assertFalse(WeeklyLog.canSend(week(), saved))
        days.forEach { d -> DailyLog.unanswered(d, week().getValue(d), saved).forEach { (j, q) -> saved[Key(d, j.id, q)] = DailyLog.NONE } }
        assertTrue(WeeklyLog.canSend(week(), saved))
        val text = WeeklyLog.report("PPM Construction LLC", days, week(), saved)
        listOf(
            "Weekly log: Sun, Dec 27 to Sat, Jan 2, 2027", "2 jobs, 16.00 hours",
            "BACK DECK\n7 Sample Rd\nCrew: Mike 12.00\nHours this week: 12.00\nHours on the job so far: 13.00 of 10.00 quoted (3.00 over)\nWork done:\n- Mon: Mike: Framing\n",
            "- Mon: 12 sheets of 1/2 drywall\n- Tue: 9 sheets of 1/2 drywall\n- Against the quote: Drywall 1/2 4x8: 21 of 20 sheet used so far, 1 over",
            "- Mon: Receipt from Lowe's\n  - 2 box × Screws\n", "Extra work:\n- CO-1 Move the outlet: the office said no\nProblems or delays:\n- Tue: Soft subfloor", "BATHROOM\nCrew: Sam 4.00"
        ).forEach { assertTrue("Missing \"$it\" in:\n$text", text.contains(it)) }
        assertEquals(1, Regex("CO-1").findAll(text).count())
        assertFalse(text.contains("$") || text.contains("[none]"))
    }

    @Test
    fun officeAndYardTimeShowOnTheirOwnAndNeverHoldUpTheLog() {
        val office = EstimateEntity.OFFICE_ID
        val yard = EstimateEntity.YARD_ID
        val punches = listOf(
            punch("Mike", yard, 6.5, 7.0, note = "Loading tools"), punch("Mike", 1, 7.0, 11.0), punch("Mike", office, 12.0, 12.5, note = "Meeting — Schedule"),
            punch("Sam", yard, 6.5, 7.0, note = "Added manually"), punch("Ann", office, -16.0, -15.0, note = "Shop")
        )
        val now = start + 17 * hour
        val off = DailyLog.offJob(day, punches, now)
        assertEquals(listOf(office to "Mike 0.50, Meeting: Schedule", yard to "Mike 0.50, Loading tools", yard to "Sam 0.50"), off.map { it.jobId to it.text })
        val text = DailyLog.report("", day, jobs(punches), emptyMap(), off)
        listOf("1 job, 2 on the clock, 5.50 hours\nHours by person: Mike 5.00, Sam 0.50\n", "\n\nOFFICE\n- Mike 0.50, Meeting: Schedule\n\nYARD\n- Mike 0.50, Loading tools\n- Sam 0.50")
            .forEach { assertTrue("Missing \"$it\" in:\n$text", text.contains(it)) }
        // Only office time that day: nothing to answer, so it can go
        assertTrue(DailyLog.canSend(day, emptyList(), emptyMap(), off))
        val days = WeeklyLog.days(day)
        val week = days.associateWith { DailyLog.offJob(it, punches, now) }
        assertTrue(WeeklyLog.canSend(days.associateWith { emptyList() }, emptyMap(), week))
        assertFalse(WeeklyLog.canSend(days.associateWith { jobs(punches, on = it) }, emptyMap(), week))
        val weekly = WeeklyLog.report("", days, days.associateWith { emptyList() }, emptyMap(), week)
        assertTrue(weekly, weekly.contains("Hours by person: Ann 1.00, Mike 1.00, Sam 0.50\n\nOFFICE: 1.50 hours\n- Mon: Ann 1.00, Shop\n- Tue: Mike 0.50, Meeting: Schedule\n\nYARD: 1.00 hours\n- Tue: Mike 0.50, Loading tools"))
    }

    @Test
    fun receiptsGoOnTheDayPrintedOnThem() {
        val r = JobReceiptEntity(estimateId = 1, vendorName = "Lowe's", createdAt = start + hour)
        assertEquals("2026-12-28", DailyLog.receiptDay(r.copy(receiptDate = "12/28/2026")))
        assertEquals("2026-12-28", DailyLog.receiptDay(r.copy(receiptDate = "12/28/26")))
        assertEquals(day, DailyLog.receiptDay(r.copy(receiptDate = "Dec 2?")))
        assertEquals(day, DailyLog.receiptDay(r.copy(receiptDate = "13/45/2026")))
    }

    @Test
    fun materialsOnlyCountWhenTheyClearlyFitOneQuoteLine() {
        val quote = MaterialUse.quoteItems(lines, emptyList())
        assertEquals(listOf("Drywall 1/2 4x8", "Drywall screws", "2x4x8 stud"), quote.map { it.name })
        fun counts(text: String) = MaterialUse.counts(text, quote).map { (item, n) -> item.name to n }
        assertEquals(listOf("Drywall 1/2 4x8" to 12.0, "Drywall screws" to 1.0, "2x4x8 stud" to 6.0), counts("We used 12 sheets of 1/2\" drywall, a box of drywall screws and six 2x4x8 studs."))
        assertEquals(listOf("Drywall 1/2 4x8" to 14.0), counts("Drywall 1/2 4x8: 12\n2 1/2 drywall"))
        // Could be the sheets or the screws; feet of stud isn't a count of studs; no count at all; not on the quote
        listOf("12 drywall", "10 ft 2x4x8 stud", "some 2x4x8 studs", "3 buckets of mud", DailyLog.NONE).forEach { assertEquals(it, emptyList<Any>(), counts(it)) }
    }

    @Test
    fun pickingAQuoteItemReplacesTheWordsBeingTyped() {
        val quote = MaterialUse.quoteItems(lines, emptyList())
        assertEquals(listOf("Drywall 1/2 4x8", "Drywall screws"), MaterialUse.suggestions("3 buckets of mud, 12 sheets of dry", quote).map { it.name })
        assertEquals("3 buckets of mud\nDrywall 1/2 4x8: 12", MaterialUse.pick("3 buckets of mud, 12 sheets of dry", quote[0], quote))
        assertEquals("Drywall 1/2 4x8: 12\n2x4x8 stud: ", MaterialUse.pick("Drywall 1/2 4x8: 12", quote[2], quote))
        assertEquals(listOf("Drywall screws", "2x4x8 stud"), MaterialUse.suggestions("Drywall 1/2 4x8: 12", quote).map { it.name })
        assertEquals("2x4x8 stud: ", MaterialUse.pick("", quote[2], quote))
    }

    @Test
    fun savedKeysReadBack() {
        listOf(Key(day, 5, Question.WORK), Key(day, 5, null)).forEach { assertEquals(it, Key.parse(it.encode())) }
        assertEquals(null, Key.parse("junk"))
        assertEquals(null, Key.parse("$day|5|GONE"))
    }
}
