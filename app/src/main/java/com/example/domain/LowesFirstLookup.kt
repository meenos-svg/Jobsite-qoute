package com.example.domain

import com.example.data.GroundingSource
import java.net.URLEncoder
import java.util.Locale

/** Stores the AI item lookup knows about, in the order it checks them. */
enum class RetailStore(val label: String, private val keys: List<String>) {
    LOWES("Lowe's", listOf("lowes.com", "lowe's", "lowes")),
    HOME_DEPOT("Home Depot", listOf("homedepot.com", "home depot", "homedepot")),
    MENARDS("Menards", listOf("menards.com", "menards")),
    OTHER("Other store", emptyList());

    internal fun matches(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return keys.any { lower.contains(it) }
    }
}

/**
 * Pure helpers for the "AI Find" add-item flow, which always searches Lowe's before
 * any other store. Kept free of Android and network code so they can be unit tested.
 */
object LowesFirstLookup {

    private val lowesItemNumberRegex = Regex("^\\d{3,10}$")

    /** Cleans what the user typed into a search phrase. Returns "" when there's nothing to look up. */
    fun cleanQuery(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim().take(160)

    /** A real Lowe's Item # is all digits (leading zeros allowed). UPCs are 12+ digits, so they don't count. */
    fun isLowesItemNumber(raw: String?): Boolean {
        val clean = raw?.trim()?.removePrefix("#")?.trim().orEmpty()
        return lowesItemNumberRegex.matches(clean)
    }

    /** Works out which store a name, title or link points at. */
    fun storeFrom(text: String?): RetailStore {
        if (text.isNullOrBlank()) return RetailStore.OTHER
        return RetailStore.entries.firstOrNull { it != RetailStore.OTHER && it.matches(text) } ?: RetailStore.OTHER
    }

    /** True when the search results actually include a Lowe's page, not just the AI saying so. */
    fun hasLowesEvidence(sources: List<GroundingSource>, productUrl: String?): Boolean =
        storeFrom(productUrl) == RetailStore.LOWES ||
            sources.any { storeFrom(it.title) == RetailStore.LOWES || storeFrom(it.uri) == RetailStore.LOWES }

    /**
     * Decides whether the Lowe's pass found the item. The AI has to say it found it, give a
     * name and price, and either back it with a Lowe's page or a real Lowe's Item #.
     */
    fun acceptLowesHit(
        found: Boolean,
        itemName: String,
        unitCost: Double,
        lowesItemNumber: String?,
        productUrl: String?,
        sources: List<GroundingSource>
    ): Boolean {
        if (!found || itemName.isBlank()) return false
        if (unitCost.isNaN() || unitCost <= 0.0) return false
        return isLowesItemNumber(lowesItemNumber) || hasLowesEvidence(sources, productUrl)
    }

    /** Puts Lowe's links first, then Home Depot, Menards, and everything else, keeping order within each. */
    fun sortSourcesLowesFirst(sources: List<GroundingSource>): List<GroundingSource> =
        sources.distinctBy { it.uri }
            .withIndex()
            .sortedWith(compareBy({ storeFrom(it.value.title + " " + it.value.uri).ordinal }, { it.index }))
            .map { it.value }

    /** A Lowe's search page for the item, so the user can check the price themselves. */
    fun lowesSearchUrl(query: String): String =
        "https://www.lowes.com/search?searchTerm=" + URLEncoder.encode(cleanQuery(query), "UTF-8")

    /** Only keeps a product link that looks like a real web address. */
    fun cleanProductUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) trimmed else ""
    }
}
