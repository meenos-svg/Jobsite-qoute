package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.GooglePrices
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupRequest
import com.example.data.PriceLookupResult
import java.net.URLEncoder
import java.util.Locale

/** Finds the Lowe's Item # and price of every line on a quote with one tap. Nothing goes on the quote until it's been looked over. */
object QuoteLookup {
    /** Charges that aren't on a store shelf, whatever they cost. */
    private val NOT_A_PRODUCT = Regex("""\b(fees?|permits?|allowance|rental|subcontract(or|ed)?|delivery|dumpster)\b""", RegexOption.IGNORE_CASE)

    /** Lines worth a search: store items with no Lowe's Item #, and ones whose price is missing or old. The rest are left alone to save searches. */
    fun wanted(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, marks: Map<String, Long>, nowMs: Long): List<EstimateLineItemEntity> {
        val badPrice = OldPrices.find(lines, priceBook, nowMs, marks).filter { it.canLookUp }.map { it.line.id }.toSet()
        return lines.filter { line ->
            !StoreNumbers.isMadeToOrder(line.itemName) && !NOT_A_PRODUCT.containsMatchIn(line.itemName) &&
                // By the foot, only a missing number is worth a search: the store's price can't go on it
                ((line.id in badPrice && !(UnitPrice.measured(line.unit) && line.clientItemNumber != null)) || StoreNumbers.noNumberLabel(line) == StoreNumbers.NO_NUMBER)
        }
    }

    /** What to ask for, and the lines each answer belongs to. The same item on two lines is one search. */
    data class Ask(val requests: List<PriceLookupRequest>, val lines: Map<String, List<EstimateLineItemEntity>>)

    fun ask(lines: List<EstimateLineItemEntity>): Ask {
        val usedIds = mutableSetOf<String>()
        val requests = mutableListOf<PriceLookupRequest>()
        val byId = mutableMapOf<String, List<EstimateLineItemEntity>>()
        lines.groupBy { it.clientItemNumber?.let(PriceBookIdNormalizer::normalize) ?: "${StoreNumbers.productName(it.itemName).lowercase(Locale.US)}|${it.unit.lowercase(Locale.US)}" }
            .values.forEach { same ->
                val first = same.first()
                val id = first.clientItemNumber?.let(PriceBookIdNormalizer::normalize)
                    ?: PriceBookIdNormalizer.generateCustomId("${first.category}|${first.itemName}|${first.unit}", usedIds)
                usedIds += id
                byId[id] = same
                requests += PriceLookupRequest(id, StoreNumbers.productName(first.itemName), first.category, first.unit)
            }
        return Ask(requests, byId)
    }

    enum class PriceFrom { GOOGLE, PRICE_BOOK, TYPED, NONE }

    /** One item to look over: what was found, which one is picked, and the price that will go on. */
    data class Row(
        val id: String,
        val lines: List<EstimateLineItemEntity>,
        val choices: List<LowesCandidate>,
        /** Current Price Book prices by Item #. They beat Google's. */
        val bookPrices: Map<String, Double> = emptyMap(),
        val picked: Int = 0,
        val use: Boolean = false,
        val priceText: String = ""
    ) {
        val name: String get() = StoreNumbers.productName(lines.first().itemName)
        val unit: String get() = lines.first().unit
        val before: Double get() = lines.first().unitMaterialCost
        val choice: LowesCandidate get() = choices[picked]
        /** Priced by the foot, so the store's price for a can or a box can't go on. */
        val byFoot: Boolean get() = UnitPrice.measured(unit)
        private val offered: Double get() = bookPrices[choice.itemNumber] ?: if (byFoot) 0.0 else choice.price
        val price: Double? get() = priceText.trim().removePrefix("$").replace(",", "").toDoubleOrNull()?.takeIf { it > 0.0 && it <= 100_000.0 }
        val badPrice: Boolean get() = priceText.isNotBlank() && price == null
        val priceFrom: PriceFrom
            get() {
                val p = price ?: return PriceFrom.NONE
                return when {
                    offered <= 0.0 || kotlin.math.abs(p - offered) >= 0.005 -> PriceFrom.TYPED
                    choice.itemNumber in bookPrices -> PriceFrom.PRICE_BOOK
                    else -> PriceFrom.GOOGLE
                }
            }

        /** A pack price, or another size, looks like this. */
        val farOff: Boolean get() = price?.let { before > 0.0 && (it > before * 3 || it < before / 3) } == true

        val otherSize: Boolean get() = ProductKind.sizesDiffer(name, choice.title)

        /** A typed price is meant to go on, so it ticks the item. */
        fun type(text: String): Row = copy(priceText = text).let { it.copy(use = use || it.price != null) }

        /** The row with [number] no longer on offer. Null when that was the last one. */
        fun without(number: String): Row? {
            if (choices.none { it.itemNumber == number }) return this
            val left = choices.filterNot { it.itemNumber == number }
            if (left.isEmpty()) return null
            return if (choice.itemNumber != number) copy(choices = left, picked = left.indexOf(choice)) else copy(choices = left).pick(0).copy(use = false)
        }

        fun pick(index: Int): Row = copy(picked = index).let { it.copy(priceText = if (it.offered > 0.0) String.format(Locale.US, "%.2f", it.offered) else "", use = true) }
    }

