package com.example.domain

import kotlin.math.ceil

/**
 * Guard posts laid out the way Phillip builds (21 Dec 2026): rails come in stock sections (6 ft and 8 ft). A run
 * gets the fewest sections the longest stock allows, and he splits the difference: every section the same length so
 * it looks intended (a 19 ft side is 3 sections of 6'-4", not 8 + 8 + a 3 ft scrap). A cut section is an 8 ft (the
 * longest) section cut down (Phillip: "can use 8' rail sections cut down to size"); a run that comes out even on a
 * stock length (16 ft = 8 + 8, 12 ft = 6 + 6) needs no cuts.
 */
object RailLayout {
    /** One bay between two posts: its length (ft), the stock section it comes from, and whether that is cut. */
    data class Bay(val ft: Double, val stockFt: Int, val cut: Boolean)

    fun bays(runFt: Double, sections: List<Int>): List<Bay> {
        val s = sections.filter { it in 2..20 }.distinct().sorted()
        if (runFt <= 1e-6 || s.isEmpty()) return emptyList()
        val n = ceil(runFt / s.last() - 1e-9).toInt()
        val each = runFt / n
        val exact = s.firstOrNull { kotlin.math.abs(it - each) < 1e-6 }
        return List(n) { if (exact != null) Bay(each, exact, false) else Bay(each, s.last(), true) }
    }
}
