package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale

/**
 * Lines priced by the foot, square foot or yard. The store sells the can, sheet or box, so its shelf price on one of
 * these would be charged once for every foot.
 */
object UnitPrice {
    private val MEASURED = mapOf(
        "sq ft" to "sq ft", "sqft" to "sq ft", "sf" to "sq ft", "square feet" to "sq ft", "square foot" to "sq ft",
        "ln ft" to "ln ft", "lin ft" to "ln ft", "lf" to "ln ft", "linear ft" to "ln ft", "linear feet" to "ln ft", "linear foot" to "ln ft",
        "ft" to "ln ft", "feet" to "ln ft", "foot" to "ln ft",
        "sq yd" to "sq yd", "cu yd" to "cu yd", "cu ft" to "cu ft", "square" to "square"
    )

    private fun key(unit: String): String = unit.trim().lowercase(Locale.US).replace(".", "").replace(Regex("\\s+"), " ").let { MEASURED[it] ?: it }

    fun measured(unit: String): Boolean = key(unit) in MEASURED

    /** One is by the foot and the other isn't, so a price for one means nothing for the other. */
    fun clash(a: String, b: String): Boolean = (measured(a) || measured(b)) && key(a) != key(b)

    /** A price from a search is only used by the foot when it's near what was there. A whole can or sheet never is. */
    fun fits(price: Double, unit: String, before: Double): Boolean = !measured(unit) || (before > 0.0 && price <= before * 2)

    /** Typed over a price by the foot, this looks like the price of the whole can, sheet or box. */
    fun looksWhole(price: Double, unit: String, before: Double): Boolean = measured(unit) && before > 0.0 && price > before * 5

    /** The Price Book item's price can go on the line. */
    fun canTake(line: EstimateLineItemEntity, item: PriceBookItemEntity): Boolean =
        !clash(line.unit, item.unit) && !looksWhole(item.unitCost, line.unit, line.unitMaterialCost)

    private class Whole(val names: Regex, val unit: String, val most: Double, val piece: String)

    private fun words(list: String) = Regex("""\b(?:$list)\b""", RegexOption.IGNORE_CASE)
    private val METAL = words("aluminum|copper|steel|brass|stainless|vinyl|composite|railing|gutters?")

    /** The most one foot of these costs at the store, with room to spare. Dearer than that is the whole piece's price. */
    private val WHOLES = listOf(
        Whole(words("baseboards?|casings?|mou?ldings?|quarter round|shoe|trim|studs?|furring|2x[34]"), "ln ft", 5.0, "board"),
        Whole(words("paint|primer|prime"), "sq ft", 2.0, "can"),
        Whole(words("drywall|sheetrock|gypsum"), "sq ft", 2.5, "sheet"),
        Whole(words("plywood|osb|sheathing"), "sq ft", 5.0, "sheet"),
        Whole(words("insulation|batts?"), "sq ft", 5.0, "roll")
    )

    /** What the price on [line] looks like it's for, like "board", when it's being charged for every foot. Null when it looks right. */
    fun wholePieceOn(line: EstimateLineItemEntity): String? = WHOLES.firstOrNull { it.unit == key(line.unit) && it.names.containsMatchIn(line.itemName) }
        ?.takeIf { line.unitMaterialCost > it.most && !METAL.containsMatchIn(line.itemName) }?.piece

    /** The line counted in boards or sheets instead. [size] is what one is, like "12-ft". */
    data class Pieces(val size: String, val count: Int, val unit: String)

    private val LONG = Regex("""\b(\d{1,2})[- ]?(?:ft|foot|feet)\b""", RegexOption.IGNORE_CASE)

    /** The ways to count [line] by the piece, at the price it already has. A length in the name is the only one offered. */
    fun pieces(line: EstimateLineItemEntity): List<Pieces> {
        fun count(each: Double) = kotlin.math.ceil(line.qty / each - 1e-9).toInt()
        if (line.qty <= 0.0 || !line.qty.isFinite()) return emptyList()
        return when (wholePieceOn(line)) {
            "board" -> (LONG.findAll(line.itemName).map { it.groupValues[1].toInt() }.filter { it in 6..20 }.toList().takeLast(1).ifEmpty { listOf(8, 12, 16) })
                .map { Pieces("$it-ft", count(it.toDouble()), "board") }
            "sheet" -> (Regex("""4(?:[- ]?ft)?\s*x\s*(8|10|12)""").find(line.itemName.lowercase(Locale.US))?.let { listOf(it.groupValues[1].toInt()) } ?: listOf(8, 12))
                .map { Pieces("4x$it", count(4.0 * it), "sheet") }
            else -> emptyList()
        }
    }

    /** [line] by the piece. Its price and hours stay, and the size goes in the name so the right one gets bought. */
    fun byPiece(line: EstimateLineItemEntity, pieces: Pieces): EstimateLineItemEntity = line.copy(
        qty = pieces.count.toDouble(), unit = pieces.unit,
        itemName = if (pieces.size in line.itemName || LONG.containsMatchIn(line.itemName) || Regex("""4\s*x\s*\d""").containsMatchIn(line.itemName)) line.itemName else "${line.itemName.trim()}, ${pieces.size}"
    )
}
