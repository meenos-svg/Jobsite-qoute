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
        listOf("room size", "wall height", "2x4 or 2x6", "can't read \"a good stretch\"", "tape and finish hours", "paint hours").forEach { assertTrue("$it in $all", all.contains(it)) }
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
}
