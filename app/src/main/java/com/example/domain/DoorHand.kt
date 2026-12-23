package com.example.domain

import com.example.data.PriceBookItemEntity

/** Left and right hand doors are different items at the store, so a number is only right when the hand is. */
object DoorHand {
    private val LEFT = Regex("""\bleft[\s-]?hand(?:ed)?\b(?![\s-]*side)|\blh\b""", RegexOption.IGNORE_CASE)
    private val RIGHT = Regex("""\bright[\s-]?hand(?:ed)?\b(?![\s-]*side)|\brh\b""", RegexOption.IGNORE_CASE)
    private val EITHER = Regex("""\bleft\b\W*(?:or|and)?\W*\bright\b|\bright\b\W*(?:or|and)?\W*\bleft\b""", RegexOption.IGNORE_CASE)
    private val PREHUNG = Regex("""\bpre-?\s?hung\b""", RegexOption.IGNORE_CASE)

    /** "Left Hand" or "Right Hand" when the name says one of them, null when it says neither or both. */
    fun of(name: String): String? {
        val left = LEFT.containsMatchIn(name)
        val right = RIGHT.containsMatchIn(name)
        return if (left == right || EITHER.containsMatchIn(name)) null else if (left) "Left Hand" else "Right Hand"
    }

    /** A prehung door comes from the store with its hand already set. */
    fun isPrehung(name: String): Boolean = PREHUNG.containsMatchIn(name)

    /** True when [product] can go on [item] without asking: the hand doesn't matter, or both say the same one. */
    fun fits(item: String, product: String): Boolean =
        if (isPrehung(item) || of(product) != null) of(item) != null && of(item) == of(product) else true

    fun isOpposite(a: String, b: String): Boolean = of(a) != null && of(b) != null && of(a) != of(b)

    /** Whether a saved Price Book item may be matched to [item] by its name. */
    fun mayMatch(item: String, saved: PriceBookItemEntity): Boolean = when {
        isOpposite(item, saved.itemName) -> false
        !isPrehung(item) -> true
        of(item) == null -> of(saved.itemName) == null
        // A store number saved without its hand could be the other door
        else -> of(saved.itemName) != null || saved.isCustomItemId
    }

    /** [item]'s name with the hand of the [product] picked for it, so the quote says which door it is. Picking again swaps it. */
    fun named(item: String, product: String): String {
        val hand = of(product) ?: return item
        val base = if (of(item) == hand) item else item.trim().removeSuffix(", Left Hand").removeSuffix(", Right Hand")
        return if (of(base) != null) base else "$base, $hand"
    }
}
