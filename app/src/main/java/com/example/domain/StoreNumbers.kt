package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.GroundingSource
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupResult
import com.example.data.StarterPriceBook

/** Which items should have a Lowe's Item #, and what to do with one when it's found. A number is never made up. */
object StoreNumbers {
    /** Saved on a Price Book item that was looked up without finding a Lowe's Item #, so it isn't searched for over and over. */
    const val NOT_FOUND = "no Lowe's # found"

    /** How the app marks Price Book items it added or priced itself. Anything else was typed or imported by a person. */
    private val APP_NOTES = listOf("AI Estimate", OldPrices.AI_GUESS_NOTE, "Search:", "Google Search Grounded", StarterPriceBook.NEVER_CHECKED)

    /** The app wrote this item's note, so nobody may ever have looked at its hours. */
    fun mayBeAppsOwn(item: PriceBookItemEntity): Boolean = APP_NOTES.any { it in item.sourceNote }

    /** Made to order, or a size nobody has picked yet: no shelf item to look up. */
    private val MADE_TO_ORDER = Regex("""\bnot picked\b|\bcustom\b|\bmade to order\b""", RegexOption.IGNORE_CASE)

    fun isMadeToOrder(name: String): Boolean = MADE_TO_ORDER.containsMatchIn(name)

    /** Words for a spot in the house, as in "studs for bathroom partition walls". */
    private const val PLACE = "walls?|partitions?|bath(?:room)?s?|kitchens?|bedrooms?|living room|laundry(?: room)?|dining room|rooms?|closets?|hall(?:way)?s?|" +
        "basements?|garages?|attics?|porch(?:es)?|decks?|ceilings?|floors?|openings?|house|job|project"
    private val FOR_A_PLACE = Regex("""\s+(?:for|in|at)\s+(?:the\s+|new\s+)?(?:[a-z/&-]+\s+){0,4}(?:$PLACE)\s*$""", RegexOption.IGNORE_CASE)

    /**
     * The product without where it goes on one job: "2x4x8 Studs for Bathroom Partition Walls" is a 2x4x8 stud. That's
     * what a store sells and what the next job should see. A tail with a size in it ("hanger for 2x8 floors") stays.
     */
    fun productName(name: String): String {
        val short = name.trim().replace(FOR_A_PLACE, "").trim()
        return if (short.split(" ").size >= 2) short else name.trim()
    }

    /** What the quote card says for a line with no Lowe's Item #: null when it has one, or is labor and never will. */
    fun noNumberLabel(line: EstimateLineItemEntity): String? = when {
        line.clientItemNumber != null -> null
        line.matchedSkuCode.isNullOrBlank() && (line.unitMaterialCost <= 0.0 || OldPrices.readsLikeLabor(line.itemName, line.unit)) -> null
        isMadeToOrder(line.itemName) -> "Custom item"
        else -> NO_NUMBER
    }

    const val NO_NUMBER = "No Lowe's #"

    /** A Price Book item the app added under its own CUSTOM-XXXX code because it had no Lowe's Item # for it. */
    internal fun addedByApp(item: PriceBookItemEntity): Boolean =
        item.isCustomItemId && !isMadeToOrder(item.itemName) && APP_NOTES.any { it in item.sourceNote }

    /** True when it's worth asking Lowe's for this item's number. One that wasn't found is asked for again once its price is old. */
    fun needsNumber(item: PriceBookItemEntity, nowMs: Long): Boolean =
        addedByApp(item) && (NOT_FOUND !in item.sourceNote || item.isStale(nowMs))

    /** Lines whose item needs a number, leaving out any whose price was typed on the line itself. */
    fun missing(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long): List<EstimateLineItemEntity> {
        val wanted = priceBook.filter { needsNumber(it, nowMs) }.associateBy { it.lowes_item_number }
        return lines.filter { line -> wanted[line.matchedSkuCode]?.let { kotlin.math.abs(it.unitCost - line.unitMaterialCost) < 0.005 } == true }
    }

    /** A staged material that should be looked up: a store item with no Lowe's Item # behind it. */
    fun wantsLookup(item: StagedScopeReviewItem, priceBook: List<PriceBookItemEntity>): Boolean {
        if (item.isLaborOnly || isMadeToOrder(item.itemName)) return false
        if (item.unitMaterialCost <= 0.0 && OldPrices.readsLikeLabor(item.itemName, item.unit)) return false
        if (item.priceSource != ScopePriceSource.PRICE_BOOK) return true
        val match = priceBook.firstOrNull { it.lowes_item_number == item.matchedSkuCode } ?: return false
        // It rides along in the same call, so one that wasn't found last time gets another try
        return addedByApp(match)
    }

