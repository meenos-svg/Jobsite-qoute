package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.GooglePrices
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import kotlin.math.abs

/** Lines on a quote whose price should be looked at before it goes to the client. */
object OldPrices {
    /**
     * A line on the quote and, in plain words, what's wrong with its price. [canLookUp] is false for a line that may
     * be all labor under a name we don't know: a price lookup there could put a made-up material cost on it.
     */
    data class Flag(val line: EstimateLineItemEntity, val why: String, val missing: Boolean = false, val canLookUp: Boolean = true)

    private val LABOR_ANYWHERE = Regex("""\b(labor|installation|demo|demolition|removal|tear[- ]?(out|off)|haul(ing)?([- ]?(off|away))?|clean[- ]?up|disposal)\b""", RegexOption.IGNORE_CASE)
    private val LABOR_FIRST = Regex(
        """^\s*(install|remove|demolish|tear|hang|tape|finish|paint|lay|move|relocate|reframe|frame|repair|patch|prep|protect|clean|sand|set up|reset|replace)\b""",
        RegexOption.IGNORE_CASE
    )
    private val LABOR_UNITS = setOf("hr", "hrs", "hour", "hours", "day", "days")

    /** Work with nothing to buy: it has hours, no store item number, and its name or unit says labor. */
    private fun isLaborOnly(line: EstimateLineItemEntity): Boolean =
        line.laborHours > 0.0 && line.matchedSkuCode.isNullOrBlank() && WalkEstimate.NO_PRICE !in line.verificationNote &&
            readsLikeLabor(line.itemName, line.unit)

    /** The name or unit says it's work, not something from a store. */
    fun readsLikeLabor(name: String, unit: String): Boolean =
        unit.trim().lowercase() in LABOR_UNITS || LABOR_ANYWHERE.containsMatchIn(name) || LABOR_FIRST.containsMatchIn(name)

    /** The $ somebody forgot: a line at $0 that isn't plain labor. Null when the line is fine. */
    fun missing(line: EstimateLineItemEntity): Flag? = when {
        line.unitMaterialCost > 0.0 || isLaborOnly(line) -> null
        line.laborHours <= 0.0 -> Flag(line, "no price", missing = true)
        else -> Flag(
            line, "labor only, no material price", missing = true,
            canLookUp = !line.matchedSkuCode.isNullOrBlank() || WalkEstimate.NO_PRICE in line.verificationNote
        )
    }

    /**
     * Lines with a [missing] price, ones by the foot at what looks like a whole piece's price, and lines still carrying a Price Book price older than its 14 days.
     * A price typed on the line itself isn't the Price Book's, so the age of the Price Book item doesn't matter for it.
     * [googleMarks] says which prices came from Google and when; those get old after the same 14 days.
     */
    fun find(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long, googleMarks: Map<String, Long> = emptyMap()): List<Flag> {
        val old = priceBook.filter { it.unitCost > 0.0 && it.isStale(nowMs) }.associateBy { it.lowes_item_number }
        return lines.mapNotNull { line ->
            if (line.unitMaterialCost <= 0.0) {
                missing(line)
            } else if (UnitPrice.wholePieceOn(line) != null) {
                Flag(line, "looks like the price of a whole ${UnitPrice.wholePieceOn(line)}, charged for every ${line.unit}", canLookUp = false)
            } else if (GooglePrices.dateOf(line, googleMarks) != null) {
                val age = nowMs - GooglePrices.dateOf(line, googleMarks)!!
                if (age > FRESH_MS) Flag(line, "price from Google is ${age / 86_400_000L} days old") else null
            } else {
                old[line.matchedSkuCode]?.takeIf { abs(it.unitCost - line.unitMaterialCost) < 0.005 }?.let { Flag(line, why(it, nowMs)) }
            }
        }
    }

    private fun why(item: PriceBookItemEntity, nowMs: Long): String =
        if (AI_GUESS_NOTE in item.sourceNote) "AI guess, never looked up"
        else if (NO_LOWES_PRICE in item.sourceNote) "Lowe's didn't show a price, so it's still the one from before"
        else if (StarterPriceBook.NEVER_CHECKED in item.sourceNote) "came with the app, never checked"
        else "price is ${(nowMs - item.lastUpdated) / 86_400_000L} days old"

    private const val FRESH_MS = PriceBookItemEntity.PRICE_FRESH_DAYS * 86_400_000L

    /**
     * Lines whose price is more than 14 days old, and the day it's from. For the quote card, never the client's copy. A
     * price somebody typed on just this line has no date, so it isn't here.
     */
    fun datesOfOld(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long, googleMarks: Map<String, Long>): Map<Long, Long> {
        // These carry a date that isn't the day anybody checked the price
        val noRealDate = listOf(AI_GUESS_NOTE, NO_LOWES_PRICE, StarterPriceBook.NEVER_CHECKED)
        val old = priceBook.filter { b -> b.unitCost > 0.0 && b.lastUpdated > 0L && nowMs - b.lastUpdated > FRESH_MS && noRealDate.none { it in b.sourceNote } }
            .associateBy { it.lowes_item_number }
        return lines.mapNotNull { line ->
            val google = GooglePrices.dateOf(line, googleMarks)
            val date = if (google != null) google.takeIf { nowMs - it > FRESH_MS }
            else old[line.matchedSkuCode]?.takeIf { abs(it.unitCost - line.unitMaterialCost) < 0.005 }?.lastUpdated
            date?.let { line.id to it }
        }.toMap()
    }

    /** Lines with a Lowe's Item # whose price never came from Lowe's, and why. For the quote card, never the client's copy. */
    fun notFromLowes(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long): Map<Long, String> {
        val unchecked = priceBook.filter { it.unitCost > 0.0 && (AI_GUESS_NOTE in it.sourceNote || NO_LOWES_PRICE in it.sourceNote) }.associateBy { it.lowes_item_number }
        return lines.filter { it.clientItemNumber != null }.mapNotNull { line ->
            unchecked[line.matchedSkuCode]?.takeIf { abs(it.unitCost - line.unitMaterialCost) < 0.005 }?.let { line.id to why(it, nowMs) }
        }.toMap()
    }

    /** Saved on a Price Book item that got its Lowe's Item # but kept its earlier price, because Lowe's didn't show one. */
    const val NO_LOWES_PRICE = "no Lowe's price yet"

    /** Saved on a Price Book item whose price the AI made up. */
    const val AI_GUESS_NOTE = "AI price estimate"
}
