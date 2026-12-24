package com.example.cad

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Copied from the CAD web app (repo Jobsite-CAD, `Deck.kt`): a fix in one has to be copied to the other.
 *
 * A deck as a numbered set (Phillip, 24 Dec 2026: "why don't we make the deck build in the cad"): for each level a rail
 * plan, a framing plan and a side view, a section of every stair, and a material list, all from the same numbers.
 *
 * His rules are built in: 6x6 for every post that carries load unless he picks otherwise, wood rail in 6 and 8 ft sections cut to equal lengths with
 * the fewest a side allows, 1 1/4" balusters with a 3 1/2" gap that never passes 4". JobSite Quote counts the same way.
 *
 * What nobody gave (posts under a beam, a lumber size) gets a starting number, and [Plan.unset] names it so every page
 * can say so. Spans, footings and loads aren't checked anywhere here, and the sheets say that too.
 *
 * Inches. On the paper the house is at the top: x runs along it, y from the deck's front edge back to the house. Left and
 * right are as you stand in the yard facing the house.
 */
object Deck {
    const val WORD = "deck"
    internal const val OVERALL = "overall plan"
    internal const val RAILS = "rail plan"
    internal const val FRAMING = "deck framing"
    internal const val SIDE = "side view"
    internal const val STAIRS = "stairs"
    internal const val MATERIALS = "material list"

    enum class Side(val word: String) {
        FRONT("front"), LEFT("left"), RIGHT("right"), BACK("back");
        val across get() = this == FRONT || this == BACK
        /** The corner a spot on it is measured from. */
        val facing get() = when (this) { FRONT -> BACK; BACK -> FRONT; LEFT -> RIGHT; RIGHT -> LEFT }
        val corner get() = if (across) "left corner" else "front corner"
        companion object { fun of(w: String?) = entries.firstOrNull { it.word == w } }
    }
    /** [stringer]: how far apart the stair stringers go under it. [board]: a board and its gap. */
    enum class Decking(val word: String, val say: String, val stringer: Double, val board: Double) { WOOD("wood", "Wood", 16.0, 5.75), COMPOSITE("composite", "Composite", 12.0, 5.75), PVC("pvc", "PVC", 12.0, 5.75) }
    enum class Rail(val word: String, val say: String) { WOOD("wood", "Wood balusters"), CABLE("cable", "Cable"), GLASS("glass", "Glass panels"), ALUMINUM("aluminum", "Aluminum kit") }

    /** One deck or landing: [w] along the house, [d] out from it, [h] from the ground to the top of the decking. [posts]: under each beam, null when nobody said. [back]: the front beam's face in from the front edge. [post]: 6 for a 6x6, or 4 where he picked 4x4s for short ones. */
    data class Level(val name: String, val w: Double, val d: Double, val h: Double, val attached: Boolean = true, val joist: Int = 10, val beam: Int = 10, val plies: Int = 3, val posts: Int? = null, val back: Double = 0.0, val post: Int = 6, /** Null: the stairs put it there. */ val place: Place? = null)
    /**
     * Where a level sits from level [on]: off its [side], or straight over or under it when that's null. [gap]: the space between them, null for what the stairs
     * between them take, or touching. [over]: from [on]'s front left corner to this one's, along that side (back from the front, or to the right); null lines the stairs up.
     */
    data class Place(val on: Int, val side: Side?, val gap: Double? = null, val over: Double? = null)
    /** Stairs down from level [from] to level [to], or to the ground. [at] and [toAt]: their near edge from that side's [Side.corner], null for the next free spot. */
    data class Flight(val from: Int, val to: Int? = null, val side: Side = Side.FRONT, val at: Double? = null, val wide: Double = 36.0, val toSide: Side = Side.FRONT, val toAt: Double? = null)
    data class Plan(val levels: List<Level>, val flights: List<Flight> = emptyList(), val oc: Double = 16.0, val decking: Decking = Decking.WOOD, val rail: Rail = Rail.WOOD, val sections: List<Int> = listOf(6, 8),
                    val railHigh: Double = 36.0, val gap: Double = 3.5, /** Most between rail posts when the rail isn't wood. */ val railOc: Double = 96.0, val riser: Double = 7.75, val tread: Double = 10.0,
                    /** JobSite's own numbers, when it changed them there. */ val baluster: Double = 1.25, val mostGap: Double = 4.0, val cables: Int = 11, val stringer: Double = decking.stringer, val board: Double = decking.board,
                    val code: String? = null, val title: String = "", /** Sizes still at their starting number, by name. */ val unset: List<String> = emptyList(),
                    /** How many levels, from the first, sit straight above one another: the tallest one's posts carry them all. */ val stacked: Int = 0, /** What else the cover should ask about. */ val open: List<String> = emptyList())

    /** What's wrong, about level [level]'s or its [flight]'s [key]. [stops]: it can't be drawn like that. */
    data class Wrong(val level: Int, val key: String, val why: String, val stops: Boolean = true, val flight: Int? = null)

    private const val T = 1.5
    /** A rail post is a 4x4. */
    private const val RAIL_POST = 3.5
    private const val INSET = T + RAIL_POST / 2
    /** Off a corner to the first clear inch past its rail post. */
    const val CORNER = T + RAIL_POST
    private const val BOARD = 1.0
    /** Over this a deck needs a guard (IRC R312.1.1: more than 30"). */
    private const val GUARD_OVER = 30.0
    private val STOCK = listOf(8, 10, 12, 14, 16, 18, 20)
    private val DEEP = mapOf(6 to 5.5, 8 to 7.25, 10 to 9.25, 12 to 11.25)
    private const val E = 1e-6

    private fun ft(v: Double) = Cad.ftIn(v)
    private fun deep(n: Int) = DEEP[n] ?: (n - 0.75)
    private fun stock(inches: Double): Int = (inches / 12).let { f -> STOCK.firstOrNull { it >= f - E } ?: ceil(f - E).toInt() }

    // ------------------------------------------------------------------------------------------ working out ---

    /** Posts under each beam when nobody said: JobSite's rough guess, not a span table. */
    fun guess(l: Level): Int { var s = (mapOf(6 to 5.0, 8 to 6.5, 10 to 8.0, 12 to 9.0)[l.beam] ?: 6.5) * (if (l.plies >= 3) 1.2 else 1.0); if (l.d > 96) s *= kotlin.math.sqrt(96 / l.d); return max(2, ceil(l.w / 12 / s - 1e-9).toInt() + 1) }
    private fun posts(l: Level) = l.posts ?: guess(l)
    private fun thick(l: Level) = if (l.post >= 6) 5.5 else 3.5
    private fun by(l: Level) = "${l.post}x${l.post}"
    /** The level whose posts hold [i] up when it isn't its own. */
    private fun above(p: Plan, i: Int): Level? = if (i < p.stacked) p.levels.take(p.stacked).maxBy { it.h }.takeIf { it !== p.levels[i] } else null
    /** Stairs about as wide as the side they're on: the corner posts stand in the way. */
    private fun full(l: Level, s: Side, wide: Double) = long(l, s).let { wide > it - 2 * CORNER + E && wide <= it + E }
    private fun beams(l: Level) = if (l.attached) listOf(l.back) else listOf(l.back, l.d - l.back - l.plies * T)
    private fun postAt(l: Level) = posts(l).let { n -> (0 until n).map { thick(l) / 2 + it * (l.w - thick(l)) / (n - 1) } }
    /** From the ground to the underside of the beam. */
    fun postHigh(l: Level) = l.h - BOARD - deep(l.joist) - deep(l.beam)
    private fun long(l: Level, s: Side) = if (s.across) l.w else l.d
    private fun xy(l: Level, s: Side, a: Double, out: Double) = when (s) { Side.FRONT -> a to -out; Side.BACK -> a to l.d + out; Side.LEFT -> -out to a; Side.RIGHT -> l.w + out to a }

