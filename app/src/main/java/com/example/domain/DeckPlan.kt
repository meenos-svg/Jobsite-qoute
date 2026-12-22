package com.example.domain

import java.util.Locale
import kotlin.math.abs

/**
 * The deck itself, in a few numbers: its levels, stair flights and landings. [DeckTakeoff] works out every part
 * from this plan, so the deck check knows what a deck this size needs instead of only fixing known mistakes.
 *
 * Heights are from grade to the top of that level's decking. Widths run along the house (the ledger side);
 * depths run out from the house.
 */
data class DeckPlan(
    val levels: List<Level>,
    val flights: List<Flight> = emptyList(),
    val landings: List<Landing> = emptyList(),
    /** Joist spacing on center, inches. */
    val joistOcIn: Int = 16,
    /** Stacked levels with the same footprint share their posts (the upper level's posts carry the lower beam). */
    val sharedPosts: Boolean = true,
    /** Decking material and railing type: each has its own takeoff rules in [DeckFacts]. */
    val decking: DeckFacts.Decking = DeckFacts.Decking.WOOD,
    val railing: DeckFacts.Railing = DeckFacts.Railing.WOOD,
    /** True when [DeckPlanReader] read it from the quote; false once saved by hand. */
    val fromQuote: Boolean = false
) {
    data class Level(
        val name: String,
        val widthFt: Double,
        val depthFt: Double,
        val heightFt: Double,
        /** Hung off the house on a ledger; false for a freestanding deck (two beams). */
        val attached: Boolean = true,
        /** Joist and beam lumber: nominal depth, 6 to 12 (2x8 = 8). */
        val joist: Int = 8,
        val beam: Int = 8,
        val beamPlies: Int = 2,
        /**
         * Posts under each beam, the designer's call from a span chart for the load (Phillip 22 Dec: "spacing is what
         * the designer decides"). Null = not set yet: the takeoff only guesses and the check won't change beam posts.
         */
        val beamPosts: Int? = null
    ) {
        val areaSqFt: Double get() = widthFt * depthFt
    }

    data class Flight(val riseFt: Double, val widthFt: Double = 3.0, val to: String = "")

    data class Landing(val widthFt: Double, val depthFt: Double, val heightFt: Double)

    val isUsable: Boolean get() = levels.isNotEmpty() && levels.all { it.widthFt > 0 && it.depthFt > 0 }

    /** One line for the deck check window. */
    fun summary(): String = buildString {
        append("${decking.label} decking, ${railing.label.lowercase()} railing. ")
        append(levels.joinToString("; ") { l ->
            "${l.name} ${n(l.widthFt)}x${n(l.depthFt)} ft at ${n(l.heightFt)} ft" + (if (l.attached) "" else " (freestanding)") +
                ", 2x${l.joist} joists, ${l.beamPlies}-2x${l.beam} beam" + (l.beamPosts?.let { " on $it posts" } ?: ", posts per beam not set")
        })
        if (flights.isNotEmpty()) append(". ${flights.size} stair flight${if (flights.size == 1) "" else "s"} (${flights.joinToString(" + ") { n(it.riseFt) + " ft" }} rise, ${n(flights.first().widthFt)} ft wide)")
        if (landings.isNotEmpty()) append(". Landing ${landings.joinToString { "${n(it.widthFt)}x${n(it.depthFt)} ft at ${n(it.heightFt)} ft" }}")
        append(". Joists ${joistOcIn} in on center.")
    }

    /** Plain text, one thing per line, so it saves without a JSON library. [parse] reads it back. */
    fun encode(): String = buildString {
        appendLine("oc|$joistOcIn")
        appendLine("shared|$sharedPosts")
        appendLine("decking|${decking.word}")
        appendLine("railing|${railing.word}")
        levels.forEach { appendLine("level|${it.name.replace("|", " ")}|${it.widthFt}|${it.depthFt}|${it.heightFt}|${it.attached}|${it.joist}|${it.beam}|${it.beamPlies}|${it.beamPosts ?: ""}") }
        flights.forEach { appendLine("flight|${it.riseFt}|${it.widthFt}|${it.to.replace("|", " ")}") }
        landings.forEach { appendLine("landing|${it.widthFt}|${it.depthFt}|${it.heightFt}") }
    }

    companion object {
        fun n(v: Double): String = if (abs(v % 1.0) < 1e-9) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

        fun parse(text: String): DeckPlan? {
            var oc = 16
            var shared = true
            var decking = DeckFacts.Decking.WOOD
            var railing = DeckFacts.Railing.WOOD
            val levels = mutableListOf<Level>()
            val flights = mutableListOf<Flight>()
            val landings = mutableListOf<Landing>()
            text.lines().map { it.split("|") }.forEach { p ->
                fun d(i: Int) = p.getOrNull(i)?.toDoubleOrNull()
                fun i(i: Int) = p.getOrNull(i)?.toIntOrNull()
                when (p[0]) {
                    "oc" -> i(1)?.let { oc = it }
                    "shared" -> shared = p.getOrNull(1) != "false"
                    "decking" -> decking = DeckFacts.Decking.of(p.getOrNull(1))
                    "railing" -> railing = DeckFacts.Railing.of(p.getOrNull(1))
                    "level" -> if (d(2) != null && d(3) != null && d(4) != null) levels += Level(
                        p[1], d(2)!!, d(3)!!, d(4)!!, p.getOrNull(5) != "false", i(6) ?: 8, i(7) ?: 8, i(8) ?: 2, i(9)?.takeIf { it in 2..20 }
                    )
                    "flight" -> d(1)?.let { flights += Flight(it, d(2) ?: 3.0, p.getOrNull(3).orEmpty()) }
                    "landing" -> if (d(1) != null && d(2) != null && d(3) != null) landings += Landing(d(1)!!, d(2)!!, d(3)!!)
                }
            }
            return DeckPlan(levels, flights, landings, oc, shared, decking, railing).takeIf { it.isUsable }
        }
    }
}

