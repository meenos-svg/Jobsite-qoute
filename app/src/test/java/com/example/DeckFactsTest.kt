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
        Card("baluster", "spacing", "4.75", "inches"), Card("handrail", "brackets", "3 per flight"),
        Card("baluster", "maxgap", "4", "inches"), Card("baluster", "width", "1.25", "inches"),
        Card("twobysix", "depth", "5.5", "inches"), Card("twobyeight", "depth", "7.25", "inches"),
        Card("twobyten", "depth", "9.25", "inches"), Card("twobytwelve", "depth", "11.25", "inches"),
        Card("stock", "lengths", "8, 10, 12, 14, 16, 18, 20 ft"),
        Card("guardpost", "railsections", "6, 8 ft"), Card("deckpost", "size", "6x6"),
    )

    @Test
    fun builtInCardsGiveTheBuiltInFacts() {
        val f = DeckFacts.fromVerax(seeds)
        assertEquals(DeckFacts.DEFAULT, f.copy(fromVeraxNames = emptyList()))
        assertEquals(16, f.fromVeraxNames.size)
        // framing depth changes with every build: a Verax card for it is ignored
        assertEquals(DeckFacts.DEFAULT.framingDepthFt, DeckFacts.fromVerax(listOf(Card("deckframing", "depth", "30", "inches"))).framingDepthFt, 0.0)
        // rules equal to the built-in values aren't named; a changed one is
        assertNull(f.sourceLine())
        assertNull(DeckFacts.DEFAULT.sourceLine())
        assertEquals("Your deck rules: baluster gap. The rest are built in.", DeckFacts.fromVerax(listOf(Card("baluster", "gap", "3", "inches"))).sourceLine())
        assertTrue(DeckFacts.missing(seeds).isEmpty())
    }

    @Test
    fun railSectionsAndPostSizeCards() {
        val f = DeckFacts.fromVerax(listOf(Card("guardpost", "railsections", "6 and 10 ft"), Card("deckpost", "size", "4x4")))
        assertEquals(listOf(6, 10), f.railSectionsFt); assertEquals(4, f.structuralPost)
    }

    @Test
    fun cardsChangeTheFacts() {
        val f = DeckFacts.fromVerax(listOf(Card("fourbyfour", "maxheight", "7", "feet"), Card("guardpost", "spacing", "6", "feet"),
            Card("sixbysix", "cap", "bc6z")))
        assertEquals(7.0, f.max4x4PostFt, 0.0); assertEquals("BC6Z", f.cap6)
        // the old guard post spacing card is not read: wood rail posts follow the rail sections, at most 8 ft apart
        assertEquals(8.0, f.railing(DeckFacts.Railing.WOOD).postSpacingFt, 0.0)
        assertTrue(DeckFacts.asCards().none { it.second.thing == "guardpost" && it.second.kind == "spacing" })
        assertEquals(DeckFacts.DEFAULT.base6, f.base6)
    }

    @Test
    fun balusterGapUnderTheCodeMax() {
        // Phillip: IRC max gap 4 in; he spaces with a 2x4 block (3.5 in); his balusters are 1-1/4 in -> 4.75 in on center
        assertEquals(4.75, DeckFacts.DEFAULT.balusterSpacingIn, 0.0)
        val f = DeckFacts.fromVerax(listOf(Card("baluster", "spacing", "4", "inches")))
        assertEquals(4.0, f.balusterMaxGapIn, 0.0); assertEquals(4.75, f.balusterSpacingIn, 0.0)
        // a gap over the code max is held at the max
        assertEquals(5.25, DeckFacts.DEFAULT.copy(balusterGapIn = 4.5).balusterSpacingIn, 0.0)
        assertEquals(4.25, DeckFacts.fromVerax(listOf(Card("baluster", "gap", "3", "inches"))).balusterSpacingIn, 0.0)
    }

    @Test
    fun badOrUncheckedCardsAreSkipped() {
        val f = DeckFacts.fromVerax(listOf(
            Card("fourbyfour", "maxheight", "10", "feet"),          // over the 8 ft limit
            Card("sixbysix", "cap", "lpc4z"),                        // a 4x4 part on a 6x6
            Card("baluster", "spacing", "6", "inches"),               // a 4-inch ball would pass
            Card("baluster", "spacing", "4", "inches"),               // the 4 in sphere rule is the gap, not the spacing
            Card("guardpost", "spacing", "4", "feet", checked = false),
        ))
        assertEquals(DeckFacts.DEFAULT, f)
    }

    @Test
    fun missingFactsAreSuggestedWithTheBuiltInValue() {
        val m = DeckFacts.missing(listOf(Card("fourbyfour", "maxheight", "8", "feet")))
        assertEquals(15, m.size)
        assertEquals("6, 8 ft", m.single { it.thing == "guardpost" && it.kind == "railsections" }.value)
        assertEquals("6x6", m.single { it.thing == "deckpost" }.value)
        assertTrue(m.none { it.thing == "deckframing" })
        assertEquals("7.25 inches", m.single { it.thing == "twobyeight" }.value)
        assertEquals("LPC6Z", m.single { it.thing == "sixbysix" && it.kind == "cap" }.value)
    }

    private var id = 1L
    private fun line(name: String, qty: Double, note: String = "") = EstimateLineItemEntity(
        id = id++, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = "each",
        wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note
    )

    @Test
    fun framingDepthComesFromTheJobsBeamAndJoists() {
        id = 1L
        val f = DeckChecker.framingDepth(listOf(
            line("2-in x 8-in x 12-ft PT Lumber for floor joists", 20.0),
            line("Simpson Strong-Tie LUC28Z Joist Hangers 2x8", 20.0),
            line("2-in x 10-in x 16-ft PT Lumber, doubled for beams", 4.0),
            line("Simpson Strong-Tie LPC6Z Post-to-Beam Connector", 4.0),
        ))
        assertTrue(!f.guessed)
        assertEquals((7.25 + 9.25) / 12.0, f.feet, 1e-9)
        assertTrue(f.why.contains("2x8 joists on a 2x10 beam"))
        // no beam named: JobSite's own fallback, marked as a guess
        val g = DeckChecker.framingDepth(listOf(line("2x8 joists", 10.0)))
        assertTrue(g.guessed); assertEquals("beam", g.missing); assertEquals(1.25, g.feet, 0.0)
    }

    @Test
    fun postLengthUsesThisJobsFraming() {
        id = 1L
        // 2x12 joists on a 2x12 beam = 22.5 in of framing: a 10 ft deck needs about 8.1 ft posts, so 8-ft posts are short
        val deep = listOf(
            line("6-in x 6-in x 8-ft Ground Contact PT Support Posts", 4.0, note = "Deck elevation 10 ft height."),
            line("2-in x 12-in x 16-ft PT joists for the deck", 12.0),
            line("2-in x 12-in x 16-ft PT beam lumber", 4.0),
        )
        val r = DeckChecker.check(deep, clientName = "Pat Smith")
        val u = r.updates.single()
        assertTrue(u.reason.contains("2x12 joists on a 2x12 beam"))
        assertTrue(u.newItemName!!.contains("10-ft"))
        assertTrue(r.warnings.none { it.contains("names no") })
        // with no beam or joist lines it warns that it assumed 15 in
        val bare = DeckChecker.check(deep.take(1), clientName = "Pat Smith")
        assertTrue(bare.warnings.any { it.contains("names no beam or joist size") && it.contains("15 in") })
    }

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
        assertTrue(r.toPending(1L).assistantNote.startsWith("Your deck rules: 4x4 max height, 6x6 cap"))
    }
}
