package com.example

import com.example.domain.BlueprintAnswers
import com.example.domain.DeckBlueprint
import com.example.domain.RailLayout
import com.example.domain.DeckFacts
import com.example.domain.DeckPlan
import com.example.domain.DeckTakeoff
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeckBlueprintTest {
    private val plan = DeckPlan(
        levels = listOf(DeckPlan.Level("Upper deck", 12.0, 8.0, 10.5, beam = 10), DeckPlan.Level("Lower deck", 12.0, 8.0, 5.0, beam = 10)),
        flights = listOf(DeckPlan.Flight(5.5, 3.0, "lower deck"), DeckPlan.Flight(5.0)),
        landings = listOf(DeckPlan.Landing(4.0, 4.0, 5.0)),
        railing = DeckFacts.Railing.CABLE
    )

    @Test fun bodyCarriesTheTakeoffsPosts() {
        val d = DeckBlueprint.request(plan, title = "2 story deck").getJSONObject("deck")
        assertEquals("2 story deck", d.getString("title"))
        assertEquals(16, d.getInt("joist_oc_in"))
        assertEquals(8.0, d.getDouble("guard_spacing_ft"), 1e-9) // rail sections 8 ft at most, cable too
        val levels = d.getJSONArray("levels")
        assertEquals(2, levels.length())
        // stacked levels share the tall level's posts: same count, both 6x6
        val per = DeckTakeoff.postsPerBeam(plan.levels[0])
        for (i in 0 until 2) {
            assertEquals(per, levels.getJSONObject(i).getInt("posts_per_beam"))
            assertEquals(6, levels.getJSONObject(i).getInt("post_size"))
        }
        assertEquals(10, levels.getJSONObject(0).getInt("beam"))
        assertEquals(2, d.getJSONArray("flights").length())
        assertEquals("lower deck", d.getJSONArray("flights").getJSONObject(0).getString("to"))
        // Phillip uses 6x6 for every structural post
        assertEquals(6, d.getJSONArray("landings").getJSONObject(0).getInt("post_size"))
    }

    @Test fun separateLevelsGetTheirOwnPosts() {
        val p = plan.copy(levels = listOf(DeckPlan.Level("Upper", 12.0, 8.0, 10.5), DeckPlan.Level("Lower", 16.0, 10.0, 4.0)))
        val levels = DeckBlueprint.request(p).getJSONObject("deck").getJSONArray("levels")
        assertEquals(6, levels.getJSONObject(0).getInt("post_size"))
        assertEquals(6, levels.getJSONObject(1).getInt("post_size"))
        // with a "deckpost size 4x4" card, short posts may be 4x4
        val four = DeckBlueprint.request(p, DeckFacts.DEFAULT.copy(structuralPost = 4)).getJSONObject("deck").getJSONArray("levels")
        assertEquals(6, four.getJSONObject(0).getInt("post_size"))
        assertEquals(4, four.getJSONObject(1).getInt("post_size"))
        assertEquals(DeckTakeoff.postsPerBeam(p.levels[1]), levels.getJSONObject(1).getInt("posts_per_beam"))
    }

    @Test fun woodRailSendsHisSections() {
        val wood = plan.copy(railing = DeckFacts.Railing.WOOD)
        val d = DeckBlueprint.request(wood, stairSide = "left").getJSONObject("deck")
        assertEquals(listOf(6, 8), (0 until d.getJSONArray("rail_sections_ft").length()).map { d.getJSONArray("rail_sections_ft").getInt(it) })
        assertEquals("left", d.getString("stair_side"))
        assertEquals(false, DeckBlueprint.request(plan).getJSONObject("deck").has("rail_sections_ft")) // cable
    }

    @Test fun houseOnTheOtherSideSwapsWidthAndDepth() {
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT)
        assertEquals(plan, a.applyTo(plan))
        val l = a.copy(swapSides = true).applyTo(plan).levels[0]
        assertEquals(8.0, l.widthFt, 1e-9)
        assertEquals(12.0, l.depthFt, 1e-9)
        val d = DeckBlueprint.request(a.copy(swapSides = true).applyTo(plan)).getJSONObject("deck")
        assertEquals(8.0, d.getJSONArray("levels").getJSONObject(0).getDouble("width_ft"), 1e-9)
    }

    @Test fun beamPostsTypedInTheAskGoToTheDrawing() {
        // stacked same-size levels share the tall level's posts: only that beam is asked
        assertEquals(listOf(0), BlueprintAnswers.postLevels(plan).map { it.first })
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT).copy(beamPosts = mapOf(0 to 4))
        val d = DeckBlueprint.request(a.applyTo(plan)).getJSONObject("deck")
        assertEquals(4, d.getJSONArray("levels").getJSONObject(0).getInt("posts_per_beam"))
    }

    @Test fun answersBecomeRules() {
        val a = BlueprintAnswers.from(DeckFacts.DEFAULT)
        assertEquals(listOf(6, 8), a.railSectionsFt); assertEquals(6, a.structuralPost)
        // nothing came from Verax, so every answer is a new rule for the OK pile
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