    /** Where flight [f] leaves or lands on a level's side. */
    class Hole(val flight: Int, val side: Side, val a: Double, val b: Double, val down: Boolean)
    /** Rail between two posts, center to center; [clear] is the piece between them, cut from a [stock] ft section. */
    private class Bay(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val clear: Double, val stock: Int, val balusters: Int, val gap: Double)
    private class Guard(val posts: List<Pair<Double, Double>>, val bays: List<Bay>)
    class Stair(val rise: Double, val risers: Int, val each: Double, val run: Double, val stringers: Int, val board: Int)

    fun rise(p: Plan, f: Flight) = p.levels[f.from].h - (f.to?.let { p.levels[it].h } ?: 0.0)
    fun stair(p: Plan, f: Flight): Stair { val r = rise(p, f); val n = max(1, ceil(r / p.riser - 1e-9).toInt()); val run = (n - 1) * p.tread
        return Stair(r, n, r / n, run, ceil(f.wide / p.stringer - 1e-9).toInt() + 1, stock(hypot(r, run) + 12)) }

    /** The openings on level [i], the ones nobody placed put where there's room: a front corner first. */
    fun holes(p: Plan, i: Int): List<Hole> {
        val l = p.levels[i]; val out = mutableListOf<Hole>()
        val all = p.flights.flatMapIndexed { n, f -> listOfNotNull(if (f.from == i) Triple(n, f.side to f.at, true) else null, if (f.to == i) Triple(n, f.toSide to f.toAt, false) else null) }
        for ((n, where, down) in all.sortedBy { it.second.second == null }) {
            val (side, at) = where; val wide = p.flights[n].wide; val end = long(l, side) - CORNER - wide
            fun free(a: Double) = out.none { it.side == side && a < it.b + RAIL_POST - E && it.a < a + wide + RAIL_POST - E }
            // both on the house: the stairs run along it, so both ends are the same distance out
            val f = p.flights[n]; val up = p.levels[f.from]; val low = f.to?.let { p.levels[it] }
            val line = if (at == null && low != null && up.attached && low.attached && up.h > low.h && !side.across && f.toSide == f.side.facing)
                (if (down) CORNER + max(0.0, up.d - low.d) else holes(p, f.from).first { it.flight == n && it.down }.a + low.d - up.d).takeIf { it >= CORNER - E && it <= end + E && free(it) } else null
            // closer to a corner than a second post has room for is tight to it
            val a = if (full(l, side, wide)) (long(l, side) - wide) / 2 else at?.let { if (it < CORNER + RAIL_POST) CORNER else if (it > end - RAIL_POST && it <= end + CORNER) end else it }
                ?: line ?: (listOf(if (side.across) end else CORNER, if (side.across) CORNER else end) + generateSequence(CORNER) { it + 6 }.takeWhile { it < end }).firstOrNull(::free) ?: end
            out += Hole(n, side, a, a + wide, down)
        }
        return out.sortedBy { it.flight }
    }

    /** Where a level's front left corner is on the whole deck: x along the house, y from the house (minus is out from it). [set]: false when nothing says where it goes, so it's drawn off to the side. */
    class Spot(val x: Double, val y: Double, val set: Boolean = true)

    private fun mid(p: Plan, i: Int, n: Int, down: Boolean) = holes(p, i).first { it.flight == n && it.down == down }.let { (it.a + it.b) / 2 }
    /** How far out from the level above the one below starts: the bottom step stands on it. */
    private fun reach(p: Plan, f: Flight) = stair(p, f).run.let { it - min(it, p.tread) }

    /** Every level's place on the whole deck. The first is where the others are measured from; what's on the house has its back on it. */
    fun spots(p: Plan): List<Spot> {
        val out = arrayOfNulls<Spot>(p.levels.size); val first = p.levels[0]; out[0] = Spot(0.0, -first.d)
        fun put(i: Int, x: Double, y: Double) { val l = p.levels[i]; out[i] = Spot(x, if (l.attached) -l.d else y) }
        for (i in 1 until min(p.stacked, p.levels.size)) put(i, 0.0, -p.levels[i].d)
        /** From the corner of the level flight [n] leaves to the corner of the one it lands on, when it can get there straight. */
        fun step(n: Int): Pair<Double, Double>? { val f = p.flights[n]; val to = f.to ?: return null; if (f.toSide != f.side.facing) return null
            val a = xy(p.levels[f.from], f.side, mid(p, f.from, n, true), reach(p, f)); val b = xy(p.levels[to], f.toSide, mid(p, to, n, false), 0.0); return a.first - b.first to a.second - b.second }
        fun placed(i: Int, q: Place, s: Spot) { val l = p.levels[i]; val on = p.levels[q.on]
            // stairs that already run that way say how far, and line it up
            val by = p.flights.indices.firstNotNullOfOrNull { n -> val f = p.flights[n]; if (f.from == q.on && f.to == i && f.side == q.side) step(n) else if (f.from == i && f.to == q.on && f.toSide == q.side) step(n)?.let { -it.first to -it.second } else null }
            when (q.side) {
                null -> put(i, s.x + (q.over ?: 0.0), s.y + on.d - l.d)
                Side.LEFT -> put(i, if (q.gap == null && by != null) s.x + by.first else s.x - l.w - (q.gap ?: 0.0), s.y + (q.over ?: by?.second ?: 0.0))
                Side.RIGHT -> put(i, if (q.gap == null && by != null) s.x + by.first else s.x + on.w + (q.gap ?: 0.0), s.y + (q.over ?: by?.second ?: 0.0))
                Side.FRONT -> put(i, s.x + (q.over ?: by?.first ?: 0.0), if (q.gap == null && by != null) s.y + by.second else s.y - l.d - (q.gap ?: 0.0))
                Side.BACK -> put(i, s.x + (q.over ?: by?.first ?: 0.0), if (q.gap == null && by != null) s.y + by.second else s.y + on.d + (q.gap ?: 0.0)) } }
        for (turn in p.levels.indices) {
            for (i in p.levels.indices) if (out[i] == null) p.levels[i].place?.let { q -> out.getOrNull(q.on)?.let { placed(i, q, it) } }
            // one at a time, so a place he gave always goes ahead of the stairs
            p.flights.indices.firstOrNull { n -> val f = p.flights[n]; val a = out[f.from]; val b = f.to?.let { out[it] }; f.to != null && (a == null) != (b == null) && p.levels[if (a == null) f.from else f.to].place == null && step(n) != null }?.let { n ->
                val f = p.flights[n]; val (dx, dy) = step(n)!!; val a = out[f.from]; if (a != null) put(f.to!!, a.x + dx, a.y + dy) else out[f.to!!]!!.let { put(f.from, it.x - dx, it.y - dy) } }
        }
        for (i in out.indices) if (out[i] == null) { val x = out.indices.maxOf { k -> out[k]?.let { it.x + p.levels[k].w } ?: 0.0 } + 36; out[i] = Spot(x, -p.levels[i].d, false) }
        return out.map { it!! }
    }

