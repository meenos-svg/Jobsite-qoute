package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.NumberChecks
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook

/**
 * Lowe's Item #s nobody has checked. The app can't open a Lowe's page itself, so a number out of a search is only what the
 * AI said it saw. It stays "check this number" until a person says it's right.
 */
object NumberCheck {
    /**
     * Price Book notes that don't show where the number came from: the app or a search put it in, or only the price was
     * typed ("Manual Entry" went over a search's note). Receipts, lists and scans leave others, and a typed number is marked.
     */
    private val SEARCH_NOTES = listOf(
        "AI Estimate", OldPrices.AI_GUESS_NOTE, "Search:", "Google Search Grounded", "AI Find:", "Starter Catalog",
        StarterPriceBook.NEVER_CHECKED, OldPrices.NO_LOWES_PRICE, "Manual Entry", "Added from Quote", " • Scan ("
    )

    fun unchecked(item: PriceBookItemEntity, marks: Map<String, Boolean>): Boolean {
        val key = NumberChecks.key(item.lowes_item_number)
        return key.isNotBlank() && !(marks[key] ?: SEARCH_NOTES.none { it in item.sourceNote })
    }

    /** The lines whose number still has to be checked, by id, and why. */
    fun unchecked(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, marks: Map<String, Boolean>): Map<Long, String> {
        val book = priceBook.associateBy { NumberChecks.key(it.lowes_item_number) }
        return lines.mapNotNull { line ->
            val key = NumberChecks.key(line.clientItemNumber)
            if (key.isBlank() || marks[NumberChecks.forItem(key, line.itemName)] == true) return@mapNotNull null
            val item = book[key]
            when {
                item != null && ProductKind.notTheSame(line.itemName, item.itemName) -> line.id to "Your Price Book has this number as \"${item.itemName}\", which is a different product."
                item?.let { unchecked(it, marks) } ?: (marks[key] != true) -> line.id to "Nobody has checked this number yet."
                else -> null
            }
        }.toMap()
    }

    /**
     * A person typed the right number over an unchecked one: the Price Book item moves to it, so the wrong one isn't
     * offered again. Null when there's nothing to correct.
     */
    fun corrected(before: EstimateLineItemEntity, after: EstimateLineItemEntity, priceBook: List<PriceBookItemEntity>, marks: Map<String, Boolean>): StoreNumbers.RefreshChanges? {
        val number = PriceBookIdNormalizer.normalize(after.clientItemNumber)
        if (!LowesFirstLookup.isLowesItemNumber(number) || before.clientItemNumber == null || before.itemName != after.itemName) return null
        if (PriceBookIdNormalizer.sameNumber(before.clientItemNumber.orEmpty(), number)) return null
        val own = PriceBookMatcher.findByNumber(before.clientItemNumber, priceBook)
            ?.takeIf { unchecked(it, marks) && !ProductKind.notTheSame(before.itemName, it.itemName) } ?: return null
        val save = if (PriceBookMatcher.findByNumber(number, priceBook) != null) emptyList() else listOf(own.copy(lowes_item_number = number))
        return StoreNumbers.RefreshChanges(save, mapOf(own.lowes_item_number to number))
    }

    /**
     * A person says the number on [line] is wrong. When the Price Book has it for this same product, the item there loses
     * the number too, so the next quote doesn't bring it back. When the book has it as another product, only the line does.
     */
    fun takenOff(line: EstimateLineItemEntity, priceBook: List<PriceBookItemEntity>): Pair<EstimateLineItemEntity, StoreNumbers.RefreshChanges?> {
        val own = PriceBookMatcher.findByNumber(line.clientItemNumber, priceBook)?.takeUnless { ProductKind.notTheSame(line.itemName, it.itemName) }
            ?: return line.copy(matchedSkuCode = null) to null
        val id = PriceBookIdNormalizer.generateCustomId("${own.category}|${own.itemName}", priceBook.map { it.lowes_item_number }.toSet())
        // Its price went with the wrong number, so it stays marked as one to look up
        val item = own.copy(lowes_item_number = id, sourceNote = "AI Estimate • ${OldPrices.NO_LOWES_PRICE}")
        return line.copy(matchedSkuCode = id) to StoreNumbers.RefreshChanges(listOf(item), mapOf(own.lowes_item_number to id))
    }

    /** The Price Book item for a line whose price a person just checked at the store. Null when the line has no code to keep it under. */
    fun priceChecked(line: EstimateLineItemEntity, priceBook: List<PriceBookItemEntity>, nowMs: Long): PriceBookItemEntity? {
        if (line.unitMaterialCost <= 0.0) return null
        val own = PriceBookMatcher.findByNumber(line.matchedSkuCode, priceBook)?.takeUnless { ProductKind.notTheSame(line.itemName, it.itemName) }
        if (own != null) return own.copy(unitCost = line.unitMaterialCost, lastUpdated = nowMs, sourceNote = "Manual Entry")
        val number = PriceBookIdNormalizer.normalize(line.clientItemNumber)
        if (!LowesFirstLookup.isLowesItemNumber(number) || PriceBookMatcher.findByNumber(number, priceBook) != null) return null
        return PriceBookItemEntity(
            number, StoreNumbers.productName(line.itemName), line.category.ifBlank { "General" }, line.unit.ifBlank { "each" }, line.unitMaterialCost,
            if (line.qty > 0.0) line.laborHours / line.qty else 0.0, nowMs, "Manual Entry"
        )
    }
}
