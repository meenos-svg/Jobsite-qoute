package com.example.domain

import com.example.cad.Cad
import com.example.cad.Deck
import kotlin.math.abs

/** What the blueprint asks before it draws ([com.example.ui.BlueprintAskDialog]); each starts on the current rule. */
data class BlueprintAnswers(
    val structuralPost: Int,
    val railSectionsFt: List<Int>,
    val balusterGapIn: Double,
    /** front, left or right: where the stair openings go in the guard. */
    val stairSide: String = "front",
    /** true when the house is on the other pair of sides than the quote read (width and depth swap). */
    val swapSides: Boolean = false,
    /** Posts under each beam typed here, by level index (the designer's number from his span chart). */
    val beamPosts: Map<Int, Int> = emptyMap(),
    /** Where the other levels sit from the first one, by level index. Not asked for levels straight above one another. */
    val places: Map<Int, LevelPlace> = emptyMap()
) {
    /** [side]: left, right, front or over. [ft]: the space between them, or for "over" how far right its left end is; null when it wasn't typed. */
    data class LevelPlace(val side: String, val ft: Double? = null)

    /** The plan with the house on the side picked here and the beam posts typed here. */
    fun applyTo(plan: DeckPlan): DeckPlan = plan.copy(levels = plan.levels.mapIndexed { i, l ->
        val turned = if (swapSides) l.copy(widthFt = l.depthFt, depthFt = l.widthFt) else l
        beamPosts[i]?.let { turned.copy(beamPosts = it) } ?: turned
    })
    /** The facts with these answers in. */
    fun apply(f: DeckFacts): DeckFacts = f.copy(structuralPost = structuralPost, railSectionsFt = railSectionsFt, balusterGapIn = balusterGapIn)

    /** The answers as deck rules (thing, kind, value). */
    fun cards(): List<DeckFacts.Card> = listOf(
        DeckFacts.Card("deckpost", "size", "${structuralPost}x$structuralPost"),
        DeckFacts.Card("guardpost", "railsections", railSectionsFt.joinToString(", ") + " ft"),
        DeckFacts.Card("baluster", "gap", "${DeckPlan.n(balusterGapIn)} inches"),
    )

    /** The answers that are new rules: none is saved for them yet, or the answer differs from it. */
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
            val stacked = stacked(plan)
            val all = plan.levels.withIndex().map { it.index to it.value }
            return if (stacked) listOf(all.maxBy { it.second.heightFt }) else all
        }

        /** The levels sit straight above one another on one set of posts. */
        fun stacked(plan: DeckPlan): Boolean = plan.sharedPosts && plan.levels.size > 1 &&
            plan.levels.all { it.widthFt == plan.levels[0].widthFt && it.depthFt == plan.levels[0].depthFt }

        /** The levels whose place has to be asked, as (index, level): every one after the first, unless they're stacked. */
        fun placeLevels(plan: DeckPlan): List<Pair<Int, DeckPlan.Level>> =
            if (stacked(plan)) emptyList() else plan.levels.withIndex().drop(1).map { it.index to it.value }

        fun from(f: DeckFacts) = BlueprintAnswers(f.structuralPost, f.railSectionsFt, f.balusterGapIn)

        /** "6, 8" or "6 and 8 ft" -> [6, 8]; null if no length 2-20 ft is in it. */
        fun sections(text: String): List<Int>? =
            Regex("""\d+""").findAll(text).mapNotNull { it.value.toIntOrNull() }.filter { it in 2..20 }.distinct().sorted().toList().ifEmpty { null }
    }
}

/**
 * The deck plan as a numbered set of prints, drawn here on the phone by the CAD's own deck code ([Deck]). It gets the
 * takeoff's numbers (posts per beam, post size, rail sections and spacing), so the prints show what the quote prices.
 */
object DeckBlueprint {
    /** The PDF of a set, or null and [why] it can't be drawn. */
    class Result(val pdf: ByteArray?, val file: String, val why: String = "")