    /** What doesn't go together once the levels are where they're said to be. */
    private fun fits(p: Plan): List<Wrong> {
        val out = mutableListOf<Wrong>(); val at = spots(p); fun warn(i: Int, why: String) { out += Wrong(i, "place", why, false) }
        p.flights.forEachIndexed { n, f -> val to = f.to
            if (to != null && at[f.from].set && at[to].set) {
                val (ax, ay) = xy(p.levels[f.from], f.side, mid(p, f.from, n, true), reach(p, f)); val (bx, by) = xy(p.levels[to], f.toSide, mid(p, to, n, false), 0.0)
                val off = hypot(at[f.from].x + ax - at[to].x - bx, at[f.from].y + ay - at[to].y - by); val who = if (to == 0) f.from else to
                if (f.toSide != f.side.facing) warn(who, "${mark(n)} leaves ${p.levels[f.from].name}'s ${f.side.word} and lands on ${p.levels[to].name}'s ${f.toSide.word}. Straight stairs can't do that: they need a landing to turn on, or another side.")
                else if (off > 1) warn(who, "${mark(n)} ends ${ft(off)} from where it lands on ${p.levels[to].name}. Move the stairs or the level.") } }
        for (i in p.levels.indices) for (k in 0 until i) if (at[i].set && at[k].set) { val a = p.levels[i]; val b = p.levels[k]
            val over = min(at[i].x + a.w, at[k].x + b.w) - max(at[i].x, at[k].x) > 1 && min(at[i].y + a.d, at[k].y + b.d) - max(at[i].y, at[k].y) > 1
            val top = if (a.h > b.h) a else b; val low = if (a.h > b.h) b else a; val room = top.h - BOARD - deep(top.joist) - deep(top.beam) - low.h
            if (over && room < 80) warn(i, if (room <= 0) "${a.name} and ${b.name} are in the same spot, ${ft(top.h - low.h)} apart in height. Move one." else "There's only ${ft(room)} of headroom on ${low.name} under ${top.name}'s beam.") }
        return out
    }

    private fun guard(p: Plan, i: Int): Guard? {
        val l = p.levels[i]; if (l.h <= GUARD_OVER + E) return null
        val open = holes(p, i); val posts = linkedMapOf<Pair<Long, Long>, Pair<Double, Double>>(); val bays = mutableListOf<Bay>()
        fun post(x: Double, y: Double) { posts[(x * 16).roundToLong() to (y * 16).roundToLong()] = x to y }
        val most = (if (p.rail == Rail.WOOD) p.sections.max() * 12.0 else p.railOc)
        for (s in Side.entries) if (s != Side.BACK || !l.attached) {
            var from = INSET; val last = long(l, s) - INSET
            if (open.any { it.side == s && full(l, s, it.b - it.a) }) { for (at in listOf(from, last)) xy(l, s, at, -INSET).let { post(it.first, it.second) }; continue }
            val stops = open.filter { it.side == s }.sortedBy { it.a }.map { it.a - RAIL_POST / 2 to it.b + RAIL_POST / 2 } + (last to last)
            for ((to, next) in stops) {
                if (to - from > E) {
                    val n = max(1, ceil((to - from + 2 * INSET) / most - 1e-9).toInt()); val each = (to - from) / n; val clear = each - RAIL_POST
                    for (k in 0..n) xy(l, s, from + k * each, -INSET).let { post(it.first, it.second) }
                    val want = min(p.gap, p.mostGap); var b = max(0, floor((clear - want) / (p.baluster + want) + 1e-9).toInt()); if ((clear - b * p.baluster) / (b + 1) > p.mostGap + 1e-9) b++
                    if (p.rail != Rail.WOOD) b = 0
                    if (clear > E) for (k in 0 until n) { val (x0, y0) = xy(l, s, from + k * each, -INSET); val (x1, y1) = xy(l, s, from + (k + 1) * each, -INSET)
                        bays += Bay(x0, y0, x1, y1, clear, p.sections.sorted().firstOrNull { it * 12 >= clear - E } ?: p.sections.max(), b, (clear - b * p.baluster) / (b + 1)) }
                } else xy(l, s, from, -INSET).let { post(it.first, it.second) }
                from = next
            }
            xy(l, s, last, -INSET).let { post(it.first, it.second) }
        }
        return Guard(posts.values.toList(), bays)
    }

    // --------------------------------------------------------------------------------------------- checking ---

