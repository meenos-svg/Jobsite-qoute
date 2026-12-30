package com.example.domain

import com.example.data.PriceBookItemEntity
import java.util.Locale

/**
 * General labor numbers for Price Book items that have none, so a quote never silently shows $0 labor for an item
 * that takes time to install.
 *
 * Where the number comes from, in order:
 *  1. Your own items of the same kind (the middle value of the labor you already set).
 *  2. A built-in general number for that kind of item or for its category and unit.
 *
 * It only ever fills a blank. Labor you set is never changed, and anything filled in is marked with
 * [ESTIMATE_TAG] in the item's source note until you edit it. The built-in numbers are general starting points,
 * not measured from any crew.
 *
 * Pure Kotlin so it is unit tested.
 */
object LaborDefaults {

    /** Shown in an item's source note while its labor is a general estimate rather than a number you set. */
    const val ESTIMATE_TAG = "Labor est."

    enum class Basis {
        /** The middle value of labor on your own items of the same kind. */
        YOUR_ITEMS,
        /** The built-in general number. */
        GENERAL,
        /** No general number fits (or the item needs no install time of its own): labor stays 0. */
        NONE
    }

    data class Suggestion(val hours: Double, val basis: Basis)

    data class FillResult(
        /** Items that got a general labor number, ready to save. */
        val filled: List<PriceBookItemEntity>,
        /** Items still at 0 labor because no general number fits them. */
        val leftAtZero: Int
    )

    /** One kind of material and its general labor in hours, per piece unless [perLnFt] says otherwise. */
    private class Kind(val key: String, val pattern: Regex, val perPiece: (String) -> Double, val perLnFt: Double? = null)

    /** Hardware that does take time to install. Checked before [CONSUMABLE] so "post anchor" isn't treated as a box of anchors. */
    private val HARDWARE_KINDS = listOf(
        Kind("post-base", Regex("\\bpost (base|anchor|bracket|support)s?\\b"), { 0.25 }),
        Kind("post-cap", Regex("\\bpost caps?\\b"), { 0.05 }),
        Kind("hanger", Regex("\\bhangers?\\b"), { 0.08 }),
        Kind("gate-hardware", Regex("\\b(hinges?|latch(es)?|gate (kit|hardware))\\b"), { 0.25 })
    )

    /** Things used up while installing something else. Their time is already in the item they fasten, so they get no labor. */
    private val CONSUMABLE = Regex("\\b(screws?|nails?|staples?|brads?|bolts?|washers?|nuts?|anchors?|rivets?|blades?|bits?|(trash|garbage|contractor|debris) bags?)\\b")

    private val KINDS = listOf(
        Kind("fence-panel", Regex("\\bfence panels?\\b|\\bpanels?\\b.*\\bfenc"), { 0.75 }),
        Kind("gate", Regex("\\bgates?\\b"), { 1.5 }),
        Kind("picket", Regex("\\bpickets?\\b"), { 0.05 }),
        Kind("fence-rail", Regex("\\b(fence|backer) rails?\\b"), { 0.15 }),
        Kind("post", Regex("\\bposts?\\b"), { n -> if (n.contains("6x6")) 0.90 else 0.65 }),
        Kind("concrete", Regex("\\b(concrete|quikrete|sakrete|mortar)\\b"), { 0.25 }),
        Kind("deck-board", Regex("\\bdeck(ing)? boards?\\b"), { n -> if (n.contains("composite")) 0.30 else 0.22 }),
        Kind("joist", Regex("\\b(joists?|rim|ledger|2x8|2x10|2x12)\\b"), { n -> if (n.contains("2x10") || n.contains("2x12")) 0.45 else 0.35 }),
        Kind("stud", Regex("\\b(studs?|2x4|2x6)\\b"), { n -> if (n.contains("2x6")) 0.25 else 0.15 }),
        Kind("sheathing", Regex("\\b(osb|plywood|sheathing|subfloor)\\b"), { n -> if (n.contains("subfloor") || n.contains("3/4")) 0.55 else 0.40 }),
        Kind("joint-compound", Regex("\\bjoint compound\\b"), { 1.5 }),
        Kind("joint-tape", Regex("\\b(joint|drywall) tape\\b"), { 0.25 }),
        Kind("drywall", Regex("\\b(drywall|gypsum|sheetrock|greenboard)\\b"), { 0.65 }),
        Kind("shingles", Regex("\\bshingles?\\b"), { 0.5 }),
        Kind("trim", Regex("\\b(baseboard|casing|mou?lding)\\b"), { 0.6 }, perLnFt = 0.08),
        Kind("caulk", Regex("\\b(caulk|sealant)\\b"), { 0.15 })
    )

    /** General labor per unit when the item isn't a known kind. Only pairs where one number per unit makes sense. */
    private val BY_CATEGORY_AND_UNIT = mapOf(
        ("framing" to "board") to 0.25,
        ("framing" to "sheet") to 0.45,
        ("decking" to "board") to 0.25,
        ("decking" to "bag") to 0.25,
        ("concrete" to "bag") to 0.25,
        ("drywall" to "sheet") to 0.65,
        ("fasteners" to "each") to 0.08,
        ("trim" to "ln ft") to 0.08,
        ("trim" to "tube") to 0.15,
        ("roofing" to "bundle") to 0.5,
        ("electrical" to "each") to 0.5,
        ("plumbing" to "each") to 0.5
    )

