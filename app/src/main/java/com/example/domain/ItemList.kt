package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.ConstructionCategories
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupResult

/**
 * A typed list of materials, one to a line, looked up together instead of one paid search at a time. Items with a
 * current Price Book price don't need a lookup at all.
 */
object ItemList {
    /** More than this is most likely something pasted by accident, and every item costs a search. */
    const val MAX_ITEMS = 45

    /** One line of the list. [unit] is blank when the line didn't say. */
    data class Entry(val name: String, val qty: Double, val unit: String = "")

    private val BULLET = Regex("""^\s*(?:[-*•·]+\s+|\d{1,2}[.)]\s+)""")
    private val COUNT_WORDS = mapOf(
        "sheet" to "sheet", "sheets" to "sheet", "box" to "box", "boxes" to "box", "bag" to "bag", "bags" to "bag",
        "roll" to "roll", "rolls" to "roll", "bundle" to "bundle", "bundles" to "bundle", "bucket" to "bucket", "buckets" to "bucket",
        "tube" to "tube", "tubes" to "tube", "pc" to "each", "pcs" to "each", "piece" to "each", "pieces" to "each", "ea" to "each", "each" to "each"
    )
    private val AREA = Regex("""^(\d+(?:\.\d+)?)\s*(sq\.?\s*ft\.?|sqft|square feet|ln\.?\s*ft\.?|lin\.?\s*ft\.?|linear feet)\s+(?:of\s+)?(\S.*)$""", RegexOption.IGNORE_CASE)
    private val COUNT_X = Regex("""^(\d{1,4})\s*x\s+(?!\d)(\S.*)$""", RegexOption.IGNORE_CASE)
    private val COUNT_FIRST = Regex("""^(\d{1,4})\s+(\S.*)$""")
    private val COUNT_LAST = Regex("""^(.*\S)\s+(?:x\s?(\d{1,4})|\((\d{1,4})\)|qty:?\s*(\d{1,4}))$""", RegexOption.IGNORE_CASE)

    /** After a number, these make it a size and not a count: "2 in elbow", "5 gal bucket", "3 way switch", "2 1/2 in screws". */
    private val SIZE_NEXT = Regex(
        """^(?:\d+/\d+|x\b|by\b|["']|(?:in|inch|inches|ft|foot|feet|yd|mm|cm|gal|gallon|gallons|qt|quart|oz|lb|lbs|pound|amp|amps|a|volt|volts|v|watt|watts|w|""" +
            """gauge|ga|mil|grit|penny|d|way|gang|pole|tab|panel|light|lite|step|ply|ton|degree|deg|hole|hp|cu|sq|square|ln|year|hour|hr|ct|count|pack|pk)\b)""",
        RegexOption.IGNORE_CASE
    )

    /** Reads the list. The same item twice is added up, so it isn't looked up twice. */
    fun parse(text: String): List<Entry> =
        text.split('\n', ';').mapNotNull(::entry)
            .groupBy { it.name.lowercase() to it.unit }
            .map { (_, same) -> same.first().copy(qty = same.sumOf { it.qty }) }

    private fun entry(line: String): Entry? {
        val clean = LowesFirstLookup.cleanQuery(line.replace(BULLET, ""))
        if (clean.none { it.isLetterOrDigit() }) return null
        AREA.find(clean)?.let { m ->
            val unit = if (m.groupValues[2].startsWith("s", ignoreCase = true)) "sq ft" else "ln ft"
            return Entry(m.groupValues[3], m.groupValues[1].toDouble(), unit).takeIf { it.qty > 0.0 }
        }
        val (count, rest) = counted(clean) ?: return Entry(clean, 1.0)
        val word = rest.substringBefore(' ').lowercase()
        val unit = COUNT_WORDS[word]
        val name = if (unit == null) rest else rest.substringAfter(' ', "").trim().removePrefix("of ").trim()
        return if (name.isBlank()) Entry(clean, 1.0) else Entry(name, count, unit.orEmpty())
    }

