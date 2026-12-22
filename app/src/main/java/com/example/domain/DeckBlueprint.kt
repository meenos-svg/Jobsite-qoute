package com.example.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * A blueprint of the deck plan, drawn by Verax's CAD hands (POST /v1/cad on Verax's Local API). JobSite sends the plan
 * with its own takeoff numbers (posts per beam, post size, guard post spacing), so the drawing shows the same posts
 * the quote prices. Verax sends back a PDF; nothing leaves the phone.
 */
/** What the blueprint asks before Verax draws ([com.example.ui.BlueprintAskDialog]); each starts on the current rule. */
data class BlueprintAnswers(
    val structuralPost: Int,
    val railSectionsFt: List<Int>,
    val balusterGapIn: Double,
    /** front, left or right: where the stair openings go in the guard. */
    val stairSide: String = "front",
    /** true when the house is on the other pair of sides than the quote read (width and depth swap). */
    val swapSides: Boolean = false,
    /** Posts under each beam typed here, by level index (the designer's number from his span chart). */
    val beamPosts: Map<Int, Int> = emptyMap()
) {
    /** The plan with the house on the side picked here and the beam posts typed here. */
    fun applyTo(plan: DeckPlan): DeckPlan = plan.copy(levels = plan.levels.mapIndexed { i, l ->
        val turned = if (swapSides) l.copy(widthFt = l.depthFt, depthFt = l.widthFt) else l
        beamPosts[i]?.let { turned.copy(beamPosts = it) } ?: turned
    })
    /** The facts with these answers in. */
    fun apply(f: DeckFacts): DeckFacts = f.copy(structuralPost = structuralPost, railSectionsFt = railSectionsFt, balusterGapIn = balusterGapIn)

    /** The answers as Verax cards (thing, kind, value), for the OK pile. */
    fun cards(): List<DeckFacts.Card> = listOf(
        DeckFacts.Card("deckpost", "size", "${structuralPost}x$structuralPost"),
        DeckFacts.Card("guardpost", "railsections", railSectionsFt.joinToString(", ") + " ft"),
        DeckFacts.Card("baluster", "gap", "${DeckPlan.n(balusterGapIn)} inches"),
    )

    /** The answers that are new rules: Verax has no checked card for them, or the answer differs from it. */
    fun newRules(before: DeckFacts): List<DeckFacts.Card> {
        val had = before.fromVeraxNames.toSet()
        return listOfNotNull(
            cards()[0].takeIf { structuralPost != before.structuralPost || "structural post size" !in had },
            cards()[1].takeIf { railSectionsFt != before.railSectionsFt || "rail sections" !in had },
            cards()[2].takeIf { balusterGapIn != before.balusterGapIn || "baluster gap" !in had },
        )
    }

    companion object {
        /** The levels whose beams carry posts (stacked levels share the tallest one's), as (index, level). */
        fun postLevels(plan: DeckPlan): List<Pair<Int, DeckPlan.Level>> {
            val stacked = plan.sharedPosts && plan.levels.size > 1 &&
                plan.levels.all { it.widthFt == plan.levels[0].widthFt && it.depthFt == plan.levels[0].depthFt }
            val all = plan.levels.withIndex().map { it.index to it.value }
            return if (stacked) listOf(all.maxBy { it.second.heightFt }) else all
        }

        fun from(f: DeckFacts) = BlueprintAnswers(f.structuralPost, f.railSectionsFt, f.balusterGapIn)

        /** "6, 8" or "6 and 8 ft" -> [6, 8]; null if no length 2-20 ft is in it. */
        fun sections(text: String): List<Int>? =
            Regex("""\d+""").findAll(text).mapNotNull { it.value.toIntOrNull() }.filter { it in 2..20 }.distinct().sorted().toList().ifEmpty { null }
    }
}

object DeckBlueprint {
    /** The POST /v1/cad body for [plan]. */
    fun request(plan: DeckPlan, facts: DeckFacts = DeckFacts.DEFAULT, title: String = "Deck", stairSide: String = "front"): JSONObject {
        // stacked levels with one footprint share the tallest level's posts (as in the takeoff)
        val stacked = plan.sharedPosts && plan.levels.size > 1 &&
            plan.levels.all { it.widthFt == plan.levels[0].widthFt && it.depthFt == plan.levels[0].depthFt }
        val tallest = plan.levels.maxByOrNull { it.heightFt }
        val rail = facts.railing(plan.railing)
        val levels = JSONArray()
        val opens = DeckTakeoff.stairOpenings(plan)
        plan.levels.forEachIndexed { i, l ->
            val postsFrom = if (stacked && tallest != null) tallest else l
            levels.put(JSONObject()
                .put("name", l.name).put("width_ft", l.widthFt).put("depth_ft", l.depthFt).put("height_ft", l.heightFt)
                .put("attached", l.attached).put("joist", l.joist).put("beam", l.beam).put("beam_plies", l.beamPlies)
                .put("posts_per_beam", DeckTakeoff.postsPerBeam(postsFrom))
                .put("post_size", DeckTakeoff.postSize(postsFrom, facts))
                .put("stair_openings", opens[i]))
        }
        val flights = JSONArray()
        plan.flights.forEach { f -> flights.put(JSONObject().put("rise_ft", f.riseFt).put("width_ft", f.widthFt).put("to", f.to)) }
        val landings = JSONArray()
        plan.landings.forEach { g ->
            val postFt = g.heightFt - (facts.lumberDepthIn[8] ?: 7.25) / 12.0 - 1.0 / 12.0
            landings.put(JSONObject().put("width_ft", g.widthFt).put("depth_ft", g.depthFt).put("height_ft", g.heightFt)
                .put("post_size", if (facts.structuralPost >= 6 || postFt > facts.max4x4PostFt) 6 else 4))
        }
        val deck = JSONObject()
            .put("title", title).put("joist_oc_in", plan.joistOcIn).put("guard_spacing_ft", rail.postSpacingFt)
            .put("guard_over_ft", DeckTakeoff.Rules.GUARD_OVER_FT)
            .put("railing", plan.railing.word).put("stair_width_ft", plan.flights.firstOrNull()?.widthFt ?: 3.0)
            .put("baluster_gap_in", facts.balusterGapIn).put("baluster_max_gap_in", facts.balusterMaxGapIn)
            .put("baluster_width_in", facts.balusterWidthIn).put("cable_runs", rail.cableRuns)
            .put("stair_side", stairSide)
            .put("levels", levels).put("flights", flights).put("landings", landings)
        if (plan.railing == DeckFacts.Railing.WOOD && facts.railSectionsFt.isNotEmpty())
            deck.put("rail_sections_ft", JSONArray(facts.railSectionsFt))
        return JSONObject().put("deck", deck)
    }
}
