package com.example

import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import com.example.domain.PriceBookMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceBookRelevanceTest {

    private fun item(id: String, name: String, category: String, unit: String = "each") =
        PriceBookItemEntity(id, name, category, unit, 1.0, 0.1, 1000L, "Manual Entry")

    private val fence = listOf(
        item("202922", "5/8-in x 5-1/2-in x 6-ft Pressure Treated Pine Dog Ear Fence Picket", "Fencing"),
        item("202781", "3-3/4-in x 8-ft Pressure Treated Pine Round Wood Fence Universal Post", "Fencing"),
        item("6828261", "Slipfence 6-ft x 4-ft Flat-top Yard Wood Fence Gate", "Fencing"),
        item("674908", "National Hardware 4-in Black Gate Latch", "Hardware"),
        item("10437", "QUIKRETE 50-lb Fast Setting Concrete Mix", "Concrete", "bag")
    )
    private val book = StarterPriceBook.defaultItems(nowMs = 1_800_000_000_000) + fence

    @Test
    fun aFenceJobGetsFenceItemsEvenWhenTheyAreLastInTheBook() {
        val shown = PriceBookMatcher.relevantFor("Replace 40 ft of 6 ft cedar privacy fencing, 2 walk gates, set 10 new posts in concrete", book, limit = 10)
        val ids = shown.map { it.lowes_item_number }
        val stud = book.first { it.itemName.startsWith("2x4x8") }.lowes_item_number
        assertEquals(10, shown.size)
        assertTrue(ids.containsAll(listOf("202922", "202781", "6828261", "674908", "10437")))
        // the picket matches by name and by category, so it comes before the starter framing items
        assertTrue(ids.indexOf("202922") < ids.indexOf(stud).let { if (it == -1) Int.MAX_VALUE else it })
        // before this, the AI was shown the first items in the book and never saw the fence items
        assertTrue(book.take(8).none { it.category == "Fencing" })
    }

    @Test
    fun wordsAboutTheWorkDoNotPickItems() {
        // "install", "new" and "replace" are in many item names and notes but say nothing about the material
        val shown = PriceBookMatcher.relevantFor("install new drywall in the hallway", book, limit = 3)
        assertTrue(shown.all { it.category == "Drywall" })
    }

    @Test
    fun vagueNotesFallBackToTheBookOrder() {
        assertEquals(book.take(5), PriceBookMatcher.relevantFor("", book, limit = 5))
        assertEquals(book.take(5), PriceBookMatcher.relevantFor("see photos", book, limit = 5))
        assertEquals(book.size, PriceBookMatcher.relevantFor("fence", book, limit = 500).size)
        assertTrue(PriceBookMatcher.relevantFor("fence", emptyList(), limit = 5).isEmpty())
        assertTrue(PriceBookMatcher.relevantFor("fence", book, limit = 0).isEmpty())
    }
}
