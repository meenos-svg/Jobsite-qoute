package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.DeckCheckResult
import com.example.domain.RoomPlan
import com.example.domain.RoomTakeoff
import com.example.domain.WalkBuilder
import com.example.domain.WalkNotes
import com.example.domain.WalkNumbers
import com.example.domain.WalkResult
import com.example.domain.WalkSheet
import com.example.domain.WalkSheet.F
import com.example.domain.WalkSheet.Task
import com.example.domain.WalkTalk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkThroughTest {
    private fun room(name: String, tasks: Set<Task>, vararg b: Pair<F, String>) = WalkSheet.Room(name, tasks, b.associate { it.first.name to it.second })
    private val yes = WalkSheet.YES
    private fun apply(lines: List<EstimateLineItemEntity>, r: WalkResult) = ApplyFixes.apply(lines, DeckCheckResult(r.additions, r.updates))
    private fun WalkResult.qty(part: String) = additions.filter { it.itemName.contains(part) }.sumOf { it.qty }

    /** The job he was handed: framing and drywall. */
    private val job = WalkSheet(listOf(
        room("Bedroom", setOf(Task.FRAMING, Task.DRYWALL), F.SIZE to "12x14", F.HEIGHT to "8", F.DOORS to "1", F.WINDOWS to "1", F.WALL_FT to "12", F.WALL_OPENINGS to "1",
            F.STUD to "2x4", F.DW_WALLS to yes, F.DW_CEILING to yes, F.DW_HOURS to "16")
    ))

    @Test
    fun framingAndDrywallGetCounted() {
        val r = WalkBuilder.build(job)
        assertEquals(emptyList<String>(), r.needed)
        // 12 ft at 16 in: 9 + 1, + 4 for the opening, + 2 for the corner = 16, + 10% = 18
        assertEquals(18.0, r.qty("Stud"), 0.0)
        assertEquals(1.0, r.qty("Header"), 0.0)
        // same as the drywall check: 548 sq ft of board
        val t = RoomTakeoff.compute(r.roomPlan!!)
        assertEquals(380.0, t.boardWallSqFt, 0.01); assertEquals(168.0, t.boardCeilingSqFt, 0.01)
        assertEquals(0, t.wallPaintGal)
        assertEquals(16.0, r.additions.single { it.itemName.startsWith("Labor: tape") }.laborHours, 0.0)
        assertTrue(r.scope, r.scope.contains("Frame 12 ft of new wall, 8 ft high, 2x4 studs at 16 in on center, with 1 framed opening"))
        assertTrue(r.scope, r.scope.contains("Hang, tape and finish new drywall on walls and ceiling"))
    }

    @Test
    fun blanksAreListedNotGuessed() {
        val r = WalkBuilder.build(WalkSheet(listOf(room("Kitchen", setOf(Task.FRAMING, Task.DRYWALL, Task.PAINT), F.WALL_FT to "about ten", F.DW_WALLS to yes, F.PT_WALLS to yes))))
        val all = r.needed.joinToString("\n")
        listOf("room size", "wall height", "2x4 or 2x6", "can't read \"about ten\"", "tape and finish hours", "paint hours").forEach { assertTrue("$it in $all", all.contains(it)) }
        assertTrue(r.additions.all { it.itemName.startsWith("Labor: ") && WalkBuilder.NO_HOURS in it.verificationNote })
        assertNull(r.roomPlan); assertNull(r.framePlan)
    }

    @Test
    fun addingTwiceChangesNothingAndABiggerRoomRaisesTheSameLines() {
        val full = WalkSheet(listOf(job.rooms[0],
            room("Bathroom", setOf(Task.TEAR_OUT, Task.OPENINGS, Task.FLOOR, Task.PAINT), F.SIZE to "5x8", F.HEIGHT to "8", F.DOORS to "1", F.WINDOWS to "0", F.TEAR_WHAT to "old tile", F.TEAR_HOURS to "6",
                F.NEW_DOORS to "1", F.DOOR_WIDTH to "30", F.DOOR_KIND to "interior", F.HANG_HOURS to "2", F.FLOOR_KIND to "tile", F.FLOOR_HOURS to "8", F.PT_WALLS to yes, F.PT_HOURS to "5"),
            room("Hall", setOf(Task.FRAMING), F.HEIGHT to "8", F.WALL_FT to "10", F.STUD to "2x6"))).with(WalkSheet.Job.HAUL, "Dumpster").with(WalkSheet.Job.HAUL_COST, "450")
        val r = WalkBuilder.build(full)
        assertTrue(r.additions.any { it.itemName.contains("2-in x 6-in") } && r.additions.any { it.itemName.contains("2-in x 4-in") })
        val once = apply(emptyList(), r)
        val again = WalkBuilder.build(full, once)
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(DeckCheckResult(again.additions, again.updates)))
        val bigger = WalkBuilder.build(full.withRoom(0, full.rooms[0].with(F.SIZE, "20x24").with(F.DW_HOURS, "30")), once)
        assertEquals(emptyList<String>(), bigger.additions.map { it.itemName })
        assertTrue(bigger.updates.any { it.itemName.contains("Drywall Panel") && it.newQty > it.oldQty })
        assertEquals(30.0, bigger.updates.single { it.itemName.startsWith("Labor: tape") }.newLaborHours, 0.0)
        assertEquals(once.size, apply(once, bigger).size)
    }

    @Test
    fun aDoorIsNeverPricedFromTheWrongItem() {
        val s = WalkSheet(listOf(room("Hall", setOf(Task.OPENINGS), F.NEW_DOORS to "2", F.DOOR_WIDTH to "32", F.DOOR_KIND to "interior", F.HANG_HOURS to "4")))
        fun book(name: String) = listOf(PriceBookItemEntity("1", name, "Doors", "each", 140.0, 1.0))
        assertEquals(1, WalkBuilder.build(s, priceBook = book("36-in x 80-in Prehung Interior Door")).unpriced.size)
        val r = WalkBuilder.build(s, priceBook = book("32-in x 80-in Prehung Interior Door Primed"))
        assertEquals(0, r.unpriced.size); assertEquals(140.0, r.additions.first { it.itemName.contains("Prehung") }.unitMaterialCost, 0.0)
        // his own door line under another name already covers it
        val his = listOf(EstimateLineItemEntity(id = 9, estimateId = 1, category = "Doors", itemName = "32 in x 80 in Prehung Interior Door 6-Panel", qty = 2.0, unit = "each", wastePct = 0.0, unitMaterialCost = 99.0, laborHours = 2.0))
        assertTrue(WalkBuilder.build(s, his).additions.none { it.itemName.contains("Prehung") })
    }

    @Test
    fun patchesAndNewWallNeedNoRoomSize() {
        val r = WalkBuilder.build(WalkSheet(listOf(room("Hall", setOf(Task.FRAMING, Task.DRYWALL), F.HEIGHT to "8", F.WALL_FT to "10", F.STUD to "2x4", F.DW_NEW_WALL to yes, F.DW_PATCH to "40", F.DW_HOURS to "8"))))
        assertEquals(emptyList<String>(), r.needed)
        assertEquals(200.0, r.roomPlan!!.rooms.single().patchSqFt, 0.0)
        assertEquals(7.0, r.qty("Drywall Panel"), 0.0) // 200 + 10% = 220 / 32
        assertEquals(r.roomPlan, RoomPlan.parse(r.roomPlan.encode()))
    }

    @Test
    fun numbersReadTheWayTheyreSaid() {
        assertEquals(12.5, WalkNumbers.feet("12'6\"")!!, 0.001); assertEquals(12.5, WalkNumbers.feet("12 ft 6 in")!!, 0.001)
        assertEquals(12.5, WalkNumbers.feet("twelve and a half feet")!!, 0.001); assertEquals(22.0, WalkNumbers.feet("twenty two")!!, 0.0)
        assertEquals(12.0 to 14.0, WalkNumbers.size("twelve by fourteen")); assertEquals(12.0 to 14.5, WalkNumbers.size("12’ × 14’6”"))
        assertEquals(36 to 60, WalkNumbers.inches("36 x 60 in"))
        listOf("1214", "about 12", "12x", "big").forEach { assertNull(it, WalkNumbers.size(it)) }
        assertNull(WalkNumbers.count("2.5")); assertEquals(1200.0, WalkNumbers.number("\$1,200")!!, 0.0)
    }

    @Test
    fun savesAndReloads() {
        val s = job.addRoom("Bathroom").addRoom("Bathroom").with(WalkSheet.Job.COATS, "3").let {
            it.withRoom(1, it.rooms[1].copy(notes = "line one\nline\ttwo \\n back\\slash", extras = listOf(WalkSheet.Extra("Tub", "60 in alcove")))) }
        assertEquals("Bathroom 2", s.rooms[2].name)
        val back = WalkSheet.parse(s.encode())
        assertEquals(s.copy(rooms = emptyList()), back.copy(rooms = emptyList()))
        assertEquals("line one\nline two \\n back\\slash", back.rooms[1].notes)
        assertEquals(s.rooms[0], back.rooms[0]); assertEquals(s.rooms[1].extras, back.rooms[1].extras)
        val r = WalkBuilder.build(s)
        val notes = WalkNotes.put("His own note", s, r)
        assertEquals(notes, WalkNotes.put(notes, s, r))
        assertTrue(notes.startsWith("His own note") && notes.contains("Tub: 60 in alcove"))
    }

    // ---- talking ----

    private fun say(vararg t: String): WalkTalk.Result {
        var r = WalkTalk.Result(WalkSheet(), -1, emptyList())
        t.forEach { r = WalkTalk.fill(r.sheet, r.room, it) }
        return r
    }

    @Test
    fun talkingFillsTheRightBoxes() {
        val s = say("Kitchen is twelve by fourteen with eight foot ceilings, one door and two windows, tear out the old plaster and hang drywall on the walls and ceiling").sheet
        val k = s.rooms.single()
        assertEquals("Kitchen", k.name)
        assertEquals("12 x 14", k[F.SIZE]); assertEquals("8", k[F.HEIGHT]); assertEquals("1", k[F.DOORS]); assertEquals("2", k[F.WINDOWS])
        assertEquals("old plaster", k[F.TEAR_WHAT])
        assertEquals(setOf(Task.TEAR_OUT, Task.DRYWALL), k.tasks)
        assertTrue(k.on(F.DW_WALLS) && k.on(F.DW_CEILING))
        assertTrue(k.notes.startsWith("Kitchen is twelve by fourteen"))
    }

    @Test
    fun talkingMovesBetweenRooms() {
        val r = say("in the kitchen frame 10 feet of new bearing wall with 2 by 6 and 1 opening. in the bathroom it's 5 by 8 and tear up the carpet", "paint the walls", "add another bathroom")
        assertEquals(listOf("Kitchen", "Bathroom", "Bathroom 2"), r.sheet.rooms.map { it.name })
        val (k, b) = r.sheet.rooms
        assertEquals("10", k[F.WALL_FT]); assertEquals("2x6", k[F.STUD]); assertEquals("1", k[F.WALL_OPENINGS]); assertTrue(k.on(F.BEARING)); assertEquals("", k[F.SIZE])
        assertEquals("5 x 8", b[F.SIZE]); assertEquals("carpet", b[F.TEAR_WHAT]); assertTrue(b.on(F.PT_WALLS)); assertTrue(Task.FLOOR !in b.tasks)
    }

    @Test
    fun talkingHandlesDoorsWindowsAndNo() {
        val a = say("bedroom needs new 32 inch interior door, install 2 36 by 60 windows, 6 hours of painting").sheet.rooms.single()
        assertEquals("32", a[F.DOOR_WIDTH]); assertEquals("interior", a[F.DOOR_KIND]); assertEquals("", a[F.NEW_DOORS])
        assertEquals("2", a[F.NEW_WINDOWS]); assertEquals("36x60", a[F.WINDOW_SIZE]); assertEquals("6", a[F.PT_HOURS]); assertEquals("", a[F.SIZE])
        val b = say("bedroom 2 is 10 by 11, no paint in there, don't touch the ceiling").sheet.rooms.single()
        assertEquals("Bedroom 2", b.name); assertEquals("10 x 11", b[F.SIZE]); assertEquals(emptySet<Task>(), b.tasks)
        assertTrue(b.notes.contains("don't touch the ceiling"))
    }

    @Test
    fun onlyNumbersThatWereSaidGetIn() {
        val lines = listOf("kitchen needs drywall", "the hall is pretty long and the ceiling is falling down", "bathroom has a bad subfloor by the tub", "use 4 by 8 sheets in the garage",
            "we need to frame a wall in there and hang a door", "living room about 15 by 20 paint everything")
        lines.forEach { t ->
            val said = Regex("""\d+(\.\d+)?""").findAll(WalkNumbers.digits(t)).map { it.value }.toSet() + "1" // "a door" is one door
            say(t).sheet.rooms.forEach { r -> r.boxes.filterKeys { it != F.STUD.name }.values.forEach { v ->
                Regex("""\d+(\.\d+)?""").findAll(v).forEach { assertTrue("$t -> $v", it.value in said) } }
                assertTrue(t, r.notes.isNotBlank()) }
        }
        assertEquals("", say("use 4 by 8 sheets in the garage").sheet.rooms.last()[F.SIZE])
        val r = say("kitchen 12 by 14", "actually it's 12 by 15")
        assertEquals("12 x 15", r.sheet.rooms.single()[F.SIZE]); assertTrue(r.filled.single().contains("12 x 14 changed to 12 x 15"))
    }
}