    /**
     * The Lowe's Item # out of an answer, or "" when there isn't one to trust. The search has to have really run, and
     * when it says which sites it read, Lowe's has to be one of them.
     */
    fun trusted(raw: String, queries: List<String>, sources: List<GroundingSource>): String {
        val number = PriceBookIdNormalizer.normalize(raw)
        if (!LowesFirstLookup.isLowesItemNumber(number)) return ""
        val searched = if (sources.isEmpty()) queries.isNotEmpty() else LowesFirstLookup.hasLowesEvidence(sources, null)
        return if (searched) number else ""
    }

    /**
     * Puts what the lookup found on a staged item. The number stays even when the price is missing or looks off; the
     * price then gets flagged for the contractor to check.
     */
    fun apply(item: StagedScopeReviewItem, found: PriceLookupResult, priceBook: List<PriceBookItemEntity> = emptyList(), nowMs: Long = 0L): StagedScopeReviewItem {
        // A number nothing ties to Lowe's waits for a tap
        val number = found.discoveredLowesItemNumber.ifBlank { null }
            ?.takeUnless { n -> found.choices.any { PriceBookIdNormalizer.sameNumber(it.itemNumber, n) && !it.confirmed } }
        if (number == null && found.unitCost <= 0.0) return item.copy(lowesChoices = found.choices)
        val before = item.unitMaterialCost
        val note = when {
            found.unitCost <= 0.0 -> NO_STORE_PRICE
            before > 0.0 && (found.unitCost > before * PRICE_GAP || found.unitCost < before / PRICE_GAP) ->
                "Store price ${EstimateCalculator.formatCurrency(found.unitCost)} is far from the ${EstimateCalculator.formatCurrency(before)} expected. Check the pack size."
            else -> null
        }
        val updated = item.copy(
            unitMaterialCost = if (found.unitCost > 0.0) found.unitCost else before,
            priceSource = if (found.unitCost > 0.0) ScopePriceSource.LOCAL_WEB else item.priceSource.takeIf { it != ScopePriceSource.PRICE_BOOK } ?: ScopePriceSource.AI_ESTIMATE,
            lowesItemNumber = number,
            // It was only matched to our own CUSTOM-XXXX code, if to anything
            matchedSkuCode = null,
            matchedPriceBookName = null,
            needsVerification = item.needsVerification || note != null,
            verificationNote = listOfNotNull(item.verificationNote.ifBlank { null }, note).joinToString(" "),
            lowesChoices = found.choices,
            costBeforeLowes = before
        )
        return withBookPrice(item, updated, priceBook, nowMs)
    }

    /** Puts the Lowe's item the contractor tapped on a staged item. A current Price Book price for it beats the search's. */
    fun pick(item: StagedScopeReviewItem, choice: LowesCandidate, priceBook: List<PriceBookItemEntity>, nowMs: Long): StagedScopeReviewItem {
        val note = item.verificationNote.replace(NO_STORE_PRICE, "").replace(FAR_PRICE, "").replace(Regex(" {2,}"), " ").trim()
        val clean = item.copy(
            itemName = DoorHand.named(item.itemName, choice.title),
            unitMaterialCost = item.costBeforeLowes ?: item.unitMaterialCost,
            priceSource = if (item.costBeforeLowes != null && item.priceSource != ScopePriceSource.SUPPLIER_LIST) ScopePriceSource.AI_ESTIMATE else item.priceSource,
            verificationNote = note,
            // Only the last pick's price was in question
            needsVerification = item.needsVerification && (note.isNotBlank() || item.verificationNote.isBlank())
        )
        val picked = apply(clean, PriceLookupResult("", clean.itemName, choice.price, choice.title, clean.unit, null, choice.itemNumber))
            .copy(lowesChoices = item.lowesChoices, pickedAtLowes = true)
        return withBookPrice(clean, picked, priceBook, nowMs)
    }

    /** [found] with the Price Book's own price for its number while that's current, as nothing then needs checking. */
    private fun withBookPrice(before: StagedScopeReviewItem, found: StagedScopeReviewItem, priceBook: List<PriceBookItemEntity>, nowMs: Long): StagedScopeReviewItem {
        val book = PriceBookMatcher.findByNumber(found.lowesItemNumber, priceBook)?.takeIf { !it.isStale(nowMs) && it.unitCost > 0.0 } ?: return found
        return found.copy(
            unitMaterialCost = book.unitCost,
            priceSource = ScopePriceSource.PRICE_BOOK,
            matchedSkuCode = book.lowes_item_number,
            matchedPriceBookName = book.itemName,
            needsVerification = before.needsVerification,
            verificationNote = before.verificationNote
        )
    }

