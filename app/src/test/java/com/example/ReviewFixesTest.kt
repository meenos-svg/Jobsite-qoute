package com.example

import com.example.data.ChangeOrderItem
import com.example.data.PriceBookItemEntity
import com.example.domain.ClientNotes
import com.example.domain.DoorChecker
import com.example.domain.DoorPlan
import com.example.domain.DoorTakeoff
import com.example.domain.FloorChecker
import com.example.domain.FloorPlan
import com.example.domain.RoomPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixesTest {
    @Test
    fun changeOrderLaborCountsEveryUnit() {
        val board = PriceBookItemEntity(
            lowes_item_number = "1", category = "Decking", itemName = "Deck board", unit = "board",
            unitCost = 10.0, defaultLaborHrs = 0.25
        )
        assertEquals(5.0, ChangeOrderItem.fromPriceBook(board, qty = 20.0).laborHours, 1e-9)
    }

    @Test
    fun carpetIsPricedByTheSquareFootNotTheBox() {
        fun price(type: FloorPlan.Type) = FloorChecker.check(
            emptyList(), plan = FloorPlan(listOf(RoomPlan.Room("Bedroom", 12.0, 10.0)), type)
        ).additions.first { it.qty >= 6 && it.itemName.contains(Regex("Carpet \\(|Tile|Plank")) }
        val carpet = price(FloorPlan.Type.CARPET)
        assertEquals("sq ft", carpet.unit)
        assertEquals(132.0, carpet.qty, 1e-9)
        assertEquals(2.5, carpet.unitMaterialCost, 1e-9)
        assertEquals(2.5, price(FloorPlan.Type.TILE).unitMaterialCost, 1e-9)
        assertEquals(50.0, price(FloorPlan.Type.LVP).unitMaterialCost, 1e-9)
    }

    @Test
    fun wideBearingHeaderGetsABoardPerPly() {
        fun plan(width: Int) = DoorPlan(listOf(DoorPlan.Opening(DoorPlan.Kind.EXTERIOR, 1, width, widen = true, bearing = true)))
        assertEquals(1, DoorTakeoff.compute(plan(36)).headers.values.sum())
        assertEquals(2, DoorTakeoff.compute(plan(72)).headers.values.sum())
        assertTrue(DoorTakeoff.compute(plan(72)).warnings.isEmpty())
        assertTrue(DoorChecker.check(emptyList(), plan = plan(108)).warnings.any { it.contains("longer than 8 ft") })
    }

    @Test
    fun clientNeverSeesSupplierOrQuoteReminders() {
        val fallback = "Confirm on site."
        assertEquals(
            "One post cap per 6x6 post.",
            ClientNotes.forClient("One post cap per 6x6 post. Typical retail price; confirm with your supplier.", fallback)
        )
        assertEquals(fallback, ClientNotes.forClient("The deck plan needs 6 landing posts; the quote has 4. Typical retail price; confirm with your supplier.", fallback))
        assertEquals(fallback, ClientNotes.forClient("Confirm unit price for scanned item 12.", fallback))
        assertEquals("Verify footing depth with the inspector.", ClientNotes.forClient("Verify footing depth with the inspector.", fallback))
        assertEquals(fallback, ClientNotes.forClient("", fallback))
    }
}
