package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GroundingSource
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupRequest
import com.example.data.PriceLookupResult
import com.example.data.SettingsStore
import com.example.data.parsePriceResults
import com.example.domain.PriceBookMatcher
import com.example.domain.ScopePriceSource
import com.example.domain.StagedScopeReviewItem
import com.example.domain.StoreNumbers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Store items get their Lowe's Item #, keep it once found, and never get a made-up one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreNumbersTest {
    private val now = 1_800_000_000_000L
    private val lowes = listOf(GroundingSource("lowes.com", "https://x/1"))
    private val depot = listOf(GroundingSource("homedepot.com", "https://x/2"))
    private val guess = "AI Estimate • AI price estimate"

    private fun staged(name: String, cost: Double = 5.0, source: ScopePriceSource = ScopePriceSource.AI_ESTIMATE, sku: String? = null, number: String? = null, labor: Boolean = false) =
        StagedScopeReviewItem(draftId = name, category = "Framing", itemName = name, qty = 2.0, unit = "each", wastePct = 0.0, unitMaterialCost = cost,
            laborHours = 1.0, matchedSkuCode = sku, priceSource = source, isLaborOnly = labor, lowesItemNumber = number)

    private fun book(id: String, name: String, note: String, cost: Double = 5.0, age: Long = 0) =
        PriceBookItemEntity(id, name, "Framing", "each", cost, 0.5, now - age * 86_400_000L, note)

    private fun result(id: String, cost: Double, number: String) = PriceLookupResult(id, "x", cost, "spec", "each", null, number)

    @Test
    fun onlyStoreItemsWithoutANumberAreLookedUp() {
        val priceBook = listOf(
            book("12345", "Stud", "Search: x"), book("CUSTOM-0001", "Joist tape", guess), book("CUSTOM-0002", "House blend trim", "Manual Entry"),
            book("CUSTOM-0003", "Odd bracket", "Search: x • ${StoreNumbers.NOT_FOUND}"), book("CUSTOM-0004", "Odd clip", "Search: x • ${StoreNumbers.NOT_FOUND}", age = 20)
        )
        fun wants(s: StagedScopeReviewItem) = StoreNumbers.wantsLookup(s, priceBook, now)
        fun inBook(id: String) = wants(staged("n", source = ScopePriceSource.PRICE_BOOK, sku = id))
        assertTrue(wants(staged("Durabond 90")))
        assertFalse(wants(staged("Install door", labor = true)))
        assertFalse(wants(staged("Demo old tub", cost = 0.0, source = ScopePriceSource.NONE)))
        assertFalse(wants(staged("Custom front door 32 x 78")))
        assertFalse(inBook("12345"))
        assertTrue("an AI guess from an earlier quote gets another look", inBook("CUSTOM-0001"))
        assertFalse("his own item", inBook("CUSTOM-0002"))
        assertFalse("just searched for", inBook("CUSTOM-0003"))
        assertTrue(inBook("CUSTOM-0004"))
    }

    @Test
    fun aNumberCountsOnlyWhenLoweSWasReallySearched() {
        assertEquals("0012345", StoreNumbers.trusted("#0012345", emptyList(), lowes))
        assertEquals("12345", StoreNumbers.trusted("12345", listOf("site:lowes.com stud"), emptyList()))
        assertEquals("", StoreNumbers.trusted("12345", emptyList(), emptyList()))
        assertEquals("", StoreNumbers.trusted("12345", listOf("stud"), depot))
        assertEquals("", StoreNumbers.trusted("012345678905", emptyList(), lowes))
        assertEquals("", StoreNumbers.trusted("N/A", emptyList(), lowes))
    }

    @Test
    fun theStoresOwnTitleStillLandsOnItsItemAndANumberWithoutAPriceIsKept() {
        fun ask(id: String, name: String) = PriceLookupRequest(id, name, "Framing", "each")
        val asked = listOf(ask("CUSTOM-1", "2x4x8 stud"), ask("CUSTOM-2", "2x6x8 stud"), ask("CUSTOM-3", "Durabond 90 setting compound"))
        fun item(id: String, name: String, cost: Double, no: String) =
            """{"lowes_item_number":"$id","item_name":"$name","unit_cost":$cost,"standard_spec":"","unit":"each","discovered_lowes_item_number":"$no"}"""
        val answer = """{"items":[${item("CUSTOM-1", "2x4x8 Whitewood Stud", 3.9, "111111")},${item("CUSTOM-2", "2x4x8 Whitewood Stud", 3.9, "111111")},${item("CUSTOM-3", "Durabond 90 setting compound", 0.0, "222222")}]}"""
        assertEquals(
            listOf(Triple("CUSTOM-1", 3.9, "111111"), Triple("CUSTOM-3", 0.0, "222222")),
            parsePriceResults(answer, asked, sources = lowes).map { Triple(it.lowesItemNumber, it.unitCost, it.discoveredLowesItemNumber) }
        )
        assertEquals("no search, no number", listOf(""), parsePriceResults(answer, asked).map { it.discoveredLowesItemNumber })
    }

    @Test
    fun anOddPriceIsFlaggedAndTheNumberStays() {
        val far = StoreNumbers.apply(staged("Screws", cost = 5.0), result("CUSTOM-1", 40.0, "777"))
        assertEquals("777", far.lowesItemNumber)
        assertEquals(40.0, far.unitMaterialCost, 0.0)
        assertTrue(far.needsVerification && "pack size" in far.verificationNote)
        val noPrice = StoreNumbers.apply(staged("Screws", cost = 5.0), result("CUSTOM-1", 0.0, "777"))
        assertEquals("777" to 5.0, noPrice.lowesItemNumber to noPrice.unitMaterialCost)
        assertTrue(noPrice.needsVerification)
        assertFalse(StoreNumbers.apply(staged("Screws", cost = 5.0), result("CUSTOM-1", 6.0, "777")).needsVerification)
        assertNull(StoreNumbers.apply(staged("Screws"), result("CUSTOM-1", 6.0, "")).lowesItemNumber)
    }

    @Test
    fun aNumberFoundLaterReplacesTheCustomCodeInTheBook() {
        val priceBook = listOf(book("CUSTOM-0001", "Joist tape", guess), book("CUSTOM-0002", "House trim", "Manual Entry"), book("999", "Stud", "x"))
        val changes = StoreNumbers.bookChanges(
            listOf(
                staged("joist tape", 9.0, ScopePriceSource.LOCAL_WEB, number = "555"), staged("House trim", 9.0, ScopePriceSource.LOCAL_WEB, number = "666"),
                staged("Whitewood stud", 9.0, ScopePriceSource.LOCAL_WEB, number = "999"), staged("Odd clip", 9.0, ScopePriceSource.LOCAL_WEB)
            ), priceBook, now
        )
        assertEquals(mapOf("CUSTOM-0001" to "555"), changes.renumbered)
        assertEquals("555", changes.links["joist tape"])
        assertEquals("his own item stays his", "CUSTOM-0002", changes.links["House trim"])
        assertEquals("999", changes.links["Whitewood stud"])
        assertTrue(StoreNumbers.NOT_FOUND in changes.save.single { it.itemName == "Odd clip" }.sourceNote)
        assertEquals("Joist tape", changes.save.single { it.lowes_item_number == "555" }.itemName)
    }

    @Test
    fun aRefreshKeepsTheNumberItFinds() {
        val priceBook = listOf(book("CUSTOM-0001", "Joist tape", guess, age = 20), book("CUSTOM-0002", "Custom door", "Manual Entry", 900.0, 20), book("CUSTOM-0003", "Shim", guess, age = 20))
        val changes = StoreNumbers.refreshed(
            listOf(result("CUSTOM-0001", 9.0, "555"), result("CUSTOM-0002", 200.0, "666"), result("CUSTOM-0003", 0.0, "777")), emptyMap(), priceBook, now
        )
        assertEquals(mapOf("CUSTOM-0001" to "555", "CUSTOM-0003" to "777"), changes.renumbered)
        assertEquals(listOf("555" to 9.0, "CUSTOM-0002" to 200.0, "777" to 5.0), changes.save.map { it.lowes_item_number to it.unitCost })
        assertTrue("no new price, so still old", changes.save.last().isStale(now))
        assertEquals("555", PriceBookMatcher.findBestMatch("Joist tape", "", priceBook = priceBook + changes.save)?.lowes_item_number)
    }

    @Test
    fun draftsMoveToTheNewNumberAndSentQuotesStay() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        val repo = JobSiteRepository(context, db, SettingsStore(context))
        fun line(id: Long, est: Long) = EstimateLineItemEntity(id = id, estimateId = est, category = "Framing", itemName = "Joist tape", qty = 1.0, unit = "each",
            wastePct = 0.0, unitMaterialCost = 5.0, laborHours = 0.0, matchedSkuCode = "CUSTOM-0001")
        db.estimateDao().insertEstimate(EstimateEntity(id = 1, projectTitle = "A"))
        db.estimateDao().insertEstimate(EstimateEntity(id = 2, projectTitle = "B", status = EstimateStatus.PROPOSAL_SENT.wireValue))
        db.estimateDao().insertLineItems(listOf(line(1, 1), line(2, 2)))
        repo.upsertPriceBookItems(listOf(book("CUSTOM-0001", "Joist tape", guess), book("555", "Joist tape", "Search: x", 9.0)))
        assertEquals(1, StoreNumbers.missing(repo.getLineItemsSnapshot(1), repo.getPriceBookSnapshot(), now).size)
        repo.renumberPriceBookItems(mapOf("CUSTOM-0001" to "555"))
        assertEquals("555", repo.getLineItemsSnapshot(1).single().clientItemNumber)
        assertEquals("CUSTOM-0001", repo.getLineItemsSnapshot(2).single().matchedSkuCode)
        assertEquals(listOf("555"), repo.getPriceBookSnapshot().map { it.lowes_item_number })
        db.close()
    }
}
