package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.HoursCushion
import com.example.data.LaborEntryEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.CheckKind
import com.example.domain.PastJobs
import com.example.domain.QuoteLaborCheck
import com.example.domain.RoomPace
import com.example.domain.RoomPace.Ask
import com.example.domain.RoomPace.Kind
import com.example.ui.laborTaskOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomPaceTest {
    private fun line(id: Long, name: String, qty: Double, hours: Double, category: String = "Flooring", unit: String = "sq ft", sku: String? = null, job: Long = 1) =
        EstimateLineItemEntity(id = id, estimateId = job, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = 0.0, laborHours = hours, matchedSkuCode = sku)

    private fun book(sku: String, name: String, category: String, perUnit: Double, note: String = "Manual Entry") =
        PriceBookItemEntity(sku, name, category, "sq ft", 1.0, perUnit, 0L, note)

    private fun check(vararg lines: EstimateLineItemEntity, title: String = "", notes: String = "", book: List<PriceBookItemEntity> = emptyList(),
                      picks: Map<Long, RoomPace.Pick> = emptyMap(), rates: GlobalSettings = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0), okayed: Set<String> = emptySet(), pace: RoomPace.Numbers = RoomPace.Numbers()) =
        QuoteLaborCheck.check(lines.toList(), rates, book, emptyMap(), 0.0, okayed, RoomPace.spots(lines.toList(), title, notes, picks), picks, pace)!!

    private val plank = line(1, "Vinyl plank flooring", 100.0, 2.5)
    private val demo = line(9, "Tear out carpet and haul away", 100.0, 2.0, "Demo")
    private fun kind(title: String, notes: String = "", l: EstimateLineItemEntity = plank) = RoomPace.spots(listOf(l), title, notes)[l.id]?.kind

    @Test
    fun tellsABathroomFromABedroom() {
        assertEquals(Kind.OPEN, kind("Master bedroom floor"))
        assertEquals(Kind.TIGHT, kind("Hall bath remodel"))
        assertEquals(Kind.TIGHT, kind("Laundry room"))
        assertNull("both, so it asks", kind("Bedroom and bathroom floors"))
        assertNull(kind("Smith job"))
        assertNull("the title and the notes disagree", kind("Adding bathroom", "New bedroom in the basement"))
        assertEquals("the line's own words win", Kind.TIGHT, kind("Bedroom", l = plank.copy(itemName = "Vinyl plank, bathroom")))
        assertEquals("a product, not a room", Kind.OPEN, kind("Bedroom", l = line(1, "Kitchen & Bath paint", 100.0, 1.0, "Painting")))
        assertTrue("rooms don't matter to studs", RoomPace.spots(listOf(line(1, "2x4x8 stud", 30.0, 4.0, "Framing", "board")), "Bathroom", "").isEmpty())
        assertTrue(RoomPace.spots(listOf(demo), "Bathroom", "").isEmpty())
    }

    @Test
    fun readsTheRoomsFromTheWalkThrough() {
        val sheet = com.example.domain.WalkSheet(listOf(
            com.example.domain.WalkSheet.Room("Bathroom", "5x8, new vinyl plank floor"), com.example.domain.WalkSheet.Room("Bedroom", "12x14, paint the walls")
        ))
        val notes = com.example.domain.WalkNotes.put("", sheet)
        val paint = line(2, "Paint walls", 400.0, 5.0, "Painting")
        val spots = RoomPace.spots(listOf(plank, paint), "", notes)
        assertEquals(Kind.TIGHT, spots.getValue(1).kind)
        assertEquals("Bathroom", spots.getValue(1).room)
        assertEquals(Kind.OPEN, spots.getValue(2).kind)
    }

    @Test
    fun aTightRoomTakesLonger() {
        val b = listOf(book("A", "Vinyl plank flooring", "Flooring", 0.025))
        val l = plank.copy(matchedSkuCode = "A")
        assertNull("fine for a bedroom", check(l, demo, title = "Bedroom", book = b).lines.first { it.item.id == 1L }.bookHours)
        val bath = check(l, demo, title = "Bathroom", book = b).lines.first { it.item.id == 1L }
        assertEquals(3.5, bath.bookHours!!, 0.001)
        assertEquals("your Price Book has 2.5 hrs, 40% more for a tight room", bath.bookWhy)
        assertEquals(2.5, bath.hours, 0.0)
        assertEquals("his own number", 5.0, check(l, demo, title = "Bathroom", book = b, pace = RoomPace.Numbers(tightPct = 100.0)).lines.first { it.item.id == 1L }.bookHours!!, 0.001)
    }

    @Test
    fun plankWithoutPriceBookHoursGoesByTheSquareFoot() {
        // 336 sq ft at 8.5 hours, tear-out on its own line
        val floor = line(1, "Vinyl plank flooring", 336.0, 8.5)
        val open = check(floor, demo, title = "Bedroom")
        assertNull(open.lines.first { it.item.id == 1L }.bookHours)
        assertTrue(open.questions.isEmpty())
        assertEquals(11.76, check(floor, demo, title = "Bathroom").lines.first { it.item.id == 1L }.bookHours!!, 0.001)
        assertNull("nothing to go by for other work", check(line(1, "Ceramic tile", 50.0, 1.0, "Tile"), demo, title = "Bathroom").lines.first { it.item.id == 1L }.bookHours)
    }

    @Test
    fun newDrywallTakesThreeCoats() {
        val b = listOf(book("P", "Paint walls", "Painting", 11.2 / 784))
        val paint = line(2, "Paint walls", 784.0, 11.2, "Painting", sku = "P")
        val board = line(3, "1/2 in. drywall", 25.0, 16.0, "Drywall", "sheet")
        val r = check(paint, board, title = "Bedroom", book = b).lines.first { it.item.id == 2L }
        assertEquals(16.8, r.bookHours!!, 0.001)
        assertEquals("your Price Book has 11.2 hrs, 3 coats instead of 2", r.bookWhy)
        val primer = line(4, "Primer on new drywall", 784.0, 5.0, "Painting")
        assertNull("the primer line pays for the first coat", check(paint, board, primer, title = "Bedroom", book = b).lines.first { it.item.id == 2L }.bookHours)
        val asked = check(paint, title = "Bedroom", book = b)
        assertEquals(listOf(Ask.COATS), asked.questions.map { it.ask })
        assertEquals(CheckKind.ROOMS, asked.questions.single().trade)
        assertTrue(check(paint, title = "Bedroom", book = b, picks = mapOf(2L to RoomPace.Pick(coats = 2))).questions.isEmpty())
    }

    @Test
    fun asksOnlyWhatWouldChangeTheHours() {
        val q = check(plank, demo, title = "Smith job").questions
        assertEquals(listOf(Ask.ROOM), q.map { it.ask })
        assertEquals(CheckKind.FLOOR, q.single().trade)
        assertTrue("plenty of hours either way", check(plank.copy(laborHours = 6.0), demo, title = "Smith job").questions.isEmpty())
        assertTrue(check(plank, demo, title = "Smith job", picks = mapOf(1L to RoomPace.Pick(Kind.MIXED))).questions.isEmpty())
    }

    @Test
    fun hoursHeSetAreLeftAlone() {
        val okayed = check(plank, demo, title = "Bathroom", okayed = setOf(QuoteLaborCheck.okayKey(plank))).lines.first { it.item.id == 1L }
        assertTrue(okayed.okayed)
        assertNull(okayed.bookHours)
        val typed = GlobalSettings(hoursCushion = HoursCushion(10.0, mapOf(1L to 2.5)))
        assertNull(check(plank, demo, title = "Bathroom", rates = typed).lines.first { it.item.id == 1L }.bookHours)
        assertTrue(check(plank, demo, title = "Smith job", rates = typed).questions.isEmpty())
    }

    @Test
    fun asksAboutTearOutOnlyWithNoDemoOnTheQuote() {
        val r = check(plank, title = "Bedroom")
        assertEquals(listOf(Ask.TEAR_OUT), r.questions.map { it.ask })
        assertTrue(check(plank, demo, title = "Bedroom").questions.isEmpty())
        assertTrue(check(plank, line(5, "10-yard dumpster", 1.0, 2.0, "General", "each"), title = "Bedroom").questions.isEmpty())
        assertTrue(check(plank, title = "Bedroom", picks = mapOf(1L to RoomPace.Pick(tearOutAnswered = true))).questions.isEmpty())
        assertTrue(check(line(1, "Shower wall tile", 80.0, 12.0, "Tile"), title = "Bathroom").questions.isEmpty())
        val added = RoomPace.tearOutLine(listOf(plank), 1, 3.0)
        assertEquals(100.0, added.qty, 0.0)
        val after = check(plank, added.copy(id = 7), title = "Bedroom")
        assertTrue(after.questions.isEmpty())
        assertTrue("then the dump", after.dump!!.needsFee && after.dump!!.needsHours)
        assertEquals("225.00", r.totalWithTearOut(3.0).subtract(r.total).toPlainString())
    }

    @Test
    fun saysWhenPriceBookHoursMayBeAnOldGuess() {
        val l = line(1, "Vinyl plank flooring", 336.0, 8.5, sku = "A")
        fun unsure(note: String) = check(l, demo, title = "Bedroom", book = listOf(book("A", "Vinyl plank flooring", "Flooring", 8.0 / 110, note))).lines.first { it.item.id == 1L }
        assertEquals(24.44, unsure("Manual Entry").bookHours!!, 0.001)
        assertFalse(unsure("Manual Entry").bookUnsure)
        assertTrue(unsure("AI Estimate • local store price").bookUnsure)
    }

    @Test
    fun pastBathroomsPriceBathroomsAndTwoOfThemWin() {
        val hour = 3_600_000L
        fun done(id: Long, title: String) = EstimateEntity(id = id, projectTitle = title, status = "completed")
        fun old(job: Long) = line(job * 10, "Vinyl plank flooring", 100.0, 2.5, job = job)
        fun punch(job: Long, h: Double) = LaborEntryEntity(id = job, estimateId = job, workerUid = "w", workerName = "W", startedAt = 0, endedAt = (h * hour).toLong(), note = "")
        fun find(title: String) = PastJobs.find(1, listOf(plank), listOf(done(2, "Bedroom"), done(3, "Hall bath"), done(4, "Bathroom"), EstimateEntity(id = 1, projectTitle = title)),
            listOf(old(2), old(3), old(4)), emptyList(), listOf(punch(2, 2.5), punch(3, 4.0), punch(4, 5.0)), emptyList(), 100 * hour, ::laborTaskOf)
        assertEquals(2.5, find("Bedroom").lines.getValue(1).hours, 0.001)
        val bath = find("Bathroom")
        assertEquals(4.5, bath.lines.getValue(1).hours, 0.001)
        val r = check(plank, demo, title = "Bathroom")
        val l = r.lines.first { it.item.id == 1L }
        assertEquals(3.5, r.bookHours(l)!!, 0.001)
        assertNull(r.copy(past = bath).bookHours(l))
    }
}
