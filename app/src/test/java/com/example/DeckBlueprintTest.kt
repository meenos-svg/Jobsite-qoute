package com.example

import com.example.domain.DeckBlueprint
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
        assertEquals(4.0, d.getDouble("guard_spacing_ft"), 1e-9) // cable rail posts 4 ft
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
        assertEquals(4, d.getJSONArray("landings").getJSONObject(0).getInt("post_size"))
    }

    @Test fun separateLevelsGetTheirOwnPosts() {
        val p = plan.copy(levels = listOf(DeckPlan.Level("Upper", 12.0, 8.0, 10.5), DeckPlan.Level("Lower", 16.0, 10.0, 4.0)))
        val levels = DeckBlueprint.request(p).getJSONObject("deck").getJSONArray("levels")
        assertEquals(6, levels.getJSONObject(0).getInt("post_size"))
        assertEquals(4, levels.getJSONObject(1).getInt("post_size"))
        assertEquals(DeckTakeoff.postsPerBeam(p.levels[1]), levels.getJSONObject(1).getInt("posts_per_beam"))
    }
}
