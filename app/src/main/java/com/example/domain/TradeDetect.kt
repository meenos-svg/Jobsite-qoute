package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * Which trade check a quote gets. Every trade scores its words: in the quote's title (strongest), in each line, and in
 * the scope notes. The highest score wins. Words that show up in many trades (stair, landing, joist, porch: carpet on
 * stairs, a subfloor over joists) count only a little toward a deck, so a flooring quote with stair carpet is a
 * flooring check (Phillip, 21 Dec: a flooring "test" quote opened the deck check). Nothing scores: deck, as before.
 */
object TradeDetect {
    private fun r(s: String) = Regex(s)
    private val STRONG = mapOf(
        CheckKind.DECK to r("""\b(deck|decks|decking|ledgers?|railings?|guardrails?|balusters?|joist hangers?|deck boards?)\b"""),
        CheckKind.DOOR to r("""\b(doors?|bifolds?|prehung|windows?|sliders?|patio door)\b"""),
        CheckKind.ROOMS to r("""\b(drywall|sheetrock|gypsum|joint compound|mud and tape|paint|painting|primer)\b"""),
        CheckKind.SIDING to r("""\b(siding|hardie\w*|clapboard|soffit|fascia|house\s*wrap|tyvek|j-channel)\b"""),
        CheckKind.ROOF to r("""\b(shingles?|re-?roof\w*|roofing|roof replacement|drip edge|ridge cap|ice and water|underlayment)\b"""),
        CheckKind.FLOOR to r("""\b(flooring|floors?|lvp|vinyl plank|laminate|hardwood|floor tile|tile|carpet|carpet pad|subfloor|transition strips?|quarter round)\b"""),
        CheckKind.FRAME to r("""\b(framing|frame|studs?|top plates?|bottom plates?|headers?|partition walls?)\b"""),
        CheckKind.CONCRETE to r("""\b(concrete|slab|footings?|sonotube|ready[- ]mix|rebar|wire mesh|patio pour|driveway)\b"""),
    )
    /** Words a deck shares with other trades: a little toward a deck, never enough to win alone over a real trade word. */
    private val DECK_WEAK = r("""\b(stairs?|stringers?|landings?|porch|joists?)\b""")

    fun scores(title: String, scope: String, lines: List<EstimateLineItemEntity>): Map<CheckKind, Double> {
        val t = title.lowercase(Locale.US); val s = scope.lowercase(Locale.US)
        val ls = lines.map { (it.itemName + " " + it.verificationNote).lowercase(Locale.US) }
        return STRONG.mapValues { (kind, re) ->
            var x = (if (re.containsMatchIn(t)) 3.0 else 0.0) + (if (re.containsMatchIn(s)) 0.5 else 0.0) + ls.count { re.containsMatchIn(it) }
            if (kind == CheckKind.DECK) x += 0.25 * ls.count { DECK_WEAK.containsMatchIn(it) } + (if (DECK_WEAK.containsMatchIn(t)) 0.5 else 0.0)
            if (kind == CheckKind.DOOR) x += lines.count { DoorPlanReader.isDoorUnit(it) }
            x
        }
    }

    /** The trade with the highest score; ties go in [CheckKind] order (deck first). No score at all: deck. */
    fun detect(title: String, scope: String, lines: List<EstimateLineItemEntity>): CheckKind {
        val sc = scores(title, scope, lines)
        val best = sc.values.maxOrNull() ?: 0.0
        if (best <= 0.0) return CheckKind.DECK
        return CheckKind.entries.first { (sc[it] ?: 0.0) == best }
    }
}