    /** The answers, ready to look over. One nothing ties to Lowe's, or whose price is far off, starts out not ticked. */
    fun rows(ask: Ask, results: List<PriceLookupResult>, priceBook: List<PriceBookItemEntity>, nowMs: Long, numberMarks: Map<String, Boolean> = emptyMap()): List<Row> {
        val byId = results.associateBy { PriceBookIdNormalizer.normalize(it.lowesItemNumber) }
        return ask.requests.mapNotNull { req ->
            val found = byId[req.lowesItemNumber] ?: return@mapNotNull null
            val lines = ask.lines[req.lowesItemNumber].orEmpty()
            val custom = PriceBookIdNormalizer.isCustomId(req.lowesItemNumber)
            // It already has its number, so only the price is news
            val choices = if (!custom) {
                listOf(LowesCandidate("", req.lowesItemNumber, found.unitCost, "", true))
            } else {
                val number = found.discoveredLowesItemNumber
                val main = found.choices.firstOrNull { PriceBookIdNormalizer.sameNumber(it.itemNumber, number) }
                    ?.let { if (found.unitCost > 0.0) it.copy(price = found.unitCost) else it }
                ProductKind.offered(lines.firstOrNull()?.itemName.orEmpty(), listOfNotNull(main) + found.choices.filterNot { it.itemNumber == main?.itemNumber }, numberMarks)
            }
            if (choices.isEmpty() || lines.isEmpty()) return@mapNotNull null
            val bookPrices = choices.mapNotNull { c -> StoreNumbers.currentPrice(c.itemNumber, lines.first().unit, priceBook, nowMs)?.let { c.itemNumber to it } }.toMap()
            val row = Row(req.lowesItemNumber, lines, choices, if (custom) bookPrices else emptyMap()).pick(0)
            // With its number already on and no new price there's nothing to put on until one is typed
            row.copy(use = !row.farOff && !(custom && ProductKind.either(row.name)) && !ProductKind.sizesDiffer(row.name, row.choice.title) && (if (!custom) row.price != null else PriceBookIdNormalizer.sameNumber(choices[0].itemNumber, found.discoveredLowesItemNumber)))
        }
    }

    /** Most single searches one lookup may add for items the big one found nothing for. */
    const val MAX_SECOND_LOOKS = 8

    /** Items to search for one at a time, because the big search worked but came back with nothing for them. */
    fun secondLook(ask: Ask, results: List<PriceLookupResult>, foundNothing: Set<String>): List<PriceLookupRequest> {
        val answered = results.map { PriceBookIdNormalizer.normalize(it.lowesItemNumber) }.toSet()
        return ask.requests.filter { PriceBookIdNormalizer.isCustomId(it.lowesItemNumber) && it.lowesItemNumber in foundNothing && it.lowesItemNumber !in answered }.take(MAX_SECOND_LOOKS)
    }

    /** What a single search found, in the big one's shape. Null when it has no Item # to show either. */
    fun fromFind(req: PriceLookupRequest, find: LowesFind): PriceLookupResult? {
        if (find.candidates.isEmpty()) return null
        val sure = find.sureFor(req.itemName)
        return PriceLookupResult(req.lowesItemNumber, req.itemName, sure?.price ?: 0.0, sure?.title.orEmpty(), req.unit, null, sure?.itemNumber.orEmpty(), find.candidates)
    }

    /** What saving the ticked rows changes. [fromGoogle] are the lines whose price Google gave. */
    data class Changes(
        val lines: List<EstimateLineItemEntity>,
        val fromGoogle: List<EstimateLineItemEntity>,
        val save: List<PriceBookItemEntity>,
        val renumbered: Map<String, String>
    )

    /**
     * Puts the ticked [rows] on the quote's lines as they are [now]. A line that was deleted, renamed, repriced or given
     * another number since the search is left alone. Google's prices go on the quote only, never in the Price Book.
     */
    fun apply(rows: List<Row>, now: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long): Changes {
        var book = priceBook
        val renumbered = linkedMapOf<String, String>()
        val saved = linkedSetOf<String>()
        val changed = mutableListOf<EstimateLineItemEntity>()
        val fromGoogle = mutableListOf<EstimateLineItemEntity>()
        rows.filter { it.use && !it.badPrice }.forEach { row ->
            row.lines.forEach line@{ asked ->
                val current = now.firstOrNull { it.id == asked.id } ?: return@line
                if (current.itemName != asked.itemName || current.unit != asked.unit || current.unitMaterialCost != asked.unitMaterialCost || current.matchedSkuCode != asked.matchedSkuCode) return@line
                // An earlier row may have moved its Price Book item onto a Lowe's number
                val line = current.copy(matchedSkuCode = renumbered[PriceBookIdNormalizer.normalize(current.matchedSkuCode)] ?: current.matchedSkuCode)
                val google = row.price.takeIf { row.priceFrom == PriceFrom.GOOGLE }
                val done = if (google != null && line.clientItemNumber != null && row.choice.title.isBlank()) {
                    line.copy(unitMaterialCost = google)
                } else {
                    val put = StoreNumbers.putOnLine(line, row.choice.copy(price = 0.0), row.price.takeIf { row.priceFrom == PriceFrom.TYPED }, book, nowMs)
                    book = book.filterNot { b -> b.lowes_item_number in put.renumbered || put.save.any { it.lowes_item_number == b.lowes_item_number } } + put.save
                    renumbered += put.renumbered
                    saved += put.save.map { it.lowes_item_number }
                    when {
                        google != null -> put.line.copy(unitMaterialCost = google)
                        // Left blank, the line keeps the price it had
                        row.price == null && line.unitMaterialCost > 0.0 -> put.line.copy(unitMaterialCost = line.unitMaterialCost)
                        else -> put.line
                    }
                }
                if (google != null) fromGoogle += done
                changed += done
            }
        }
        return Changes(changed, fromGoogle, book.filter { it.lowes_item_number in saved }, renumbered)
    }

    /** Google's own page for an item, where its price box shows. */
    fun googleUrl(words: String): String = "https://www.google.com/search?q=" + URLEncoder.encode(words.trim(), "UTF-8")
}
