package com.example

import com.example.data.*
import com.example.domain.*
import org.junit.Assert.*
import org.junit.Test

/** A gallon's price must never land on a line priced by the square foot: it would be charged 976 times. */
class UnitPriceTest {
    private val paint = EstimateLineItemEntity(1, 1, "Painting", "Prime and paint ceiling and walls", 976.0, "sq ft", 0.0, 0.45, 11.0, matchedSkuCode = "CUSTOM-00AA")
    private val gallon = LowesCandidate("Satin Interior Paint (1-Gallon)", "45667", 38.98, "", true)
    private fun book(no: String, unit: String, cost: Double, note: String = "Receipt: Lowe's") = PriceBookItemEntity(no, "Satin Interior Paint", "Painting", unit, cost, 0.0, 1_000L, note)

    @Test
    fun useThisPutsOnTheNumberAndLeavesThePrice() {
        listOf(null, 38.98).forEach { typed ->
            val put = StoreNumbers.putOnLine(paint, gallon, typed, listOf(book("CUSTOM-00AA", "sq ft", 0.45, "AI Estimate")), 1_000L)
            assertEquals("45667", put.line.matchedSkuCode)
            assertEquals(0.45, put.line.unitMaterialCost, 0.0)
            assertEquals(paint.itemName, put.line.itemName)
            assertTrue(put.save.all { it.unitCost == 0.45 })
        }
        // The Price Book has the gallon
        val put = StoreNumbers.putOnLine(paint, gallon, null, listOf(book("45667", "gal", 38.98)), 1_000L)
        assertEquals(0.45, put.line.unitMaterialCost, 0.0)
        assertTrue(put.save.none { it.lowes_item_number == "45667" && it.unitCost != 38.98 })
    }

    @Test
    fun theWholeQuoteLookupDoesTheSame() {
        val ask = QuoteLookup.ask(listOf(paint))
        val found = PriceLookupResult(ask.requests.single().lowesItemNumber, paint.itemName, 38.98, "", "sq ft", null, "45667", listOf(gallon))
        val row = QuoteLookup.rows(ask, listOf(found), listOf(book("45667", "gal", 38.98)), 1_000L).single()
        assertEquals("", row.priceText)
        assertEquals(0.45, QuoteLookup.apply(listOf(row.copy(use = true)), listOf(paint), emptyList(), 1_000L).lines.single().unitMaterialCost, 0.0)
        assertTrue(QuoteLookup.wanted(listOf(paint.copy(matchedSkuCode = "45667", unitMaterialCost = 0.0, laborHours = 0.0)), emptyList(), emptyMap(), 1_000L).isEmpty())
    }

    @Test
    fun aWholeBoardsPriceByTheFootIsFlaggedAndCanBeCountedInBoards() {
        val base = paint.copy(itemName = "3-1/4-in Primed MDF Baseboard Trim package", unit = "ln ft", qty = 77.0, unitMaterialCost = 8.48, laborHours = 3.5, matchedSkuCode = "189510")
        assertEquals("board", UnitPrice.wholePieceOn(base))
        assertTrue("whole board" in OldPrices.find(listOf(base), emptyList(), 1_000L).single().why)
        assertEquals(listOf("8-ft" to 10, "12-ft" to 7, "16-ft" to 5), UnitPrice.pieces(base).map { it.size to it.count })
        val boards = UnitPrice.byPiece(base, UnitPrice.pieces(base)[1])
        assertEquals("3-1/4-in Primed MDF Baseboard Trim package, 12-ft", boards.itemName)
        assertEquals(listOf(7.0, 8.48, 3.5), listOf(boards.qty, boards.unitMaterialCost, boards.laborHours))
        assertNull(UnitPrice.wholePieceOn(boards))
        assertEquals(listOf("7-ft" to 11), UnitPrice.pieces(base.copy(itemName = "MDF casing 2-1/4-in x 7-ft")).map { it.size to it.count })
        assertNull(UnitPrice.wholePieceOn(base.copy(unitMaterialCost = 2.15)))
        assertNull(UnitPrice.wholePieceOn(paint))
        assertEquals("can", UnitPrice.wholePieceOn(paint.copy(unitMaterialCost = 38.98)))
        assertEquals(listOf("4x8" to 31), UnitPrice.pieces(paint.copy(itemName = "1/2-in x 4-ft x 8-ft Drywall", unitMaterialCost = 16.38)).map { it.size to it.count })
        assertNull(UnitPrice.wholePieceOn(base.copy(itemName = "Aluminum trim coil")))
    }

    @Test
    fun aPriceRefreshAndThePriceBookKeepOut() {
        val own = book("45667", "sq ft", 0.45)
        val res = PriceLookupResult("45667", own.itemName, 38.98, "", "sq ft", null, "", emptyList())
        assertEquals(0.45, StoreNumbers.refreshed(listOf(res), emptyMap(), listOf(own), 2_000L).save.single().unitCost, 0.0)
        assertEquals(0.52, StoreNumbers.refreshed(listOf(res.copy(unitCost = 0.52)), emptyMap(), listOf(own), 2_000L).save.single().unitCost, 0.0)
        assertFalse(UnitPrice.canTake(paint, book("45667", "gal", 38.98)))
        assertFalse(UnitPrice.canTake(paint, book("45667", "sq ft", 38.98)))
        assertTrue(UnitPrice.canTake(paint, book("45667", "sqft", 0.52)))
        assertTrue(UnitPrice.canTake(paint.copy(unit = "gal"), book("45667", "gal", 38.98)))
    }
}