    /** The number a staged item's line gets. What he picked beats an older Price Book item that only shares its name. */
    fun lineNumber(item: StagedScopeReviewItem, links: Map<String, String>): String? {
        val link = links[item.draftId]
        if (item.pickedAtLowes && item.matchedSkuCode == null && !PriceBookIdNormalizer.sameNumber(link.orEmpty(), item.lowesItemNumber.orEmpty())) return item.lowesItemNumber
        return item.matchedSkuCode ?: link ?: item.lowesItemNumber
    }

    private const val NO_STORE_PRICE = "Found at Lowe's, but not its price. Check the price."
    private val FAR_PRICE = Regex("Store price \\S+ is far from the \\S+ expected\\. Check the pack size\\.")

    private const val PRICE_GAP = 3.0

    /** The Price Book after an AI estimate: what to save, which CUSTOM-XXXX codes became Lowe's numbers, and each staged item's id. */
    data class BookChanges(val save: List<PriceBookItemEntity>, val renumbered: Map<String, String>, val links: Map<String, String>)

    /** Works out how staged items that aren't tied to a Price Book item yet go into the book. */
    fun bookChanges(items: List<StagedScopeReviewItem>, priceBook: List<PriceBookItemEntity>, nowMs: Long): BookChanges {
        val usedIds = priceBook.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toMutableSet()
        val save = mutableListOf<PriceBookItemEntity>()
        val renumbered = mutableMapOf<String, String>()
        val links = mutableMapOf<String, String>()
        items.forEach { item ->
            val number = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
            val sameNumber = PriceBookMatcher.findByNumber(number, priceBook + save)
            val sameName = (save + priceBook).filter { productName(it.itemName).equals(productName(item.itemName), ignoreCase = true) && it.unit.equals(item.unit, ignoreCase = true) }
                .let { same -> same.firstOrNull { !it.isCustomItemId } ?: same.firstOrNull() }
            val lookedUp = item.priceSource == ScopePriceSource.LOCAL_WEB
            val upgrade = sameName?.takeIf { it in priceBook && addedByApp(it) && (number.isNotBlank() || lookedUp) }
            if (sameNumber != null || (sameName != null && upgrade == null)) {
                links[item.draftId] = (sameNumber ?: sameName!!).lowes_item_number
                return@forEach
            }
            val id = number.ifBlank {
                upgrade?.lowes_item_number ?: PriceBookIdNormalizer.generateCustomId(seed = "${item.category}|${item.itemName}", existingIds = usedIds)
            }
            usedIds += id
            if (upgrade != null && id != upgrade.lowes_item_number) renumbered[upgrade.lowes_item_number] = id
            links[item.draftId] = id
            save += PriceBookItemEntity(
                lowes_item_number = id,
                itemName = productName(upgrade?.itemName ?: item.itemName),
                category = upgrade?.category ?: item.category.ifBlank { "General" },
                unit = upgrade?.unit ?: item.unit.ifBlank { "each" },
                unitCost = item.unitMaterialCost,
                defaultLaborHrs = upgrade?.defaultLaborHrs?.takeIf { it > 0.0 } ?: if (item.qty > 0.0) item.laborHours / item.qty else 0.0,
                // An AI guess was never looked up, so it goes in already old: the next refresh prices it at Lowe's
                lastUpdated = nowMs - if (item.priceSource == ScopePriceSource.AI_ESTIMATE) (PriceBookItemEntity.PRICE_FRESH_DAYS + 1) * 86_400_000L else 0L,
                sourceNote = when (item.priceSource) {
                    ScopePriceSource.LOCAL_WEB -> "AI Estimate • local store price" + if (number.isBlank()) " • $NOT_FOUND" else ""
                    ScopePriceSource.SUPPLIER_LIST -> "Supplier list PDF"
                    else -> "AI Estimate • ${OldPrices.AI_GUESS_NOTE}"
                    // Hours from one quote's estimate aren't the contractor's own number until he says so in the Price Book
                }.let { note -> if ((upgrade?.defaultLaborHrs ?: 0.0) <= 0.0 && item.laborHours > 0.0) LaborDefaults.tagNote(note) else note }
            )
        }
        return BookChanges(save, renumbered, links)
    }

