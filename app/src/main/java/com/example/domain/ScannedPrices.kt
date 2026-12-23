package com.example.domain

import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import org.json.JSONArray

/**
 * Items Verax read off a Lowe's page the contractor had open, and ticked to keep. They go in the Price Book under the
 * Lowe's Item # on the page. Only what the page showed is saved: a price it didn't show is never filled in.
 */
object ScannedPrices {
    const val NOTE = "Read off Lowe's by Verax"
    private const val MAX_ITEMS = 300
    private const val MAX_PRICE = 100_000.0

    /** The page shows what one piece, box or bag costs, so it can't go on an item kept by the foot or square foot. */
    private val MEASURED = setOf("ln ft", "sq ft", "sq yd", "cu yd", "square", "gal")

    /** One item off the page. [price] is 0 when the page didn't show one. */
    data class Found(val number: String, val name: String, val price: Double)

    /** Reads Verax's list. Anything without a real Lowe's Item # is dropped, and a price that makes no sense counts as none. */
    fun parse(json: String): List<Found> {
        val array = JSONArray(json)
        return (0 until minOf(array.length(), MAX_ITEMS)).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val number = o.optString("number").trim()
            if (!LowesFirstLookup.isLowesItemNumber(number)) return@mapNotNull null
            val price = o.optDouble("price", 0.0).takeIf { it > 0.0 && it <= MAX_PRICE } ?: 0.0
            Found(PriceBookIdNormalizer.normalize(number), o.optString("name").replace(Regex("\\s+"), " ").trim().take(200), price)
        }.distinctBy { it.number.trimStart('0') }
    }

    /**
     * What to save. [renumbered] is CUSTOM-XXXX codes that now have a Lowe's number, [forDrafts] the items whose price
     * goes on open drafts, and [unpriced] and [byMeasure] name the ones already in the book that were left as they were.
     */
    data class Changes(
        val save: List<PriceBookItemEntity>,
        val renumbered: Map<String, String>,
        val forDrafts: List<PriceBookItemEntity>,
        val added: Int,
        val updated: Int,
        val unpriced: List<String>,
        val byMeasure: List<String>
    )

    fun changes(found: List<Found>, priceBook: List<PriceBookItemEntity>, nowMs: Long): Changes {
        val save = mutableListOf<PriceBookItemEntity>()
        val renumbered = mutableMapOf<String, String>()
        val forDrafts = mutableListOf<PriceBookItemEntity>()
        val unpriced = mutableListOf<String>()
        val byMeasure = mutableListOf<String>()
        var added = 0
        var updated = 0
        found.forEach { item ->
            val own = PriceBookMatcher.findByNumber(item.number, priceBook)
            // The starter numbers were never checked, so the page says what this number really is
            val wrongStarter = own != null && own.sourceNote.startsWith("Starter Catalog")
            if (own != null && !wrongStarter) {
                when {
                    item.price <= 0.0 -> unpriced += own.itemName
                    own.unit.trim().lowercase() in MEASURED -> byMeasure += own.itemName
                    else -> {
                        val fresh = own.copy(unitCost = item.price, lastUpdated = nowMs, sourceNote = NOTE)
                        save += fresh
                        forDrafts += fresh
                        updated++
                    }
                }
                return@forEach
            }
            // The app may already have this product under its own code because it never found the number
            val unnumbered = priceBook.firstOrNull {
                it.lowes_item_number !in renumbered && it.unit.trim().lowercase() !in MEASURED && StoreNumbers.addedByApp(it) &&
                    item.name.isNotBlank() && StoreNumbers.productName(it.itemName).equals(item.name, ignoreCase = true)
            }.takeIf { own == null }
            val name = item.name.ifBlank { "Lowe's item ${item.number}" }
            val row = PriceBookItemEntity(
                lowes_item_number = own?.lowes_item_number ?: item.number,
                itemName = name,
                category = unnumbered?.category ?: BarcodeMaterialParser.normalizeCategory("", name),
                unit = unnumbered?.unit ?: "each",
                unitCost = if (item.price > 0.0) item.price else unnumbered?.unitCost ?: 0.0,
                defaultLaborHrs = unnumbered?.defaultLaborHrs ?: 0.0,
                lastUpdated = if (item.price > 0.0 || unnumbered == null) nowMs else unnumbered.lastUpdated,
                sourceNote = if (item.price > 0.0 || unnumbered == null) NOTE else unnumbered.sourceNote
            )
            save += row
            if (unnumbered != null) renumbered[unnumbered.lowes_item_number] = row.lowes_item_number
            // A draft tied to a starter number was priced as something else, so it isn't given this price
            if (item.price > 0.0 && !wrongStarter) forDrafts += row
            if (unnumbered != null || wrongStarter) updated++ else added++
        }
        return Changes(save, renumbered, forDrafts, added, updated, unpriced, byMeasure)
    }
}
