package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.domain.LowesCandidate
import com.example.domain.LowesFind
import com.example.domain.NumberCheck
import com.example.domain.QuoteLookup
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A number out of a search has to be checked by a person. Nothing is ever cleared for him. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NumberCheckTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.unsentLines.clearAll()
        repo.numberChecks.clearAll()
        repo.googlePrices.clearAll()
        runBlocking { repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Bedroom")) }
    }

    @After
    fun tearDown() = db.close()

    private fun line(id: Long, name: String, sku: String?) = EstimateLineItemEntity(id, 1, "Insulation", name, 2.0, "roll", 0.0, 8.48, 0.5, matchedSkuCode = sku)
    private fun book(no: String, name: String, note: String) = PriceBookItemEntity(no, name, "Insulation", "roll", 8.48, 0.0, System.currentTimeMillis(), note)
    private fun marks() = repo.numberChecks.marks.value

    @Test
    fun numbersAlreadyOnAQuoteAreFlaggedByWhereTheyCameFrom() {
        val lines = listOf(line(1, "Sill gasket", "14681"), line(2, "Stud", "6005"), line(3, "Bead", "11822"), line(4, "Poly", "CUSTOM-00AA"), line(5, "Typed by hand", "999"), line(6, "Found", "0777"))
        val priceBook = listOf(book("14681", "Sill gasket", "Search: Sill gasket"), book("6005", "Stud", "Receipt: Lowe's"), book("11822", "Bead", "Manual Entry"), book("CUSTOM-00AA", "Poly", "AI Estimate"), book("777", "Found", "AI Find: Lowe's"))
        // "Manual Entry" can be a search's number whose price was typed, and nothing shows where 999 came from
        assertEquals(setOf(1L, 3L, 5L, 6L), NumberCheck.unchecked(lines, priceBook, marks()).keys)
        repo.numberChecks.confirm(listOf("14681", "777", "11822", "999"))
        assertTrue(NumberCheck.unchecked(lines, priceBook, marks()).isEmpty())
        repo.numberChecks.fromSearch("14681")
        assertTrue("a checked number stays checked", NumberCheck.unchecked(lines, priceBook, marks()).isEmpty())
    }

    @Test
    fun aNameForTwoProductsWaitsForAPick() {
        val name = "Heavy Duty Composite / Wood Door Shim Pack (12-pack)"
        val shims = book("90064", "Composite Door Shim Pack (12-pack)", "Receipt: Lowe's")
        assertNull(com.example.domain.PriceBookMatcher.findBestMatch(name, "Hardware", "90064", listOf(shims)))
        assertEquals(shims, com.example.domain.PriceBookMatcher.findBestMatch(shims.itemName, "Hardware", null, listOf(shims)))
        val found = PriceLookupResult("CUSTOM-1", name, 1.98, "Wood Shims", "each", null, "90064", emptyList())
        val staged = com.example.domain.StagedScopeReviewItem(draftId = "a", category = "Hardware", itemName = name, qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 0.0, confidence = ConfidenceLevel.MEDIUM)
        val put = com.example.domain.StoreNumbers.apply(staged, found)
        assertNull(put.lowesItemNumber)
        assertEquals(listOf("90064"), put.lowesChoices.map { it.itemNumber })
        assertFalse(com.example.domain.ProductKind.either("1/2-in x 4-ft Drywall w/ Tape"))
        val ask = QuoteLookup.ask(listOf(line(1, name, null)))
        val row = QuoteLookup.rows(ask, listOf(found.copy(lowesItemNumber = ask.requests.single().lowesItemNumber, choices = listOf(LowesCandidate("Wood Shims", "90064", 1.98, "", true)))), emptyList(), 1L).single()
        assertFalse(row.use)
    }

    @Test
    fun aLookedUpNumberNeedsACheckEvenWithATypedPrice() = runBlocking {
        repo.addLineItems(listOf(line(1, "Sill gasket", null)))
        val ask = QuoteLookup.ask(repo.getLineItemsSnapshot(1))
        val row = QuoteLookup.Row(ask.requests.single().lowesItemNumber, ask.lines.values.single(), listOf(LowesCandidate("Foam Sill Gasket", "14681", 8.0, "", true))).pick(0)
        repo.putLookupOnQuote(1, listOf(row.type("8.98")), 1L)
        assertEquals("14681", repo.getLineItemsSnapshot(1).single().matchedSkuCode)
        assertEquals(setOf(1L), NumberCheck.unchecked(repo.getLineItemsSnapshot(1), repo.getPriceBookSnapshot(), marks()).keys)
    }

    @Test
    fun aPriceSearchDoesNotUndoAPersonsNumber() = runBlocking {
        repo.upsertPriceBookItems(listOf(book("6005", "Stud", "Receipt: Lowe's"), book("14681", "Sill gasket", "Search: x")))
        repo.upsertLookedUp(listOf(book("6005", "Stud", "Search: Stud"), book("14681", "Sill gasket", "Search: y")))
        val left = repo.getPriceBookSnapshot().filter { NumberCheck.unchecked(it, marks()) }
        assertEquals(listOf("14681"), left.map { it.lowes_item_number })
    }

    @Test
    fun typingTheRightNumberMovesThePriceBookItemToIt() {
        val wrong = line(1, "Sill gasket", "14681")
        val priceBook = listOf(book("14681", "Sill gasket", "Search: x"))
        val fixed = NumberCheck.corrected(wrong, wrong.copy(matchedSkuCode = "22334"), priceBook, emptyMap())!!
        assertEquals(mapOf("14681" to "22334"), fixed.renumbered)
        assertEquals("22334", fixed.save.single().lowes_item_number)
        assertNull("a number a person put in isn't touched", NumberCheck.corrected(wrong, wrong.copy(matchedSkuCode = "22334"), priceBook, mapOf("14681" to true)))
    }

    @Test
    fun modelAndWebAddressNumbersAreNotItemNumbers() {
        val answer = JSONArray("""[{"title":"A","item_number":"14681","model_number":"14681","url":"https://www.lowes.com/pd/a/3010101"},
            {"title":"B","item_number":"3010102","model_number":"","url":"https://www.lowes.com/pd/b/3010102"},{"title":"C","item_number":"6005","model_number":"X1","url":"https://www.lowes.com/pd/c/3010103"}]""")
        assertEquals(listOf("6005"), LowesFind.products(answer, mutableListOf()) { _, _ -> true }.map { it.itemNumber })
        assertTrue("3010101" in LowesFind.notItemNumbers(answer) && "6005" !in LowesFind.notItemNumbers(answer))
        assertTrue(LowesFind.isPageNumber("3010102", "https://www.lowes.com/pd/b/3010102?x=1"))
    }

    @Test
    fun regularDrywallsNumberDoesNotGoOnMoistureResistant() = runBlocking {
        val wet = "1/2-in x 4-ft x 8-ft Moisture-Resistant Drywall Panel"
        val regular = book("210351", "1/2-in x 4-ft x 8-ft Regular Drywall Panel", "Receipt: Lowe's")
        assertNull(com.example.domain.PriceBookMatcher.findBestMatch(wet, "Insulation", null, listOf(regular)))
        assertNull(com.example.domain.PriceBookMatcher.findBestMatch(wet, "Insulation", "210351", listOf(regular)))
        assertEquals(regular, com.example.domain.PriceBookMatcher.findBestMatch("1/2-in x 4-ft x 8-ft Drywall Panel", "Insulation", null, listOf(regular)))

        // One that's already on a quote is flagged, and taking it off leaves the regular panel alone
        repo.upsertPriceBookItems(listOf(regular))
        repo.addLineItems(listOf(line(1, wet, "210351"), line(2, regular.itemName, "210351")))
        assertEquals(setOf(1L), NumberCheck.unchecked(repo.getLineItemsSnapshot(1), listOf(regular), marks()).keys)
        repo.takeNumberOff(repo.getLineItemsSnapshot(1).first { it.id == 1L })
        assertEquals(mapOf(1L to null, 2L to "210351"), repo.getLineItemsSnapshot(1).associate { it.id to it.clientItemNumber })
        assertEquals(listOf(regular), repo.getPriceBookSnapshot())
    }

    @Test
    fun aWrongNumberLeavesThePriceBookAndIsNotOfferedAgain() = runBlocking {
        val name = "Moisture-Resistant Drywall Panel"
        repo.upsertPriceBookItems(listOf(book("210351", name, "Manual Entry")))
        repo.addLineItems(listOf(line(1, name, "210351"), line(2, name, "210351")))
        repo.takeNumberOff(repo.getLineItemsSnapshot(1).first { it.id == 1L })
        assertTrue(repo.getLineItemsSnapshot(1).all { it.clientItemNumber == null && it.unitMaterialCost == 8.48 })
        assertTrue(repo.getPriceBookSnapshot().single().let { it.isCustomItemId && it.isStale() })
        val ask = QuoteLookup.ask(repo.getLineItemsSnapshot(1))
        val again = PriceLookupResult(ask.requests.single().lowesItemNumber, name, 16.38, "", "roll", null, "210351", listOf(LowesCandidate("Drywall", "210351", 16.38, "", true), LowesCandidate("Mold Tough", "99887", 17.0, "", true)))
        val row = QuoteLookup.rows(ask, listOf(again), repo.getPriceBookSnapshot(), 1L, marks()).single()
        assertEquals(listOf("99887"), row.choices.map { it.itemNumber })
        assertFalse(row.use)
    }

    @Test
    fun stillGoodDatesThePriceToday() = runBlocking {
        val now = System.currentTimeMillis()
        repo.upsertPriceBookItems(listOf(book("210351", "Drywall", "Search: x").copy(lastUpdated = now - 38 * 86_400_000L)))
        repo.addLineItems(listOf(line(1, "Drywall", "210351")))
        fun old() = runBlocking { com.example.domain.OldPrices.datesOfOld(repo.getLineItemsSnapshot(1), repo.getPriceBookSnapshot(), now, repo.googlePrices.marks.value) }
        assertEquals(setOf(1L), old().keys)
        assertNotNull(repo.priceStillGood(repo.getLineItemsSnapshot(1).single(), now))
        assertTrue(old().isEmpty())
        assertTrue(NumberCheck.unchecked(repo.getLineItemsSnapshot(1), repo.getPriceBookSnapshot(), marks()).isEmpty())
    }

    @Test
    fun moistureResistantDrywallOffersPurpleFirstAndNeverRegular() {
        val wet = "1/2-in x 4-ft x 8-ft Moisture-Resistant Drywall Panel"
        val m2 = LowesCandidate("CertainTeed 1/2-in x 4-ft x 8-ft M2Tech Mold Resistant Moisture Resistant Regular Drywall Panel", "337172", 23.58, "", true)
        val purple = LowesCandidate("Gold Bond 1/2-in x 4-ft x 8-ft PURPLE XP Drywall Panel", "55501", 0.0, "", true)
        val regular = LowesCandidate("CertainTeed 1/2-in x 4-ft x 8-ft Regular Drywall Panel", "210351", 16.38, "", true)
        assertEquals(listOf(purple, m2), com.example.domain.ProductKind.offered(wet, listOf(regular, m2, purple), emptyMap()))
        assertEquals(listOf(regular), com.example.domain.ProductKind.offered("1/2 drywall 4x8", listOf(regular, m2, purple), emptyMap()))

        repo.numberChecks.notSoldHere("55501")
        assertEquals(listOf(m2), com.example.domain.ProductKind.offered(wet, listOf(m2, purple), marks()))
        val row = QuoteLookup.Row("a", listOf(line(1, wet, null)), listOf(purple, m2)).pick(0)
        assertEquals("337172" to false, row.without("55501")!!.let { it.choice.itemNumber to it.use })
        assertNull(row.without("55501")!!.without("337172"))
        assertTrue("purple" in com.example.data.pricesTogetherPrompt(listOf(PriceLookupRequest("CUSTOM-1", wet, "Drywall", "sheet")), ""))
        assertFalse("a caulk isn't a board", com.example.domain.ProductKind.differ("Kitchen caulk", "Mold resistant kitchen caulk"))
    }

    @Test
    fun theItemNumberIsKeptApartFromTheModelAndTheAddress() {
        fun answer(number: String) = JSONArray("""[{"title":"CertainTeed M2Tech","item_number":"$number","model_number":"640353","url":"https://www.lowes.com/pd/CertainTeed/1002992836"}]""")
        fun read(number: String) = LowesFind.products(answer(number), mutableListOf()) { _, _ -> true }.map { it.itemNumber }
        assertEquals(listOf("337172"), read("337172"))
        assertTrue(read("640353").isEmpty() && read("1002992836").isEmpty())
    }

    @Test
    fun sizeThicknessAndLengthHaveToAgree() {
        val differ = com.example.domain.ProductKind::sizesDiffer
        listOf("2x4x8 stud" to "2x4x10 stud", "Sill gasket 5.5-in x 50-ft" to "Sill gasket 3-1/2-in x 50-ft", "1/2-in x 4-ft x 8-ft Drywall" to "5/8 in. x 4x8 Drywall", "1/2 in drywall" to "5/8-in x 4-ft x 8-ft Drywall")
            .forEach { (a, b) -> assertTrue("$a / $b", differ(a, b)) }
        listOf("2x4x8 stud" to "2-in x 4-in x 96-in Kiln-dried Stud (Actual: 1.5-in x 3.5-in x 96-in)", "1/2 in. x 4x8 Drywall" to "1/2-in x 4-ft x 8-ft Drywall Panel", "Drywall panel" to "1/2-in x 4-ft x 8-ft Drywall", "2x4 stud" to "2x4x8 stud")
            .forEach { (a, b) -> assertFalse("$a / $b", differ(a, b)) }
        val wet = line(1, "1/2-in x 4-ft x 8-ft Moisture-Resistant Drywall Panel", "210351")
        val regular = line(2, "CertainTeed 1/2-in x 4-ft x 8-ft Regular Drywall Panel", "210351")
        assertTrue("one number on two products isn't a duplicate", com.example.domain.DuplicateLineItemChecker.flags(listOf(wet, regular)).isEmpty())
    }
}
