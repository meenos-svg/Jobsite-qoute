package com.example.domain

import java.util.Locale

/**
 * The numbers and parts the deck check works from. [DEFAULT] is the built-in set; [fromVerax] takes Phillip's
 * checked cards from Verax (the "deck" zone, read through Verax's Local API, GET /v1/cards) and keeps the built-in
 * value for anything Verax has no card for, so the check works the same when Verax is off.
 */
data class DeckFacts(
    /** 4x4 deck posts are limited to this height (AWC DCA 6: 8 ft). Taller ones become 6x6. */
    val max4x4PostFt: Double = 8.0,
    /**
     * Framing depth used only when the quote names no beam or joist size (beam + joist, about 15 in). It changes
     * with every build, so it is JobSite's own fallback, never a Verax card: [DeckChecker] works it out per job.
     */
    val framingDepthFt: Double = 1.25,
    /** Dressed depth in inches of 2x lumber by its nominal depth (a 2x8 is 7-1/4 in). Verax cards may confirm these. */
    val lumberDepthIn: Map<Int, Double> = mapOf(6 to 5.5, 8 to 7.25, 10 to 9.25, 12 to 11.25),
    val stockLengthsFt: List<Int> = listOf(8, 10, 12, 14, 16, 18, 20),
    val cap6: String = "LPC6Z",
    val base6: String = "ABU66Z",
    val cap4: String = "LPC4Z",
    val base4: String = "ABU44Z",
    /** Guard posts go this far apart along the railing. */
    val guardPostSpacingFt: Double = 5.0,
    /** Balusters on center, in inches. */
    val balusterSpacingIn: Double = 5.0,
    val handrailBracketsPerFlight: Int = 3,
    /** The facts that came from Verax cards ("4x4 max height", "6x6 cap", ...); empty when all are built in. */
    val fromVeraxNames: List<String> = emptyList()
) {
    /** One line for the deck check window: where its facts came from. */
    fun sourceLine(): String? = when {
        fromVeraxNames.isEmpty() -> null
        else -> "Deck facts from Verax (checked cards): ${fromVeraxNames.joinToString(", ")}. The rest are built in."
    }

    /** One card from Verax: thing / kind / value (+ unit), and whether Phillip OK'd it. */
    data class Card(val thing: String, val kind: String, val value: String, val unit: String = "", val checked: Boolean = true) {
        val text: String get() = if (unit.isBlank()) value.trim() else "${value.trim()} ${unit.trim()}"
    }

    companion object {
        val DEFAULT = DeckFacts()

        /** Verax's one-word names for 2x lumber. */
        val LUMBER = listOf(6 to "twobysix", 8 to "twobyeight", 10 to "twobyten", 12 to "twobytwelve")

        /** A length in feet from "8 feet", "8" + "ft", "15 inches" or "1.25 ft"; null if it isn't one. */
        fun feet(text: String): Double? {
            val m = Regex("""^\s*(\d+(?:\.\d+)?)\s*([a-zA-Z'"]*)""").find(text) ?: return null
            val x = m.groupValues[1].toDoubleOrNull() ?: return null
            return when (m.groupValues[2].lowercase(Locale.US).trimEnd('.')) {
                "", "ft", "feet", "foot", "'" -> x
                "in", "inch", "inches", "\"" -> x / 12.0
                else -> null
            }
        }

        private fun inches(text: String): Double? = feet(text)?.times(12.0)

        /** A part number like "LPC6Z" ("lpc6z" from Verax is upper-cased); null for anything else. */
        private fun part(text: String): String? = text.trim().uppercase(Locale.US).takeIf { Regex("""^[A-Z]{2,5}\d{1,3}[A-Z]{0,3}$""").matches(it) }

        /**
         * Builds the facts from Verax cards. Only checked cards are used. A card whose value can't be read, or that
         * breaks a hard limit (a 4x4 max height over 8 ft, a cap made for another post size), is skipped and the
         * built-in value stays.
         */
        fun fromVerax(cards: List<Card>, base: DeckFacts = DEFAULT): DeckFacts {
            var f = base
            val names = mutableListOf<String>()
            fun card(thing: String, kind: String) = cards.firstOrNull { it.checked && it.thing == thing && it.kind == kind }
            card("fourbyfour", "maxheight")?.let { c -> feet(c.text)?.takeIf { it in 4.0..8.0 }?.let { f = f.copy(max4x4PostFt = it); names += "4x4 max height" } }
            for ((n, word) in LUMBER) card(word, "depth")?.let { c ->
                inches(c.text)?.takeIf { it in (n - 1.0)..n.toDouble() }?.let { f = f.copy(lumberDepthIn = f.lumberDepthIn + (n to it)); names += "2x$n depth" }
            }
            card("stock", "lengths")?.let { c ->
                val ls = Regex("""\d+""").findAll(c.text).mapNotNull { it.value.toIntOrNull() }.filter { it in 4..40 }.distinct().sorted().toList()
                if (ls.size >= 2) { f = f.copy(stockLengthsFt = ls); names += "stock lengths" }
            }
            fun connector(thing: String, kind: String, size: Char, label: String, set: (String) -> DeckFacts) {
                card(thing, kind)?.let { c -> part(c.text)?.takeIf { p -> p.firstOrNull(Char::isDigit) == size }?.let { f = set(it); names += label } }
            }
            connector("sixbysix", "cap", '6', "6x6 cap") { f.copy(cap6 = it) }
            connector("sixbysix", "base", '6', "6x6 base") { f.copy(base6 = it) }
            connector("fourbyfour", "cap", '4', "4x4 cap") { f.copy(cap4 = it) }
            connector("fourbyfour", "base", '4', "4x4 base") { f.copy(base4 = it) }
            card("guardpost", "spacing")?.let { c -> feet(c.text)?.takeIf { it in 2.0..8.0 }?.let { f = f.copy(guardPostSpacingFt = it); names += "guard post spacing" } }
            card("baluster", "spacing")?.let { c -> inches(c.text)?.takeIf { it in 3.0..5.5 }?.let { f = f.copy(balusterSpacingIn = it); names += "baluster spacing" } }
            card("handrail", "brackets")?.let { c ->
                Regex("""\d+""").find(c.text)?.value?.toIntOrNull()?.takeIf { it in 2..10 }?.let { f = f.copy(handrailBracketsPerFlight = it); names += "handrail brackets" }
            }
            return f.copy(fromVeraxNames = names)
        }

        /** Every fact as the Verax card it would be (thing, kind, value), with the name [fromVerax] gives it. */
        fun asCards(f: DeckFacts = DEFAULT): List<Pair<String, Card>> {
            fun n(x: Double) = if (x % 1.0 == 0.0) x.toInt().toString() else x.toString()
            return listOf(
                "4x4 max height" to Card("fourbyfour", "maxheight", "${n(f.max4x4PostFt)} feet"),
                *LUMBER.map { (d, word) -> "2x$d depth" to Card(word, "depth", "${n(f.lumberDepthIn.getValue(d))} inches") }.toTypedArray(),
                "stock lengths" to Card("stock", "lengths", f.stockLengthsFt.joinToString(", ") + " ft"),
                "6x6 cap" to Card("sixbysix", "cap", f.cap6),
                "6x6 base" to Card("sixbysix", "base", f.base6),
                "4x4 cap" to Card("fourbyfour", "cap", f.cap4),
                "4x4 base" to Card("fourbyfour", "base", f.base4),
                "guard post spacing" to Card("guardpost", "spacing", "${n(f.guardPostSpacingFt)} feet"),
                "baluster spacing" to Card("baluster", "spacing", "${n(f.balusterSpacingIn)} inches"),
                "handrail brackets" to Card("handrail", "brackets", "${f.handrailBracketsPerFlight} per flight"),
            )
        }

        /** The built-in facts Verax has no checked card for: what JobSite suggests to Verax's OK pile. */
        fun missing(cards: List<Card>): List<Card> {
            val have = fromVerax(cards).fromVeraxNames.toSet()
            return asCards().filter { (name, _) -> name !in have }.map { it.second }
        }
    }
}
