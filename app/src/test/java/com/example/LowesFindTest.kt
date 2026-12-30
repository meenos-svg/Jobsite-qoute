package com.example

import com.example.data.GeminiByokRestClient
import com.example.data.GroundingSource
import com.example.domain.LowesFind
import com.example.domain.PageRead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Find at Lowe's" takes a number only with proof it came from Lowe's, and a miss says what happened. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LowesFindTest {
    private val page = "https://www.lowes.com/pd/2-in-x-4-in-x-96-in-Stud/1000074211"
    private val opened = listOf(PageRead(page, true, "success"))
    private val lowes = listOf(GroundingSource("lowes.com", "https://x/1"))

    private fun product(number: String, url: String = page, price: Double = 0.0) = """{"title":"2-in x 4-in x 96-in Stud","item_number":"$number","price":$price,"url":"$url"}"""
    private fun find(vararg products: String, queries: List<String> = emptyList(), sources: List<GroundingSource> = emptyList(), pages: List<PageRead> = emptyList()) =
        LowesFind.parse("""{"products":[${products.joinToString(",")}],"note":"saw it"}""", queries, sources, pages)

    @Test
    fun aNumberFromAnOpenedLowesPageIsUsed() {
        assertEquals("6005", find(product("6005"), pages = opened).sure?.itemNumber)
        assertEquals("6005", find(product("6005"), sources = lowes).sure?.itemNumber)
        val two = find(product("6005"), product("0006005", price = 4.25), pages = opened)
        assertEquals("two pages, one item", "6005", two.sure?.itemNumber)
        assertNull("two different items: he picks", find(product("6005"), product("7001"), pages = opened).sure)
    }

    @Test
    fun aNumberWithNoProofIsShownButNeverUsedByItself() {
        val unproven = find(product("6005"))
        assertNull(unproven.sure)
        assertEquals(listOf("6005" to false), unproven.candidates.map { it.itemNumber to it.confirmed })
        assertTrue("nothing shows it came from Lowe's" in unproven.why())
        assertNull("its page didn't open", find(product("6005"), sources = lowes, pages = listOf(PageRead(page, false, "error"))).sure)
        assertNull("a page on another site proves nothing", find(product("6005"), pages = listOf(PageRead("https://notlowes.com/pd/1", true, "success"))).sure)
    }

    @Test
    fun wrongNumbersAreThrownOutAndSaidSo() {
        val f = find(product("1000074211"), product("N/A"), product(""), product("6005", url = "https://www.homedepot.com/p/1"), pages = opened)
        assertTrue(f.candidates.isEmpty())
        assertEquals(4, f.rejected.size)
        assertTrue(f.details().any { "web address" in it })
    }

    @Test
    fun aMissSaysWhichKindItWas() {
        assertTrue("no sign the search ran" in find().why())
        assertTrue("nothing from Lowe's" in find(queries = listOf("stud")).why())
        assertTrue("no Item #" in find(sources = lowes).why())
        assertTrue("wouldn't let it open" in find(sources = lowes, pages = listOf(PageRead(page, false, "error"))).why())
        assertTrue("didn't get an Item #" in find(pages = opened).why())
        assertTrue("HTTP 429" in LowesFind(error = "HTTP 429: quota").why())
        assertTrue("garbled" in LowesFind.parse("Here's what I", emptyList(), emptyList(), emptyList()).why())
    }

    @Test
    fun theCallAsksToOpenPagesAndReadsWhichOnesOpened() {
        val schema = GeminiByokRestClient.lowesFindSchemaJson()
        fun tools(open: Boolean) = GeminiByokRestClient.buildRequestJson(emptyList(), schema, 100, useGoogleSearch = true, thinkingLevel = "LOW", openPages = open).getJSONArray("tools")
        assertEquals(1, tools(false).length())
        assertTrue(tools(true).getJSONObject(1).has("url_context"))
        val body = """{"candidates":[{"content":{"parts":[{"text":"{}"}]},"urlContextMetadata":{"urlMetadata":[
            {"retrievedUrl":"$page","urlRetrievalStatus":"URL_RETRIEVAL_STATUS_SUCCESS"},{"retrievedUrl":"$page","urlRetrievalStatus":"URL_RETRIEVAL_STATUS_ERROR"}]}}]}"""
        val pages = GeminiByokRestClient.parseSuccessResponse(200, body).pages
        assertEquals(listOf(PageRead(page, true, "success"), PageRead(page, false, "error")), pages)
        assertFalse(pages[1].opened)
    }

    @Test
    fun aCurrentPriceBookPriceBeatsTheSearchs() {
        val now = 1_800_000_000_000L
        fun row(age: Long) = listOf(com.example.data.PriceBookItemEntity("6005", "Stud", "Framing", "each", 4.25, 0.0, now - age * 86_400_000L, "Read off Lowe's by Verax"))
        assertEquals(4.25, com.example.domain.StoreNumbers.currentPrice("0006005", "board", row(1), now)!!, 0.0)
        assertNull("an old one doesn't", com.example.domain.StoreNumbers.currentPrice("6005", "board", row(20), now))
        assertNull(com.example.domain.StoreNumbers.currentPrice("7001", "board", row(1), now))
        // The search found the number for his own-code stud: it joins the row read off the page and keeps that price
        val own = com.example.data.PriceBookItemEntity("CUSTOM-91BB", "2x4x8 Studs", "Framing", "board", 3.85, 0.1, now, "AI Estimate")
        val changes = com.example.domain.StoreNumbers.refreshed(listOf(com.example.data.PriceLookupResult("CUSTOM-91BB", "2x4x8 Studs", 0.0, "", "board", null, "6005")), emptyMap(), row(1) + own, now, picked = true)
        assertEquals(mapOf("CUSTOM-91BB" to "6005"), changes.renumbered)
        assertEquals(listOf(4.25 to "Read off Lowe's by Verax"), changes.save.map { it.unitCost to it.sourceNote })
    }

    @Test
    fun googlesOwnLinksAreFollowedToSeeWhosePageItWas() = kotlinx.coroutines.runBlocking {
        val google = "https://vertexaisearch.cloud.google.com/grounding-api-redirect/"
        val pages = listOf(PageRead(google + "A", true, "success"), PageRead(google + "B", true, "success"), PageRead(google + "C", true, "success"))
        // The first product has its real address, the second only Google's link
        val json = """{"products":[${product("6005")},${product("7001", google + "B")}],"note":""}"""
        assertFalse("as it was: nothing ties it to Lowe's", LowesFind.parse(json, emptyList(), emptyList(), pages).candidates.any { it.confirmed })

        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val links = com.example.data.GoogleLinks.follow(LowesFind.googleLinks(json, pages) + page) { link ->
            asked += link
            when (link.last()) {
                'A' -> page
                'B' -> "https://www.lowes.com/pd/Other-Stud/5015832099"
                else -> error("no signal")
            }
        }
        assertEquals("only Google is asked", setOf(google + "A", google + "B", google + "C"), asked.toSet())
        val found = LowesFind.parse(json, emptyList(), emptyList(), pages, links)
        assertEquals(listOf("6005" to true, "7001" to true), found.candidates.map { it.itemNumber to it.confirmed })
        assertTrue("More than one" in found.why())
        assertTrue(found.details().any { "lowes.com/pd/" in it })

        val elsewhere = LowesFind.parse(json, emptyList(), emptyList(), pages, mapOf(google + "A" to "https://www.homedepot.com/p/1000074211"))
        assertFalse("another store's page proves nothing", elsewhere.candidates.any { it.confirmed })
    }

    private val now = 1_800_000_000_000L
    private val bead = com.example.data.EstimateLineItemEntity(
        id = 7, estimateId = 1, category = "Drywall", itemName = "8-ft Vinyl or Metal Drywall Corner Bead", qty = 4.0, unit = "each", wastePct = 0.0, unitMaterialCost = 2.78,
        laborHours = 0.75, needsVerification = true, verificationNote = "4 corner beads", matchedSkuCode = "CUSTOM-0001"
    )
    private val picked = com.example.domain.LowesCandidate("1-1/4-in x 8-ft Metal Corner Bead", "11822", 0.0, page, true)
    private fun row(id: String, cost: Double, note: String, at: Long = now) = com.example.data.PriceBookItemEntity(id, bead.itemName, "Drywall", "each", cost, 0.2, at, note)

    @Test
    fun useThisPutsTheStoresNameOnAndSaysWhenThePriceIsNotTheirs() {
        for (note in listOf("AI Estimate • local store price", "AI Estimate • AI price estimate")) {
            val put = com.example.domain.StoreNumbers.putOnLine(bead, picked, null, listOf(row("CUSTOM-0001", 2.78, note)), now)
            assertEquals("only the name and number change", bead.copy(itemName = picked.title, matchedSkuCode = "11822"), put.line)
            assertEquals(com.example.domain.StoreNumbers.PriceFrom.BEFORE, put.priceFrom)
            assertEquals(setOf(7L), com.example.domain.OldPrices.notFromLowes(listOf(put.line), put.save, now).keys)
            assertTrue("typing a price clears it", com.example.domain.OldPrices.notFromLowes(listOf(put.line.copy(unitMaterialCost = 3.5)), put.save, now).isEmpty())
        }
        // Not in the Price Book at all
        val loose = com.example.domain.StoreNumbers.putOnLine(bead.copy(matchedSkuCode = null), picked, null, emptyList(), now)
        assertEquals(setOf(7L), com.example.domain.OldPrices.notFromLowes(listOf(loose.line), loose.save, now).keys)
    }

    @Test
    fun aTypedPriceBeatsEveryOther() {
        for (book in listOf(emptyList(), listOf(row("CUSTOM-0001", 2.78, "AI Estimate")), listOf(row("CUSTOM-0001", 2.78, "AI Estimate"), row("0011822", 3.10, "Manual Entry")))) {
            val put = com.example.domain.StoreNumbers.putOnLine(bead, picked.copy(price = 9.0), 3.48, book, now)
            assertEquals(3.48, put.line.unitMaterialCost, 0.0)
            assertEquals(listOf(3.48 to "Manual Entry"), put.save.map { it.unitCost to it.sourceNote })
            assertEquals(put.save.single().lowes_item_number, put.line.matchedSkuCode)
            assertTrue(com.example.domain.OldPrices.notFromLowes(listOf(put.line), put.save, now).isEmpty())
        }
    }

    @Test
    fun theSearchsPriceGoesOnTheLine() {
        val put = com.example.domain.StoreNumbers.putOnLine(bead, picked.copy(price = 3.98), null, listOf(row("CUSTOM-0001", 2.78, "AI Estimate • AI price estimate")), now)
        assertEquals(3.98 to "11822", put.line.unitMaterialCost to put.line.matchedSkuCode)
        assertEquals(mapOf("CUSTOM-0001" to "11822"), put.renumbered)
        val known = com.example.domain.StoreNumbers.putOnLine(bead, picked, null, listOf(row("11822", 3.10, "Manual Entry")), now)
        assertEquals(3.10 to com.example.domain.StoreNumbers.PriceFrom.PRICE_BOOK, known.line.unitMaterialCost to known.priceFrom)
    }
}