    fun check(p: Plan): List<Wrong> {
        val out = mutableListOf<Wrong>()
        p.levels.forEachIndexed { i, l ->
            fun bad(key: String, why: String) { out += Wrong(i, key, why) }
            fun warn(key: String, why: String) { out += Wrong(i, key, why, false) }
            if (l.w !in 36.0..720.0) bad("width", "I can draw 3' to 60' along the house.")
            if (l.d !in 36.0..360.0) bad("depth", "I can draw 3' to 30' out from the house.")
            if (l.h !in 6.0..360.0) bad("height", "I can draw a deck 6\" to 30' up.")
            if (posts(l) !in 2..20 || posts(l) * thick(l) > l.w) bad("posts", "That many ${by(l)} posts don't go under ${ft(l.w)} of beam. It takes 2 or more.")
            if (l.back < 0 || l.back + l.plies * T > l.d / (if (l.attached) 1 else 2) - 12) bad("back", "The beam can't be in that far.")
            if (out.any { it.level == i }) return@forEachIndexed
            val inside = l.d - (if (l.attached) 1 else 2) * l.back
            if (l.back > inside / 4 + E) warn("back", "The joists run ${ft(l.back)} past the beam, more than a quarter of the ${ft(inside)} behind it. The IRC stops at a quarter (R507.6).")
            if (postHigh(l) < 0) warn("height", "At ${ft(l.h)} up there's no room for a 2x${l.joist} joist on a 2x${l.beam} beam. It needs ${ft(BOARD + deep(l.joist) + deep(l.beam))}, or the beam flush with the joists, which isn't drawn.")
            else if (postHigh(l) > 168 + E) warn("height", "The posts are ${ft(postHigh(l))} tall. Have an engineer look at a ${by(l)} over 14'.")
            val hs = holes(p, i)
            for (h in hs) { val f = p.flights[h.flight]; val key = if (h.down) "at" else "toat"
                if (h.side == Side.BACK && l.attached) out += Wrong(f.from, if (h.down) "side" else "toside", "${l.name}'s back is on the house.", flight = h.flight)
                else if (full(l, h.side, f.wide)) { if (l.h > GUARD_OVER + E) out += Wrong(f.from, "wide", "${ft(f.wide)} stairs take all of ${l.name}'s ${h.side.word}, so its corner posts stand in the way. Make ${l.name} ${ft(f.wide + 2 * CORNER)} there, or the stairs narrower.", false, h.flight) }
                else if (h.a < CORNER - E || h.b > long(l, h.side) - CORNER + E) out += Wrong(f.from, key, "${ft(f.wide)} stairs there run past the corner post of ${l.name}'s ${h.side.word}, which is ${ft(long(l, h.side))} long.", flight = h.flight)
                else hs.firstOrNull { it !== h && it.flight < h.flight && it.side == h.side && h.a < it.b + RAIL_POST - E && it.a < h.b + RAIL_POST - E }?.let { out += Wrong(f.from, key, "Two stairs run into each other on ${l.name}'s ${h.side.word}.", flight = h.flight) } }
        }
        p.flights.forEachIndexed { n, f ->
            val r = rise(p, f)
            if (f.wide !in 24.0..144.0) out += Wrong(f.from, "wide", "I can draw stairs 2' to 12' wide.", flight = n)
            else if (f.wide < 36) out += Wrong(f.from, "wide", "The IRC wants stairs 36\" wide or more (R311.7.1).", false, n)
            if (r < 12) out += Wrong(f.from, "to", if (r <= 0) "Stairs go down, and that isn't lower." else "That's only ${ft(r)} down, one step. I can draw 12\" and up.", flight = n)
            else if (r > 240) out += Wrong(f.from, "to", "That's ${ft(r)} in one flight. I can draw 20'.", flight = n)
            else if (r > 151) out += Wrong(f.from, "to", "That's ${ft(r)} in one flight. The IRC wants a landing every 151\" (R311.7.3).", false, n)
        }
        p.levels.forEachIndexed { i, l -> if (l.attached && (l.place?.side == Side.FRONT || l.place?.side == Side.BACK)) out += Wrong(i, "place", "${l.name}'s back is on the house, so it goes left, right, over or under.") }
        // measured only when everything can be drawn
        if (out.none { it.stops } && p.riser in 4.0..12.0 && p.tread in 6.0..24.0) out += fits(p)
        if (p.riser !in 4.0..12.0) out += Wrong(0, "riser", "I can draw risers 4\" to 12\".") else if (p.riser > 7.75 + E) out += Wrong(0, "riser", "The IRC stops at 7 3/4\" (R311.7.5.1).", false)
        if (p.tread !in 6.0..24.0) out += Wrong(0, "tread", "I can draw treads 6\" to 24\".") else if (p.tread < 10 - E) out += Wrong(0, "tread", "The IRC wants 10\" or more (R311.7.5.2).", false)
        if (p.railHigh !in 24.0..60.0) out += Wrong(0, "railhigh", "I can draw a rail 24\" to 60\" high.") else if (p.railHigh < 36 - E) out += Wrong(0, "railhigh", "The IRC wants 36\" or more (R312.1.2).", false)
        if (p.gap !in 1.0..6.0) out += Wrong(0, "gap", "I can draw gaps 1\" to 4\".") else if (p.gap > p.mostGap + E) out += Wrong(0, "gap", "A 4\" ball can't pass (R312.1.3), so it's drawn at 4\" or less.", false)
        if (p.railOc !in 24.0..96.0) out += Wrong(0, "railoc", "Rail posts go 2' to 8' apart.")
        return out
    }

    // ----------------------------------------------------------------------------------------------- drawing ---