    /** Draws [plan]. [date] goes in each page's title block. */
    fun pdf(plan: DeckPlan, facts: DeckFacts = DeckFacts.DEFAULT, title: String = "Deck", stairSide: String = "front", date: String = "",
            places: Map<Int, BlueprintAnswers.LevelPlace> = emptyMap()): Result {
        val p = deck(plan, facts, title, stairSide, places)
        Deck.check(p).firstOrNull { it.stops }?.let { w ->
            return Result(null, "", "Can't draw ${p.levels[w.level].name}: ${w.why} Fix it in Deck plan.")
        }
        val d = Deck.draw(p) ?: return Result(null, "", "That deck plan can't be drawn yet. Check its sizes in Deck plan.")
        return Result(Cad.pdf(d, date), d.fileName.ifBlank { "deck" } + "-blueprint")
    }

    /** [plan] with the takeoff's numbers in, as the CAD takes it (inches). Landings come after the levels, standing on their own posts. */
    fun deck(plan: DeckPlan, facts: DeckFacts = DeckFacts.DEFAULT, title: String = "Deck", stairSide: String = "front",
             places: Map<Int, BlueprintAnswers.LevelPlace> = emptyMap()): Deck.Plan {
        // stacked levels with one footprint share the tallest level's posts (as in the takeoff)
        val stacked = BlueprintAnswers.stacked(plan)
        val tallest = plan.levels.maxByOrNull { it.heightFt }
        val levels = plan.levels.mapIndexed { i, l ->
            val from = if (stacked && tallest != null) tallest else l
            Deck.Level(l.name.ifBlank { "Level ${i + 1}" }, l.widthFt * 12, l.depthFt * 12, l.heightFt * 12, l.attached, l.joist, l.beam, l.beamPlies,
                from.beamPosts, post = DeckTakeoff.postSize(from, facts),
                place = if (stacked || i == 0) null else places[i]?.let { q ->
                    if (q.side == "over") Deck.Place(0, null, over = q.ft?.times(12)) else Deck.Side.of(q.side)?.let { Deck.Place(0, it, q.ft?.times(12)) }
                })
        }
        // the takeoff frames every landing the same way: 2x8 joists on two 2-ply 2x8 beams and four posts
        val landings = plan.landings.mapIndexed { i, g ->
            val postFt = g.heightFt - (facts.lumberDepthIn[8] ?: 7.25) / 12.0 - 1.0 / 12.0
            Deck.Level(if (plan.landings.size == 1) "Landing" else "Landing ${i + 1}", g.widthFt * 12, g.depthFt * 12, g.heightFt * 12,
                attached = false, joist = 8, beam = 8, plies = 2, posts = 2, post = if (facts.structuralPost >= 6 || postFt > facts.max4x4PostFt) 6 else 4)
        }
        val all = levels + landings
        val side = Deck.Side.of(stairSide) ?: Deck.Side.FRONT
        val open = mutableListOf<String>()
        if (plan.fromQuote) open += "The sizes were read from the quote's words. Check each one."
        val rail = facts.railing(plan.railing)
        val rule = facts.decking(plan.decking)
        val base = Deck.Plan(all, emptyList(), plan.joistOcIn.toDouble(),
            when (plan.decking) { DeckFacts.Decking.WOOD -> Deck.Decking.WOOD; DeckFacts.Decking.COMPOSITE -> Deck.Decking.COMPOSITE; DeckFacts.Decking.PVC -> Deck.Decking.PVC },
            when (plan.railing) { DeckFacts.Railing.WOOD -> Deck.Rail.WOOD; DeckFacts.Railing.CABLE -> Deck.Rail.CABLE; DeckFacts.Railing.GLASS -> Deck.Rail.GLASS; DeckFacts.Railing.ALUMINUM -> Deck.Rail.ALUMINUM },
            sections = facts.railSectionsFt.ifEmpty { listOf(6, 8) }, gap = facts.balusterGapIn, railOc = rail.postSpacingFt * 12,
            riser = DeckTakeoff.Rules.RISER_IN, tread = DeckTakeoff.Rules.TREAD_RUN_IN, baluster = facts.balusterWidthIn, mostGap = facts.balusterMaxGapIn,
            cables = rail.cableRuns, stringer = rule.stringerOcIn, board = rule.boardFaceIn, title = title,
            unset = levels.filter { it.posts == null }.map { "${it.name} posts" }, stacked = if (stacked) levels.size else 0, open = open)
        // each flight goes on the side picked; where two won't fit there, one goes around to the next side that has room
        val flights = mutableListOf<Deck.Flight>()
        ends(plan, all).forEachIndexed { i, (from, to) ->
            val f = plan.flights[i]
            val made = (all[from].h - (to?.let { all[it].h } ?: 0.0)) / 12
            if (abs(made - f.riseFt) > 0.1) open += "ST${i + 1} is ${Cad.ftIn(f.riseFt * 12)} of rise in the deck plan, but the heights at its ends make ${Cad.ftIn(made * 12)}. It's drawn to the heights."
            fun sides(level: Int?, first: Deck.Side) = if (level == null) listOf(first) else (listOf(first) + Deck.Side.entries).distinct().filter { it != Deck.Side.BACK || !all[level].attached }
            // straight on: the side facing the one it left, unless that's on the house or the levels are stacked
            val leave = side
            val land = if (to == null || stacked && from < levels.size && to < levels.size || all[to].attached && side.facing == Deck.Side.BACK) side else side.facing
            val ways = sides(from, leave).flatMap { a -> sides(to, land).map { b -> Deck.Flight(from, to, a, wide = f.widthFt * 12, toSide = b) } }
            // one that can be drawn, and that reaches if any does
            val way = ways.filter { w -> Deck.check(base.copy(flights = flights + w)).none { it.stops } }.minByOrNull { w ->
                val p = base.copy(flights = flights + w)
                // a landing is always where its stairs put it, so stairs that leave it nowhere don't do
                Deck.check(p).count { it.key == "place" } + (if (to != null && to >= levels.size && !Deck.spots(p)[to].set && Deck.spots(p)[from].set) 1 else 0)
            } ?: ways[0]
            if (way.side != leave) open += "ST${i + 1} leaves ${all[from].name}'s ${way.side.word}: it doesn't fit or reach from the ${leave.word}."
            if (to != null && way.toSide != land) open += "ST${i + 1} lands on ${all[to].name}'s ${way.toSide.word}: it doesn't fit or reach on the ${land.word}."
            flights += way
        }
        return base.copy(flights = flights, open = open)
    }

