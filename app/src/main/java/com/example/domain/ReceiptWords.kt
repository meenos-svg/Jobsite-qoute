package com.example.domain

import com.example.data.JobReceiptEntity
import com.example.data.ScannedReceiptItem

/**
 * What a receipt says, for somebody in the office who doesn't know the materials. The scan gives each item a few plain
 * words, saved on the item's own line after the price: "2 box × GRK R4 9x3-1/8 ($35.98) = screws for wood framing".
 */
object ReceiptWords {
    private const val MEANS = " = "
    private val AFTER_PRICE = Regex("""(\(\$[\d,.]+\))$MEANS.*""")

    private fun means(item: ScannedReceiptItem) =
        item.plainWords.replace(Regex("""\s+"""), " ").trim().trimEnd('.').let { if (it.isEmpty() || it.equals(item.itemName.trim(), ignoreCase = true)) "" else MEANS + it }

    fun line(item: ScannedReceiptItem): String {
        val qty = EstimateCalculator.formatDecimal(item.qty.coerceAtLeast(0.0))
        return "$qty ${item.unit.ifBlank { "ea" }} × ${item.itemName} (${EstimateCalculator.formatCurrency(item.unitCost.coerceAtLeast(0.0))})${means(item)}"
    }

    fun overheadLine(item: ScannedReceiptItem) = "${EstimateCalculator.formatDecimal(item.qty)} × ${item.itemName}${means(item)}"

    /** The items the way they go on a customer's invoice, without the office's explanations. */
    fun withoutMeanings(itemsSummary: String): String = itemsSummary.lines().joinToString("\n") { it.replace(AFTER_PRICE, "$1") }

    /** A receipt in the logs: the store and what it was for, then a line for each item with two spaces in front. No prices. */
    fun logLines(r: JobReceiptEntity): List<String> = listOf(title(r)) + DailyLog.withoutPrices(r.itemsSummary).map { "  $it" }

    fun title(r: JobReceiptEntity): String =
        "Receipt from ${r.vendorName.ifBlank { "a store" }}" + DailyLog.withoutPrices(r.notes).joinToString(" ").let { if (it.isBlank()) "" else ": $it" }

    fun logLines(r: OverheadReceipt): List<String> = listOf("Receipt from ${r.vendor.ifBlank { "a store" }}") + DailyLog.withoutPrices(r.notes).map { "  $it" }
}
