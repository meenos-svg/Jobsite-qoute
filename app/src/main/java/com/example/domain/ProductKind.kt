package com.example.domain

/** Words that make two products different even when the rest of the name is the same. */
object ProductKind {
    private val EITHER = Regex("[a-z]{3,}\\s+/\\s+[a-z]{3,}|[a-z]{3,}\\s+or\\s+[a-z]{3,}", RegexOption.IGNORE_CASE)

    /** The name covers two products, like "Composite / Wood Shims" or "nails or screws". A person has to say which one it is. */
    fun either(name: String): Boolean = EITHER.containsMatchIn(name)

    private fun words(list: String) = Regex("""\b(?:$list)\b""", RegexOption.IGNORE_CASE)

    private val KINDS = listOf(words("fire|type[- ]x|fire[- ]?code"), words("pressure[- ]treated|treated|pt"), words("cedar"))
    private val DRYWALL = words("drywall|gypsum|sheetrock|wallboard|purple rock|green ?board")
    private val WET_BOARD = words("moisture|mold|mildew|water[- ]?resist\\w*|green ?board|purple|xp|m2 ?tech")
    private val PURPLE = words("purple")

    fun isWetDrywall(name: String): Boolean = DRYWALL.containsMatchIn(name) && WET_BOARD.containsMatchIn(name)

    /** True when one is, say, moisture-resistant drywall and the other is regular: those are never a match. */
    fun differ(a: String, b: String): Boolean = KINDS.any { it.containsMatchIn(a) != it.containsMatchIn(b) } ||
        ((DRYWALL.containsMatchIn(a) || DRYWALL.containsMatchIn(b)) && WET_BOARD.containsMatchIn(a) != WET_BOARD.containsMatchIn(b))

    private const val NUMBER = """(?:\d+[- ]\d+/\d+|\d+/\d+|\d+(?:\.\d+)?)"""
    private const val UNIT = """(?:[- ]?(?:inches|inch|in|feet|foot|ft)\b\.?|["'])"""
    /** Numbers joined by an x, like 4x8 or 5.5-in x 50-ft, and single ones that say in or ft. */
    private val SIZES = Regex("""$NUMBER$UNIT?(?:\s*x\s*$NUMBER$UNIT?)+|$NUMBER$UNIT""", RegexOption.IGNORE_CASE)

    private fun sizes(name: String): List<Double> = SIZES.findAll(name.lowercase().replace('×', 'x').replace(Regex("""\([^)]*\)"""), " "))
        .flatMap { m -> Regex(NUMBER).findAll(m.value).map { it.value } }
        .map { n -> n.split(' ', '-').sumOf { part -> part.split('/').let { if (it.size == 2) it[0].toDouble() / it[1].toDouble().coerceAtLeast(1.0) else it[0].toDouble() } } }
        .toList()

    /**
     * True when both names give a size and one of them has a measurement the other doesn't: a 2x4x8 isn't a 2x4x10. Feet
     * and inches count as the same length, and a size left off one name is fine.
     */
    fun sizesDiffer(a: String, b: String): Boolean {
        val (few, many) = listOf(sizes(a), sizes(b)).sortedBy { it.size }
        fun same(x: Double, y: Double) = listOf(x - y, x * 12 - y, x - y * 12).any { kotlin.math.abs(it) < 0.02 }
        return few.any { x -> many.none { same(x, it) } }.let { it && few.isNotEmpty() }
    }

    /** One name can't stand for the other: another kind, thickness, width or length. */
    fun notTheSame(a: String, b: String): Boolean = differ(a, b) || sizesDiffer(a, b)

    /**
     * Search results worth offering for [itemName]: the wrong kind is left out, and so is one a person said is wrong for it
     * or not sold at their store. For moisture-resistant drywall Phillip uses purple board, so that comes first.
     */
    fun offered(itemName: String, found: List<LowesCandidate>, numberMarks: Map<String, Boolean>): List<LowesCandidate> = found
        .filterNot { it.title.isNotBlank() && differ(itemName, it.title) }
        .filterNot { numberMarks[com.example.data.NumberChecks.forItem(it.itemNumber, itemName)] == false || numberMarks[com.example.data.NumberChecks.notSold(it.itemNumber)] == false }
        .let { left -> if (isWetDrywall(itemName)) left.sortedByDescending { PURPLE.containsMatchIn(it.title) } else left }

    /** What to tell the search when moisture-resistant drywall is on the list. */
    const val WET_DRYWALL_HINT = "For moisture-resistant drywall, list purple board (Gold Bond PURPLE XP) first and any other mold and moisture resistant board after it. Regular drywall is never a match for it."
}
