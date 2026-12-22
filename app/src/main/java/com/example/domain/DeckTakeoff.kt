package com.example.domain

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Works out what a deck needs from its [DeckPlan]: plain math, no AI, the same answer every time. The numbers it
 * leans on (post limits, spacings, stock lengths, part names) come from [DeckFacts], so Verax's checked cards
 * change them; the rest are common framing rules of thumb listed in [Rules], each one shown in the deck check's
 * reasons so it can be checked against local code.
 */
object DeckTakeoff {

    /** Rules of thumb the takeoff uses beyond [DeckFacts]. */
    object Rules {
        const val GUARD_OVER_FT = 2.5          // guards where the walking surface is more than 30 in up
        const val RISER_IN = 7.75              // max riser height
        const val TREAD_RUN_IN = 10.0          // min tread run
        const val DECKING_WASTE = 1.10
        const val TREAD_BOARDS = 2             // two 2x6 per tread
        const val TAPE_ROLL_FT = 50.0
        const val FLASHING_PIECE_FT = 10.0
        const val LEDGER_FASTENERS_PER_16IN = 2
        const val BALUSTER_WASTE = 1.05
        const val RAIL_WASTE = 1.10
        /**
         * Rough max span (ft) of a 2-ply beam by its nominal depth, for joists up to 8 ft long. No source, no load: only a
         * stand-in until the plan has the designer's own posts per beam ([DeckPlan.Level.beamPosts]).
         */
        val BEAM_SPAN_2PLY = mapOf(6 to 5.0, 8 to 6.5, 10 to 8.0, 12 to 9.0)
    }

    /** Everything one plan needs. */
    data class Takeoff(
        val posts: List<PostGroup>,
        val footings: Int,
        /** Linear feet of framing lumber by nominal depth (joists, rims, ledgers, beams). */
        val framingLf: Map<Int, Double>,
        val joists: Int,
        val hangers: Int,
        val hurricaneTies: Int,
        val ledgerFasteners: Int,
        val flashingPieces: Int,
        val tapeRolls: Int,
        val deckingLf: Double,
        val deckingSqFt: Double,
        /** Boxes of the decking type's fastener ([DeckFacts.DeckingRule.fastener]). */
        val fastenerBoxes: Int,
        val stringers: List<StringerGroup>,
        val treads: Int,
        val guardFt: Double,
        val guardPosts: Int,
        val balusters: Int,
        /** 2x4 top and bottom rails, linear feet (wood rails only). */
        val railLf: Double,
        /** Cable, linear feet (cable rails only). */
        val cableLf: Double,
        /** Glass panels or aluminum kit sections. */
        val sections: Int,
        /** Things in the plan that break a rule (joists too far apart for the decking...). */
        val warnings: List<String>,
        val handrails: List<Int>,
        val handrailBrackets: Int,
        val notes: List<String>
    ) {
        fun postsOf(size: Int): Int = posts.filter { it.size == size }.sumOf { it.count }
    }

    /** [guessed]: the count came from the rough span rule, not the plan (the check then won't add or raise these). */
    data class PostGroup(val what: String, val count: Int, val size: Int, val lengthFt: Int, val heightFt: Double, val guessed: Boolean = false)
    data class StringerGroup(val count: Int, val lengthFt: Int, val steps: Int)

    fun stairSteps(riseFt: Double): Int = max(1, ceil(riseFt * 12.0 / Rules.RISER_IN - 1e-9).toInt())

    /** Stringer length (ft) for a flight: the hypotenuse of rise and run, plus a foot for the cuts. */
    fun stringerFt(riseFt: Double): Double {
        val treads = stairSteps(riseFt) - 1
        val run = treads * Rules.TREAD_RUN_IN / 12.0
        return sqrt(riseFt * riseFt + run * run) + 1.0
    }

    /** Rough most span (ft) of a level's beam between posts (rule of thumb, see [Rules.BEAM_SPAN_2PLY]). */
    fun beamSpanFt(l: DeckPlan.Level): Double {
        var span = (Rules.BEAM_SPAN_2PLY[l.beam] ?: 6.5) * (if (l.beamPlies >= 3) 1.2 else 1.0)
        if (l.depthFt > 8.0) span *= sqrt(8.0 / l.depthFt)
        return span
    }

