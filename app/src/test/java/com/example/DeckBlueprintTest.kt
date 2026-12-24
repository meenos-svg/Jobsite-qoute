package com.example

import com.example.cad.Deck
import com.example.domain.BlueprintAnswers
import com.example.domain.DeckBlueprint
import com.example.domain.RailLayout
import com.example.domain.DeckFacts
import com.example.domain.DeckPlan
import com.example.domain.DeckTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckBlueprintTest {
    private val plan = DeckPlan(
        levels = listOf(DeckPlan.Level("Upper deck", 12.0, 8.0, 10.5, beam = 10), DeckPlan.Level("Lower deck", 12.0, 8.0, 5.0, beam = 10)),
        flights = listOf(DeckPlan.Flight(5.5, 3.0, "lower deck"), DeckPlan.Flight(5.0)),
        landings = listOf(DeckPlan.Landing(4.0, 4.0, 5.0)),
        railing = DeckFacts.Railing.CABLE
    )

    @Test fun theSetCarriesTheTakeoffsNumbers() {
        val d = DeckBlueprint.deck(plan.copy(levels = plan.levels.map { it.copy(beamPosts = 3) }), title = "2 story deck")
        assertEquals("2 story deck", d.title)
        assertEquals(16.0, d.oc, 1e-9)
        assertEquals(96.0, d.railOc, 1e-9) // rail sections 8 ft at most, cable too
        assertEquals(listOf("Upper deck", "Lower deck", "Landing"), d.levels.map { it.name })
        assertEquals(listOf(144.0, 96.0, 126.0), d.levels[0].let { listOf(it.w, it.d, it.h) })
        assertEquals(listOf(3, 3, 2), d.levels.map { it.posts })
        // Phillip uses 6x6 for every structural post
        assertEquals(listOf(6, 6, 6), d.levels.map { it.post })
        assertEquals(10, d.levels[0].beam)
        assertEquals(emptyList<String>(), d.unset)
        // the first flight goes down to the lower deck, the next from there to the ground
        assertEquals(listOf(0 to 1, 1 to null), d.flights.map { it.from to it.to })
        assertEquals(emptyList<String>(), d.open)
    }

    @Test fun drawsAPdfOnThePhone() {
        val r = DeckBlueprint.pdf(plan, date = "24 Dec 2026")
        assertEquals("", r.why)
        val text = String(r.pdf!!, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF"))
        assertTrue("NOT SET YET" in text) // nobody gave the posts under these beams
        assertTrue(r.file.endsWith("-blueprint"))
        // a landing as wide as its stairs still draws, and one the CAD can't draw says why
        assertEquals("", DeckBlueprint.pdf(plan.copy(flights = plan.flights.map { it.copy(widthFt = 4.0) })).why)
        val no = DeckBlueprint.pdf(plan.copy(levels = listOf(plan.levels[0].copy(widthFt = 2.0))))
        assertNull(no.pdf); assertTrue(no.why, "Upper deck" in no.why)
    }

    @Test fun stairsFollowTheQuotesWordsUpFromTheGround() {
        val p = DeckPlan(listOf(DeckPlan.Level("Deck", 16.0, 12.0, 10.0)), listOf(DeckPlan.Flight(4.0, 3.0, "grade to mid landing"), DeckPlan.Flight(6.0, 3.0, "mid landing to deck")),
            listOf(DeckPlan.Landing(4.0, 4.0, 4.0)))
        val d = DeckBlueprint.deck(p, stairSide = "left")
        assertEquals(listOf(1 to null, 0 to 1), d.flights.map { it.from to it.to })
        assertEquals("left", d.flights[1].side.word); assertEquals("right", d.flights[1].toSide.word)
        // the stairs put the landing out to the left of the deck
        Deck.spots(d)[1].let { assertTrue(it.set); assertTrue(it.x < -48) }
        // a rise that doesn't fit the heights is asked about on the cover
        assertTrue(DeckBlueprint.deck(p.copy(flights = listOf(DeckPlan.Flight(8.0)), landings = emptyList())).open.any { it.startsWith("ST1") })
    }

    @Test fun stairsGoAroundToASideWithRoom() {
        // two 4 ft stairs don't fit side by side on an 8 ft side
        val wide = plan.copy(flights = plan.flights.map { it.copy(widthFt = 4.0) })
        val d = DeckBlueprint.deck(wide, stairSide = "left")
        assertTrue(Deck.check(d).none { it.stops })
        assertEquals("left", d.flights[0].side.word); assertEquals("front", d.flights[1].side.word)
        assertTrue(d.open.any { it.startsWith("ST2 leaves Lower deck's front") })
    }

    @Test fun separateLevelsGetTheirOwnPosts() {
        val p = plan.copy(levels = listOf(DeckPlan.Level("Upper", 12.0, 8.0, 10.5), DeckPlan.Level("Lower", 16.0, 10.0, 4.0)))
        assertEquals(listOf(6, 6), DeckBlueprint.deck(p).levels.take(2).map { it.post })
        // with a "deckpost size 4x4" rule, short posts may be 4x4
        assertEquals(listOf(6, 4), DeckBlueprint.deck(p, DeckFacts.DEFAULT.copy(structuralPost = 4)).levels.take(2).map { it.post })
        // nobody set the posts: named on the prints, never passed off as settled
        assertEquals(listOf("Upper posts", "Lower posts"), DeckBlueprint.deck(p).unset)
    }

    @Test fun stackedLevelsShareOneSetOfPosts() {
        val d = DeckBlueprint.deck(plan.copy(levels = listOf(plan.levels[0].copy(beamPosts = 4), plan.levels[1])))
        assertEquals(2, d.stacked); assertEquals(listOf(4, 4, 2), d.levels.map { it.posts })
        // the same posts the quote counts: 4 under the stacked levels and 4 under the landing
        assertEquals(listOf("Upper deck: posts" to "4", "Landing: posts" to "4"), Deck.materials(d).filter { it[0].endsWith(": posts") }.map { it[0] to it[1] })
    }

    @Test fun everySetHasAnOverallPlan() {
        val one = DeckBlueprint.deck(DeckPlan(listOf(DeckPlan.Level("Deck", 16.0, 12.0, 6.0, beamPosts = 3))))
        assertEquals("A-1" to Deck.OVERALL, Deck.draw(one)!!.sheets[1].let { it.no to it.summary })
        // stacked levels are never asked about; others are, and stay marked until it's answered
        assertEquals(emptyList<Int>(), BlueprintAnswers.placeLevels(plan).map { it.first })
        val p = DeckPlan(listOf(DeckPlan.Level("Upper", 12.0, 8.0, 10.0, beamPosts = 3), DeckPlan.Level("Lower", 16.0, 10.0, 4.0, beamPosts = 3)), listOf(DeckPlan.Flight(6.0, 3.0, "lower")))
        assertEquals(listOf(1), BlueprintAnswers.placeLevels(p).map { it.first })
        assertTrue("WHERE LOWER SITS" in Deck.draw(DeckBlueprint.deck(p))!!.stamp)
        // told it's on the right, the stairs go off the right to reach it
        val d = DeckBlueprint.deck(p, places = mapOf(1 to BlueprintAnswers.LevelPlace("right")))
        assertEquals("right" to "left", d.flights[0].let { it.side.word to it.toSide.word })
        assertTrue(Deck.spots(d)[1].x > 144); assertEquals("", Deck.draw(d)!!.stamp)
        assertEquals(168.0, Deck.spots(DeckBlueprint.deck(p.copy(flights = emptyList()), places = mapOf(1 to BlueprintAnswers.LevelPlace("right", 2.0))))[1].x, 1e-9)
    }

    @Test fun railRulesGoToTheDrawing() {
        val d = DeckBlueprint.deck(plan.copy(railing = DeckFacts.Railing.WOOD), DeckFacts.DEFAULT.copy(railSectionsFt = listOf(8), balusterGapIn = 3.0))
        assertEquals(listOf(8), d.sections); assertEquals(3.0, d.gap, 1e-9); assertEquals(Deck.Rail.WOOD, d.rail)
        assertEquals(11, DeckBlueprint.deck(plan).cables)
    }

    @Test fun houseOnTheOtherSideSwapsWidthAndDepth() {
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT)
        assertEquals(plan, a.applyTo(plan))
        val l = DeckBlueprint.deck(a.copy(swapSides = true).applyTo(plan)).levels[0]
        assertEquals(96.0, l.w, 1e-9)
        assertEquals(144.0, l.d, 1e-9)
    }

    @Test fun beamPostsTypedInTheAskGoToTheDrawing() {
        // stacked same-size levels share the tall level's posts: only that beam is asked
        assertEquals(listOf(0), BlueprintAnswers.postLevels(plan).map { it.first })
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT).copy(beamPosts = mapOf(0 to 4))
        assertEquals(4, DeckBlueprint.deck(a.applyTo(plan)).levels[0].posts)
    }

    @Test fun answersBecomeRules() {
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT)
        assertEquals(listOf(6, 8), a.railSectionsFt); assertEquals(6, a.structuralPost)
        // no rule is saved yet, so every answer is a new one
        assertEquals(listOf("deckpost", "guardpost", "baluster"), a.newRules(DeckFacts.DEFAULT).map { it.thing })
        assertEquals("6, 8 ft", a.cards()[1].value)
        assertEquals(listOf(6, 10), BlueprintAnswers.sections("6 and 10 ft"))
        // answers change the facts the takeoff uses
        val f = a.copy(railSectionsFt = listOf(8), structuralPost = 4).apply(DeckFacts.DEFAULT)
        assertEquals(listOf(8), f.railSectionsFt); assertEquals(4, f.structuralPost)
    }

    @Test fun takeoffPostsFollowTheSections() {
        // one attached 19x8 deck at 6 ft: each side its own run, a post at every corner.
        // sides 8 ft = 1 section of 8 each, front 19 ft = 3 equal sections cut from 8 ft: posts 1 + 1 + 3 + 1 = 6
        val one = DeckPlan(listOf(DeckPlan.Level("Deck", 19.0, 8.0, 6.0)))
        val t = DeckTakeoff.compute(one)
        assertEquals(6, t.guardPosts)
        assertEquals(2.0 * (8 + 8 + 3 * 8), t.railLf, 1e-9)
        assertEquals(35.0, t.guardFt, 1e-9)
    }
}