    private fun size(l: Level) = "${ft(l.w)} × ${ft(l.d)}"
    private fun pen(p: Plan, l: Level): Cad.Pen { val run = p.flights.filter { p.levels[it.from] === l }.maxOfOrNull { stair(p, it).run } ?: 0.0; return Cad.Pen(Cad.textFor(max(l.w, l.d + run)) * 1.25) }
    private fun cross(p: Cad.Pen, l: Level, x: Double, y: Double, layer: String = Cad.FRAME) { val r = thick(l) / 2; p.rect(x - r, y - r, 2 * r, 2 * r, layer); p.line(x - r, y - r, x + r, y + r, layer); p.line(x - r, y + r, x + r, y - r, layer) }
    private fun house(p: Cad.Pen, l: Level, words: String) { p.line(-12.0, l.d, l.w + 12, l.d, Cad.HIDDEN); p.label(l.w / 2, l.d + p.text * (if (l.attached) 1.4 else 6.5), words, p.text) }
    /** The space flight [f] takes on level [i]'s paper, x0 y0 x1 y1. */
    fun footprint(p: Plan, i: Int, h: Hole): DoubleArray { val l = p.levels[i]; val run = if (h.down) max(stair(p, p.flights[h.flight]).run, 6.0) else 6.0
        val (x0, y0) = xy(l, h.side, h.a, 0.0); val (x1, y1) = xy(l, h.side, h.b, run); return doubleArrayOf(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)) }
    private fun to(p: Plan, f: Flight) = f.to?.let { p.levels[it].name } ?: "ground"
    private fun mark(n: Int) = "ST${n + 1}"

    /** Sheet numbers: the overall plan is A-1, then a rail plan a level; framing and a side view a level, then a section a stair. */
    private fun rail(i: Int) = "A-${i + 2}"
    private fun frame(i: Int) = "S-${2 * i + 1}"
    private fun section(p: Plan, n: Int) = "S-${2 * p.levels.size + n + 1}"

    /** Every level together from above, where each one sits, and which sheets build it (Phillip, 24 Dec 2026: all blueprints need their overview). */
    fun overall(p: Plan): Cad.Drawing {
        val at = spots(p); val ls = p.levels; val holes = ls.indices.map { holes(p, it) }
        val x0 = ls.indices.minOf { at[it].x }; val x1 = ls.indices.maxOf { at[it].x + ls[it].w }; val y0 = ls.indices.minOf { at[it].y }; val y1 = ls.indices.maxOf { at[it].y + ls[it].d }
        val c = Cad.Pen(Cad.textFor(max(x1 - x0, y1 - y0)) * 1.1); val boxes = mutableListOf<DoubleArray>()
        /** A line at height [h]: dashed where a higher level is over it. */
        fun line(ax: Double, ay: Double, bx: Double, by: Double, h: Double) {
            val up = ls.indices.filter { ls[it].h > h + E }.map { doubleArrayOf(at[it].x, at[it].y, at[it].x + ls[it].w, at[it].y + ls[it].d) }; val flat = abs(ay - by) < E
            val lo = if (flat) min(ax, bx) else min(ay, by); val hi = if (flat) max(ax, bx) else max(ay, by)
            val cuts = (listOf(lo, hi) + up.flatMap { if (flat) listOf(it[0], it[2]) else listOf(it[1], it[3]) }.filter { it > lo + E && it < hi - E }).sorted()
            for ((a, b) in cuts.zipWithNext()) if (b - a > E) { val m = (a + b) / 2; val mx = if (flat) m else ax; val my = if (flat) ay else m
                val under = up.any { mx > it[0] + E && mx < it[2] - E && my > it[1] + E && my < it[3] - E }
                if (flat) c.line(a, ay, b, ay, if (under) Cad.HIDDEN else Cad.FRAME) else c.line(ax, a, ax, b, if (under) Cad.HIDDEN else Cad.FRAME) }
        }
        fun box(x: Double, y: Double, w: Double, d: Double, h: Double) { line(x, y, x + w, y, h); line(x, y + d, x + w, y + d, h); line(x, y, x, y + d, h); line(x + w, y, x + w, y + d, h) }
        for (i in ls.indices) box(at[i].x, at[i].y, ls[i].w, ls[i].d, ls[i].h)
        p.flights.forEachIndexed { n, f -> val l = ls[f.from]; val s = at[f.from]; val h = holes[f.from].first { it.flight == n && it.down }; val st = stair(p, f)
            fun q(a: Double, o: Double, b: Double, e: Double) { val (ax, ay) = xy(l, h.side, a, o); val (bx, by) = xy(l, h.side, b, e); line(s.x + ax, s.y + ay, s.x + bx, s.y + by, l.h - 1) }
            for (k in 1 until st.risers) q(h.a, k * p.tread, h.b, k * p.tread); q(h.a, 0.0, h.a, st.run); q(h.b, 0.0, h.b, st.run)
            val (mx, my) = xy(l, h.side, (h.a + h.b) / 2, (max(1, st.risers / 2) - 0.5) * p.tread); val z = c.text * 0.8; val w = 8 * z * 0.6; val (hw, hh) = if (h.side.across) w / 2 to z else z to w / 2
            c.label(s.x + mx, s.y + my, "${mark(n)} DOWN", z, if (h.side.across) 0.0 else 90.0); boxes += doubleArrayOf(s.x + mx - hw, s.y + my - hh, s.x + mx + hw, s.y + my + hh) }
        // the highest first: it has the middle, and what's under it goes where there's room
        for (i in ls.indices.sortedByDescending { ls[it].h }) { val l = ls[i]; val s = at[i]; val words = listOf(l.name.uppercase(), "${ft(l.h)} UP", "${rail(i)}, ${frame(i)}")
            val z = min(c.text, l.w * 0.95 / (words.maxOf { it.length } * 0.72)); val hw = words.maxOf { it.length } * z * 0.36; val hh = z * 2.2; val up = ls.indices.filter { ls[it].h > l.h }
            fun hit(x: Double, y: Double, b: DoubleArray) = x - hw < b[2] && x + hw > b[0] && y - hh < b[3] && y + hh > b[1]
            val spots = listOf(0.5, 0.8, 0.2).flatMap { fy -> listOf(0.5, 0.25, 0.75).map { fx -> s.x + max(hw, min(l.w - hw, l.w * fx)) to s.y + max(hh, min(l.d - hh, l.d * fy)) } }.filter { (x, y) -> boxes.none { hit(x, y, it) } }
            val (x, y) = spots.firstOrNull { (x, y) -> up.none { hit(x, y, doubleArrayOf(at[it].x, at[it].y, at[it].x + ls[it].w, at[it].y + ls[it].d)) } } ?: spots.firstOrNull() ?: (s.x + l.w / 2 to s.y + l.d / 2)
            boxes += doubleArrayOf(x - hw, y - hh, x + hw, y + hh); words.forEachIndexed { k, t -> c.label(x, y + z * 1.4 * (1 - k), t, z) } }
        val on = ls.indices.filter { ls[it].attached }
        if (on.isNotEmpty()) { val a = on.minOf { at[it].x }; val b = on.maxOf { at[it].x + ls[it].w }; c.line(a - 12, 0.0, b + 12, 0.0, Cad.HIDDEN); c.label((a + b) / 2, c.text * 1.4, "HOUSE", c.text) }
        // stairs can run out past the levels: the sizes go outside of them too
        val low = min(y0, c.segs.minOf { min(it.y1, it.y2) }); val left = min(x0, c.segs.minOf { min(it.x1, it.x2) })
        c.dim(x1, y0, x0, y0, y0 - low + c.text * 3); c.dim(x0, y0, x0, y1, x0 - left + c.text * 3)
        val back = if (on.isEmpty()) y1 else 0.0; val from = if (on.isEmpty()) "the back of it all" else "the house"
        val sits = if (ls.size < 2) null else Cad.Table("Where each level sits", listOf("Level", "Sheets", "Size", "Left end", "Front edge", "Top of decking"), listOf(24, 18, 24, 24, 24, 16), ls.indices.map { i -> val l = ls[i]
            listOf(l.name, "${rail(i)}, ${frame(i)}, S-${2 * i + 2}", size(l), if (!at[i].set) "Not set" else (at[i].x - x0).let { if (it < 1.0 / 16) "The left end of it all" else "${ft(it)} over" }, if (!at[i].set) "Not set" else "${ft(back - at[i].y)} from $from", "${ft(l.h)} up") })
        val stairs = if (p.flights.isEmpty()) null else Cad.Table("Stairs", listOf("Stairs", "Sheet", "From", "To", "Steps", "Wide"), listOf(16, 14, 30, 30, 20, 16), p.flights.mapIndexed { n, f -> val s = stair(p, f); listOf(mark(n), section(p, n), ls[f.from].name, to(p, f).replaceFirstChar { it.uppercase() }, "${s.risers} at ${ft(s.each)}", ft(f.wide)) })
        val notes = ls.indices.filter { !at[it].set }.map { "⚠ Where ${ls[it].name} sits isn't set, so it's drawn off to the side." } + check(p).filter { it.key == "place" && !it.stops }.map { "⚠ " + it.why } +
            listOfNotNull(if (ls.size > 1) "Left end: measured along the house from the left end of the deck. Dashed: under a higher level." else null,
                if (p.flights.any { it.to != null }) "Where stairs land on another level, it starts one tread in under the bottom step, so the stringers stand on it." else null, "Seen from above${if (on.isEmpty()) "" else ", house at the top"}. The rail, posts and joists are on the sheets named on each level.")
        return Cad.Drawing(WORD, "${p.title.ifBlank { ls[0].name }}, $OVERALL", c.segs, c.labels, OVERALL, notes, "", tables = listOfNotNull(sits, stairs))
    }

    /** From above: the edge, the rail with its posts, the posts below and the stairs. It's also what the page drags on. */
    fun rails(p: Plan, i: Int): Cad.Drawing {
        val l = p.levels[i]; val c = pen(p, l); val g = guard(p, i); val notes = mutableListOf<String>(); val hs = holes(p, i)
        c.rect(0.0, 0.0, l.w, l.d)
        for (b in beams(l)) { c.rect(0.0, b, l.w, l.plies * T, Cad.HIDDEN); for (x in postAt(l)) cross(c, l, x, b + l.plies * T / 2, Cad.HIDDEN) }
        if (l.attached) house(c, l, "HOUSE")
        val tag = c.text * 0.62
        g?.let { for (b in it.bays) { val up = abs(b.y1 - b.y0) > abs(b.x1 - b.x0); val len = hypot(b.x1 - b.x0, b.y1 - b.y0); val ux = (b.x1 - b.x0) / len; val uy = (b.y1 - b.y0) / len
                for (o in listOf(-0.75, 0.75)) c.line(b.x0 + ux * RAIL_POST / 2 - uy * o, b.y0 + uy * RAIL_POST / 2 + ux * o, b.x1 - ux * RAIL_POST / 2 - uy * o, b.y1 - uy * RAIL_POST / 2 + ux * o)
                for (k in 0 until b.balusters) { val d = RAIL_POST / 2 + b.gap * (k + 1) + p.baluster * (k + 0.5); c.rect(b.x0 + ux * d - p.baluster / 2, b.y0 + uy * d - p.baluster / 2, p.baluster, p.baluster, Cad.FIXTURE) }
                // in from the edge, past the beam and its posts
                val mx = (b.x0 + b.x1) / 2; val my = (b.y0 + b.y1) / 2; val words = Cad.ftIn(b.clear); val off = c.text * 1.3 + if (up) 0.0 else l.back + l.plies * T
                if (words.length * tag * 0.62 < b.clear) c.label(mx + (if (!up) 0.0 else if (mx < l.w / 2) off else -off), my + (if (up) 0.0 else if (my < l.d / 2) off else -off), words, tag, if (up) 90.0 else 0.0) }
            for ((x, y) in it.posts) c.rect(x - RAIL_POST / 2, y - RAIL_POST / 2, RAIL_POST, RAIL_POST) }
        for (h in hs) { val f = p.flights[h.flight]; val s = stair(p, f)
            fun q(a: Double, out: Double, b: Double, o: Double, layer: String = Cad.FRAME) { val (x0, y0) = xy(l, h.side, a, out); val (x1, y1) = xy(l, h.side, b, o); c.line(x0, y0, x1, y1, layer) }
            if (h.down) { for (k in 0 until s.risers) q(h.a, k * p.tread, h.b, k * p.tread); q(h.a, 0.0, h.a, s.run); q(h.b, 0.0, h.b, s.run) }
            val (x, y) = xy(l, h.side, (h.a + h.b) / 2, if (h.down) max(s.run / 2, c.text) else -c.text * 1.5)
            val turn = if (h.side.across) 0.0 else 90.0
            c.label(x, y, if (h.down) "${mark(h.flight)} DOWN ${s.risers}R" else "${mark(h.flight)} UP", c.text * 0.75, turn)
            val near = if (h.side.across) h.a <= l.w - h.b else h.a <= l.d - h.b
            // from the closer corner, on the stairs' own side
            val (e, n) = if (near) 0.0 to h.a else h.b to long(l, h.side); val (x0, y0) = xy(l, h.side, e, 0.0); val (x1, y1) = xy(l, h.side, n, 0.0)
            c.dim(x0, y0, x1, y1, c.text * 2 * (if (h.side == Side.FRONT || h.side == Side.RIGHT) -1 else 1)) }
        fun out(s: Side) = hs.filter { it.side == s && it.down }.maxOfOrNull { stair(p, p.flights[it.flight]).run } ?: 0.0
        c.dim(l.w, 0.0, 0.0, 0.0, max(out(Side.FRONT), c.text * 2.5) + c.text * 3); c.dim(0.0, 0.0, 0.0, l.d, max(out(Side.LEFT), c.text * 2.5) + c.text * 3)
        c.label(l.w / 2, l.d / 2 + c.text, l.name.uppercase(), c.text * 1.3); c.label(l.w / 2, l.d / 2 - c.text, "TOP OF DECKING ${ft(l.h)} UP", c.text)
        for (w in check(p)) if (!w.stops && (w.flight?.let { p.flights[it].from == i } ?: (w.level == i && w.key !in SHARED && w.key != "place"))) notes += "⚠ " + w.why
        if (g == null) notes += "No rail drawn: ${ft(l.h)} up is not over 30\", where the IRC starts wanting one (R312.1.1)."
        else {
            val b = g.bays.groupBy { it.clear to it.stock }.map { (k, v) -> "${v.size} at ${ft(k.first)}" + if (p.rail == Rail.WOOD) " from ${k.second}' sections" else "" }
            notes += "${g.posts.size} rail posts, 4x4. Rail between them: ${b.joinToString(", ")}. The small numbers on the plan are post face to post face: cut to those."
            if (p.rail == Rail.WOOD) g.bays.maxByOrNull { it.gap }?.let { x -> notes += "${g.bays.sumOf { it.balusters }} balusters ${ft(p.baluster)} wide, spread even. The widest gap is ${ft(x.gap)}. The most allowed is 4\" (R312.1.3)." }
            if (p.rail == Rail.CABLE) notes += "${p.cables} cables a bay. Follow the maker's post spacing and tension."
            notes += "Rail ${ft(p.railHigh)} high off the decking. How its posts bolt to the rim isn't drawn: use a tested connector or detail."
        }
        for (h in hs) if (h.down) { val f = p.flights[h.flight]; val s = stair(p, f); notes += "${mark(h.flight)}: ${ft(f.wide)} wide, down ${ft(s.rise)} to ${to(p, f)}, ${s.risers} risers, ${ft(s.run)} out from the edge." }
        notes += "Seen from above, house at the top. Dashed: the beam and its posts, underneath."
        return Cad.Drawing(WORD, "${l.name} ${size(l)}, $RAILS", c.segs, c.labels, RAILS, notes, "")
    }

    fun framing(p: Plan, i: Int): Cad.Drawing {
        val l = p.levels[i]; val c = Cad.Pen(Cad.textFor(max(l.w, l.d)) * 1.25); val js = Cad.layout(l.w, Cad.Layout(p.oc), T); val px = postAt(l); val bt = l.plies * T
        c.rect(0.0, l.d - T, l.w, T); c.rect(0.0, 0.0, l.w, T)
        for (x in js) c.rect(x - T / 2, T, T, l.d - 2 * T)
        for (b in beams(l)) { c.rect(0.0, b, l.w, bt, Cad.HIDDEN); for (x in px) cross(c, l, x, b + bt / 2) }
        if (l.attached) house(c, l, "HOUSE. LEDGER 2x${l.joist}")
        // clear of the joist lines, so it can be read
        fun words(y: Double, t: String, z: Double) { val w = t.length * z * 0.6; c.label(l.w / 2, y, t, z); val b = doubleArrayOf(l.w / 2 - w / 2, y - z * 0.8, l.w / 2 + w / 2, y + z * 0.8); clear(c, b) }
        words(l.d * 0.58 + c.text * 1.1, "2x${l.joist} JOISTS AT ${Cad.space(p.oc)} ON CENTER", c.text); words(l.d * 0.58 - c.text * 1.1, "(${l.plies}) 2x${l.beam} BEAM BELOW, ${px.size} ${by(l)} POSTS" + if (l.attached) "" else " EACH", c.text)
        // every post off the left end, so nobody adds up spaces
        c.dim(l.w, 0.0, 0.0, 0.0, c.text * (2.6 + 2.2 * px.size)); c.dim(0.0, 0.0, 0.0, l.d, c.text * 5.5)
        px.forEachIndexed { k, x -> c.dim(x, 0.0, 0.0, 0.0, c.text * (2.4 + 2.2 * k), ft(x)) }
        beams(l).forEach { b -> c.dim(l.w, 0.0, l.w, b + bt / 2, -c.text * (if (b == beams(l)[0]) 2.5 else 5.0), ft(b + bt / 2)) }
        if (js.size > 2) c.dim(0.0, l.d, js[1], l.d, c.text * (if (l.attached) 3.2 else 2.0), ft(js[1]))
        val notes = mutableListOf<String>()
        if (l.posts == null) notes += "⚠ Posts under the beam aren't set. ${px.size} is a rough guess, not a span table. Set it from your span chart."
        if (l.name + " joist size" in p.unset) notes += "⚠ Joist size isn't set. 2x${l.joist} is a starting size."
        if (l.name + " beam" in p.unset) notes += "⚠ Beam size isn't set. (${l.plies}) 2x${l.beam} is a starting size."
        notes += "⚠ Footing size and depth aren't set: the load, the soil and the frost line decide them."
        notes += "${js.size} joists 2x${l.joist}, cut ${ft(l.d - 2 * T)}, the first ${Cad.space(p.oc)} from the left end to its center. " + (if (l.attached) "A ledger on the house and a rim in front" else "A rim front and back") + ", ${ft(l.w)} each."
        notes += "Dimensions along the front are from the left end to each post's center; up the right side, from the front edge to the ${if (l.attached) "beam's" else "beams'"} center. Posts are ${ft(px[1] - px[0])} apart."
        notes += "Spans, loads, the ledger's fasteners, hangers, ties and bracing aren't checked or drawn. Check them against your span chart and the town."
        return Cad.Drawing(WORD, "${l.name} ${size(l)}, $FRAMING", c.segs, c.labels, FRAMING, notes, "")
    }
    /** Takes the lines out of box [b]. */
    private fun clear(c: Cad.Pen, b: DoubleArray) {
        val out = c.segs.flatMap { s -> if (abs(s.x1 - s.x2) > E || s.x1 < b[0] || s.x1 > b[2] || max(s.y1, s.y2) < b[1] || min(s.y1, s.y2) > b[3]) listOf(s)
            else { val lo = min(s.y1, s.y2); val hi = max(s.y1, s.y2); listOf(lo to b[1], b[3] to hi).filter { it.second > it.first }.map { s.copy(y1 = it.first, y2 = it.second) } } }
        c.segs.clear(); c.segs += out
    }

    /** Cut through from the left: how high everything is and how long the posts are. */
    fun side(p: Plan, i: Int): Cad.Drawing {
        val l = p.levels[i]; val rail = l.h > GUARD_OVER + E; val c = Cad.Pen(Cad.textFor(max(l.d, l.h + p.railHigh)) * 1.15); val jd = deep(l.joist); val bd = deep(l.beam); val bt = l.plies * T
        val top = l.h - BOARD; val under = top - jd; val post = postHigh(l)
        c.line(-c.text * 9, 0.0, l.d + c.text * 4, 0.0); c.label(-c.text * 6, -c.text, "GROUND", c.text * 0.8)
        c.rect(0.0, top, l.d, BOARD); c.rect(T, under, l.d - 2 * T, jd); c.rect(0.0, under, T, jd); c.rect(l.d - T, under, T, jd)
        for (b in beams(l)) {
            for (k in 0 until l.plies) c.rect(b + k * T, under - bd, T, bd)
            if (post > 0) { val x = b + bt / 2; c.rect(x - thick(l) / 2, 0.0, thick(l), post); c.rect(x - 8, -24.0, 16.0, 24.0, Cad.HIDDEN) }
        }
        if (l.attached) { c.line(l.d, 0.0, l.d, l.h + p.railHigh + 12); c.label(l.d + c.text * 1.5, l.h + p.railHigh / 2, "HOUSE", c.text, 90.0) }
        if (rail) { val back = if (l.attached) l.d else l.d - T
            c.rect(T, under, RAIL_POST, l.h + p.railHigh - under); c.rect(T, l.h + p.railHigh - T, back - T, T); c.rect(T, l.h + 2, back - T, T)
            c.dim(0.0, l.h, 0.0, l.h + p.railHigh, c.text * 2, ft(p.railHigh)) }
        c.dim(0.0, 0.0, 0.0, l.h, c.text * 5.5, ft(l.h) + " TO TOP OF DECKING")
        if (post > 0) { val x = beams(l)[0] + bt / 2 + thick(l) / 2; c.dim(x, 0.0, x, post, -c.text * 2, "POST " + ft(post)) }
        c.dim(l.d, 0.0, 0.0, 0.0, 24 + c.text * 4)
        if (l.back > E) c.dim(l.back, 0.0, 0.0, 0.0, 24 + c.text * 1.6, ft(l.back))
        c.label(l.d * 0.62, under - c.text, "2x${l.joist} JOIST, ${ft(l.d - 2 * T)}", c.text * 0.85)
        c.label(max(l.d * 0.62, beams(l)[0] + bt + c.text * 8), under - c.text * 2.6, "(${l.plies}) 2x${l.beam} BEAM ON ${by(l)} POSTS", c.text * 0.85)
        val notes = listOfNotNull(
            if (post < 0) "⚠ There's no room for this beam under these joists at ${ft(l.h)} up." else null,
            above(p, i)?.let { "The posts are ${it.name}'s, running up past this level. How this beam bolts to them isn't drawn." },
            if (post > 0 && above(p, i) == null) "Posts are ${ft(post)} from the ground to the beam, on level ground. Measure the ground at every footing: take what it drops there and add it to that post." else null,
            "Figured with 1\" decking on 2x${l.joist} joists (${ft(jd)}) on a 2x${l.beam} beam (${ft(bd)}).",
            "The dashed footings are a stand-in. Their size and depth aren't set.")
        return Cad.Drawing(WORD, "${l.name} ${size(l)}, $SIDE", c.segs, c.labels, SIDE, notes, "")
    }

    fun flight(p: Plan, n: Int): Cad.Drawing? {
        val f = p.flights[n]; val s = stair(p, f); val dec = { v: Double -> BigDecimal(v).setScale(4, RoundingMode.HALF_UP) }
        val d = Cad.stairs(dec(s.rise), dec(p.riser), dec(p.tread)) ?: return null
        val notes = d.notes.filter { !it.startsWith("Top tread") && !it.startsWith("Nosings") } + listOfNotNull(
            "${ft(f.wide)} wide: ${s.stringers} stringers at ${ft(p.stringer)} or less for ${p.decking.say.lowercase()} treads, each from a 2x12x${s.board}'.",
            "The top riser is the deck's own rim, so the top tread is one step below the decking.",
            if (s.risers >= 4) "Needs a handrail 34\" to 38\" above the nosings (R311.7.8)." else null,
            if (s.rise > GUARD_OVER) "Needs a rail on each open side (R312.1.1)." else null,
            if (f.to == null) "The rise is to level ground at the bottom step. Measure down to where the stairs really land before you cut." else null)
        return d.copy(kind = WORD, title = "${mark(n)}, ${p.levels[f.from].name} to ${to(p, f)}, $STAIRS", summary = STAIRS, notes = notes, labels = d.labels.filter { it.text != "STAIR SECTION" }, call = "", parts = emptyList())
    }

    /** What it takes, counted off the same drawing: name, how many, of what. */
    fun materials(p: Plan): List<List<String>> {
        val rows = mutableListOf<List<String>>(); fun add(what: String, n: Any, of: String) { rows += listOf(what, "$n", of) }
        fun len(v: Double) = "${stock(v)}'"
        p.levels.forEachIndexed { i, l -> val nb = beams(l).size; val js = Cad.layout(l.w, Cad.Layout(p.oc), T).size; val np = posts(l) * nb
            fun row(what: String, n: Any, of: String) = add("${l.name}: $what", n, of)
            val own = above(p, i) == null
            if (postHigh(l) > 0 && own) row("posts", np, "${by(l)}x${len(postHigh(l))}, cut ${ft(postHigh(l))} on level ground" + if (l.posts == null) ". A guess: posts aren't set" else "")
            if (own) { row("post bases and caps", "$np each", "For a ${by(l)} and a (${l.plies}) 2x${l.beam} beam"); row("footings", np, "Size and depth not set") }
            else row("beam to post connections", np, "On ${above(p, i)!!.name}'s posts. Not drawn")
            row("beam", "${l.plies * nb} runs", "2x${l.beam}, ${ft(l.w)} each"); row("joists", js, "2x${l.joist}x${len(l.d - 2 * T)}")
            row(if (l.attached) "ledger and rim" else "rims", 2, "2x${l.joist}, ${ft(l.w)} each")
            row("joist hangers", if (l.attached) js else 0, "2x${l.joist}"); row("joist ties at the beam", js * nb, "One where each joist crosses a beam")
            row("decking", "${ceil(ceil(l.d / p.board - 1e-9) * l.w / 12 * 1.1).toInt()} ft", "${p.decking.say}, 5 1/2\" boards, 10% over")
            guard(p, i)?.let { g -> row("rail posts", g.posts.size, "4x4")
                if (p.rail == Rail.WOOD) { for ((s, b) in g.bays.groupBy { it.stock }.toSortedMap()) row("rail sections", b.size, "$s' sections, cut to the rail plan"); row("balusters", g.bays.sumOf { it.balusters }, "${ft(p.baluster)} wide") }
                else if (p.rail == Rail.CABLE) row("cable", "${ceil(g.bays.sumOf { it.clear } / 12 * p.cables * 1.1).toInt()} ft", "${p.cables} runs, 10% over") else row("rail panels", g.bays.size, "${p.rail.say}, " + g.bays.map { ft(it.clear) }.distinct().joinToString(", ") + " between posts") } }
        p.flights.forEachIndexed { n, f -> val s = stair(p, f); val t = "${mark(n)}: "
            add(t + "stringers", s.stringers, "2x12x${s.board}'"); add(t + "treads", s.risers - 1, "${ft(f.wide)} wide, two 2x6 boards each" + if (p.decking == Decking.WOOD) "" else " or ${p.decking.say.lowercase()} boards")
            if (s.risers >= 4) add(t + "handrail", 1, "${stock(hypot(s.rise, s.run))}'")
            if (s.rise > GUARD_OVER) add(t + "side rails", 2, "${ft(hypot(s.rise, s.run))} along the slope, with posts and fill. Not drawn or counted above") }
        return rows.filter { it[1] != "0" }
    }

    private val SHARED = setOf("riser", "tread", "railhigh", "gap", "railoc")

    /** The set; null while something [check] found stops it. */
    fun draw(p: Plan): Cad.Drawing? {
        if (p.levels.isEmpty() || check(p).any { it.stops }) return null
        val a = listOf(overall(p)) + p.levels.indices.map { rails(p, it) }; val s = p.levels.indices.flatMap { listOf(framing(p, it), side(p, it)) } + p.flights.indices.mapNotNull { flight(p, it) }
        val name = p.title.ifBlank { p.levels[0].name }; val loose = p.levels.zip(spots(p)).filter { !it.second.set }.map { "where ${it.first.name} sits" }; val not = p.unset + loose
        val stamp = if (not.isEmpty()) "" else if (not.size > 4) "NOT SET YET: ${not.size} SIZES, LISTED ON G-1" else "NOT SET YET: " + not.joinToString(", ").uppercase()
        val list = Cad.Drawing(WORD, "Material list", emptyList(), emptyList(), MATERIALS, listOf("Counted off these drawings, with no waste except where it says. Screws, bolts, flashing and tape aren't counted."), "", no = "G-2",
            tables = listOf(Cad.Table("What it takes", listOf("What", "How many", "Of what"), listOf(38, 16, 56), materials(p))))
        val sheets = listOf(list) + a.mapIndexed { i, d -> d.copy(no = "A-${i + 1}") } + s.mapIndexed { i, d -> d.copy(no = "S-${i + 1}") }
        val (cover, all) = Cad.paged(sheets, stamp, { cover(p, name, sheets, it) })
        val sum = "$name: ${p.levels.size} level${if (p.levels.size == 1) "" else "s"}, ${p.flights.size} stair${if (p.flights.size == 1) "" else "s"}, ${all.size + 1} sheets."
        return Cad.Drawing(WORD, name, emptyList(), emptyList(), sum, all.flatMap { it.notes }.distinct(), WORD + p.levels.joinToString("") { " ${Cad.plain(it.w / 12)}x${Cad.plain(it.d / 12)}" }, sheets = all, cover = cover, stamp = stamp)
    }

    private fun cover(p: Plan, name: String, sheets: List<Cad.Drawing>, pages: Map<String, Int>): Cad.Drawing {
        val code = Cad.CODES.firstOrNull { it.key == p.code }
        val open = p.unset.map { listOf("", "$it. The number drawn is only a starting one.") } + p.open.map { listOf("", it) } + sheets.flatMap { d -> d.notes.filter { it.startsWith("⚠") && ("isn't set" !in it || "sits isn't set" in it) && "under the beam aren't set" !in it }.map { d.no to it.removePrefix("⚠ ") } }.groupBy { it.second }.map { (w, on) -> listOf(on.joinToString(", ") { it.first }, w) } +
            (SHARED.let { k -> check(p).filter { it.key in k && !it.stops }.map { listOf("", it.why) } }) + (if (code == null) listOf(listOf("", "Which state it's in, so the cover can name its code.")) else emptyList())
        return Cad.Drawing("cover", name, emptyList(), emptyList(), "cover", emptyList(), "", no = "G-1", tables = listOfNotNull(
            Cad.Table("Sheets in this set", listOf("Sheet", "Page", "Drawing", "What it shows"), listOf(8, 8, 40, 54), listOf(listOf("G-1", "PG 1", "Cover", "Index, how to read the set, what's still open")) + sheets.map { d -> listOf(d.no, "PG ${pages[d.no] ?: 10}", d.title, when (d.summary) {
                OVERALL -> "The whole deck from above: where each level and stair goes, and its sheets"; RAILS -> "Rail posts, rail cuts, stairs and their openings"; FRAMING -> "Joists, beam and where every post goes"; SIDE -> "Heights, and how long the posts are"; STAIRS -> "Risers, treads and stringers to cut"; else -> "Lumber and hardware, counted off the drawings" }) }),
            Cad.Table("Still open: settle these first", listOf("Sheet", "What"), listOf(14, 96), open),
            Cad.Table("Read this first", listOf(""), listOf(100), listOf("Go by the written sizes; don't scale off the paper. If something on site doesn't match, stop and ask.",
                "The house is at the top of every plan. Left and right are as you stand in the yard facing the house.", p.levels.map { it.post }.distinct().singleOrNull().let { if (it != null) "Every post that carries load is a ${it}x$it. Rail posts are 4x4." else "The framing plans say which posts are 6x6 and which are 4x4. Rail posts are 4x4." },
                "Heights are from level ground to the top of the decking.", (if (p.stacked > 1) p.levels.take(p.stacked).let { s -> "${s.joinToString(" and ") { it.name }} sit one above the other, and ${s.maxBy { it.h }.name}'s posts carry them all. " } else "") + (if (p.levels.size > 1) "A-1 shows where every level sits. " else "") + "Not in this set: footings, bracing, the ledger's fasteners, connectors, and any check of spans or loads.").map { listOf(it) }),
            if (code == null) null else Cad.Table("Code", listOf("What", "Edition"), listOf(16, 94), listOf(listOf("State", code.state), listOf("House", code.home), listOf("Locally", code.local), listOf("Checked against", "The 2021 IRC, whatever the state's edition is, and only what a note names.")))))
    }
}
