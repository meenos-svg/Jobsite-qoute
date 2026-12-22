package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.RoomPhotos
import com.example.domain.WalkEstimate
import com.example.domain.WalkNotes
import com.example.domain.WalkOld
import com.example.domain.WalkSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkThroughTest {
    private val sheet = WalkSheet(listOf(
        WalkSheet.Room("Living room", "plaster fallin off behind the couch\ngotta patch it\\redo", "a"), WalkSheet.Room("Hall", id = "b"), WalkSheet.Room("Kitchen", "3 outlets dead", "c")))

    @Test
    fun whatHeTypedSavesAndReadsBackTheSame() {
        assertEquals(sheet, WalkSheet.parse(sheet.encode()))
        assertFalse(WalkOld.isOld(sheet.encode()))
        assertTrue(WalkSheet.parse("").isBlank)
        assertEquals(listOf("Bedroom", "Bedroom 2"), WalkSheet().addRoom("Bedroom").addRoom("bedroom ".trim().replaceFirstChar(Char::uppercase)).rooms.map { it.name })
        // rooms saved before they had ids get their own
        assertEquals(2, WalkSheet.parse("room\tHall\nroom\tDen").rooms.map { it.id }.filter { it.isNotBlank() }.toSet().size)
    }

    @Test
    fun goesInTheScopeNotesOnceAndLeavesTheRest() {
        val scope = "Living room\nplaster fallin off behind the couch\ngotta patch it\\redo\n\nKitchen\n3 outlets dead"
        assertEquals(scope, sheet.scope())
        val one = WalkNotes.put("Gate code 12", sheet, listOf("Kitchen: rot under the window"))
        assertEquals("Gate code 12\n\n--- Walk-through ---\n$scope\n\nPictures\n- Kitchen: rot under the window\n--- End of walk-through ---", one)
        val two = WalkNotes.put("$one\n\nCall Justin", WalkSheet(listOf(WalkSheet.Room("Den", "paint"))))
        assertEquals("Gate code 12\n\n--- Walk-through ---\nDen\npaint\n--- End of walk-through ---\n\nCall Justin", two)
        assertEquals("Gate code 12\n\nCall Justin", WalkNotes.forClient(two))
        assertEquals("Gate code 12", WalkNotes.forClient("Gate code 12"))
        // the AI Estimate treats it as a walk-through with no lines on the quote yet
        assertTrue(WalkEstimate.applies(two, emptyList<EstimateLineItemEntity>()))
        assertFalse(WalkEstimate.applies("Gate code 12", emptyList<EstimateLineItemEntity>()))
    }

    /** Saved by build 40, every kind of line in it. */
    private val old = listOf(
        "job\tSPACING\t16", "job\tHAUL\tDumpster", "job\tOLD_HOUSE\tyes", "jobbox\tPermit\tcall the city", "jobbox\tBlank\t", "rate\tNew outlet\t4.50\t20",
        "room\tLiving room", "id\tr1", "task\tDRYWALL", "task\tOPENINGS", "box\tSIZE\t12x14", "box\tHEIGHT\tabout 10", "box\tDW_WALLS\tyes", "box\tDW_PATCH\t40", "box\tPLASTER_WITH\tDurabond",
        "box\tTEAR_WHAT\told carpet", "box\tSOMETHING_ELSE\t7",
        "door\texterior\t36\t80\tleft\tin\tfront\tyes\t\t32\t78\tbrick\t6\t3/4\t1/4\t2 1/2\t12\tyes\t2\tunsure\tno\tyes\t3\t150",
        "door\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t\t",
        "look\tOutlets\t\t2\t3\t1", "look\tLights\tyes\t0\t0\t0",
        "own\tCrown molding\tyes\t40\tln ft\t3.50\t4\tstain to match", "own\tHearth\t\t\teach\t\t\t", "extra\tCloset rod\tnew one", "extra\tEmpty\t", "notes\tplaster is bad\\nbehind the couch",
        "room\tBathroom", "id\tr2", "extra\tToilet\t").joinToString("\n")

    @Test
    fun theBoxesHeFilledInCarryOverAsText() {
        assertTrue(WalkOld.isOld(old))
        val s = WalkSheet.parse(old)
        assertEquals(listOf("Living room" to "r1", "Bathroom" to "r2"), s.rooms.take(2).map { it.name to it.id })
        assertEquals("""
            Room size (ft): 12x14
            Wall height (ft): about 10
            Tear-out (filled in, not ticked): what comes out: old carpet
            Drywall: new board on all walls, patches (sq ft): 40, patch plaster with: Durabond
            Doors and windows
            SOMETHING_ELSE: 7
            New exterior door, 36 in wide, 80 in tall, left hand, swings in, wall: front, door there now is 32 in wide and 78 in tall, make the opening bigger, brick wall, not sure if it's load bearing, no room for a 2x6 header, lintel: 12, hours to open up the wall: 6, electrical has to move, electrical hours: 2, jamb (in): 3/4, racking room (in): 1/4, rough opening over the door height (in): 2 1/2, cut a stock door down, change order, hours to cut it down: 3, price to cut it down: 150
            Outlets: 2 missing, 3 to replace, 1 to take out
            Lights: fine
            Crown molding: 40 ln ft, ${'$'}3.50 per ln ft, 4 hours, stain to match
            Hearth (filled in, not ticked)
            Closet rod: new one
            plaster is bad
            behind the couch
        """.trimIndent(), s.rooms[0].notes)
        assertEquals("", s.rooms[1].notes)
        assertEquals("Whole job", s.rooms[2].name)
        assertEquals("Stud spacing (in): 16\nDebris: Dumpster\nBuilt before 1978\nPermit: call the city\nNew outlet: ${'$'}4.50 each, 20 minutes each", s.rooms[2].notes)
        // once it's text it stays as he leaves it
        assertEquals(s, WalkSheet.parse(s.encode()))
        assertFalse(WalkOld.isOld(s.encode()))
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
    }
}
