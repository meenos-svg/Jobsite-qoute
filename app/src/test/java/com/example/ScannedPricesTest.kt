package com.example

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.PriceBookItemEntity
import com.example.data.SettingsStore
import com.example.domain.PriceBookMatcher
import com.example.domain.ScannedPrices
import com.example.domain.ScannedPrices.Found
import com.example.share.JobShare
import com.example.share.JobShareProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Items Verax read off a Lowe's page go in the Price Book as the page showed them, with nothing made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScannedPricesTest {
    private val now = 1_800_000_000_000L
    private val stud = Found("6005", "2-in x 4-in x 96-in Kiln-dried #2 Stud", 4.25)

    private fun book(id: String, name: String, note: String = "Manual Entry", cost: Double = 3.0, unit: String = "each", labor: Double = 0.0) =
        PriceBookItemEntity(id, name, "Framing", unit, cost, labor, now - 90 * 86_400_000L, note)

    @Test
    fun badRowsAreDroppedAndBadPricesCountAsNone() {
        val json = """[{"number":"6005","name":" 2-in x  4-in Stud ","price":4.25},{"number":"06005","name":"again","price":1},
            {"number":"OG2P","name":"a model number","price":2},{"number":"196087","name":"Treated"},{"number":"777","name":"x","price":-3},{"name":"none"},5]"""
        assertEquals(listOf(Found("6005", "2-in x 4-in Stud", 4.25), Found("196087", "Treated", 0.0), Found("777", "x", 0.0)), ScannedPrices.parse(json))
    }

    @Test
    fun aNewItemIsSavedUnderItsLowesNumber() {
        val c = ScannedPrices.changes(listOf(stud, Found("196087", "Pressure Treated Lumber", 0.0)), emptyList(), now)
        assertEquals(listOf(2, 0), listOf(c.added, c.updated))
        with(c.save[0]) {
            assertEquals(listOf("6005", stud.name, "Framing", "each", 4.25), listOf(lowes_item_number, itemName, category, unit, unitCost))
            assertTrue(!isStale(now))
        }
        assertTrue("no price on the page: flagged, not guessed", c.save[1].unitCost == 0.0 && c.save[1].isStale(now))
        assertEquals("a quote asking for a 2x4x8 finds it", "6005", PriceBookMatcher.findBestMatch("2x4x8 stud", "Framing", priceBook = c.save)?.lowes_item_number)
    }

    @Test
    fun anItemAlreadyInTheBookOnlyGetsTheNewPrice() {
        val mine = book("00006005", "My stud", unit = "board", labor = 0.15)
        val c = ScannedPrices.changes(listOf(stud), listOf(mine), now)
        assertEquals(mine.copy(unitCost = 4.25, lastUpdated = now, sourceNote = ScannedPrices.NOTE), c.save.single())
        assertEquals(1, c.updated)

        val noPrice = ScannedPrices.changes(listOf(stud.copy(price = 0.0)), listOf(mine), now)
        assertTrue(noPrice.save.isEmpty())
        assertEquals(listOf("My stud"), noPrice.unpriced)
    }

    @Test
    fun aPiecePriceNeverGoesOnAnItemKeptByTheFoot() {
        val c = ScannedPrices.changes(listOf(Found("555", "Baseboard 8 ft", 12.98)), listOf(book("555", "Baseboard", unit = "ln ft", cost = 1.35)), now)
        assertTrue(c.save.isEmpty())
        assertEquals(listOf("Baseboard"), c.byMeasure)
    }

    @Test
    fun aStarterNumberThatWasNeverCheckedBecomesWhatThePageSays() {
        val c = ScannedPrices.changes(listOf(Found("6014", "2-in x 6-in x 8-ft Lumber", 6.5)), listOf(book("00006014", "2x4x8 Stud", "Starter Catalog")), now)
        assertEquals(listOf("00006014", "2-in x 6-in x 8-ft Lumber"), c.save.single().let { listOf(it.lowes_item_number, it.itemName) })
        assertTrue("a draft priced as the old item is left alone", c.forDrafts.isEmpty())
    }

    @Test
    fun aProductTheAppHadNoNumberForGetsOne() {
        val c = ScannedPrices.changes(listOf(stud), listOf(book("CUSTOM-91BB", stud.name, "AI Estimate • AI price estimate", labor = 0.2)), now)
        assertEquals(mapOf("CUSTOM-91BB" to "6005"), c.renumbered)
        assertEquals(0.2, c.save.single().defaultLaborHrs, 0.0)
        assertTrue("one he typed himself is left alone", ScannedPrices.changes(listOf(stud), listOf(book("CUSTOM-1", stud.name)), now).renumbered.isEmpty())
    }

    @Test
    fun savingPutsThePriceOnTheDraftsLine() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        val repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.upsertPriceBookItem(book("6005", "Stud"))
        val quote = db.estimateDao().insertEstimate(EstimateEntity(projectTitle = "Wall", clientName = "A"))
        repo.addLineItem(EstimateLineItemEntity(estimateId = quote, category = "Framing", itemName = "Stud", qty = 10.0, unit = "each",
            wastePct = 0.0, unitMaterialCost = 3.0, laborHours = 1.0, matchedSkuCode = "6005"))
        repo.addScannedPrices(listOf(stud), now)
        assertEquals(4.25, repo.getPriceBookSnapshot().single().unitCost, 0.0)
        assertEquals(4.25, repo.getLineItemsSnapshot(quote).single().unitMaterialCost, 0.0)
        db.close()
    }

    @Test
    fun onlyVeraxMayAddPrices() {
        val provider = Robolectric.setupContentProvider(JobShareProvider::class.java, "test.share")
        ShadowContentResolver.registerProviderInternal("test.share", provider)
        val extras = Bundle().apply { putString(JobShare.ITEMS, """[{"number":"6005","name":"Stud","price":4.25}]""") }
        // nobody the provider knows is calling
        assertThrows(SecurityException::class.java) { provider.call(JobShare.ADD_PRICES, null, extras) }
        assertNull(Uri.parse("content://test.share/addPrices").let { JobShare.route(it.pathSegments) })
    }
}
