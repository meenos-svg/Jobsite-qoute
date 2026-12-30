package com.example

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.data.GroundingSource
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupRequest
import com.example.data.parsePriceResults
import com.example.data.pricesTogetherPrompt
import com.example.domain.ItemList
import com.example.domain.ItemList.Entry
import com.example.domain.ScopePriceSource
import com.example.ui.AiFindItemSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A typed list goes out as one lookup, and what the Price Book already has isn't looked up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class ItemListTest {
    @get:Rule val rule = createComposeRule()
    private val now = 1_800_000_000_000L

    private fun book(number: String, name: String, unit: String = "each", cost: Double = 5.0, daysOld: Int = 1, hours: Double = 0.0) =
        PriceBookItemEntity(number, name, "Framing", unit, cost, hours, now - daysOld * 86_400_000L, "Manual Entry")

    @Test
    fun aCountIsReadOffTheLine() {
        assertEquals(
            listOf(
                Entry("2x4x8 studs", 20.0), Entry("1/2 in drywall", 6.0, "sheet"), Entry("drywall screws", 2.0, "box"), Entry("joist hangers", 12.0),
                Entry("hinges", 3.0), Entry("vinyl plank", 200.0, "sq ft"), Entry("3 in PVC elbow", 4.0), Entry("caulk", 1.0)
            ),
            ItemList.parse("20 2x4x8 studs\n- 6 sheets of 1/2 in drywall\n2) 2 boxes drywall screws\n12x joist hangers\n\nhinges x3\n200 sq ft vinyl plank; 4 3 in PVC elbow\ncaulk")
        )
    }

    @Test
    fun aSizeIsNotACount() {
        listOf("2 in PVC elbow", "5 gal bucket joint compound", "3 way switch", "2 1/2 in deck screws", "1/2 in drywall", "2x4x8 stud", "4 x 8 plywood", "20 amp breaker", "3-1/4 baseboard", "16d nails", "2 by 4 studs")
            .forEach { assertEquals(listOf(Entry(it, 1.0)), ItemList.parse(it)) }
    }

    @Test
    fun theSameItemTwiceIsOneItem() {
        assertEquals(listOf(Entry("2x4x8 studs", 15.0)), ItemList.parse("10 2x4x8 studs\n5 2X4x8 Studs"))
        assertEquals(emptyList<Entry>(), ItemList.parse("\n - \n"))
    }

    @Test
    fun onlyASureAndCurrentPriceBookItemSkipsTheLookup() {
        val stud = book("111", "2x4x8 SPF Framing Stud")
        val half = book("222", "1/2 in 4x8 Drywall", "sheet")
        fun hit(name: String, books: List<PriceBookItemEntity>, unit: String = "") = ItemList.inBook(Entry(name, 1.0, unit), books, now)?.lowes_item_number
        assertEquals("111", hit("2x4x8 studs", listOf(stud, half)))
        assertEquals("222", hit("1/2 drywall", listOf(stud, half)))
        assertNull("another size", hit("5/8 drywall", listOf(half)))
        assertNull("one word fits too much", hit("drywall", listOf(half)))
        assertNull("sold another way", hit("1/2 drywall", listOf(half), "bundle"))
        assertNull("old price", hit("2x4x8 studs", listOf(stud.copy(lastUpdated = now - 30 * 86_400_000L))))
        assertNull("two could fit", hit("2x4x8 studs", listOf(stud, book("333", "2x4x8 Pressure Treated Stud"))))
        assertEquals("the exact name wins", "444", hit("2x4x8 studs", listOf(stud, book("444", "2x4x8 Stud"))))
    }

    @Test
    fun whatComesBackLandsOnItsOwnItem() {
        var id = 0
        val books = listOf(book("111", "2x4x8 SPF Framing Stud", "board", 3.85, hours = 0.1))
        val staged = ItemList.staged(ItemList.parse("20 2x4x8 studs\n6 sheets 1/2 in drywall\n1 door stop"), books, now) { "d${id++}" }
        assertEquals(ScopePriceSource.PRICE_BOOK, staged[0].priceSource)
        assertEquals(2.0, staged[0].laborHours, 0.001)
        val asked = staged.filter(ItemList::needsLookup).mapIndexed { i, it -> PriceLookupRequest("CUSTOM-${i + 1}", it.itemName, it.category, it.unit) }
        assertEquals(listOf("1/2 in drywall" to "sheet", "door stop" to "each"), asked.map { it.itemName to it.unit })

        val answer = """{"items":[{"lowes_item_number":"CUSTOM-1","item_name":"1/2 in drywall","unit_cost":15.5,"standard_spec":"","unit":"sheet",
            "store_product_name":"Gold Bond 1/2-in x 4-ft x 8-ft Drywall","discovered_lowes_item_number":"11746","default_labor_hrs":0.5}]}"""
        val found = parsePriceResults(answer, asked, listOf("q"), listOf(GroundingSource("lowes.com", "https://x/1")), withChoices = true).single()
        val item = ItemList.apply(staged[1], found, books, now)
        assertNull("the number waits for a tap", item.lowesItemNumber)
        assertEquals(listOf("11746"), item.lowesChoices.map { it.itemNumber })
        assertEquals(15.5, item.unitMaterialCost, 0.001)
        assertEquals(3.0, item.laborHours, 0.001)
        assertEquals("Gold Bond 1/2-in x 4-ft x 8-ft Drywall", item.pricedAs)
    }

    @Test
    fun onlyAListAsksForOneSearchEach() {
        val asked = listOf(PriceLookupRequest("CUSTOM-1", "door stop", "General", "each"))
        assertTrue("Use one search for each material" in pricesTogetherPrompt(asked, "", oneSearchEach = true))
        assertFalse("Use one search for each material" in pricesTogetherPrompt(asked, ""))
    }

    @Test
    fun aListGoesOutOnceAndOneItemGoesTheOldWay() {
        val lists = mutableListOf<List<Entry>>()
        val singles = mutableListOf<String>()
        rule.setContent {
            AiFindItemSection("", { q, _ -> singles += q; throw IllegalStateException("none") }, { _, _, _, _ -> }, { l, _ -> lists += l; throw IllegalStateException("No signal") },
                listOf(book("111", "2x4x8 Stud").copy(lastUpdated = System.currentTimeMillis())))
        }
        rule.onNodeWithTag("ai_find_query_input").performTextInput("20 2x4x8 studs\n6 sheets 1/2 in drywall\ncaulk")
        rule.onNodeWithTag("ai_find_list_summary").assertTextContains("3 items: 1 from your Price Book for free, 2 looked up together.")
        rule.onNodeWithText("Price all 3 items").performClick()
        rule.waitForIdle()
        assertEquals(listOf(3), lists.map { it.size })
        rule.onNodeWithText("No signal").assertExists()
        // the list is still there to try again
        rule.onNodeWithTag("ai_find_query_input").assertTextContains("20 2x4x8 studs\n6 sheets 1/2 in drywall\ncaulk")

        rule.onNodeWithTag("ai_find_query_input").performTextReplacement("caulk")
        rule.onNodeWithTag("ai_find_search_button").performClick()
        rule.waitForIdle()
        assertEquals(listOf("caulk"), singles)

        rule.onNodeWithTag("ai_find_query_input").performTextReplacement((1..46).joinToString("\n") { "part no$it" })
        rule.onNodeWithTag("ai_find_search_button").assertIsNotEnabled()
        assertEquals(1, lists.size)
    }
}
