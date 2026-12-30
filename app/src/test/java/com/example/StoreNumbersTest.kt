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
        fun wants(s: StagedScopeReviewItem) = StoreNumbers.wantsLookup(s, priceBook)
        fun inBook(id: String) = wants(staged("n", source = ScopePriceSource.PRICE_BOOK, sku = id))
        assertTrue(wants(staged("Durabond 90")))
        assertFalse(wants(staged("Install door", labor = true)))
        assertFalse(wants(staged("Demo old tub", cost = 0.0, source = ScopePriceSource.NONE)))
        assertFalse(wants(staged("Custom front door 32 x 78")))
        assertFalse(inBook("12345"))
        assertTrue("an AI guess from an earlier quote gets another look", inBook("CUSTOM-0001"))
        assertFalse("his own item", inBook("CUSTOM-0002"))
        assertTrue("another try, in the same call", inBook("CUSTOM-0003"))
        assertTrue(inBook("CUSTOM-0004"))
    }

    @Test
    fun aNumberCountsOnlyWhenLoweSWasReallySearched() {
        assertEquals("0012345", StoreNumbers.trusted("#0012345", emptyList(), lowes))
        assertEquals("a real 4 digit one", "6005", StoreNumbers.trusted("6005", emptyList(), lowes))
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
    fun anOddPriceIsFlaggedAndTheNumberIsOnlyOffered() {
        val far = StoreNumbers.apply(staged("Screws", cost = 5.0), result("CUSTOM-1", 40.0, "777"))
        assertEquals(null to listOf("777"), far.lowesItemNumber to far.lowesChoices.map { it.itemNumber })
        assertEquals(40.0, far.unitMaterialCost, 0.0)
        assertTrue(far.needsVerification && "pack size" in far.verificationNote)
        val noPrice = StoreNumbers.apply(staged("Screws", cost = 5.0), result("CUSTOM-1", 0.0, "777"))
        assertEquals(null to 5.0, noPrice.lowesItemNumber to noPrice.unitMaterialCost)
        assertEquals(listOf("777"), noPrice.lowesChoices.map { it.itemNumber })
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
    fun aRefreshOnlyPutsOnANumberAPersonPicked() {
        val priceBook = listOf(book("CUSTOM-0001", "Joist tape", guess, age = 20), book("CUSTOM-0002", "Custom door", "Manual Entry", 900.0, 20), book("CUSTOM-0003", "Shim", guess, age = 20))
        val results = listOf(result("CUSTOM-0001", 9.0, "555"), result("CUSTOM-0002", 200.0, "666"), result("CUSTOM-0003", 0.0, "777"))
        val searched = StoreNumbers.refreshed(results, emptyMap(), priceBook, now)
        assertTrue(searched.renumbered.isEmpty() && searched.save.all { it.isCustomItemId })
        val changes = StoreNumbers.refreshed(results, emptyMap(), priceBook, now, picked = true)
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

    @Test
    fun whereItGoesOnOneJobIsNotPartOfTheProduct() {
        val stud = "2x4x8 SPF Framing Studs for Bathroom Partition Walls"
        assertEquals("2x4x8 SPF Framing Studs", StoreNumbers.productName(stud))
        assertEquals("1/2 in Drywall 4x8", StoreNumbers.productName("1/2 in Drywall 4x8 for the Living Room Ceiling"))
        listOf("Joist Hanger for 2x8 Floors", "Trim kit for shower valve", "Screws for drywall walls", "Wall plate").forEach { assertEquals(it, StoreNumbers.productName(it)) }
        // Saved from a bathroom job, reused on a plain wall: looked up, and the book ends up with the plain product
        val priceBook = listOf(book("CUSTOM-91BB", stud, guess, 3.85))
        assertTrue(StoreNumbers.wantsLookup(staged(stud, source = ScopePriceSource.PRICE_BOOK, sku = "CUSTOM-91BB"), priceBook))
        val changes = StoreNumbers.bookChanges(listOf(staged("2x4x8 SPF Framing Studs", 3.98, ScopePriceSource.LOCAL_WEB, number = "6005")), priceBook, now)
        assertEquals(mapOf("CUSTOM-91BB" to "6005"), changes.renumbered)
        assertEquals("2x4x8 SPF Framing Studs", changes.save.single().itemName)
    }

    @Test
    fun aStoresLumberTitleIsTheSameBoard() {
        val priceBook = listOf(book("1", "2x4x10 SPF Stud", "x"), book("2", "2x4x8 SPF Stud", "x"), book("3", "2x6x8 SPF Stud", "x"))
        assertEquals("2", PriceBookMatcher.findBestMatch("2-in x 4-in x 96-in Kiln-dried #2 Stud", "Framing", priceBook = priceBook)?.lowes_item_number)
        assertEquals("1", PriceBookMatcher.findBestMatch("2-in x 4-in x 10-ft SPF Stud", "Framing", priceBook = priceBook)?.lowes_item_number)
        assertNull("a precut stud is a different board", PriceBookMatcher.findBestMatch("2-in x 4-in x 92-5/8-in Stud", "", priceBook = priceBook.drop(1).take(1)))
        assertEquals("2", PriceBookMatcher.findBestMatch("2×4×8 SPF stud", "", priceBook = priceBook)?.lowes_item_number)
    }

    @Test
    fun theQuoteCardSaysWhenANumberIsMissing() {
        fun label(name: String, sku: String?, cost: Double = 5.0) = StoreNumbers.noNumberLabel(EstimateLineItemEntity(estimateId = 1, category = "Framing",
            itemName = name, qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = cost, laborHours = 1.0, matchedSkuCode = sku))
        assertEquals("No Lowe's #", label("Stud", "CUSTOM-91BB"))
        assertEquals("No Lowe's #", label("Stud", null))
        assertEquals("Custom item", label("Custom door 32 x 78", "CUSTOM-0001"))
        assertNull(label("Stud", "6005"))
        assertNull(label("Demo old wall", null, cost = 0.0))
    }

    @Test
    fun typingTheNumberTeachesThePriceBook() {
        val priceBook = listOf(book("CUSTOM-91BB", "2x4x8 SPF Studs for Bathroom Walls", guess, 3.85, 20), book("CUSTOM-0002", "House trim", "Manual Entry"))
        val line = EstimateLineItemEntity(estimateId = 1, category = "Framing", itemName = priceBook[0].itemName, qty = 1.0, unit = "each",
            wastePct = 0.0, unitMaterialCost = 3.85, laborHours = 1.0, matchedSkuCode = "CUSTOM-91BB")
        val learned = StoreNumbers.learnTyped(line, line.copy(matchedSkuCode = "6005", unitMaterialCost = 4.25), priceBook, now)!!
        assertEquals(mapOf("CUSTOM-91BB" to "6005"), learned.renumbered)
        with(learned.save.single()) {
            assertEquals(listOf("6005", "2x4x8 SPF Studs", 4.25), listOf(lowes_item_number, itemName, unitCost))
            assertFalse(isStale(now))
        }
        assertTrue("old price stays old", StoreNumbers.learnTyped(line, line.copy(matchedSkuCode = "6005"), priceBook, now)!!.save.single().isStale(now))
        assertNull("now a different item", StoreNumbers.learnTyped(line, line.copy(itemName = "2x6x8 stud", matchedSkuCode = "7777"), priceBook, now))
        assertNull(StoreNumbers.learnTyped(line, line.copy(qty = 2.0), priceBook, now))
    }

    private fun shippedStud() = PriceBookItemEntity("00006014", "2x4x8 Kiln-Dried SPF Framing Stud", "Framing", "board", 3.85, 0.15, now, "Starter Catalog")

    @Test
    fun starterItemsLoseOnlyTheNumbersNobodyChecked() {
        val stud = shippedStud()
        val osb = stud.copy(lowes_item_number = "00012212", itemName = "7/16 in. x 4x8 OSB Structural Sheathing", unit = "sheet", unitCost = 16.40, sourceNote = "Starter Catalog • ${com.example.domain.LaborDefaults.ESTIMATE_TAG}")
        val kept = listOf(
            stud.copy(lowes_item_number = "00006070", itemName = "2x6x12 #2 Prime Framing Lumber", unitCost = 9.40, sourceNote = "Manual Entry"),
            stud.copy(lowes_item_number = "00142573", itemName = "2x8x12 Pressure-Treated Joist", unitCost = 18.10, sourceNote = "Search: 2x8x12"),
            stud.copy(lowes_item_number = "00142581", itemName = "2x10x12 Pressure-Treated Rim/Ledger", unitCost = 25.0),
            stud.copy(lowes_item_number = "524395", itemName = "Paslode Framing Nails", unitCost = 60.0)
        )
        val changes = StoreNumbers.clearStarterNumbers(kept + stud + osb)
        assertEquals(setOf("00006014", "00012212"), changes.renumbered.keys)
        with(changes.save.first()) {
            assertTrue(isCustomItemId)
            assertEquals(listOf("2x4x8 Kiln-Dried SPF Framing Stud", 3.85, 0.15), listOf(itemName, unitCost, defaultLaborHrs))
            assertTrue("the price is flagged even though its date is new", isStale(now))
            assertTrue("a quote that uses it looks up its number", StoreNumbers.needsNumber(this, now))
        }
        assertTrue("nothing left to do the second time", StoreNumbers.clearStarterNumbers(kept + changes.save).renumbered.isEmpty())
        // The old row came back from another phone after the real number was found: no second stud
        val found = changes.save.first().copy(lowes_item_number = "6005", unitCost = 4.25, sourceNote = "Search: stud")
        val again = StoreNumbers.clearStarterNumbers(listOf(found, stud))
        assertEquals(mapOf("00006014" to "6005"), again.renumbered)
        assertTrue(again.save.isEmpty())
    }

    @Test
    fun aNewPriceBookHasNoUncheckedNumbers() {
        val starter = com.example.data.StarterPriceBook.defaultItems(now)
        assertTrue(starter.all { it.isCustomItemId && it.isStale(now) && it.unitCost > 0.0 })
        assertEquals(starter.size, starter.map { it.lowes_item_number }.toSet().size)
        val seeded = com.example.data.StarterEstimateTemplates.defaultSeeds().flatMap { it.items }
        assertTrue(seeded.all { it.matchedSkuCode == null })
        // A template saved by an older version still carries the old number: the stud is found by name, and the number is dropped
        val old = seeded.first().copy(itemName = "2x4x8 Kiln-Dried SPF Framing Stud", matchedSkuCode = "00006014")
        fun sku(priceBook: List<PriceBookItemEntity>) = com.example.domain.EstimateTemplateApplier.buildLineItemsFromTemplate(1, listOf(old), priceBook).single().matchedSkuCode
        assertEquals(starter.first().lowes_item_number, sku(starter))
        assertNull(sku(emptyList()))
    }

    @Test
    fun clearingMovesDraftsAndLeavesSentQuotesAlone() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        val repo = JobSiteRepository(context, db, SettingsStore(context))
        db.estimateDao().insertEstimate(EstimateEntity(id = 1, projectTitle = "A"))
        db.estimateDao().insertEstimate(EstimateEntity(id = 2, projectTitle = "B", status = EstimateStatus.PROPOSAL_SENT.wireValue))
        db.estimateDao().insertLineItems(listOf(1L, 2L).map { EstimateLineItemEntity(id = it, estimateId = it, category = "Framing", itemName = "2x4x8 stud", qty = 10.0,
            unit = "board", wastePct = 0.0, unitMaterialCost = 3.85, laborHours = 1.0, matchedSkuCode = "00006014") })
        repo.upsertPriceBookItem(shippedStud())
        assertEquals(setOf("00006014"), repo.clearStarterNumbers())
        val draft = repo.getLineItemsSnapshot(1)
        assertNull("no unchecked number on the client's copy", draft.single().clientItemNumber)
        assertEquals(3.85, draft.single().unitMaterialCost, 0.0)
        assertEquals("came with the app, never checked", com.example.domain.OldPrices.find(draft, repo.getPriceBookSnapshot(), now).single().why)
        assertEquals("00006014", repo.getLineItemsSnapshot(2).single().matchedSkuCode)
        assertEquals(1, repo.getPriceBookSnapshot().size)
        db.close()
    }
}