    /**
     * The level each flight leaves and the one it lands on (null: the ground), by index in [all]. The deck plan only has a
     * flight's rise and a few words ("lower deck", "grade to mid landing"), so this takes the two heights that make that
     * rise, and lets the words and the flights before it settle a tie.
     */
    private fun ends(plan: DeckPlan, all: List<Deck.Level>): List<Pair<Int, Int?>> {
        val done = mutableListOf<Pair<Int, Int?>>()
        for (f in plan.flights) {
            val words = f.to.lowercase()
            val named = all.indices.filter { i -> if (i < plan.levels.size) all[i].name.lowercase() in words else "landing" in words }
            val ground = Regex("""\b(grade|ground|yard)\b""").containsMatchIn(words)
            val pairs = all.indices.flatMap { a -> (all.indices.filter { all[it].h < all[a].h - 1e-6 } + null).map { a to it } }
            done += pairs.minBy { (a, b) ->
                var cost = abs(all[a].h - (b?.let { all[it].h } ?: 0.0) - f.riseFt * 12) / 12
                if (named.isNotEmpty() && named.none { it == a || it == b }) cost += 2
                if (ground && b != null) cost += 2
                if ((a to b) in done) cost += 1
                // stairs carry on from where the last ones landed, and a landing is there for stairs
                if (done.none { it.second == a || it.first == b }) cost += 0.2
                listOfNotNull(a, b).forEach { if (it >= plan.levels.size && it !in named && done.none { d -> d.first == it || d.second == it }) cost += 0.1 }
                cost
            }
        }
        return done
    }
}
