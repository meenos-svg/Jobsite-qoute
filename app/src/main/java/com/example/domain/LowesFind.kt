package com.example.domain

import com.example.data.GroundingSource
import com.example.data.PriceBookIdNormalizer
import org.json.JSONArray
import org.json.JSONObject

/** A product the search came back with. Nothing here goes on a quote unless it's [confirmed] or somebody taps it. */
data class LowesCandidate(val title: String, val itemNumber: String, val price: Double, val url: String, val confirmed: Boolean)

/** A page the AI tried to open, and whether it got in. */
data class PageRead(val url: String, val opened: Boolean, val status: String)

/** Everything one "Find at Lowe's" search did, so a miss can say why. [error] is set when there was no usable answer. */
data class LowesFind(
    val candidates: List<LowesCandidate> = emptyList(),
    val rejected: List<String> = emptyList(),
    val queries: List<String> = emptyList(),
    val sources: List<GroundingSource> = emptyList(),
    val pages: List<PageRead> = emptyList(),
    val aiNote: String = "",
    val error: String? = null
) {
    /** The one number that looks right: a confirmed one, with no other confirmed number competing. */
    val sure: LowesCandidate?
        get() = candidates.filter { it.confirmed }.takeIf { c -> c.distinctBy { it.itemNumber.trimStart('0') }.size == 1 }
            ?.let { c -> c.firstOrNull { it.price > 0.0 } ?: c.first() }

    /** [sure], unless it's a door whose hand [itemName] doesn't settle. */
    fun sureFor(itemName: String): LowesCandidate? = sure?.takeIf { DoorHand.fits(itemName, it.title) && !ProductKind.notTheSame(itemName, it.title) }

    /** Why there's no number to use, in plain words. */
    fun why(): String {
        val lowesPages = pages.filter { isLowes(it.url) }
        return when {
            error != null -> "The search didn't work: $error"
            sure?.let { DoorHand.of(it.title) == null } == true -> "This looks like the one at Lowe's. Check the number in the Lowe's app before you use it."
            sure != null -> "Left and right hand are different items. Make sure this one matches the swing."
            candidates.any { it.confirmed } -> "More than one Lowe's item fits. Pick yours."
            candidates.isNotEmpty() -> "It came back with a number, but nothing shows it came from Lowe's. Check it before you use it."
            lowesPages.isNotEmpty() && lowesPages.none { it.opened } -> "It found Lowe's pages, but Lowe's wouldn't let it open them."
            lowesPages.any { it.opened } -> "It opened a Lowe's page, but didn't get an Item # from it."
            sources.any { LowesFirstLookup.storeFrom("${it.title} ${it.uri}") == RetailStore.LOWES } -> "It saw Lowe's in the search results, but no Item #."
            queries.isEmpty() && sources.isEmpty() && pages.isEmpty() -> "There's no sign the search ran at all."
            else -> "It searched, but nothing from Lowe's came back."
        }
    }

    /** What the search did, line by line, short enough to fit in one screenshot. */
    fun details(): List<String> = buildList {
        add(if (queries.isEmpty()) "Searches: none reported" else "Searches: ${queries.take(3).joinToString(" | ")}")
        add(if (sources.isEmpty()) "Sites seen: none reported" else "Sites seen: ${sources.map { it.title }.distinct().take(4).joinToString(", ")}")
        if (pages.isEmpty()) add("Pages opened: none")
        pages.take(4).forEach { add("Page ${if (it.opened) "opened" else "not opened (${it.status})"}: ${it.url.removePrefix("https://").removePrefix("www.").take(70)}") }
        rejected.take(3).forEach { add("Thrown out: $it") }
        if (aiNote.isNotBlank()) add("AI said: ${aiNote.take(200)}")
    }

    companion object {
        private fun isLowes(url: String): Boolean =
            Regex("""^https?://([a-z0-9-]+\.)*lowes\.com(/|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)

        /** Reads the answer. A number is confirmed when its own Lowe's page was really opened, or, if no pages were tried, when the search listed Lowe's. */
        fun parse(json: String, queries: List<String>, sources: List<GroundingSource>, pages: List<PageRead>, links: Map<String, String> = emptyMap()): LowesFind {
            if (links.isNotEmpty()) return parse(withRealLinks(json, links), queries, sources, pages.map { it.copy(url = links[it.url] ?: it.url) })
            val root = runCatching { JSONObject(json) }.getOrElse {
                return LowesFind(queries = queries, sources = sources, pages = pages, error = "the answer came back garbled (\"${json.trim().take(80)}\")")
            }
            val rejected = mutableListOf<String>()
            val opened = pages.filter { it.opened && isLowes(it.url) }.map { pageId(it.url) }.toSet()
            val candidates = products(root.optJSONArray("products"), rejected) { number, url ->
                if (pages.isEmpty()) StoreNumbers.trusted(number, queries, sources).isNotBlank() else url.isNotBlank() && pageId(url) in opened
            }
            return LowesFind(candidates, rejected, queries, sources, pages, root.optString("note").trim())
        }

        private const val GOOGLE_LINK = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/"

        /** Google hands back search results as links of its own that only forward to the store's page. */
        fun isGoogleLink(url: String): Boolean = url.startsWith(GOOGLE_LINK)

        /** The Google links in an answer, which have to be followed before anyone can tell whose pages they are. */
        fun googleLinks(json: String, pages: List<PageRead>): List<String> {
            val products = runCatching { JSONObject(json).optJSONArray("products") }.getOrNull()
            val listed = (0 until (products?.length() ?: 0)).mapNotNull { products?.optJSONObject(it)?.optString("url")?.trim() }
            return (pages.map { it.url } + listed).filter(::isGoogleLink).distinct()
        }

        private fun withRealLinks(json: String, links: Map<String, String>): String = runCatching {
            val root = JSONObject(json)
            val products = root.optJSONArray("products")
            for (i in 0 until (products?.length() ?: 0)) {
                val product = products?.optJSONObject(i) ?: continue
                links[product.optString("url").trim()]?.let { product.put("url", it) }
            }
            root.toString()
        }.getOrDefault(json)

        private fun pageId(url: String) = url.substringBefore('?').trimEnd('/').substringAfterLast('/')

        /** Numbers in an answer that look like an Item # but aren't: model numbers and the ones ending the web addresses. */
        fun notItemNumbers(array: JSONArray?): Set<String> = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
            .flatMap { listOf(pageId(it.optString("url")), it.optString("model_number")) }.map(PriceBookIdNormalizer::normalize).filter { it.isNotBlank() }.toSet()

        /** True when [number] is only the one ending the web address [url]. */
        fun isPageNumber(number: String, url: String): Boolean = url.isNotBlank() && PriceBookIdNormalizer.normalize(pageId(url)) == PriceBookIdNormalizer.normalize(number)

        /** The usable Lowe's products in an answer, one per Item #. What's left out goes in [rejected], with the reason. */
        fun products(array: JSONArray?, rejected: MutableList<String>, isConfirmed: (number: String, url: String) -> Boolean): List<LowesCandidate> {
            val candidates = mutableListOf<LowesCandidate>()
            for (i in 0 until (array?.length() ?: 0)) {
                val o = array?.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val raw = o.optString("item_number").trim()
                val number = PriceBookIdNormalizer.normalize(raw)
                val url = LowesFirstLookup.cleanProductUrl(o.optString("url"))
                when {
                    raw.isBlank() -> rejected += "\"$title\" had no Item #"
                    !LowesFirstLookup.isLowesItemNumber(number) -> rejected += "\"$raw\" isn't a Lowe's Item #"
                    url.isNotBlank() && !isLowes(url) -> rejected += "#$number is from another store"
                    // The long number at the end of a Lowe's address is easy to mistake for the Item #
                    pageId(url) == number -> rejected += "#$number is only the number in the web address"
                    PriceBookIdNormalizer.normalize(o.optString("model_number")) == number -> rejected += "#$number is the model number"
                    candidates.none { PriceBookIdNormalizer.sameNumber(it.itemNumber, number) } -> candidates += LowesCandidate(
                        title = title,
                        itemNumber = number,
                        price = o.optDouble("price", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                        url = url,
                        confirmed = isConfirmed(number, url)
                    )
                }
            }
            return candidates
        }

        fun prompt(itemName: String, unit: String, near: String): String = buildString {
            appendLine("Find this construction material on lowes.com and read its Item #: $itemName (sold by the $unit)")
            if (near.isNotBlank()) appendLine("The store is the Lowe's closest to $near.")
            appendLine("1. Use Google Search, for example: site:lowes.com $itemName. Lowe's titles lumber by the inch: a 2x4x8 is \"2-in x 4-in x 96-in\".")
            appendLine("2. Open the best one to three lowes.com product pages (addresses with /pd/) with the URL tool and read \"Item #\" near the title.")
            appendLine("The Item # is not the Model #, and not the number at the end of the web address. Several pages can share one Item #.")
            appendLine("List each product of the same size and kind in `products`. If you couldn't see its Item #, leave item_number empty. If no price is shown, use 0. Never guess either one.")
            if (DoorHand.isPrehung(itemName) && DoorHand.of(itemName) == null) appendLine("Left hand and right hand doors are different items: list both.")
            if (ProductKind.isWetDrywall(itemName)) appendLine(ProductKind.WET_DRYWALL_HINT)
            appendLine("In `note`, say in one short sentence what you saw, including whether the pages opened.")
        }
    }
}
