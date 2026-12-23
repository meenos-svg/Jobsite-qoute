package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.PriceBookItemEntity
import com.example.data.SettingsStore
import com.example.domain.EstimateCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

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

    private suspend fun total(settings: GlobalSettings): BigDecimal {
        val quote = repo.getEstimate(1)!!
        return EstimateCalculator.calculate(repo.getLineItemsSnapshot(1), quote.ratesFor(settings)).grandTotal
    }

    @Test
    fun closedOutQuoteKeepsItsRatesUntilReopened() = runBlocking {
        val old = GlobalSettings(hourlyLaborRate = 100.0, materialMarkupPct = 10.0, taxRatePct = 5.0)
        val new = old.copy(hourlyLaborRate = 150.0, materialMarkupPct = 30.0, taxRatePct = 9.0, taxMaterialsOnly = false)
        repo.updateSettings(old)
        addPricedAndUnpricedLines()
        val before = total(old)
        repo.setEstimateClosedOut(1, true)
        repo.updateSettings(new)
        assertEquals(before, total(new))
        repo.upsertEstimateFromCloud(repo.getEstimate(1)!!.copy(isClosedOut = false, lockedRates = ""))
        assertEquals("an estimate update from the cloud doesn't unlock it", before, total(new))

        repo.setEstimateClosedOut(1, false)
        assertNotEquals(before, total(new))
    }

    @Test
    fun quoteClosedOutByAnOlderVersionKeepsTheRatesItHadWhenTheyChange() = runBlocking {
        val old = GlobalSettings(taxRatePct = 5.0)
        val new = old.copy(taxRatePct = 9.0)
        repo.updateSettings(old)
        addPricedAndUnpricedLines()
        repo.applyCloseOutFromCloud(1, closedOut = true, lockedRates = "")
        val before = total(old)
        repo.updateSettings(new)
        assertEquals(before, total(new))
    }

    @Test
    fun expiredQuoteIsDatedTheDayItRanOut() = runBlocking {
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        val ranOutAt = repo.getEstimate(1)!!.updatedAt + EstimateEntity.PENDING_EXPIRY_MS
        assertEquals(1, repo.archiveExpiredPendingEstimates(nowMs = ranOutAt + 3 * 86_400_000L))
        assertEquals(ranOutAt, repo.getEstimate(1)!!.archivedAt)
    }

    @Test
    fun existingQuotesSurviveTheDatabaseUpdate() = runBlocking {
        val name = "migration_test"
        fun open() = Room.databaseBuilder(context, JobSiteDatabase::class.java, name)
            .addMigrations(JobSiteDatabase.MIGRATION_25_26, JobSiteDatabase.MIGRATION_26_27).allowMainThreadQueries().build()
        open().run {
            estimateDao().insertEstimate(EstimateEntity(id = 7, projectTitle = "Deck", isClosedOut = true))
            openHelper.writableDatabase.run {
                execSQL("ALTER TABLE estimates DROP COLUMN lockedRates")
                execSQL("DROP TABLE labor_reasons")
                execSQL("PRAGMA user_version = 25")
            }
            close()
        }
        open().run {
            val quote = estimateDao().getEstimateById(7)!!
            assertEquals("Deck", quote.projectTitle)
            assertEquals("", quote.lockedRates)
            close()
        }
        context.deleteDatabase(name)
        Unit
    }
}