    /**
     * When someone types the store number onto a line whose item only had our CUSTOM-XXXX code, the Price Book learns it,
     * so the next quote starts with it. Null when there's nothing to learn.
     */
    fun learnTyped(before: EstimateLineItemEntity, after: EstimateLineItemEntity, priceBook: List<PriceBookItemEntity>, nowMs: Long): RefreshChanges? {
        val number = PriceBookIdNormalizer.normalize(after.clientItemNumber)
        if (!LowesFirstLookup.isLowesItemNumber(number) || productName(before.itemName) != productName(after.itemName)) return null
        val own = priceBook.firstOrNull { it.lowes_item_number == before.matchedSkuCode }?.takeIf(::addedByApp) ?: return null
        val renumbered = mapOf(own.lowes_item_number to number)
        if (PriceBookMatcher.findByNumber(number, priceBook) != null) return RefreshChanges(emptyList(), renumbered)
        val newPrice = after.unitMaterialCost > 0.0 && after.unitMaterialCost != own.unitCost
        val learned = own.copy(lowes_item_number = number, itemName = productName(own.itemName))
        return RefreshChanges(listOf(if (newPrice) learned.copy(unitCost = after.unitMaterialCost, lastUpdated = nowMs, sourceNote = "Manual Entry") else learned), renumbered)
    }

    /**
     * Takes the never-checked Lowe's numbers off starter items nobody has touched, keeping the items and their prices.
     * Empty once it's done, so it can run on every start.
     */
    fun clearStarterNumbers(priceBook: List<PriceBookItemEntity>): RefreshChanges {
        val untouched = priceBook.filter(StarterPriceBook::isUntouched)
        val usedIds = priceBook.map { it.lowes_item_number }.toMutableSet()
        val save = mutableListOf<PriceBookItemEntity>()
        val renumbered = untouched.associate { item ->
            // Another phone may have cleared it already and sent the old row back
            val kept = (priceBook - untouched.toSet()).firstOrNull { it.itemName.equals(item.itemName, ignoreCase = true) && it.unit == item.unit }
            val id = kept?.lowes_item_number ?: PriceBookIdNormalizer.generateCustomId(seed = "${item.category}|${item.itemName}", existingIds = usedIds)
                .also { save += StarterPriceBook.cleared(item, it) }
            usedIds += id
            item.lowes_item_number to id
        }
        return RefreshChanges(save, renumbered)
    }

    /** The Price Book's own price for [number] while it's still current: it beats one off a web search, which may be another store's. */
    fun currentPrice(number: String, priceBook: List<PriceBookItemEntity>, nowMs: Long): Double? =
        PriceBookMatcher.findByNumber(number, priceBook)?.takeUnless { it.isStale(nowMs) }?.unitCost

    /** The Price Book after a price refresh. */
    data class RefreshChanges(val save: List<PriceBookItemEntity>, val renumbered: Map<String, String>)

    /** Puts refreshed prices and newly found numbers on the Price Book items they were looked up for. */
    fun refreshed(results: List<PriceLookupResult>, asked: Map<String, com.example.data.PriceLookupRequest>, priceBook: List<PriceBookItemEntity>, nowMs: Long): RefreshChanges {
        val renumbered = mutableMapOf<String, String>()
        val save = linkedMapOf<String, PriceBookItemEntity>()
        results.forEach { res ->
            val askedId = PriceBookIdNormalizer.normalize(res.lowesItemNumber)
            if (askedId.isBlank()) return@forEach
            val req = asked[askedId]
            val own = priceBook.firstOrNull { PriceBookIdNormalizer.normalize(it.lowes_item_number) == askedId }
            val name = own?.itemName ?: req?.itemName ?: res.itemName
            val number = res.discoveredLowesItemNumber.takeIf { PriceBookIdNormalizer.isCustomId(askedId) && !isMadeToOrder(name) }.orEmpty()
            val inBook = PriceBookMatcher.findByNumber(number, priceBook)
            val existing = inBook ?: own
            val id = inBook?.lowes_item_number ?: number.ifBlank { own?.lowes_item_number ?: askedId }
            if (id != askedId) renumbered[askedId] = id
            val gotPrice = res.unitCost > 0.0
            // The number was found but not a price: keep the price it had, still marked old
            val cost = if (gotPrice) res.unitCost else existing?.unitCost ?: 0.0
            save[id] = PriceBookItemEntity(
                lowes_item_number = id,
                itemName = existing?.let { if (addedByApp(it)) productName(it.itemName) else it.itemName } ?: productName(name),
                category = existing?.category ?: req?.category ?: "General",
                unit = existing?.unit ?: res.unit.ifBlank { req?.unit ?: "each" },
                unitCost = cost,
                defaultLaborHrs = existing?.defaultLaborHrs ?: res.defaultLaborHrs ?: 0.0,
                lastUpdated = if (gotPrice) nowMs else existing?.lastUpdated ?: 0L,
                sourceNote = when {
                    !gotPrice -> existing?.sourceNote ?: "Google Search Grounded"
                    res.standardSpec.isNotBlank() -> "Search: ${res.standardSpec}"
                    else -> "Google Search Grounded"
                } + if (gotPrice && PriceBookIdNormalizer.isCustomId(id)) " • $NOT_FOUND" else ""
            )
        }
        return RefreshChanges(save.values.toList(), renumbered)
    }
}
