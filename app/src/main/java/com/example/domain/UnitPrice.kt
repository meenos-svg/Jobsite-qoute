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
}
