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
}
