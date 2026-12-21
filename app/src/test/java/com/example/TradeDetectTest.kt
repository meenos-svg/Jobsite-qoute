package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.CheckKind
import com.example.domain.TradeDetect
import org.junit.Assert.assertEquals
import org.junit.Test

class TradeDetectTest {
    private var id = 1L
    private fun line(name: String, note: String = "") = EstimateLineItemEntity(id = id++, estimateId = 1L, category = "x", itemName = name,
        qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 1.0, laborHours = 1.0, verificationNote = note)

    @Test fun flooringWithStairCarpetIsFlooring() {
        // Phillip's "test" quote: carpet, including the stairs and landing, opened the deck check
        val lines = listOf(line("Carpet - 450 sq ft"), line("Carpet pad"), line("Carpet on stairs and landing", "13 stair treads"),
            line("Tack strip"), line("Stair nosing"), line("Labor: install carpet"))
        assertEquals(CheckKind.FLOOR, TradeDetect.detect("test", "", lines))
    }

    @Test fun deckStaysDeck() {
        val lines = listOf(line("2x8 joists", "deck framing"), line("Composite deck boards"), line("Stair stringers"),
            line("Railing balusters"), line("Ledger board"))
        assertEquals(CheckKind.DECK, TradeDetect.detect("2 story deck", "", lines))
    }

    @Test fun titleWinsAClose_call() {
        val lines = listOf(line("Paint - 2 gal"), line("LVP flooring 300 sq ft"))
        assertEquals(CheckKind.FLOOR, TradeDetect.detect("Kitchen flooring", "", lines))
        assertEquals(CheckKind.ROOMS, TradeDetect.detect("Repaint bedroom", "", lines))
    }

    @Test fun nothingKnownIsDeckAsBefore() {
        assertEquals(CheckKind.DECK, TradeDetect.detect("misc", "", listOf(line("Widget"))))
    }
}