    /** Units where "hours per piece" has no meaning, so piece-based kinds don't apply. */
    private val MEASURED_UNITS = setOf("ln ft", "sq ft", "sq yd", "cu yd", "gal", "hour")

    private const val MIN_OWN_SAME_KIND = 2
    private const val MIN_OWN_SAME_CATEGORY = 3
    private val PACK = Regex("(\\d{1,4})\\s*-?\\s*(pack|pk|count|ct|pieces?|pcs?)\\b")

    fun isEstimate(item: PriceBookItemEntity): Boolean = item.sourceNote.contains(ESTIMATE_TAG, ignoreCase = true)

    /** Adds [ESTIMATE_TAG] to a source note (once), keeping it short enough to sync. */
    fun tagNote(note: String): String = when {
        note.contains(ESTIMATE_TAG, ignoreCase = true) -> note
        note.isBlank() -> ESTIMATE_TAG
        else -> "${note.trim().take(180)} • $ESTIMATE_TAG"
    }

    /** How many pieces one unit holds, from the name ("27 -Pack", "12 ct"). 1 when it doesn't say. */
    internal fun packCount(itemName: String): Int =
        PACK.find(itemName.lowercase(Locale.US))?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..2000 } ?: 1

    private fun hardwareKind(name: String) = HARDWARE_KINDS.firstOrNull { it.pattern.containsMatchIn(name) }

    /** True for boxes of screws, nails and the like: no install time of their own. */
    internal fun needsNoLabor(category: String, unit: String, itemName: String): Boolean {
        val name = itemName.lowercase(Locale.US)
        if (hardwareKind(name) != null) return false
        return CONSUMABLE.containsMatchIn(name) || (category.trim().equals("Fasteners", ignoreCase = true) && unit.trim().equals("box", ignoreCase = true))
    }

    private fun kindOf(itemName: String): Kind? {
        val name = itemName.lowercase(Locale.US)
        return hardwareKind(name) ?: if (CONSUMABLE.containsMatchIn(name)) null else KINDS.firstOrNull { it.pattern.containsMatchIn(name) }
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    /**
     * The general labor (hours per unit) for an item with no labor of its own.
     * [priceBook] is what you already have; items whose labor is itself an estimate are not used as evidence.
     */
    fun suggest(category: String, unit: String, itemName: String, priceBook: List<PriceBookItemEntity>): Suggestion {
        if (needsNoLabor(category, unit, itemName)) return Suggestion(0.0, Basis.NONE)
        val u = unit.trim().lowercase(Locale.US)
        val c = category.trim().lowercase(Locale.US)
        val pack = packCount(itemName)
        val trusted = priceBook.filter { it.defaultLaborHrs > 0.0 && !isEstimate(it) && it.unit.trim().equals(unit.trim(), ignoreCase = true) }

        val kind = kindOf(itemName)
        if (kind != null && (u !in MEASURED_UNITS || (u == "ln ft" && kind.perLnFt != null))) {
            val same = trusted.filter { kindOf(it.itemName)?.key == kind.key && packCount(it.itemName) == pack }
            if (same.size >= MIN_OWN_SAME_KIND) return Suggestion(round2(median(same.map { it.defaultLaborHrs })), Basis.YOUR_ITEMS)
            val general = if (u == "ln ft") kind.perLnFt!! else kind.perPiece(itemName.lowercase(Locale.US)) * pack
            return Suggestion(round2(general), Basis.GENERAL)
        }

        val sameCategory = trusted.filter { it.category.trim().equals(category.trim(), ignoreCase = true) }
        if (sameCategory.size >= MIN_OWN_SAME_CATEGORY) return Suggestion(round2(median(sameCategory.map { it.defaultLaborHrs })), Basis.YOUR_ITEMS)
        BY_CATEGORY_AND_UNIT[c to u]?.let { return Suggestion(it, Basis.GENERAL) }
        return Suggestion(0.0, Basis.NONE)
    }

    /**
     * Fills a general labor number on every item in [priceBook] that has none. Items that already have labor are
     * left alone and not returned. The time stamp moves by one millisecond: enough for cloud sync to see the change,
     * without making an old price look freshly checked.
     */
    fun fillMissing(priceBook: List<PriceBookItemEntity>): FillResult {
        val filled = mutableListOf<PriceBookItemEntity>()
        var left = 0
        priceBook.filter { it.defaultLaborHrs <= 0.0 }.forEach { item ->
            val s = suggest(item.category, item.unit, item.itemName, priceBook)
            if (s.hours > 0.0) {
                filled.add(item.copy(defaultLaborHrs = s.hours, sourceNote = tagNote(item.sourceNote), lastUpdated = item.lastUpdated + 1))
            } else if (!needsNoLabor(item.category, item.unit, item.itemName)) {
                left += 1
            }
        }
        return FillResult(filled, left)
    }
}
