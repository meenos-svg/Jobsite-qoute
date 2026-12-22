package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.PriceBookItemEntity
import com.example.data.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A Price Book change moves an open quote's prices, never a closed-out or sent one's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClosedOutPricesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.unsentLines.clearAll()
        runBlocking { repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Deck")) }
    }

    @After
    fun tearDown() = db.close()

    private val newPrice = PriceBookItemEntity(
        lowes_item_number = "100", category = "Framing", itemName = "Stud", unit = "board", unitCost = 6.0, defaultLaborHrs = 0.0
    )

    private suspend fun prices() = repo.getLineItemsSnapshot(1).sortedBy { it.id }.map { it.unitMaterialCost }

    private suspend fun addPricedAndUnpricedLines() {
        val line = EstimateLineItemEntity(
            id = 10, estimateId = 1, category = "Framing", itemName = "Stud", qty = 2.0, unit = "board",
            wastePct = 0.0, unitMaterialCost = 4.0, laborHours = 0.0, matchedSkuCode = "100"
        )
        repo.addLineItems(listOf(line, line.copy(id = 11, unitMaterialCost = 0.0, matchedSkuCode = null)))
    }

    @Test
    fun closedOutQuoteKeepsItsPricesUntilReopened() = runBlocking {
        addPricedAndUnpricedLines()
        repo.setEstimateClosedOut(1, true)
        repo.applyPriceBookUpdates(1, listOf(newPrice))
        assertEquals(listOf(4.0, 0.0), prices())

        repo.setEstimateClosedOut(1, false)
        repo.applyPriceBookUpdates(1, listOf(newPrice))
        assertEquals(listOf(6.0, 6.0), prices())
    }

    @Test
    fun sentQuoteKeepsItsPrices() = runBlocking {
        addPricedAndUnpricedLines()
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        repo.applyPriceBookUpdates(1, listOf(newPrice))
        assertEquals(listOf(4.0, 0.0), prices())
    }
}
