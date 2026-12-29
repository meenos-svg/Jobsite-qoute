package com.example

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChangeOrderItem
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.HoursCushion
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.QuoteRates
import com.example.data.SettingsStore
import com.example.domain.ChangeOrderCalculator
import com.example.domain.EstimateCalculator
import com.example.data.CompanyRoles
import com.example.data.GeminiAiService
import com.example.ui.JobSiteViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.Shadows.shadowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Extra man-hours on a bid, on top of what the work should take. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HoursCushionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository
    private val rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 0.0, taxRatePct = 0.0)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        runBlocking { repo.updateSettings(rates); repo.setHoursCushionPct(HoursCushion.STARTING_PCT) }
    }

    @After
    fun tearDown() = db.close()

    private fun line(id: Long, hours: Double, estimateId: Long = 1) = EstimateLineItemEntity(
        id = id, estimateId = estimateId, category = "Framing", itemName = "Labor: wall $id", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = hours
    )

    private suspend fun calc(id: Long) = repo.getEstimate(id)!!.let { EstimateCalculator.calculate(repo.getLineItemsSnapshot(id), it.ratesFor(rates)) }

    @Test
    fun chargesTheCushionOnceAndKeepsTheRealHours() {
        val items = listOf(line(1, 60.0), line(2, 40.0))
        val padded = EstimateCalculator.calculate(items, rates.copy(hoursCushion = HoursCushion(10.0)))
        assertEquals(110.0, padded.totalLaborHours, 1e-9)
        assertEquals(100.0, padded.baseLaborHours, 1e-9)
        assertEquals("8250.00", padded.grandTotal.toPlainString())
        assertEquals(60.0, padded.lines.first().item.laborHours, 0.0)
        assertEquals("the hours on the client's copy match the price", 110.0, padded.categoryGroups.single().totalLaborHours, 1e-9)

        val handSet = rates.copy(hoursCushion = HoursCushion(10.0, mapOf(2L to 40.0)))
        assertEquals("nothing on hours set by hand", 106.0, EstimateCalculator.calculate(items, handSet).totalLaborHours, 1e-9)
        assertEquals("until they change", 110.0 + 5.5, EstimateCalculator.calculate(listOf(line(1, 60.0), line(2, 45.0)), handSet).totalLaborHours, 1e-9)
    }

    @Test
    fun changeOrdersAndHourlyJobsGetNone() {
        val co = ChangeOrderCalculator.calculateItems(listOf(ChangeOrderItem(itemName = "Extra", qty = 1.0, laborHours = 10.0)), rates.copy(hoursCushion = HoursCushion(10.0)))
        assertEquals(10.0, co.totalLaborHours, 0.0)
        val saved = QuoteRates.lock(rates.copy(hoursCushion = HoursCushion(10.0)), null, own = false, nowMs = 1)
        assertEquals(10.0, EstimateEntity(projectTitle = "Bid", lockedRates = saved).ratesFor(rates).hoursCushion.pct, 0.0)
        assertEquals(0.0, EstimateEntity(projectTitle = "Hourly", lockedRates = saved, isTimeAndMaterials = true).ratesFor(rates).hoursCushion.pct, 0.0)
    }

    @Test
    fun readsBackWithTheRatesItWasSavedWith() {
        val cushion = HoursCushion(12.5, mapOf(1766990000123L to 4.25, 7L to 3.0))
        val saved = QuoteRates.lock(rates.copy(hoursCushion = cushion), 5, own = true, nowMs = 99)
        assertEquals(cushion, QuoteRates.cushion(saved))
        assertEquals(99L, QuoteRates.savedAtMs(saved))
        assertEquals(5L, QuoteRates.sentAtMs(saved))
        assertTrue(QuoteRates.isOwn(saved))
        assertEquals(75.0, QuoteRates.apply(saved, GlobalSettings()).hourlyLaborRate, 0.0)
        assertEquals("an older version still finds nine parts", 9, saved.split("|").size)
        assertEquals(HoursCushion.NONE, QuoteRates.cushion(QuoteRates.lock(rates, 5, own = true, nowMs = 99)))
    }

    @Test
    fun newBidsStartWithItAndSavedQuotesDontMove() = runBlocking {
        repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Already there"))
        repo.addLineItems(listOf(line(1, 10.0)))
        val id = repo.createNewEstimate(projectTitle = "New deck")
        repo.addLineItems(listOf(line(2, 10.0, id)))
        val hourly = repo.createNewEstimate(projectTitle = EstimateEntity.TM_TITLE_PREFIX + "Smith")
        assertEquals(11.0, calc(id).totalLaborHours, 1e-9)
        assertEquals(10.0, calc(1).totalLaborHours, 0.0)
        assertEquals("", repo.getEstimate(hourly)!!.lockedRates)

        // A draft with a cushion still follows the company's rate
        assertEquals(90.0, repo.getEstimate(id)!!.ratesFor(rates.copy(hourlyLaborRate = 90.0)).hourlyLaborRate, 0.0)

        repo.setQuoteOwnRates(id, rates.copy(hourlyLaborRate = 80.0))
        assertEquals("its own rate keeps the cushion", "880.00", calc(id).grandTotal.toPlainString())
        repo.setQuoteOwnRates(id, null)
        repo.updateEstimateStatus(id, EstimateStatus.PROPOSAL_SENT)
        repo.setHoursCushionPct(20.0)
        assertEquals("sent at 10%, stays at 10%", 11.0, calc(id).totalLaborHours, 1e-9)
        repo.updateEstimateStatus(id, EstimateStatus.WON_IN_PROGRESS)
        repo.setEstimateClosedOut(id, true)
        assertEquals(11.0, calc(id).totalLaborHours, 1e-9)
    }

    @Test
    fun aCopyCostsWhatTheOriginalDoes() = runBlocking {
        repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Deck"))
        repo.addLineItems(listOf(line(1, 10.0), line(2, 20.0)))
        val plain = repo.duplicateEstimate(1)!!
        assertEquals(30.0, calc(plain).totalLaborHours, 0.0)
        repo.setHoursCushion(1) { HoursCushion(10.0, mapOf(2L to 20.0)) }
        assertEquals(31.0, calc(1).totalLaborHours, 1e-9)
        assertEquals(31.0, calc(repo.duplicateEstimate(1)!!).totalLaborHours, 1e-9)
        assertFalse(repo.setHoursCushion(1) { it })
    }

    @Test
    fun hoursRaisedByHandGetNoCushionButLoweredOnesDo() = runBlocking {
        repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Deck"))
        repo.addLineItems(listOf(line(1, 10.0), line(2, 10.0), line(3, 10.0)))
        val vm = JobSiteViewModel(repo, GeminiAiService(), userRole = CompanyRoles.ADMIN)
        suspend fun settle(done: suspend () -> Boolean) = withTimeout(10_000) {
            while (!done()) { shadowOf(Looper.getMainLooper()).idle(); delay(20) }
        }
        suspend fun type(id: Long, hours: Double) {
            vm.updateLineItemNumbers(repo.getLineItemsSnapshot(1).single { it.id == id }, laborHours = hours)
            settle { repo.getLineItemsSnapshot(1).single { it.id == id }.laborHours == hours }
        }
        settle { vm.uiState.value.cloudSyncState.isAdmin }
        // Every key press saves: 12 over 10 goes through 1, and 8.5 goes through 8
        type(1, 1.0); type(1, 12.0)
        type(2, 8.0); type(2, 8.5)
        vm.checkPricesThenSend(1) {}
        settle { vm.laborWarning.value != null }
        vm.setHoursCushion(1, 10.0, forNewQuotes = false)
        settle { vm.laborWarning.value!!.check.cushionHours > 0.0 }
        assertEquals(12.0 + 9.35 + 11.0, calc(1).totalLaborHours, 1e-9)
        // An offered number is the work itself and still gets the cushion; a typed one or "Hours are right" doesn't
        vm.useCheckHours(line(3, 10.0), 14.0)
        settle { calc(1).totalLaborHours == 12.0 + 9.35 + 15.4 }
        vm.okayHours(line(3, 14.0))
        settle { calc(1).totalLaborHours == 12.0 + 9.35 + 14.0 }
        assertEquals(HoursCushion.STARTING_PCT, repo.hoursCushionPctFlow.first(), 0.0)
        vm.setHoursCushion(1, 15.0, forNewQuotes = true)
        settle { repo.hoursCushionPctFlow.first() == 15.0 }
    }
}
