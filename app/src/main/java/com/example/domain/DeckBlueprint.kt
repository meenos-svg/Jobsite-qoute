package com.example.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * A blueprint of the deck plan, drawn by Verax's CAD hands (POST /v1/cad on Verax's Local API). JobSite sends the plan
 * with its own takeoff numbers (posts per beam, post size, guard post spacing), so the drawing shows the same posts
 * the quote prices. Verax sends back a PDF; nothing leaves the phone.
 */
object DeckBlueprint {
    /** The POST /v1/cad body for [plan]. */
    fun request(plan: DeckPlan, facts: DeckFacts = DeckFacts.DEFAULT, title: String = "Deck"): JSONObject {
        // stacked levels with one footprint share the tallest level's posts (as in the takeoff)
        val stacked = plan.sharedPosts && plan.levels.size > 1 &&
            plan.levels.all { it.widthFt == plan.levels[0].widthFt && it.depthFt == plan.levels[0].depthFt }
        val tallest = plan.levels.maxByOrNull { it.heightFt }
        val rail = facts.railing(plan.railing)
        val levels = JSONArray()
        plan.levels.forEach { l ->
            val postsFrom = if (stacked && tallest != null) tallest else l
            levels.put(JSONObject()
                .put("name", l.name).put("width_ft", l.widthFt).put("depth_ft", l.depthFt).put("height_ft", l.heightFt)
                .put("attached", l.attached).put("joist", l.joist).put("beam", l.beam).put("beam_plies", l.beamPlies)
                .put("posts_per_beam", DeckTakeoff.postsPerBeam(postsFrom))
                .put("post_size", DeckTakeoff.postSize(postsFrom, facts)))
        }
        val flights = JSONArray()
        plan.flights.forEach { f -> flights.put(JSONObject().put("rise_ft", f.riseFt).put("width_ft", f.widthFt).put("to", f.to)) }
        val landings = JSONArray()
        plan.landings.forEach { g ->
            val postFt = g.heightFt - (facts.lumberDepthIn[8] ?: 7.25) / 12.0 - 1.0 / 12.0
            landings.put(JSONObject().put("width_ft", g.widthFt).put("depth_ft", g.depthFt).put("height_ft", g.heightFt)
                .put("post_size", if (postFt > facts.max4x4PostFt) 6 else 4))
        }
        val deck = JSONObject()
            .put("title", title).put("joist_oc_in", plan.joistOcIn).put("guard_spacing_ft", rail.postSpacingFt)
            .put("guard_over_ft", DeckTakeoff.Rules.GUARD_OVER_FT)
            .put("levels", levels).put("flights", flights).put("landings", landings)
        return JSONObject().put("deck", deck)
    }
}
