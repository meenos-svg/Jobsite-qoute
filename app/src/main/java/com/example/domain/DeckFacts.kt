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
    /**
     * Phillip's wood rail sections (21 Dec): stock 6 ft and 8 ft. A run gets the fewest sections the longest allows,
     * all cut equal so it looks intended ([RailLayout]); wood guard posts come from this, never from a fixed spacing
     * (Phillip 22 Dec: the old 5 ft guard post spacing "is incorrect regardless"; it had no source).
     */
    val railSectionsFt: List<Int> = listOf(6, 8),
    /** Phillip uses 6x6 for every structural (load) post. 4 = 4x4 where it's short enough ([max4x4PostFt]). */
    val structuralPost: Int = 6,
    /** Phillip's own gap between balusters: a 2x4 block on edge as the spacer = 3.5 in. */
    val balusterGapIn: Double = 3.5,
    /** Code limit on the gap (IRC: a 4 in sphere must not pass). [balusterGapIn] is held under it. */
    val balusterMaxGapIn: Double = 4.0,
    /** Baluster width: Phillip's balusters are 1-1/4 in. */
    val balusterWidthIn: Double = 1.25,
    val handrailBracketsPerFlight: Int = 3,
    /** Takeoff rules by decking material ([DeckTakeoff]). Verax cards "<word>decking <kind>" change them. */
    val decking: Map<Decking, DeckingRule> = Decking.entries.associateWith { it.builtIn },
    /** Takeoff rules by railing type. Verax cards "<word>rail <kind>" change them. */
    val railing: Map<Railing, RailRule> = Railing.entries.associateWith { it.builtIn },
    /** The facts that came from Verax cards ("4x4 max height", "6x6 cap", ...); empty when all are built in. */
    val fromVeraxNames: List<String> = emptyList()
) {
    /** Balusters on center: width + gap, the gap never over the code limit. */
    val balusterSpacingIn: Double get() = balusterWidthIn + minOf(balusterGapIn, balusterMaxGapIn)

    /** One line for the deck check window: where its facts came from. */
    fun sourceLine(): String? {
        // only the rules that differ from the built-in value are worth naming
        val mine = allRules(this).toMap()
        val changed = allRules(DEFAULT).filter { (name, c) -> name in fromVeraxNames && mine[name]?.text != c.text }.map { it.first }
        return if (changed.isEmpty()) null else "Your deck rules: ${changed.joinToString(", ")}. The rest are built in."
    }

    fun decking(d: Decking): DeckingRule = decking[d] ?: d.builtIn
    fun railing(r: Railing): RailRule = railing[r] ?: r.builtIn

    /** What one decking material needs: the most joist and stringer spacing it allows, and its fasteners. */
    data class DeckingRule(
        val maxJoistOcIn: Double,
        val stringerOcIn: Double,
        /** Board face plus gap, inches (a 5-1/2 in board with a 1/4 in gap = 5.75). */
        val boardFaceIn: Double,
        val fastener: String,
        val fastenerUnit: String,
        /** Square feet one box (or bucket) of [fastener] covers. */
        val sqFtPerBox: Double
    )

    enum class Decking(val word: String, val label: String, val builtIn: DeckingRule) {
        WOOD("wood", "Wood (PT lumber)", DeckingRule(16.0, 16.0, 5.75, "#10 x 3-in Exterior Polymer-Coated Deck Screws (5-lb Box)", "box", 100.0)),
        COMPOSITE("composite", "Composite", DeckingRule(16.0, 12.0, 5.75, "Hidden Deck Fastener Clips with Screws (90 sq ft Box)", "box", 90.0)),
        PVC("pvc", "PVC", DeckingRule(16.0, 12.0, 5.75, "Hidden Deck Fastener Clips with Screws (90 sq ft Box)", "box", 90.0));

        companion object { fun of(word: String?): Decking = entries.firstOrNull { it.word == word } ?: WOOD }
    }

    /** What one railing type needs: post spacing, and how its infill is counted. */
    data class RailRule(
        val postSpacingFt: Double,
        /** Wood balusters: counted by [balusterSpacingIn]; others: none. */
        val balusters: Boolean,
        /** Top and bottom 2x4 rails between posts. */
        val woodRails: Boolean,
        /** Cable runs per opening (0 when not cable). */
        val cableRuns: Int,
        /** Panel or kit section width, ft (0 when not panels). */
        val sectionFt: Double,
        val infill: String
    )

    enum class Railing(val word: String, val label: String, val builtIn: RailRule) {
        // Phillip (22 Dec 2026): "rail sections are 8' maximum", cable, glass and aluminum too
        // wood: posts follow the rail sections (DeckFacts.railSectionsFt); 8.0 = the longest section, a post at least that often
        WOOD("wood", "Wood balusters", RailRule(8.0, true, true, 0, 0.0, "")),
        CABLE("cable", "Cable", RailRule(8.0, false, false, 11, 0.0, "1/8-in Stainless Steel Cable Railing (ft)")),
        GLASS("glass", "Glass panels", RailRule(8.0, false, false, 0, 8.0, "Tempered Glass Railing Panel")),
        ALUMINUM("aluminum", "Aluminum kit", RailRule(8.0, false, false, 0, 8.0, "Aluminum Railing Section Kit"));

        companion object { fun of(word: String?): Railing = entries.firstOrNull { it.word == word } ?: WOOD }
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
            // "guardpost spacing" (the old 5 ft card) is not read: wood guard posts follow the rail sections
            card("guardpost", "railsections")?.let { c ->
                val ls = Regex("""\d+""").findAll(c.text).mapNotNull { it.value.toIntOrNull() }.filter { it in 2..20 }.distinct().sorted().toList()
                if (ls.isNotEmpty()) { f = f.copy(railSectionsFt = ls); names += "rail sections" }
            }
            card("deckpost", "size")?.let { c ->
                Regex("""\b([46])\s*x\s*\1\b""").find(c.text.lowercase(Locale.US))?.groupValues?.get(1)?.toIntOrNull()?.let { f = f.copy(structuralPost = it); names += "structural post size" }
            }
            card("baluster", "maxgap")?.let { c -> inches(c.text)?.takeIf { it in 2.0..4.0 }?.let { f = f.copy(balusterMaxGapIn = it); names += "baluster max gap" } }
            card("baluster", "width")?.let { c -> inches(c.text)?.takeIf { it in 0.75..3.5 }?.let { f = f.copy(balusterWidthIn = it); names += "baluster width" } }
            card("baluster", "gap")?.let { c -> inches(c.text)?.takeIf { it in 1.0..4.0 }?.let { f = f.copy(balusterGapIn = it); names += "baluster gap" } }
            // An older "baluster spacing" card: 4 in or less is the code gap (the 4 in sphere); 4.5 to 6 in is on center
            card("baluster", "spacing")?.let { c ->
                inches(c.text)?.let { x ->
                    when {
                        x in 2.0..4.0 && "baluster max gap" !in names -> { f = f.copy(balusterMaxGapIn = x); names += "baluster max gap" }
                        x in 4.25..5.5 && "baluster gap" !in names -> { f = f.copy(balusterGapIn = x - f.balusterWidthIn); names += "baluster gap" }
                        else -> Unit
                    }
                }
            }
            card("handrail", "brackets")?.let { c ->
                Regex("""\d+""").find(c.text)?.value?.toIntOrNull()?.takeIf { it in 2..10 }?.let { f = f.copy(handrailBracketsPerFlight = it); names += "handrail brackets" }
            }
            for (d in Decking.entries) {
                var r = f.decking(d)
                val t = "${d.word}decking"
                card(t, "joistspacing")?.let { c -> inches(c.text)?.takeIf { it in 8.0..24.0 }?.let { r = r.copy(maxJoistOcIn = it); names += "${d.word} joist spacing" } }
                card(t, "stringerspacing")?.let { c -> inches(c.text)?.takeIf { it in 8.0..24.0 }?.let { r = r.copy(stringerOcIn = it); names += "${d.word} stringer spacing" } }
                card(t, "boardface")?.let { c -> inches(c.text)?.takeIf { it in 3.0..8.0 }?.let { r = r.copy(boardFaceIn = it); names += "${d.word} board width" } }
                card(t, "fastenercoverage")?.let { c -> Regex("""\d+(?:\.\d+)?""").find(c.text)?.value?.toDoubleOrNull()?.takeIf { it in 10.0..500.0 }?.let { r = r.copy(sqFtPerBox = it); names += "${d.word} fastener coverage" } }
                f = f.copy(decking = f.decking + (d to r))
            }
            for (rt in Railing.entries) {
                var r = f.railing(rt)
                val t = "${rt.word}rail"
                card(t, "postspacing")?.let { c -> feet(c.text)?.takeIf { it in 2.0..8.0 }?.let { r = r.copy(postSpacingFt = it); names += "${rt.word} rail post spacing" } }
                card(t, "cableruns")?.let { c -> Regex("""\d+""").find(c.text)?.value?.toIntOrNull()?.takeIf { it in 5..20 && rt == Railing.CABLE }?.let { r = r.copy(cableRuns = it); names += "cable runs" } }
                card(t, "sectionwidth")?.let { c -> feet(c.text)?.takeIf { it in 2.0..10.0 && r.sectionFt > 0 }?.let { r = r.copy(sectionFt = it); names += "${rt.word} section width" } }
                f = f.copy(railing = f.railing + (rt to r))
            }
            // wood rail posts are at most one (longest) rail section apart
            f = f.copy(railing = f.railing + (Railing.WOOD to f.railing(Railing.WOOD).copy(postSpacingFt = f.railSectionsFt.maxOrNull()?.toDouble() ?: 8.0)))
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
                "rail sections" to Card("guardpost", "railsections", f.railSectionsFt.joinToString(", ") + " ft"),
                "structural post size" to Card("deckpost", "size", "${f.structuralPost}x${f.structuralPost}"),
                "baluster gap" to Card("baluster", "gap", "${n(f.balusterGapIn)} inches"),
                "baluster max gap" to Card("baluster", "maxgap", "${n(f.balusterMaxGapIn)} inches"),
                "baluster width" to Card("baluster", "width", "${n(f.balusterWidthIn)} inches"),
                "handrail brackets" to Card("handrail", "brackets", "${f.handrailBracketsPerFlight} per flight"),
            )
        }

        /**
         * Every rule the deck rules screen can edit, with its name: [asCards] plus each decking and railing type's own
         * numbers. Same names [fromVerax] gives, so a saved rule maps back to its row.
         */
        fun allRules(f: DeckFacts = DEFAULT): List<Pair<String, Card>> {
            fun n(x: Double) = if (x % 1.0 == 0.0) x.toInt().toString() else x.toString()
            val decking = Decking.entries.flatMap { d ->
                val r = f.decking(d); val t = "${d.word}decking"
                listOf(
                    "${d.word} joist spacing" to Card(t, "joistspacing", "${n(r.maxJoistOcIn)} inches"),
                    "${d.word} stringer spacing" to Card(t, "stringerspacing", "${n(r.stringerOcIn)} inches"),
                    "${d.word} board width" to Card(t, "boardface", "${n(r.boardFaceIn)} inches"),
                    "${d.word} fastener coverage" to Card(t, "fastenercoverage", "${n(r.sqFtPerBox)} sq ft per box"),
                )
            }
            val rails = Railing.entries.filter { it != Railing.WOOD }.flatMap { rt ->
                val r = f.railing(rt); val t = "${rt.word}rail"
                listOfNotNull(
                    "${rt.word} rail post spacing" to Card(t, "postspacing", "${n(r.postSpacingFt)} feet"),
                    if (rt == Railing.CABLE) "cable runs" to Card(t, "cableruns", "${r.cableRuns} per opening") else null,
                    if (r.sectionFt > 0) "${rt.word} section width" to Card(t, "sectionwidth", "${n(r.sectionFt)} feet") else null,
                )
            }
            return asCards(f) + decking + rails
        }

        /** The built-in facts Verax has no checked card for: what JobSite suggests to Verax's OK pile. */
        fun missing(cards: List<Card>): List<Card> {
            val have = fromVerax(cards).fromVeraxNames.toSet()
            return asCards().filter { (name, _) -> name !in have }.map { it.second }
        }
    }
}
