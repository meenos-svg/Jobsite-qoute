package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DeckChecker
import com.example.domain.DeckFacts
import com.example.domain.DeckFacts.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The deck check reading Verax's checked cards, and falling back to its built-in facts. */
class DeckFactsTest {
    private val seeds = listOf(
        Card("sixbysix", "cap", "lpc6z"), Card("sixbysix", "base", "abu66z"),
        Card("fourbyfour", "cap", "lpc4z"), Card("fourbyfour", "base", "abu44z"),
        Card("fourbyfour", "maxheight", "8", "feet"), Card("guardpost", "spacing", "5", "feet"),
        Card("baluster", "spacing", "5", "inches"), Card("handrail", "brackets", "3 per flight"),
        Card("deckframing", "depth", "15", "inches"), Card("stock", "lengths", "8, 10, 12, 14, 16, 18, 20 ft"),
    )

    @Test
    fun builtInCardsGiveTheBuiltInFacts() {
        val f = DeckFacts.fromVerax(seeds)
        assertEquals(DeckFacts.DEFAULT, f.copy(fromVeraxNames = emptyList()))
        assertEquals(10, f.fromVeraxNames.size)
        assertTrue(f.sourceLine()!!.startsWith("Deck facts from Verax"))
        assertNull(DeckFacts.DEFAULT.sourceLine())
        assertTrue(DeckFacts.missing(seeds).isEmpty())
    }

    @Test
    fun cardsChangeTheFacts() {
        val f = DeckFacts.fromVerax(listOf(Card("fourbyfour", "maxheight", "7", "feet"), Card("guardpost", "spacing", "6", "feet"),
            Card("sixbysix", "cap", "bc6z")))
        assertEquals(7.0, f.max4x4PostFt, 0.0); assertEquals(6.0, f.guardPostSpacingFt, 0.0); assertEquals("BC6Z", f.cap6)
        assertEquals(DeckFacts.DEFAULT.base6, f.base6)
    }

    @Test
    fun badOrUncheckedCardsAreSkipped() {
        val f = DeckFacts.fromVerax(listOf(
            Card("fourbyfour", "maxheight", "10", "feet"),          // over the 8 ft limit
            Card("sixbysix", "cap", "lpc4z"),                        // a 4x4 part on a 6x6
            Card("baluster", "spacing", "6", "inches"),               // a 4-inch ball would pass
            Card("guardpost", "spacing", "4", "feet", checked = false),
        ))
        assertEquals(DeckFacts.DEFAULT, f)
    }

    @Test
    fun missingFactsAreSuggestedWithTheBuiltInValue() {
        val m = DeckFacts.missing(listOf(Card("fourbyfour", "maxheight", "8", "feet")))
        assertEquals(9, m.size)
        assertEquals("15 inches", m.single { it.thing == "deckframing" }.value)
        assertEquals("LPC6Z", m.single { it.thing == "sixbysix" && it.kind == "cap" }.value)
    }

    private var id = 1L
    private fun line(name: String, qty: Double, note: String = "") = EstimateLineItemEntity(
        id = id++, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = "each",
        wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note
    )

    @Test
    fun deckCheckUsesVeraxFacts() {
        val lines = listOf(
            line("4-in x 4-in x 8-ft Ground Contact PT Support Posts", 4.0, note = "Deck elevation 7.5 ft height."),
            line("2-in x 2-in x 42-in Pressure-Treated Wood Deck Balusters", 100.0),
            line("Pressure-treated deck boards for the deck", 1.0),
        )
        // built in: 4x4 posts up to 8 ft are fine
        val plain = DeckChecker.check(lines, clientName = "Pat Smith")
        assertTrue(plain.updates.none { it.newItemName?.contains("6-in x 6-in") == true })
        assertNull(plain.factsNote)
        // Phillip's card says 7 ft: the same posts become 6x6, and the 6x6 cap is the card's part
        val facts = DeckFacts.fromVerax(listOf(Card("fourbyfour", "maxheight", "7", "feet"), Card("sixbysix", "cap", "bc6z")))
        val r = DeckChecker.check(lines, clientName = "Pat Smith", facts = facts)
        assertTrue(r.updates.any { it.newItemName?.contains("6-in x 6-in") == true && it.reason.contains("7 ft") })
        assertTrue(r.additions.any { it.itemName.contains("BC6Z") })
        assertTrue(r.toPending(1L).assistantNote.startsWith("Deck facts from Verax"))
    }
}