    /** The count and what's left of the line, or null when it doesn't give one. */
    private fun counted(line: String): Pair<Double, String>? {
        COUNT_LAST.find(line)?.let { m ->
            val n = m.groupValues.drop(2).first { it.isNotEmpty() }.toDouble()
            if (n > 0.0) return n to m.groupValues[1]
        }
        val m = COUNT_X.find(line) ?: COUNT_FIRST.find(line)?.takeUnless { SIZE_NEXT.containsMatchIn(it.groupValues[2]) } ?: return null
        val n = m.groupValues[1].toDouble()
        return if (n > 0.0) n to m.groupValues[2] else null
    }

    private fun words(text: String): Set<String> =
        PriceBookMatcher.normalize(text).split(" ").map { if (it.length > 3) it.removeSuffix("s") else it }.filter { it.isNotBlank() }.toSet()

    /**
     * The Price Book item to use without a lookup: its price is current, and it's the only one that has every word that
     * was typed. Nobody checks this pick with the store, so when two could fit, neither is used.
     */
    fun inBook(entry: Entry, priceBook: List<PriceBookItemEntity>, nowMs: Long): PriceBookItemEntity? {
        val typed = words(entry.name)
        if (typed.isEmpty()) return null
        val fits = priceBook.filter {
            !it.isStale(nowMs) && DoorHand.mayMatch(entry.name, it) && (entry.unit.isBlank() || it.unit.equals(entry.unit, ignoreCase = true))
        }
        fits.filter { words(it.itemName) == typed }.let { same -> if (same.isNotEmpty()) return same.firstOrNull { !it.isCustomItemId } ?: same.first() }
        return if (typed.size < 2) null else fits.filter { words(it.itemName).containsAll(typed) }.singleOrNull()
    }

    /** The list as items to review. The ones [needsLookup] says yes to still have no price. */
    fun staged(entries: List<Entry>, priceBook: List<PriceBookItemEntity>, nowMs: Long, newId: () -> String): List<StagedScopeReviewItem> = entries.map { entry ->
        val book = inBook(entry, priceBook, nowMs)
        val category = book?.category ?: BarcodeMaterialParser.normalizeCategory("", entry.name)
        val unit = entry.unit.ifBlank { book?.unit ?: BarcodeMaterialParser.normalizeUnit("", entry.name, category) }
        StagedScopeReviewItem(
            draftId = newId(),
            category = category,
            itemName = book?.itemName ?: entry.name,
            qty = entry.qty,
            unit = unit,
            wastePct = ConstructionCategories.defaultWastePct(category, unit, entry.name),
            unitMaterialCost = book?.unitCost ?: 0.0,
            laborHours = (book?.defaultLaborHrs ?: 0.0) * entry.qty,
            confidence = if (book != null) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM,
            matchedSkuCode = book?.lowes_item_number,
            matchedPriceBookName = book?.itemName,
            priceSource = if (book != null) ScopePriceSource.PRICE_BOOK else ScopePriceSource.NONE,
            laborReason = LaborReason.fromPriceBook(book?.defaultLaborHrs ?: 0.0, entry.qty, unit)
        )
    }

    fun needsLookup(item: StagedScopeReviewItem): Boolean = item.priceSource == ScopePriceSource.NONE

    /** Puts what the lookup found on an item. Hours come from the Price Book when it has the product, or else from the lookup. */
    fun apply(item: StagedScopeReviewItem, found: PriceLookupResult, priceBook: List<PriceBookItemEntity>, nowMs: Long): StagedScopeReviewItem {
        val priced = StoreNumbers.apply(item, found, priceBook, nowMs)
        val bookHours = PriceBookMatcher.findByNumber(priced.matchedSkuCode, priceBook)?.defaultLaborHrs ?: 0.0
        return priced.copy(
            laborHours = (if (bookHours > 0.0) bookHours else found.defaultLaborHrs ?: 0.0) * item.qty,
            laborReason = LaborReason.fromPriceBook(bookHours, item.qty, item.unit),
            foundAs = found.standardSpec
        )
    }
}