    /** Posts under each beam of a level: the plan's own number, else a rough guess (no span over [beamSpanFt]). */
    fun postsPerBeam(l: DeckPlan.Level): Int = l.beamPosts ?: guessPostsPerBeam(l)

    /** The rough-rule guess, shown as a hint where the designer's number is asked for. */
    fun guessPostsPerBeam(l: DeckPlan.Level): Int = ceil(l.widthFt / beamSpanFt(l) - 1e-9).toInt() + 1

    /** A level's post height (ft): its deck height less joist, beam and decking. */
    fun postHeightFt(l: DeckPlan.Level, facts: DeckFacts = DeckFacts.DEFAULT): Double {
        fun depthFt(nominal: Int) = (facts.lumberDepthIn[nominal] ?: (nominal - 0.75)) / 12.0
        return l.heightFt - (depthFt(l.joist) + depthFt(l.beam) + 1.0 / 12.0)
    }

    /** 4 or 6: the smallest post allowed at that height (a bigger post is fine). */
    fun postSize(l: DeckPlan.Level, facts: DeckFacts = DeckFacts.DEFAULT): Int =
        if (facts.structuralPost >= 6 || postHeightFt(l, facts) > facts.max4x4PostFt) 6 else 4

    fun compute(plan: DeckPlan, facts: DeckFacts = DeckFacts.DEFAULT): Takeoff {
        val notes = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val dr = facts.decking(plan.decking)
        val rr = facts.railing(plan.railing)
        if (plan.joistOcIn > dr.maxJoistOcIn + 1e-9) {
            warnings += "${plan.decking.label} decking needs joists ${DeckPlan.n(dr.maxJoistOcIn)} in on center at most; the plan has ${plan.joistOcIn} in."
        }
        fun stock(ft: Double) = DeckChecker.stockUp(ft, facts.stockLengthsFt)
        fun depthFt(nominal: Int) = (facts.lumberDepthIn[nominal] ?: (nominal - 0.75)) / 12.0

        // --- Posts and footings ------------------------------------------------------------------------------
        val posts = mutableListOf<PostGroup>()
        val stacked = plan.sharedPosts && plan.levels.size > 1 &&
            plan.levels.all { it.widthFt == plan.levels[0].widthFt && it.depthFt == plan.levels[0].depthFt }
        val postLevels = if (stacked) listOf(plan.levels.maxBy { it.heightFt }) else plan.levels
        postLevels.forEach { l ->
            val span = beamSpanFt(l)
            val perBeam = postsPerBeam(l)
            val beams = if (l.attached) 1 else 2
            val postFt = postHeightFt(l, facts)
            val size = postSize(l, facts)
            posts += PostGroup(
                if (stacked) "${plan.levels.joinToString("/") { it.name.lowercase() }} deck posts" else "${l.name.lowercase()} deck posts",
                perBeam * beams, size, stock(postFt), l.heightFt, guessed = l.beamPosts == null
            )
            if (l.beamPosts != null) {
                notes += "${l.name}: $perBeam posts per ${DeckPlan.n(l.widthFt)} ft beam (from the plan), ${DeckPlan.n(l.widthFt / (perBeam - 1))} ft apart."
            } else {
                warnings += "${l.name}: posts per beam isn't set. Tap Deck plan and type it from your span chart for the load. " +
                    "Until then the check doesn't add or change beam posts or their footings (a rough guess would be $perBeam, about ${DeckPlan.n(span)} ft apart)."
            }
        }
        plan.landings.forEach { g ->
            val postFt = g.heightFt - depthFt(8) - 1.0 / 12.0
            val size = if (facts.structuralPost >= 6 || postFt > facts.max4x4PostFt) 6 else 4
            posts += PostGroup("landing posts", 4, size, stock(postFt), g.heightFt)
        }
        val footings = posts.sumOf { it.count }

        // --- Framing ------------------------------------------------------------------------------------------
        val lf = mutableMapOf<Int, Double>()
        var joists = 0
        var hangers = 0
        var ties = 0
        var ledgerFasteners = 0
        var flashing = 0
        var joistLf = 0.0
        plan.levels.forEach { l ->
            val n = ceil(l.widthFt * 12.0 / plan.joistOcIn - 1e-9).toInt() + 1
            joists += n
            val jl = stock(l.depthFt).toDouble()
            joistLf += n * jl
            lf[l.joist] = (lf[l.joist] ?: 0.0) + n * jl + l.widthFt * (if (l.attached) 1 else 2) // joists + rim(s)
            if (l.attached) {
                lf[l.joist] = lf[l.joist]!! + l.widthFt // ledger
                hangers += n
                ledgerFasteners += ceil(l.widthFt * 12.0 / 16.0).toInt() * Rules.LEDGER_FASTENERS_PER_16IN
                flashing += ceil(l.widthFt / Rules.FLASHING_PIECE_FT - 1e-9).toInt()
            }
            ties += n * (if (l.attached) 1 else 2)
            lf[l.beam] = (lf[l.beam] ?: 0.0) + l.beamPlies * l.widthFt * (if (l.attached) 1 else 2)
        }
        plan.landings.forEach { g ->
            val n = ceil(g.widthFt * 12.0 / plan.joistOcIn - 1e-9).toInt() + 1
            lf[8] = (lf[8] ?: 0.0) + n * g.depthFt + 2 * g.widthFt + 2 * 2 * g.widthFt // joists + rims + 2-ply beams both sides
            joistLf += n * g.depthFt
        }
        val tapeRolls = ceil(joistLf / Rules.TAPE_ROLL_FT - 1e-9).toInt()

        // --- Stairs -------------------------------------------------------------------------------------------
        val stringers = plan.flights.map { f ->
            val count = ceil(f.widthFt * 12.0 / dr.stringerOcIn - 1e-9).toInt() + 1
            StringerGroup(count, stock(stringerFt(f.riseFt)), stairSteps(f.riseFt))
        }
        val treads = plan.flights.sumOf { stairSteps(it.riseFt) - 1 }

        // --- Decking ------------------------------------------------------------------------------------------
        var deckingLf = 0.0
        var area = 0.0
        plan.levels.forEach { l ->
            deckingLf += ceil(l.depthFt * 12.0 / dr.boardFaceIn - 1e-9) * l.widthFt
            area += l.areaSqFt
        }
        plan.landings.forEach { g ->
            deckingLf += ceil(g.depthFt * 12.0 / dr.boardFaceIn - 1e-9) * g.widthFt
            area += g.widthFt * g.depthFt
        }
        val treadLf = plan.flights.sumOf { (stairSteps(it.riseFt) - 1) * Rules.TREAD_BOARDS * it.widthFt }
        area += treadLf * dr.boardFaceIn / 12.0
        deckingLf = deckingLf * Rules.DECKING_WASTE + treadLf
        val fastenerBoxes = ceil(area / dr.sqFtPerBox - 1e-9).toInt()

        // --- Guards -------------------------------------------------------------------------------------------
        // Each level loses a stair-width of guard for every flight that leaves or reaches it.
        val sp = rr.postSpacingFt
        var guardFt = 0.0
        var guardPosts = 0
        var sections = 0
        // wood rails: the fewest stock rail sections (6 and 8 ft) the run allows, all cut equal ([RailLayout])
        val bySections = plan.railing == DeckFacts.Railing.WOOD && facts.railSectionsFt.isNotEmpty()
        var woodRailLf = 0.0
        fun guardRun(ft: Double, sharedEnd: Boolean = false) {
            if (ft <= 0.0) return
            guardFt += ft
            if (bySections) {
                val bays = RailLayout.bays(ft, facts.railSectionsFt)
                guardPosts += bays.size + (if (sharedEnd) 0 else 1)
                woodRailLf += 2.0 * bays.sumOf { it.stockFt }
                return
            }
            val bays = ceil(ft / sp - 1e-9).toInt()
            guardPosts += bays + (if (sharedEnd) 0 else 1)
            if (rr.sectionFt > 0) sections += bays * ceil(sp / rr.sectionFt - 1e-9).toInt()
        }
        val opens = stairOpenings(plan)
        plan.levels.forEachIndexed { i, l ->
            if (l.heightFt <= Rules.GUARD_OVER_FT) return@forEachIndexed
            val edges = if (l.attached) 2 * l.depthFt + l.widthFt else 2 * (l.depthFt + l.widthFt)
            val sw = plan.flights.firstOrNull()?.widthFt ?: 3.0
            val openings = opens[i] * sw
            if (bySections) {
                // each side is its own run with a post at every corner (Phillip lays rails side by side); stair
                // openings come out of the front, with a post at each edge
                val o = minOf(opens[i], (l.widthFt / sw).toInt())
                val sides = if (l.attached) listOf(l.depthFt, l.widthFt - o * sw, l.depthFt) else listOf(l.depthFt, l.widthFt - o * sw, l.depthFt, l.widthFt)
                guardFt += sides.sum()
                var posts = if (l.attached) 1 else 0
                for (side in sides) {
                    val bays = RailLayout.bays(side, facts.railSectionsFt)
                    posts += bays.size
                    woodRailLf += 2.0 * bays.sumOf { it.stockFt }
                }
                guardPosts += posts + o
                return@forEachIndexed
            }
            guardRun(edges - openings)
        }
        plan.landings.forEach { g ->
            if (g.heightFt > Rules.GUARD_OVER_FT) guardRun(2 * (g.widthFt + g.depthFt) - 2 * (plan.flights.firstOrNull()?.widthFt ?: 3.0))
        }
        plan.flights.forEach { f ->
            if (f.riseFt > Rules.GUARD_OVER_FT) repeat(2) { guardRun(stringerFt(f.riseFt) - 1.0, sharedEnd = true) }
        }
        val balusters = if (rr.balusters) ceil(guardFt * 12.0 / facts.balusterSpacingIn * Rules.BALUSTER_WASTE - 1e-9).toInt() else 0
        val railLf = if (!rr.woodRails) 0.0 else if (bySections) woodRailLf else 2 * guardFt * Rules.RAIL_WASTE
        val cableLf = rr.cableRuns * guardFt * Rules.RAIL_WASTE

        // --- Handrails ----------------------------------------------------------------------------------------
        val handrails = plan.flights.filter { it.riseFt > 2.0 }.map { stock(stringerFt(it.riseFt) - 1.0) }
        val brackets = handrails.size * facts.handrailBracketsPerFlight

        return Takeoff(
            posts = posts, footings = footings, framingLf = lf, joists = joists, hangers = hangers,
            hurricaneTies = ties, ledgerFasteners = ledgerFasteners, flashingPieces = flashing, tapeRolls = tapeRolls,
            deckingLf = deckingLf, deckingSqFt = area, fastenerBoxes = fastenerBoxes, stringers = stringers, treads = treads,
            guardFt = guardFt, guardPosts = guardPosts, balusters = balusters, railLf = railLf,
            cableLf = cableLf, sections = sections, warnings = warnings,
            handrails = handrails, handrailBrackets = brackets, notes = notes
        )
    }

    /** Which level a stair flight's "to ..." words name: "upper deck" -> the upper level. -1 for a landing or grade. */
    /** Stair openings in each level's guard: one for every flight that reaches or leaves it (at most 4). */
    fun stairOpenings(plan: DeckPlan): List<Int> {
        val stops = plan.flights.map { it.to.substringAfterLast(" to ", it.to) }
        return plan.levels.indices.map { i ->
            val reaching = plan.flights.indices.count { fi -> levelOf(plan, stops[fi]) == i }
            // the first flight comes down off the top level; each later one leaves where the one before it landed
            val top = plan.levels.indices.maxByOrNull { plan.levels[it].heightFt } ?: -1
            val leaving = plan.flights.indices.count { fi -> if (fi == 0) i == top && levelOf(plan, stops[0]) != i else levelOf(plan, stops[fi - 1]) == i }
            (reaching + leaving).coerceAtMost(4)
        }
    }

    private fun levelOf(plan: DeckPlan, to: String): Int {
        if (Regex("""\blanding\b""").containsMatchIn(to) || to.contains("grade")) return -1
        plan.levels.forEachIndexed { i, l -> if (to.contains(l.name.lowercase())) return i }
        return -1
    }
}