/**
 * Reads a [DeckPlan] from the quote's own words (the AI writes its takeoff into the line notes: "Two 8x12 levels",
 * "two 12-ft ledgers", "Flight 2 (lower deck to mid landing ~5.5 ft rise)", "10 joists @ 16-in oc"...). Plain rules,
 * no AI, so the same quote gives the same plan. Returns null when the quote doesn't say how big the deck is; the
 * plan can then be typed in by hand.
 */
object DeckPlanReader {

    private val words = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "single" to 1, "double" to 2)
    private const val NUM = """(\d+(?:\.\d+)?)"""

    fun read(lines: List<com.example.data.EstimateLineItemEntity>, scopeText: String = ""): DeckPlan? {
        val notes = lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }
        val text = (scopeText + "\n" + notes).lowercase(Locale.US).replace('–', '-').replace('×', 'x')

        // --- Deck size and how many levels -----------------------------------------------------------------
        val size = Regex("""\b(\d{1,2})\s*(?:-?\s*(?:ft|foot|'))?\s*x\s*(\d{1,2})\s*(?:-?\s*(?:ft|foot|'))?\s*(?:deck|levels?|floors?)\b""")
        val sized = size.findAll(text).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }
            .filter { (a, b) -> a >= 4 && b >= 4 }.toList()
        if (sized.isEmpty()) return null
        val (a, b) = sized.first()
        val levelCount = Regex("""\b(one|two|three|single|double|[1-3])\s+(\d{1,2})\s*(?:-?ft)?\s*x\s*(\d{1,2})\s*(?:-?ft)?\s*(?:deck\s+)?levels?\b""")
            .find(text)?.groupValues?.get(1)?.let { words[it] ?: it.toIntOrNull() }
            ?: when {
                Regex("""\bupper\s+deck\b""").containsMatchIn(text) && Regex("""\blower\s+deck\b""").containsMatchIn(text) -> 2
                Regex("""\b(two|2)[- ]story\b""").containsMatchIn(text) -> 2
                else -> 1
            }

        // Width runs along the house: the ledger length when the quote names one.
        val ledgerFt = Regex("""\b$NUM\s*-?\s*ft\s+ledgers?\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        val width = when {
            ledgerFt != null && (ledgerFt == a || ledgerFt == b) -> ledgerFt
            else -> maxOf(a, b)
        }
        val depth = if (width == a) b else a
        val attached = text.contains("ledger") && !text.contains("freestanding deck")

        // --- Lumber sizes ----------------------------------------------------------------------------------
        val joistLine = lines.firstOrNull { l -> DeckChecker.lumberDepth(l.itemName) != null && "${l.itemName} ${l.verificationNote}".lowercase(Locale.US).contains("joist") }
        val joist = joistLine?.let { DeckChecker.lumberDepth(it.itemName) } ?: 8
        val beamLine = lines.firstOrNull { l -> DeckChecker.lumberDepth(l.itemName) != null && Regex("""\bbeams?\b""").containsMatchIn("${l.itemName} ${l.verificationNote}".lowercase(Locale.US)) }
        val beam = beamLine?.let { DeckChecker.lumberDepth(it.itemName) } ?: joist
        val plies = Regex("""\b(two|three|double|triple|[23])\s*(?:-?\s*ply|\s+(?:rim/)?beam\s+laminations?)\b""").find(text)?.groupValues?.get(1)
            ?.let { words[it] ?: (if (it == "triple") 3 else it.toIntOrNull()) } ?: 2
        val oc = Regex("""\bjoists?\s*@?\s*(12|16|24)\s*-?\s*(?:in\.?|")?\s*o\.?\s*c""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""\b(12|16|24)\s*-?\s*(?:in\.?|")?\s*o\.?\s*c\.?\s+joists?""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 16

        // --- Stair flights, in order from grade, and the heights they reach -----------------------------------
        val stairWidth = Regex("""\b$NUM\s*-?\s*(?:ft|foot)\s*(?:-\s*)?wide\s+stairs?""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: Regex("""\bstairs?\s+$NUM\s*-?\s*(?:ft|foot)\s*wide""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 3.0
        val flights = mutableListOf<DeckPlan.Flight>()
        Regex("""([a-z\s\-]{0,60}?)~?\s*$NUM\s*-?\s*(?:ft|foot)\s+rise\b""").findAll(text).forEach { m ->
            val where = m.groupValues[1].trim()
            val rise = m.groupValues[2].toDouble()
            if (rise in 1.0..15.0 && flights.size < 6) flights += DeckPlan.Flight(rise, stairWidth, where)
        }
        val levelHeights = mutableListOf<Double>()
        var landingHeight: Double? = null
        var climbed = 0.0
        flights.forEach { f ->
            climbed += f.riseFt
            val to = f.to.substringAfterLast(" to ", f.to)
            when {
                Regex("""\blanding\b""").containsMatchIn(to) -> if (landingHeight == null) landingHeight = climbed
                else -> levelHeights += climbed
            }
        }
        // Heights stated outright when there are no flights to add up
        val stated = DeckChecker.maxHeightFt(text)
        val heights = (1..levelCount).map { i ->
            levelHeights.getOrNull(i - 1) ?: when {
                i == levelCount && stated != null -> stated
                levelCount > 1 && stated != null -> stated * i / levelCount
                else -> 3.0
            }
        }
        val names = if (levelCount == 2) listOf("Lower", "Upper") else (1..levelCount).map { if (levelCount == 1) "Deck" else "Level $it" }
        val levels = (0 until levelCount).map { i ->
            DeckPlan.Level(names[i], width, depth, heights[i], attached, joist, beam, plies)
        }

        val landings = buildList {
            if (landingHeight != null || Regex("""\blanding\s+platform|mid[- ]run\s+(?:stair\s+)?landing""").containsMatchIn(text)) {
                val sizeText = Regex("""\b(\d)\s*(?:-?ft)?\s*x\s*(\d)\s*(?:-?ft)?\s*(?:mid[- ]run\s+)?(?:stair\s+)?(?:landing|platform)""").find(text)
                val w = sizeText?.groupValues?.get(1)?.toDouble() ?: 4.0
                val d = sizeText?.groupValues?.get(2)?.toDouble() ?: 4.0
                val h = landingHeight ?: (heights.last() / 2)
                add(DeckPlan.Landing(w, d, h))
            }
        }
        val decking = when {
            Regex("""\b(trex\s+(?:enhance|select|transcend|signature|lineage)|timbertech|fiberon|composite\s+deck)""").containsMatchIn(text) -> DeckFacts.Decking.COMPOSITE
            Regex("""\b(pvc\s+deck|azek)""").containsMatchIn(text) -> DeckFacts.Decking.PVC
            else -> DeckFacts.Decking.WOOD
        }
        val railing = when {
            Regex("""\bcable\s+rail""").containsMatchIn(text) -> DeckFacts.Railing.CABLE
            Regex("""\bglass\s+(?:rail|panel)""").containsMatchIn(text) -> DeckFacts.Railing.GLASS
            Regex("""\baluminum\s+rail""").containsMatchIn(text) -> DeckFacts.Railing.ALUMINUM
            else -> DeckFacts.Railing.WOOD
        }
        return DeckPlan(levels, flights, landings, oc, sharedPosts = true, decking = decking, railing = railing, fromQuote = true).takeIf { it.isUsable }
    }
}
