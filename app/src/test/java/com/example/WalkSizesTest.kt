package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.CheckKind
import com.example.domain.FloorPlan
import com.example.domain.FloorPlanReader
import com.example.domain.RoomPlanReader
import com.example.domain.RoomTakeoff
import com.example.domain.WalkNotes
import com.example.domain.WalkSheet
import com.example.domain.WalkSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The size he types in a room's notes is the one the drywall, paint and flooring counts use. */
class WalkSizesTest {
    private fun size(notes: String, name: String = "Bedroom") = WalkSizes.read(name, notes).let { if (it.hasSize) it.lengthFt to it.widthFt else null }
    private fun notes(vararg rooms: Pair<String, String>) = WalkNotes.put("Gate code 12", WalkSheet(rooms.mapIndexed { i, (n, t) -> WalkSheet.Room(n, t, "$i") }))
    private fun line(name: String) = EstimateLineItemEntity(id = 1, estimateId = 1, category = "Paint", itemName = name, qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0)

    @Test
    fun readsTheSizeHoweverHeTypesIt() {
        listOf("12x14", "12 x 14 ft, paint it", "about 12 by 14", "12' x 14'", "12ft x 14ft", "Room size (ft): 12x14", "12x14 tile floor", "12x14 paint walls", "12x14 patch drywall", "12x14 2 windows")
            .forEach { assertEquals(it, 12.0 to 14.0, size(it)) }
        listOf("12'6\" x 14'", "12'6 x 14", "12 ft 6 in x 14 ft", "12.5x14").forEach { assertEquals(it, 12.5 to 14.0, size(it)) }
        assertEquals(14.0 to 16.0, size("12x14 no make that 14x16"))
        assertEquals(9.0, WalkSizes.read("Den", "12x14x9").heightFt!!, 0.0)
    }

    @Test
    fun otherSizesArentTheRoom() {
        listOf("hole is about 4x4", "window 30x40", "30x40 in window", "4x8 sheets", "2x4 studs", "12x24 tile", "12x24 floor tile", "5x3 shower", "10x12 closet off of it", "12-14 ft", "paint it")
            .forEach { assertNull(it, size(it)) }
        assertEquals(12.0 to 14.0, size("12x14, patch a 4x4 hole, 3x5 window"))
        assertEquals(5.0 to 8.0, size("5x8 bath", "Master bath"))
        assertNull(size("30x40", "Whole job"))
        assertNull(size("12x14 and a 6x8 bump out"))
        assertTrue(WalkSizes.read("Den", "12x14 and a 6x8 bump out").unclear)
    }

    @Test
    fun readsCeilingsDoorsAndWindows() {
        fun h(t: String) = WalkSizes.read("Den", t).heightFt
        listOf("9 ft ceilings", "9' ceiling", "9 foot high walls", "ceilings are 9 ft", "9-ft lid").forEach { assertEquals(it, 9.0, h(it)!!, 0.0) }
        assertNull(h("new 10 ft wall"))
        fun openings(t: String) = WalkSizes.read("Den", t).let { it.doors to it.windows }
        assertEquals(1 to 2, openings("one door, 2 busted windows, 3 dead outlets"))
        assertEquals(null to 0, openings("no windows, 2-8 doors, 36 in doors"))
        assertEquals(null to 3, openings("12x14 3 windows"))
    }

    @Test
    fun eachRoomGetsOnlyTheWorkTypedInIt() {
        val p = RoomPlanReader.read(emptyList(), notes(
            "Living room" to "12x14, 9 ft ceilings, 2 windows\ntear out the old carpet\n\nhang drywall, paint walls and ceiling",
            "Kitchen" to "10x12, paint the walls, no drywall", "Hall" to "4x10, 3 dead outlets", "Den" to "patch 20 sq ft of drywall"))!!
        assertEquals(listOf("Living room", "Kitchen", "Den"), p.rooms.map { it.name })
        val (living, kitchen, den) = p.rooms
        assertEquals(listOf(12.0, 14.0, 9.0), listOf(living.lengthFt, living.widthFt, living.heightFt))
        assertEquals(1 to 2, living.doors to living.windows)
        assertTrue(p.drywallWalls(living) && p.drywallCeiling(living) && p.paintWalls(living) && p.paintCeiling(living))
        assertFalse(p.drywallWalls(kitchen) || p.drywallCeiling(kitchen) || p.paintCeiling(kitchen))
        assertTrue(p.paintWalls(kitchen))
        assertEquals(20.0, den.patchSqFt, 0.0)
        assertTrue(p.isUsable)
        val t = RoomTakeoff.compute(p)
        assertEquals(living.wallSqFt, t.boardWallSqFt, 0.001)
        assertEquals(living.wallSqFt + kitchen.wallSqFt, t.paintWallSqFt, 0.001)
    }

    @Test
    fun theWholeJobAndTheQuotesLinesGoForEveryRoom() {
        val all = RoomPlanReader.read(emptyList(), notes("Den" to "12x14", "Bedroom" to "10x12", "Whole job" to "9 ft ceilings, paint everything"))!!
        assertEquals(listOf(9.0, 9.0), all.rooms.map { it.heightFt })
        assertTrue(all.rooms.all { all.paintWalls(it) && all.paintCeiling(it) } && !all.hasDrywall)
        // the same room on a quote line isn't counted twice, and a size doesn't jump to the next room
        val lines = RoomPlanReader.read(listOf(line("Paint 12x14 den")), notes("Den" to "12x14", "Kitchen" to "3 dead outlets"))!!
        assertEquals(listOf("Den"), lines.rooms.map { it.name })
        assertTrue(lines.paintWalls(lines.rooms[0]))
    }

    @Test
    fun floorsUseTheSameSizes() {
        val p = FloorPlanReader.read(emptyList(), notes("Living room" to "12x14\nrip up the old carpet, put down lvp", "Kitchen" to "10x12, paint", "Hall" to "4x10 lvp"))!!
        assertEquals(FloorPlan.Type.LVP, p.type)
        assertEquals(listOf("Living room", "Hall"), p.rooms.map { it.name })
        assertEquals(208.0, p.sqFt, 0.001)
    }

    @Test
    fun saysWhichRoomsItCouldntCount() {
        val n = notes("Den" to "paint it", "Hall" to "4x10 paint", "Kitchen" to "10x12, 6x8, lvp floor", "Bath" to "patch the drywall")
        assertEquals(listOf("Den isn't counted: no size in the walk-through. Type it there like 12x14.",
            "Bath: the drywall patches aren't counted. Type about how many sq ft in the walk-through, like \"patch 20 sq ft of drywall\"."), WalkSizes.missing(n, CheckKind.ROOMS))
        assertEquals(listOf("Kitchen isn't counted: it has more than one size in the walk-through. Type it there like 12x14."), WalkSizes.missing(n, CheckKind.FLOOR))
        assertTrue(WalkSizes.missing(n, CheckKind.DECK).isEmpty() && WalkSizes.missing("Paint the den", CheckKind.ROOMS).isEmpty())
        assertEquals("Counts use 12 x 14 ft, 9 ft walls, 1 door, 2 windows: paint walls.", WalkSizes.heard("Den", "12x14, 9 ft ceilings, 2 windows, paint the walls"))
        assertEquals("Counts use 4 x 10 ft, 8 ft walls unless you say, 1 door, 0 windows.", WalkSizes.heard("Hall", "4x10"))
    }
}
