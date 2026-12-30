package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.domain.LowesCandidate
import com.example.domain.OldPrices
import com.example.domain.QuoteLookup
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One tap finds the numbers and prices for a whole quote. Google's prices stay on the quote, marked with their date. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuoteLookupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository
    private val now = 1_798_576_000_000L
    private val day = 86_400_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.unsentLines.clearAll()
        repo.googlePrices.clearAll()
        runBlocking { repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Bath")) }
    }

    @After
    fun tearDown() = db.close()

    private fun line(id: Long, name: String, cost: Double = 3.0, sku: String? = null, unit: String = "each", hours: Double = 0.0) = EstimateLineItemEntity(
        id = id, estimateId = 1, category = "Framing", itemName = name, qty = 2.0, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, matchedSkuCode = sku
    )

    private fun book(no: String, name: String, cost: Double, at: Long, note: String = "Manual Entry") = PriceBookItemEntity(no, name, "Framing", "each", cost, 0.0, at, note)

    private fun found(ask: QuoteLookup.Ask, line: Long, number: String, title: String, price: Double, sure: Boolean = true): PriceLookupResult {
        val id = ask.lines.entries.first { (_, l) -> l.any { it.id == line } }.key
        return PriceLookupResult(id, title, price, title, "each", null, if (sure) number else "", listOf(LowesCandidate(title, number, 0.0, "", sure)))
    }

    @Test
    fun onlyStoreItemsThatNeedItAreSearchedFor() {
        val lines = listOf(
            line(1, "2x4x8 stud"), line(2, "2x4x8 Stud", 0.0), line(3, "Drywall screws", 9.0, "111"), line(4, "Joint compound", 12.0, "222"),
            line(5, "Install drywall", 0.0, hours = 4.0), line(6, "Custom vanity top", 400.0), line(7, "Dump fee", 80.0), line(8, "Tile", 2.0, "333")
        )
        val priceBook = listOf(book("111", "Drywall screws", 9.0, now), book("222", "Joint compound", 12.0, now - 20 * day))
        repo.googlePrices.add(listOf(lines[7]), now - 15 * day)
        val wanted = QuoteLookup.wanted(lines, priceBook, repo.googlePrices.marks.value, now)
        assertEquals(listOf(1L, 2L, 4L, 8L), wanted.map { it.id })
        val ask = QuoteLookup.ask(wanted)
        assertEquals("the same stud twice is one search", 3, ask.requests.size)
        assertTrue(PriceBookIdNormalizer.isCustomId(ask.requests[0].lowesItemNumber))
        assertEquals("222", ask.requests[1].lowesItemNumber)
    }

    @Test
    fun googlesPriceGoesOnTheQuoteAndNotInThePriceBook() = runBlocking {
        repo.addLineItems(listOf(line(1, "2x4x8 stud", 3.0, "CUSTOM-00AA"), line(2, "Corner bead", 2.78), line(3, "Tile", 2.0, "333")))
        repo.upsertPriceBookItems(listOf(book("CUSTOM-00AA", "2x4x8 stud", 3.0, now - 30 * day, "AI Estimate • local store price"), book("333", "Tile", 2.0, now - 30 * day)))
        val lines = repo.getLineItemsSnapshot(1)
        val ask = QuoteLookup.ask(QuoteLookup.wanted(lines, repo.getPriceBookSnapshot(), emptyMap(), now))
        val tile = PriceLookupResult("333", "Tile", 2.5, "", "each", null)
        val rows = QuoteLookup.rows(ask, listOf(found(ask, 1, "6005", "2-in x 4-in x 96-in Stud", 4.25), found(ask, 2, "11822", "Metal Corner Bead", 0.0), tile), repo.getPriceBookSnapshot(), now)
        assertEquals("a new number waits for a tick", listOf(false, false, true), rows.map { it.use })
        assertEquals(listOf("4.25", "", "2.50"), rows.map { it.priceText })

        repo.putLookupOnQuote(1, rows.map { it.copy(use = true) }, now)!!
        val after = repo.getLineItemsSnapshot(1).sortedBy { it.id }
        assertEquals(listOf(4.25, 2.78, 2.5), after.map { it.unitMaterialCost })
        assertEquals(listOf("6005", "11822", "333"), after.map { it.matchedSkuCode })
        assertEquals(listOf("2-in x 4-in x 96-in Stud", "Metal Corner Bead", "Tile"), after.map { it.itemName })
        assertTrue(after.all { it.verificationNote.isBlank() })
        val saved = repo.getPriceBookSnapshot().associateBy { it.lowes_item_number }
        assertEquals("Google's price isn't collected", listOf(3.0, 2.0), listOf(saved["6005"]!!.unitCost, saved["333"]!!.unitCost))
        assertNull(saved["CUSTOM-00AA"])

        val marks = repo.googlePrices.marks.value
        assertEquals(listOf(now, null, now), after.map { GooglePrices.dateOf(it, marks) })
        assertNull("a changed price isn't Google's any more", GooglePrices.dateOf(after[0].copy(unitMaterialCost = 4.0), marks))

        // The old Price Book price can't come back over it, but a newer one can
        repo.applyPriceBookUpdatesToDrafts(repo.getPriceBookSnapshot())
        assertEquals(4.25, repo.getLineItemsSnapshot(1).first { it.id == 1L }.unitMaterialCost, 0.001)
        repo.applyPriceBookUpdatesToDrafts(listOf(saved["6005"]!!.copy(unitCost = 5.0, lastUpdated = now + 1)))
        assertEquals(5.0, repo.getLineItemsSnapshot(1).first { it.id == 1L }.unitMaterialCost, 0.001)
    }

    @Test
    fun aTypedPriceWinsAndIsRemembered() = runBlocking {
        repo.addLineItems(listOf(line(1, "Corner bead", 2.78), line(2, "Shims", 5.0)))
        val ask = QuoteLookup.ask(repo.getLineItemsSnapshot(1))
        val rows = QuoteLookup.rows(ask, listOf(found(ask, 1, "11822", "Metal Corner Bead", 3.1), found(ask, 2, "77001", "Shims 12-Pack", 4.0)), emptyList(), now)
        repo.putLookupOnQuote(1, listOf(rows[0].type("$3.48"), rows[1].copy(use = false)), now)
        val after = repo.getLineItemsSnapshot(1).sortedBy { it.id }
        assertEquals(3.48, after[0].unitMaterialCost, 0.001)
        assertNull(GooglePrices.dateOf(after[0], repo.googlePrices.marks.value))
        assertEquals("Manual Entry" to 3.48, repo.getPriceBookSnapshot().single().let { it.sourceNote to it.unitCost })
        assertEquals("not ticked, not touched", line(2, "Shims", 5.0).itemName to null, after[1].itemName to after[1].matchedSkuCode)
    }

    @Test
    fun doubtfulOnesStartUntickedAndACurrentPriceBookPriceWins() {
        val ask = QuoteLookup.ask(listOf(line(1, "Corner bead"), line(2, "Deck screws", 10.0), line(3, "Shims", 5.0)))
        val rows = QuoteLookup.rows(
            ask, listOf(found(ask, 1, "11822", "Bead", 3.0, sure = false), found(ask, 2, "500123", "Screws 25 lb", 95.0), found(ask, 3, "77001", "Shims", 4.0)),
            listOf(book("77001", "Shims", 4.6, now - day)), now
        )
        assertEquals(listOf(false, false, false), rows.map { it.use })
        assertTrue(rows[1].farOff)
        assertEquals("4.60" to QuoteLookup.PriceFrom.PRICE_BOOK, rows[2].priceText to rows[2].priceFrom)
        assertTrue(rows[0].copy(priceText = "abc").badPrice)
    }

    @Test
    fun aLineChangedDuringTheSearchIsLeftAlone() {
        val asked = listOf(line(1, "Corner bead"), line(2, "Shims"))
        val ask = QuoteLookup.ask(asked)
        val rows = QuoteLookup.rows(ask, listOf(found(ask, 1, "11822", "Bead", 3.0), found(ask, 2, "77001", "Shims", 4.0)), emptyList(), now)
        assertTrue(QuoteLookup.apply(rows.map { it.copy(use = true) }, listOf(asked[0].copy(unitMaterialCost = 9.0)), emptyList(), now).lines.isEmpty())
    }

    @Test
    fun pricesPastFourteenDaysAreFlaggedWithTheirDate() {
        val lines = listOf(line(1, "Stud", 3.0, "1001"), line(2, "Tile", 2.0, "1002"), line(3, "Grout", 7.0, "1003"), line(4, "Typed on the line", 8.0, "1001"), line(5, "Glue", 6.0, "1005"))
        val priceBook = listOf(book("1001", "Stud", 3.0, now - 15 * day), book("1002", "Tile", 2.0, now - 13 * day), book("1005", "Glue", 6.0, now - 15 * day, "AI Estimate • ${OldPrices.AI_GUESS_NOTE}"))
        repo.googlePrices.add(listOf(lines[2]), now - 16 * day)
        val marks = repo.googlePrices.marks.value
        assertEquals(mapOf(1L to now - 15 * day, 3L to now - 16 * day), OldPrices.datesOfOld(lines, priceBook, now, marks))
        assertTrue(OldPrices.find(listOf(lines[2]), priceBook, now, marks).single().why.contains("16 days old"))
    }

    @Test
    fun theWholeQuoteSearchOnlyAsksForLowes() {
        val ask = QuoteLookup.ask(listOf(line(1, "Corner bead")))
        val prompt = pricesTogetherPrompt(ask.requests, "", withChoices = true, oneSearchEach = true, lowesOnly = true)
        assertFalse("Home Depot" in prompt)
        assertTrue("Home Depot" in pricesTogetherPrompt(ask.requests, ""))
    }

    @Test
    fun anItemFoundWithoutAPriceIsStillListed() {
        val lines = listOf(line(1, "Moisture-Resistant Drywall Panel", 18.0, "1531999"), line(2, "Corner bead", 2.78), line(3, "Shims"), line(4, "Shims"))
        val ask = QuoteLookup.ask(lines)
        val (panel, bead, shims) = ask.requests
        val nothing = ask.requests.map { it.lowesItemNumber }.toSet()
        val noPrice = PriceLookupResult(panel.lowesItemNumber, panel.itemName, 0.0, "", "each", null)
        assertEquals("one with its number isn't searched for twice", listOf(bead, shims), QuoteLookup.secondLook(ask, listOf(noPrice), nothing))
        assertTrue("a failed search isn't repeated", QuoteLookup.secondLook(ask, emptyList(), emptySet()).isEmpty())

        assertNull(QuoteLookup.fromFind(shims, com.example.domain.LowesFind()))
        val beadFound = QuoteLookup.fromFind(bead, com.example.domain.LowesFind(listOf(LowesCandidate("Metal Corner Bead", "11822", 0.0, "", true))))!!
        val rows = QuoteLookup.rows(ask, listOf(noPrice, beadFound), emptyList(), now)
        assertEquals(listOf("1531999", "11822"), rows.map { it.choice.itemNumber })
        assertEquals(listOf(false, false), rows.map { it.use })
        assertEquals(listOf("", ""), rows.map { it.priceText })
        assertTrue("typing a price ticks it", rows[0].type("16.48").use)

        val oldBook = listOf(book("11822", "Bead", 9.0, now - 60 * day))
        assertEquals("left blank, the price stays", 2.78, QuoteLookup.apply(rows.map { it.copy(use = it.choice.itemNumber == "11822") }, lines, oldBook, now).lines.single().unitMaterialCost, 0.001)
        assertEquals(16.48, QuoteLookup.apply(listOf(rows[0].type("16.48")), lines, emptyList(), now).lines.single().unitMaterialCost, 0.001)
    }
}
