package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.DeckCheckResult
import com.example.domain.RoomPlan
import com.example.domain.RoomTakeoff
import com.example.domain.RoomPhotos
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
import com.example.domain.DoorRough
import com.example.domain.ProposedScopeAddition
import org.junit.Assert.assertFalse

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
        val r = WalkBuilder.build(WalkSheet(listOf(room("Kitchen", setOf(Task.FRAMING, Task.DRYWALL, Task.PAINT), F.WALL_FT to "a good stretch", F.DW_WALLS to yes, F.PT_WALLS to yes))))
        val all = r.needed.joinToString("\n")
        listOf("room size", "wall height", "2x4 or 2x6", "can't read \"a good stretch\"", "hours to tape and finish", "hours to paint").forEach { assertTrue("$it in $all", all.contains(it)) }
        assertTrue(r.additions.all { it.itemName.startsWith("Labor: ") && WalkBuilder.NO_HOURS in it.verificationNote })
        assertNull(r.roomPlan); assertNull(r.framePlan)
    }

    @Test
    fun addingTwiceChangesNothingAndABiggerRoomRaisesTheSameLines() {
        val full = WalkSheet(listOf(job.rooms[0],
            room("Bathroom", setOf(Task.TEAR_OUT, Task.OPENINGS, Task.FLOOR, Task.PAINT), F.SIZE to "5x8", F.HEIGHT to "8", F.DOORS to "1", F.WINDOWS to "0", F.TEAR_WHAT to "old tile", F.TEAR_HOURS to "6",
                F.NEW_DOORS to "1", F.DOOR_WIDTH to "30", F.DOOR_HEIGHT to "80", F.DOOR_KIND to "interior", F.HANG_HOURS to "2", F.FLOOR_KIND to "tile", F.FLOOR_HOURS to "8", F.PT_WALLS to yes, F.PT_HOURS to "5"),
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
        val s = WalkSheet(listOf(room("Hall", setOf(Task.OPENINGS), F.NEW_DOORS to "2", F.DOOR_WIDTH to "32", F.DOOR_HEIGHT to "80", F.DOOR_KIND to "interior", F.HANG_HOURS to "4")))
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
        assertEquals(12.0, WalkNumbers.feet("bout 12'")!!, 0.0); assertEquals(12.0 to 14.0, WalkNumbers.size("12ish x 14"))
        listOf("1214", "12x", "big", "12 or 14").forEach { assertNull(it, WalkNumbers.size(it)) }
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

    // ---- how it really gets said ----

    /** One line of talk in an open room, and the boxes it should fill (nothing more). */
    private fun check(said: String, want: Map<F, String>, tasks: Set<Task>? = null, asks: String? = null, spacing: String = "") {
        val r = WalkTalk.fill(WalkSheet().addRoom("Bedroom"), 0, said)
        val b = r.sheet.rooms.first()
        val got = b.boxes.mapKeys { F.valueOf(it.key) }
        assertEquals("\"$said\" asks ${r.asks}", want, got)
        if (tasks != null) assertEquals(said, tasks, b.tasks)
        assertEquals(said, spacing, r.sheet[WalkSheet.Job.SPACING])
        if (asks == null) assertEquals("\"$said\"", emptyList<String>(), r.asks.filterNot { it.startsWith("You said") })
        else assertTrue("\"$said\" -> ${r.asks}", r.asks.any { it.contains(asks) })
        assertEquals(said, b.notes)
    }

    @Test
    fun jobsiteTalkForFraming() {
        val f = setOf(Task.FRAMING)
        check("bout 12 foot, 2 bys, 16 center", mapOf(F.WALL_FT to "12"), f, asks = "2x4 or 2x6", spacing = "16")
        check("bout twelve foot two bys sixteen center", mapOf(F.WALL_FT to "12"), f, asks = "2x4 or 2x6", spacing = "16")
        check("frame me up a 12 foot wall two by fours 16 on center", mapOf(F.WALL_FT to "12", F.STUD to "2x4"), f, spacing = "16")
        check("wall's gotta be framed, 10 foot wall, to buy sixes, 24 OC", mapOf(F.WALL_FT to "10", F.STUD to "2x6"), f, spacing = "24")
        check("frame a wall 14 foot long 8 foot tall 1 opening 2 by force", mapOf(F.WALL_FT to "14", F.HEIGHT to "8", F.WALL_OPENINGS to "1", F.STUD to "2x4"), f)
        check("need to frame a wall 10 foot 6 long", mapOf(F.WALL_FT to "10.5"), f)
        check("sister 4 studs", mapOf(F.FIX_STUDS to "4"), f)
        check("12 foot wall", emptyMap(), emptySet(), asks = "how long or how high")
    }

    @Test
    fun jobsiteTalkForDrywallAndPaint() {
        val y = yes
        check("rock the walls and the lid", mapOf(F.DW_WALLS to y, F.DW_CEILING to y), setOf(Task.DRYWALL))
        check("hang sheet rock on the lid", mapOf(F.DW_CEILING to y), setOf(Task.DRYWALL))
        check("rock and paint the walls", mapOf(F.DW_WALLS to y, F.PT_WALLS to y), setOf(Task.DRYWALL, Task.PAINT))
        check("walls and lid need rock", mapOf(F.DW_WALLS to y, F.DW_CEILING to y), setOf(Task.DRYWALL))
        check("pain the walls no trim", mapOf(F.PT_WALLS to y), setOf(Task.PAINT))
        check("ain't doing the ceiling just rock the walls", mapOf(F.DW_WALLS to y), setOf(Task.DRYWALL))
        check("use 5/8 rock on the lid 4 by 12 sheets", mapOf(F.DW_CEILING to y), setOf(Task.DRYWALL))
        check("40 square feet of patch, 6 hours taping", mapOf(F.DW_PATCH to "40", F.DW_HOURS to "6"), setOf(Task.DRYWALL))
        check("two by four wall, twelve foot, sheetrock both sides", mapOf(F.STUD to "2x4", F.WALL_FT to "12", F.DW_NEW_WALL to y), setOf(Task.FRAMING, Task.DRYWALL))
        check("mud and tape 12 hours", mapOf(F.DW_HOURS to "12"), setOf(Task.DRYWALL))
        check("trim's gotta get painted", mapOf(F.PT_TRIM to y), setOf(Task.PAINT))
        check("two days of taping", emptyMap(), asks = "how many hours")
    }

    @Test
    fun jobsiteTalkForSizes() {
        check("12 buy 14 ate foot lid", mapOf(F.SIZE to "12 x 14", F.HEIGHT to "8"))
        check("bout 12 by 14, 8 footers for walls", mapOf(F.SIZE to "12 x 14"), asks = "8 foot")
        check("twelve by fourteen by eight", mapOf(F.SIZE to "12 x 14", F.HEIGHT to "8"))
        check("the room's 14 foot 6 by 11 foot 3", mapOf(F.SIZE to "14.5 x 11.25"))
        check("ceiling's 7 foot 6", mapOf(F.HEIGHT to "7.5"))
        check("12 by 14 foot 2 windows", mapOf(F.SIZE to "12 x 14", F.WINDOWS to "2"))
        check("tub is 30 by 60", emptyMap(), asks = "in the notes")
        check("15 6 by 20", emptyMap(), asks = "feet and inches")
        check("there's a 3 foot by 3 foot hole in the rock", emptyMap(), asks = "how many sq ft of patch")
        check("window's 3 foot by 5 foot", mapOf(F.WINDOW_SIZE to "36x60"))
        check("replace 2 windows 36 by 48", mapOf(F.WINDOW_SIZE to "36x48", F.NEW_WINDOWS to "2"))
        check("12 14", emptyMap(), asks = "is that the room, 12 x 14?")
        check("10 or 12 foot ceilings", emptyMap(), asks = "which one")
        check("12 and change by 14", emptyMap(), asks = "exact number")
        check("12 by 14 no make that 12 by 16", mapOf(F.SIZE to "12 x 16"))
        check("8 foot no wait 9 foot ceilings", mapOf(F.HEIGHT to "9"))
        val r = WalkTalk.fill(WalkSheet().addRoom("Room"), 0, "it's bout 12 by 14")
        assertTrue(r.asks.toString(), r.asks.single().contains("Measure it"))
    }

    @Test
    fun jobsiteTalkForDoorsFloorsAndTearOut() {
        check("hang 2 2-8 doors", mapOf(F.NEW_DOORS to "2", F.DOOR_WIDTH to "32"), setOf(Task.OPENINGS))
        check("slap in a three oh exterior door", mapOf(F.NEW_DOORS to "1", F.DOOR_WIDTH to "36", F.DOOR_KIND to "exterior"), setOf(Task.OPENINGS))
        check("needs a couple new windows", mapOf(F.NEW_WINDOWS to "2"), setOf(Task.OPENINGS))
        check("got a few windows", emptyMap(), emptySet(), asks = "How many windows")
        check("yank the old carpet and put down vinyl plank", mapOf(F.TEAR_WHAT to "old carpet", F.FLOOR_KIND to "lvp"), setOf(Task.TEAR_OUT, Task.FLOOR))
        check("rip up carpet lay hardwood", mapOf(F.TEAR_WHAT to "carpet", F.FLOOR_KIND to "hardwood"), setOf(Task.TEAR_OUT, Task.FLOOR))
        check("need a door 36 inch wide", mapOf(F.NEW_DOORS to "1", F.DOOR_WIDTH to "36"), setOf(Task.OPENINGS))
        check("gut it", emptyMap(), setOf(Task.TEAR_OUT), asks = "What all comes out")
        check("tare out the rock", mapOf(F.TEAR_WHAT to "drywall"), setOf(Task.TEAR_OUT))
        val m = say("master bath bout 8 by 10 gut it. half bath 5 by 5, paint the walls")
        assertEquals(listOf("Master bath", "Half bath"), m.sheet.rooms.map { it.name })
        assertEquals("8 x 10", m.sheet.rooms[0][F.SIZE]); assertEquals("5 x 5", m.sheet.rooms[1][F.SIZE])
    }

    @Test
    fun properAndBrokenEnglishFillTheSameBoxes() {
        listOf(
            "Frame a new wall that is 12 feet long and 8 feet high, with 2x4 studs at 16 inches on center and 1 opening." to "wall bout 12 foot, 8 foot tall, two by fours, 16 center, 1 opening",
            "The room is 12 feet by 14 feet with 9 foot ceilings." to "12 by 14 9 foot lid",
            "Please hang new drywall on the walls and the ceiling." to "rock the walls n lid",
            "Remove the old carpet and install vinyl plank flooring." to "yank old carpet, put down vinyl",
            "Install 2 new 32 inch interior doors." to "slap in 2 2-8 interior doors",
            "Paint the walls and the trim. Do not paint the ceiling." to "paint walls n trim, ain't doing no lid"
        ).forEach { (proper, broken) ->
            fun hear(t: String) = WalkTalk.fill(WalkSheet().addRoom("Bedroom"), 0, t).let { r ->
                r.sheet.rooms.single().let { Triple(it.tasks, it.boxes.mapValues { (_, v) -> v.removePrefix("the ") }, r.sheet[WalkSheet.Job.SPACING]) } }
            assertTrue(proper, hear(proper).second.isNotEmpty())
            assertEquals("$proper / $broken", hear(proper), hear(broken))
        }
    }

    @Test
    fun roomPicturesKeepTheirNoteWhenTheRoomIsRenamed() {
        assertEquals("Kitchen: rot under the window", RoomPhotos.caption("Kitchen", " rot under the window "))
        assertEquals("Kitchen", RoomPhotos.caption("Kitchen", ""))
        assertEquals("rot", RoomPhotos.note("Kitchen: rot", "Kitchen"))
        assertEquals("", RoomPhotos.note("Kitchen", "Kitchen"))
        assertEquals("Bedroom 2: rot", RoomPhotos.note("Bedroom 2: rot", "Bedroom"))
        assertEquals("rot", RoomPhotos.note("rot", null))
        val tags = mapOf(4L to RoomPhotos.Tag("a", "Hall, up"), 9L to RoomPhotos.Tag("b", ""))
        assertEquals(tags, RoomPhotos.parse(RoomPhotos.encode(tags)))
        assertTrue(RoomPhotos.parse("").isEmpty())
        val old = WalkSheet.parse("room\tHall\nroom\tDen").withIds()
        assertEquals(2, old.rooms.map { it.id }.filter { it.isNotBlank() }.toSet().size)
        assertEquals(old, WalkSheet.parse(old.encode()).withIds())
    }

    @Test
    fun hisOwnWorkGoesInTheScopeAndOnTheQuote() {
        val crown = WalkSheet.Own("Crown molding", qty = "40", unit = "ln ft", cost = "3.50", hours = "4", details = "stain to match")
        fun two(a: WalkSheet.Own, b: WalkSheet.Own) = WalkSheet(listOf(WalkSheet.Room("Living room", own = listOf(a)), WalkSheet.Room("Hall", own = listOf(b))))
        val sheet = two(crown, crown.copy(name = "crown molding", qty = "12'6\"", cost = "", hours = "1.5", details = ""))
        assertEquals(sheet, WalkSheet.parse(sheet.encode()))
        val r = WalkBuilder.build(sheet)
        assertEquals(emptyList<String>(), r.needed)
        val a = r.additions.single()
        assertEquals("Crown molding", a.itemName); assertEquals("ln ft", a.unit)
        assertEquals(52.5, a.qty, 0.0); assertEquals(3.5, a.unitMaterialCost, 1e-9); assertEquals(5.5, a.laborHours, 0.0)
        assertTrue(r.scope, r.scope.contains("- Crown molding, 40 ln ft: stain to match"))
        // again changes nothing; more of it raises the same line, to the number he typed
        val once = apply(emptyList(), r)
        assertFalse(WalkBuilder.build(sheet, once).hasLines)
        val more = WalkBuilder.build(two(crown.copy(qty = "50"), crown.copy(qty = "12.5", hours = "3")), once)
        assertEquals(emptyList<ProposedScopeAddition>(), more.additions)
        more.updates.single().let { assertEquals(62.5, it.newQty, 0.0); assertEquals(7.0, it.newLaborHours, 0.0) }
        // unticked counts for nothing
        assertFalse(WalkBuilder.build(two(crown.copy(on = false), crown.copy(on = false))).hasLines)
    }

    @Test
    fun hisOwnWorkIsNeverGuessedAndAPriceTypedLaterFillsTheLine() {
        fun one(o: WalkSheet.Own) = WalkSheet(listOf(WalkSheet.Room("Den", own = listOf(o))))
        val blank = WalkBuilder.build(one(WalkSheet.Own("Hearth")))
        assertTrue(blank.needed.toString(), "Den: how much Hearth (each)" in blank.needed && "Den: Hearth hours" in blank.needed)
        assertFalse(blank.hasLines)
        val noCost = WalkBuilder.build(one(WalkSheet.Own("Hearth", qty = "1", hours = "6")))
        assertEquals(1, noCost.unpriced.size)
        val priced = WalkBuilder.build(one(WalkSheet.Own("Hearth", qty = "1", hours = "6", cost = "$250")), apply(emptyList(), noCost))
        assertEquals(250.0, priced.updates.single().newUnitMaterialCost!!, 0.0)
        assertEquals(0, WalkBuilder.build(one(WalkSheet.Own("Clean up", unit = "job", hours = "3", cost = "0"))).let { it.unpriced.size + it.needed.size })
        assertTrue(WalkBuilder.build(one(WalkSheet.Own("Trim", qty = "a lot"))).needed.any { "can't read" in it })
    }

    @Test
    fun aSheetSavedBeforeOwnWorkStillReadsTheSame() {
        val s = WalkSheet.parse("job\tHAUL\tDumpster\nroom\tLiving room\nid\tabc\ntask\tOPENINGS\nbox\tSIZE\t13 x 12'5\"\nbox\tDOOR_WIDTH\t32\nextra\tMantel\tkeep it\nnotes\tsaid this")
        val r = s.rooms.single()
        assertEquals("13 x 12'5\"", r[F.SIZE]); assertEquals("32", r[F.DOOR_WIDTH]); assertEquals("abc", r.id); assertEquals("said this", r.notes)
        assertEquals(setOf(Task.OPENINGS), r.tasks); assertEquals("keep it", r.extras.single().value); assertTrue(r.own.isEmpty())
        val with = r.withOwn(WalkSheet.OwnKind("Crown", "ln ft", "3.50"))
        assertEquals(r, with.copy(own = emptyList()))
        assertEquals(with, with.withOwn(WalkSheet.OwnKind("crown")))
        assertEquals(s.withRoom(0, with), WalkSheet.parse(s.withRoom(0, with).encode()))
    }

    @Test
    fun everyDoorIsItsOwn() {
        val left = WalkSheet.Door("interior", "2-8", "6-8", "left")
        fun sheet(vararg d: WalkSheet.Door) = WalkSheet(listOf(WalkSheet.Room("Hall", setOf(Task.OPENINGS), mapOf(F.HANG_HOURS.name to "4"), doors = d.toList())))
        val s = sheet(left, left.copy(swing = "right"), WalkSheet.Door("exterior", "36", "96", "right", "in", "6"))
        assertEquals(s, WalkSheet.parse(s.encode()))
        val r = WalkBuilder.build(s)
        assertEquals(emptyList<String>(), r.needed)
        val names = r.additions.map { it.itemName }
        listOf("32-in x 80-in Prehung Interior Door, left hand", "32-in x 80-in Prehung Interior Door, right hand", "36-in x 96-in Prehung Exterior Door, right hand in-swing").forEach { assertTrue("$it in $names", it in names) }
        assertTrue(r.scope, r.scope.contains("- Install 1 new 32 x 80 in interior door, left hand"))
        // no height or swing is asked for, and a door with no height isn't assumed to be 80 in
        val blank = WalkBuilder.build(sheet(WalkSheet.Door("interior", "32")))
        assertTrue(blank.needed.toString(), listOf("Hall: door height (new door)", "Hall: left or right swing (new door)").all { it in blank.needed })
        assertTrue(blank.additions.none { it.itemName.contains("80") })
        // a door put on before anyone said which way gets its hand, not a second door
        val once = apply(emptyList(), WalkBuilder.build(sheet(left.copy(swing = ""))))
        val again = WalkBuilder.build(sheet(left), once)
        assertTrue(again.additions.none { it.itemName.contains("Prehung") })
        assertEquals("32-in x 80-in Prehung Interior Door, left hand", again.updates.single().newItemName)
        // one plain door on the quote can't stand in for a left and a right
        assertEquals(1, WalkBuilder.build(sheet(left, left.copy(swing = "right")), once).additions.count { it.itemName.contains("Prehung") })
    }

    @Test
    fun aTallerDoorChangesTheOpening() {
        val front = WalkSheet.Door("exterior", "36", "80", "left", "in", "5", nowWidth = "36", nowHeight = "78", above = "framed")
        fun build(d: WalkSheet.Door) = WalkBuilder.build(WalkSheet(listOf(WalkSheet.Room("Living room", setOf(Task.OPENINGS), mapOf(F.HANG_HOURS.name to "4"), doors = listOf(d)))))
        val r = build(front)
        listOf("the door there now is 78 in tall, the new one is 80 in. New rough opening 38 x 82 1/2 in", "jack studs cut 81 in and a header 41 in long", "- Cribbing for the sill").forEach { assertTrue("$it in ${r.scope}", it in r.scope) }
        listOf("load bearing or not", "hours to open up or reframe the doorway").forEach { w -> assertTrue("$w in ${r.needed}", r.needed.any { w in it }) }
        assertFalse(r.scope.contains("electrical"))
        val names = r.additions.map { it.itemName }
        listOf("Stud", "Shim", "foam", "Drywall patch", "Door header, 41 in long, size not picked", "Cribbing for the door sill").forEach { w -> assertTrue("$w in $names", names.any { w in it }) }
        // no header size is guessed
        assertTrue(names.none { "2-in x 8-in" in it || "2-in x 10-in" in it })
        val answered = front.copy(changeHours = "6", load = yes, header = "2-ply 2x10", moveElectrical = true, electricalHours = "2")
        val done = build(answered)
        assertEquals(emptyList<String>(), done.needed)
        assertEquals(6.0, done.additions.single { it.itemName == "Labor: reframe door openings" }.laborHours, 0.0)
        assertEquals(2.0, done.additions.single { it.itemName == "Labor: move electrical at door openings" }.laborHours, 0.0)
        // picking the header size later renames the line instead of adding a second header
        val sheet = WalkSheet(listOf(WalkSheet.Room("Living room", setOf(Task.OPENINGS), mapOf(F.HANG_HOURS.name to "4"), doors = listOf(answered))))
        assertEquals(sheet, WalkSheet.parse(sheet.encode()))
        val later = WalkBuilder.build(sheet, apply(emptyList(), r))
        assertTrue(later.additions.none { "header" in it.itemName })
        assertTrue(later.updates.any { it.newItemName == "Door header, 41 in long, 2-ply 2x10" })
        assertFalse(build(front.copy(nowHeight = "80")).scope.contains("Expand"))
        // his usual headers, and nothing assumed for the rest
        fun header(d: WalkSheet.Door) = build(d).additions.single { it.itemName.startsWith("Door header") }.itemName.substringAfter("long, ")
        assertEquals("doubled 2x6", header(front.copy(load = yes, room = yes)))
        assertEquals(WalkSheet.Door.PACK, header(front.copy(load = yes, room = "no")))
        assertTrue(build(front.copy(load = yes, room = "no")).headsUp.any { "inspector" in it && "Check the header size against code" in it })
        assertEquals("single 2x4 laid flat", header(front.copy(load = "no")))
        listOf("unsure", "").forEach { assertEquals("size not picked", header(front.copy(load = it, room = yes))) }
        // a brick wall gets a lintel, not studs and a wood header, and no size is made up
        val brick = build(front.copy(above = "brick"))
        val masonry = brick.additions.map { it.itemName }
        assertTrue(masonry.toString(), "Lintel for 38-in door opening, size not picked" in masonry && masonry.none { "Stud" in it || "header" in it || "Drywall" in it })
        assertTrue(brick.needed.any { "lintel size" in it } && "put in a new lintel" in brick.scope && brick.needed.none { "load bearing" in it })
        // a bare number isn't a lintel
        listOf("12", "12 in", "12 inches").forEach { t ->
            val r12 = build(front.copy(above = "brick", header = t))
            assertTrue(t, r12.needed.any { "lintel size: \"$t\"" in it } && r12.additions.any { "size not picked" in it.itemName })
        }
        listOf("4x4 steel angle", "8 in concrete, 48 long", "3 1/2 x 3 1/2 x 5/16").forEach { t -> assertEquals(t, front.copy(header = t).lintelPick()) }
        val unknown = build(front.copy(above = ""))
        assertTrue(unknown.needed.any { "wood framed or brick" in it } && unknown.additions.none { "Stud" in it.itemName || "Lintel" in it.itemName })
        // cut down to fit is a change order, not in this price
        val cut = build(front.copy(cut = true))
        assertTrue(cut.scope, "Cut down to 78 in to fit, on a change order" in cut.scope && "Expand" !in cut.scope && "Rough opening" !in cut.scope)
        assertTrue(cut.additions.none { "Labor: cut" in it.itemName } && cut.headsUp.any { "File the form" in it })
        // keeping the 78 in opening means a custom door, never at a stock price
        val book = listOf(PriceBookItemEntity("1", "36-in x 78-in Prehung Exterior Door", "Doors", "each", 200.0, 1.0))
        val custom = WalkBuilder.build(WalkSheet(listOf(WalkSheet.Room("Living room", setOf(Task.OPENINGS), doors = listOf(front.copy(height = "78"))))), priceBook = book)
        assertEquals("36-in x 78-in Custom Prehung Exterior Door, left hand in-swing", custom.unpriced.single().itemName)
        assertTrue(custom.scope, "36 x 78 in custom exterior door" in custom.scope && "Expand" !in custom.scope)
    }

    @Test
    fun oldDoorBoxesAndTalkBecomeDoors() {
        // his Living room as saved: a width and a kind, no count yet
        val his = WalkSheet.parse("room\tLiving room\ntask\tOPENINGS\nbox\tSIZE\t13 x 12'5\"\nbox\tDOOR_WIDTH\t32\nbox\tDOOR_KIND\texterior").withDoors().rooms.single()
        assertEquals(listOf(WalkSheet.Door("exterior", "32")), his.doors); assertEquals(setOf("SIZE"), his.boxes.keys)
        assertEquals("New doors: a few", room("Den", setOf(Task.OPENINGS), F.NEW_DOORS to "a few").foldDoors().first.notes)
        fun say(r: WalkSheet, t: String) = WalkTalk.fill(r, 0, t).sheet.withDoors()
        val two = say(WalkSheet().addRoom("Hall"), "hang 2 2-8 6-8 interior doors")
        assertEquals(List(2) { WalkSheet.Door("interior", "32", "80") }, two.rooms[0].doors)
        val one = say(say(WalkSheet().addRoom("Hall"), "put in a 36 inch exterior door 80 inches tall"), "door is left hand, swings out")
        assertEquals(WalkSheet.Door("exterior", "36", "80", "left", "out"), one.rooms[0].doors.single())
        assertEquals("", one.rooms[0][F.HEIGHT])
    }

    @Test
    fun lookingAtEverythingGetsCounted() {
        val Look = WalkSheet::Look
        val s = WalkSheet(listOf(
            WalkSheet.Room("Living room", look = mapOf("Outlets" to Look(false, 0, 3, 0), "Outlet covers" to Look(false, 2, 1, 0), "Gas stove or heater" to Look(false, 0, 0, 1), "Lights" to Look(true, 0, 0, 0))),
            WalkSheet.Room("Hall", look = mapOf("Outlets" to Look(false, 0, 1, 0), "Smoke detectors" to Look(false, 1, 0, 0)))))
        assertEquals(s, WalkSheet.parse(s.encode()))
        val r = WalkBuilder.build(s)
        assertEquals(4.0, r.additions.single { it.itemName == "New outlet" }.qty, 0.0); assertEquals(3.0, r.additions.single { it.itemName == "New outlet cover" }.qty, 0.0)
        listOf("- Replace 3 outlets", "- Install 2 outlet covers (missing)", "- Replace 1 outlet cover", "- Remove 1 gas stove or heater", "- Gas line shut off and capped by a licensed", "- Install 1 smoke detector (missing)").forEach { assertTrue("$it in ${r.scope}", it in r.scope) }
        // nothing is priced or timed until he says
        assertEquals(setOf("New outlet", "New outlet cover", "New smoke detector"), r.unpriced.map { it.itemName }.toSet())
        assertTrue("New outlet: minutes each" in r.needed && r.needed.any { "gas line" in it })
        val rated = s.copy(rates = mapOf("New outlet" to WalkSheet.Rate("4", "15")))
        assertEquals(rated, WalkSheet.parse(rated.encode()))
        WalkBuilder.build(rated).additions.single { it.itemName == "New outlet" }.let { assertEquals(4.0, it.unitMaterialCost, 0.0); assertEquals(1.0, it.laborHours, 1e-9) }
        assertTrue(WalkNotes.put("", s, r, listOf("Hall: scorched outlet")).contains("- Hall: scorched outlet"))
    }

    @Test
    fun plasterPatchesByRoom() {
        fun room(name: String, vararg b: Pair<F, String>) = WalkSheet.Room(name, boxes = b.associate { it.first.name to it.second })
        val s = WalkSheet(listOf(room("Living room", F.PLASTER_SPOTS to "4", F.PLASTER_SQFT to "30", F.PLASTER_WITH to "Durabond"),
            room("Hall", F.PLASTER_SQFT to "10", F.PLASTER_WITH to "Durabond"), room("Kitchen", F.PLASTER_SPOTS to "2", F.PLASTER_WITH to "Mortar"), room("Bath", F.PLASTER_WITH to "Easy Sand 90")))
        assertEquals(s, WalkSheet.parse(s.encode()))
        val r = WalkBuilder.build(s)
        assertTrue(r.scope, "- Patch loose and missing plaster: 4 spots, about 30 sq ft, with Durabond" in r.scope)
        val lines = r.additions.filter { "Plaster" in it.itemName }
        assertEquals(listOf("Plaster patch, Durabond" to 40.0, "Plaster patch, Mortar (by the spot)" to 2.0), lines.map { it.itemName to it.qty })
        assertTrue(lines.all { it.unitMaterialCost == 0.0 } && "Bath: how much plaster to patch" in r.needed)
    }

    @Test
    fun roughOpeningsFollowHisRule() {
        // 32 + 1/8 each side + 3/4 each side + 1/4
        assertEquals("34", DoorRough.tape(DoorRough.width(32))); assertEquals("82 1/2", DoorRough.tape(DoorRough.height(80)))
        assertEquals(1.125, DoorRough.parse("1 1/8")!!, 0.0); assertEquals(0.75, DoorRough.parse("3/4\"")!!, 0.0); assertNull(DoorRough.parse("fat"))
        assertEquals("7/16", DoorRough.tape(0.4375)); assertEquals("33", DoorRough.tape(33.0))
        val d = WalkSheet.Door("interior", "32", "80", "left")
        val s = WalkSheet(listOf(WalkSheet.Room("Hall", setOf(Task.OPENINGS), doors = listOf(d))))
        assertTrue(WalkBuilder.build(s).scope, "Rough opening 34 x 82 1/2 in" in WalkBuilder.build(s).scope)
        assertEquals(33.75, s.with(WalkSheet.Job.JAMB, "5/8").roughWidth(d)!!, 0.0)
        assertEquals(35.0, s.with(WalkSheet.Job.JAMB, "5/8").roughWidth(d.copy(jamb = "1", racking = "3/4"))!!, 0.0)
        assertEquals(82.0, s.with(WalkSheet.Job.OVER, "3").roughHeight(d.copy(over = "2"))!!, 0.0)
        assertNull(s.roughWidth(d.copy(kind = "bifold")))
    }
}
