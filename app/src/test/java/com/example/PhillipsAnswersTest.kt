package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.PriceBookItemEntity
import com.example.data.QuoteRates
import com.example.data.SettingsStore
import com.example.domain.ChangeOrderClock
import com.example.domain.OldPrices
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.ProfitLossCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The rules Phillip set on 22 Dec 2026: what locks, when a quote goes stale, and what a job really costs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhillipsAnswersTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository
    private val day = 86_400_000L
    private val hour = 3_600_000L
    private val old = GlobalSettings(hourlyLaborRate = 100.0)
    private val new = old.copy(hourlyLaborRate = 150.0)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.unsentLines.clearAll()
        runBlocking {
            repo.updateSettings(old)
            listOf(1L, 2L).forEach { id ->
                repo.upsertEstimateFromCloud(EstimateEntity(id = id, projectTitle = "Deck $id"))
                repo.addLineItems(listOf(line(id * 10, id)))
            }
        }
    }

    @After
    fun tearDown() = db.close()

    private fun line(id: Long, estimateId: Long, cost: Double = 4.0, hours: Double = 1.0, sku: String? = "100") = EstimateLineItemEntity(
        id = id, estimateId = estimateId, category = "Framing", itemName = "Stud", qty = 2.0, unit = "board",
        wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, matchedSkuCode = sku
    )

    private fun bookItem(cost: Double, updated: Long = System.currentTimeMillis()) = PriceBookItemEntity(
        lowes_item_number = "100", category = "Framing", itemName = "Stud", unit = "board", unitCost = cost,
        defaultLaborHrs = 0.0, lastUpdated = updated
    )

    private suspend fun rate(id: Long = 1) = repo.getEstimate(id)!!.ratesFor(new).hourlyLaborRate
    private suspend fun price(id: Long) = repo.getLineItemsSnapshot(id).single().unitMaterialCost

    @Test
    fun ratesLockWhenSentAndStayThroughWinning() = runBlocking {
        repo.updateSettings(new)
        repo.updateSettings(old)
        assertEquals("a draft follows the company", 150.0, rate(), 0.0)
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        repo.updateSettings(new)
        assertEquals(100.0, rate(), 0.0)
        repo.updateEstimateStatus(1, EstimateStatus.WON_IN_PROGRESS)
        assertEquals(100.0, rate(), 0.0)
        assertTrue(repo.getEstimate(1)!!.isQuoteLocked)
        repo.setEstimateClosedOut(1, true)
        repo.setEstimateClosedOut(1, false)
        assertEquals("reopening a won quote keeps what the client agreed to", 100.0, rate(), 0.0)
    }

    @Test
    fun oneQuoteCanHaveItsOwnRates() = runBlocking {
        repo.setQuoteOwnRates(1, old.copy(emergencyRateMultiplier = 1.5))
        assertEquals(1.5, repo.getEstimate(1)!!.ratesFor(new).safeEmergencyMultiplier, 0.0)
        assertEquals(1.0, repo.getEstimate(2)!!.ratesFor(new).safeEmergencyMultiplier, 0.0)
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        assertEquals("still its own once sent", 1.5, repo.getEstimate(1)!!.ratesFor(new).safeEmergencyMultiplier, 0.0)
        repo.setQuoteOwnRates(2, null)
        assertFalse(repo.getEstimate(2)!!.hasOwnRates)
    }

    @Test
    fun hourlyJobsAreNotLocked() {
        assertFalse(EstimateEntity(projectTitle = "T&M", status = EstimateStatus.WON_IN_PROGRESS.wireValue, isTimeAndMaterials = true).isQuoteLocked)
    }

    @Test
    fun staleCountsFromTheDaySentAndComesBackAsADraftWithTodaysPrices() = runBlocking {
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        val sentAt = QuoteRates.sentAtMs(repo.getEstimate(1)!!.lockedRates)!!
        repo.touchEstimateAttribution(1, "Office", "u1") // an edit later doesn't restart the clock
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        assertEquals(sentAt, QuoteRates.sentAtMs(repo.getEstimate(1)!!.lockedRates))
        assertEquals(0, repo.archiveExpiredPendingEstimates(sentAt + 13 * day))

        // Sent 15 days ago
        val est = repo.getEstimate(1)!!
        db.estimateDao().setLockedRates(1, QuoteRates.lock(old, est.updatedAt - 15 * day, own = false, nowMs = 1))
        assertEquals(1, repo.archiveExpiredPendingEstimates())
        repo.upsertPriceBookItems(listOf(bookItem(6.0)))
        assertTrue(repo.unarchiveEstimate(1))
        val back = repo.getEstimate(1)!!
        assertEquals(EstimateStatus.DRAFT, back.estimateStatus())
        assertFalse(back.isArchived)
        assertEquals(6.0, price(1), 0.0)
        assertEquals("today's rates", 150.0, rate(), 0.0)

        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        assertEquals("sent again = a fresh 14 days", 14, repo.getEstimate(1)!!.daysUntilPendingExpiry())
    }

    @Test
    fun newPricesReachEveryDraftAndNothingElse() = runBlocking {
        repo.updateEstimateStatus(2, EstimateStatus.WON_IN_PROGRESS)
        repo.upsertEstimateFromCloud(EstimateEntity(id = 3, projectTitle = "Shed"))
        repo.addLineItems(listOf(line(30, 3)))
        repo.applyPriceBookUpdatesToDrafts(listOf(bookItem(6.0)))
        assertEquals(listOf(6.0, 4.0, 6.0), listOf(price(1), price(2), price(3)))
    }

    @Test
    fun theNewerSavedRatesWinAndABlankNeverWipesThem() {
        val a = QuoteRates.lock(old, 5, own = false, nowMs = 10)
        val b = QuoteRates.lock(new, 5, own = false, nowMs = 20)
        assertEquals(b, QuoteRates.newer(a, b))
        assertEquals(b, QuoteRates.newer(b, a))
        assertEquals(a, QuoteRates.newer(a, ""))
        assertEquals(a, QuoteRates.newer("", a))
    }

    @Test
    fun oldAndMissingPricesAreFound() {
        val now = System.currentTimeMillis()
        val lines = listOf(line(1, 1), line(2, 1, cost = 0.0, hours = 0.0), line(3, 1, cost = 0.0, hours = 2.0), line(4, 1, sku = null))
        assertEquals(listOf(1L, 2L), OldPrices.find(lines, listOf(bookItem(4.0, now - 15 * day)), now).map { it.id })
        assertEquals(listOf(2L), OldPrices.find(lines, listOf(bookItem(4.0, now)), now).map { it.id })
    }

    private fun pnl(
        est: EstimateEntity, spent: Double? = null, hours: Double = 0.0, crew: Double = 50.0,
        cos: List<ChangeOrderEntity> = emptyList(), frame: PnlTimeframeFilter = PnlTimeframeFilter.ALL_TIME, now: Long = 1_000 * day
    ) = ProfitLossCalculator.calculate(
        estimates = listOf(est), allLineItems = listOf(line(1, est.id, cost = 100.0, hours = 10.0)), settings = old,
        statusFilter = PnlStatusFilter.ALL, timeframeFilter = frame, nowMs = now, allChangeOrders = cos,
        allReceipts = listOfNotNull(spent?.let { JobReceiptEntity(estimateId = est.id, vendorName = "Lowe's", totalAmount = it) }),
        allLaborEntries = if (hours > 0) listOf(LaborEntryEntity(estimateId = est.id, workerUid = "a", workerName = "A", startedAt = 0, endedAt = (hours * hour).toLong())) else emptyList(),
        crewCostPerHour = crew
    )

    // Budget: 2 boards x $100 = $200 of materials, 10 hours x $100 = $1,000 of labor
    private val won = EstimateEntity(id = 9, projectTitle = "Deck", status = EstimateStatus.WON_IN_PROGRESS.wireValue)

    @Test
    fun receiptsAndClockedHoursComeOutOfTheBudgetWhileTheJobIsOpen() {
        fun cost(est: EstimateEntity, spent: Double? = null, hours: Double = 0.0) = pnl(est, spent, hours).jobRows.single().actualJobCost.toDouble()
        assertEquals(1200.0, cost(won), 0.0)
        assertEquals("$50 of $200 used", 1200.0, cost(won, spent = 50.0), 0.0)
        assertEquals("$150 left", 150.0, pnl(won, 50.0).jobRows.single().materialVariance.toDouble(), 0.0)
        assertEquals("past the budget", 1300.0, cost(won, spent = 300.0), 0.0)
        assertEquals("10 h x $50 is under $1,000", 1200.0, cost(won, hours = 10.0), 0.0)
        val over = pnl(won.copy(), hours = 23.0, crew = 50.0).jobRows.single()
        assertEquals(1350.0, over.actualJobCost.toDouble(), 0.0)
        assertTrue(over.isOverBudget)
        val done = won.copy(status = EstimateStatus.COMPLETED.wireValue)
        assertEquals("finished = what was really spent", 550.0, cost(done, spent = 50.0, hours = 10.0), 0.0)
        assertEquals("nothing logged keeps the budget", 1200.0, cost(done), 0.0)
        assertTrue(pnl(won, hours = 5.0, crew = 0.0).missingCrewCost)
    }

    @Test
    fun aJobCountsTheMonthItWasWon() {
        val est = won.copy(createdAt = 100 * day, approvedAtMs = 999 * day)
        assertEquals(1, pnl(est, frame = PnlTimeframeFilter.LAST_90_DAYS).jobRows.size)
        assertEquals(0, pnl(est.copy(status = "draft"), frame = PnlTimeframeFilter.LAST_90_DAYS).jobRows.size)
        assertEquals(0, pnl(est.copy(approvedAtMs = null), frame = PnlTimeframeFilter.LAST_90_DAYS).jobRows.size)
    }

    @Test
    fun clockedHoursFillInTheChangeOrderFormAndCountOnHourlyJobs() {
        val co = ChangeOrderEntity(estimateId = 9, coNumber = "CO-1", title = "Move — outlet", status = "approved")
        fun punch(note: String, est: Long = 9) =
            LaborEntryEntity(estimateId = est, workerUid = "a", workerName = "A", startedAt = 0, endedAt = 2 * hour, note = note)
        assertEquals("CO-1 · Move - outlet", ChangeOrderClock.taskFor(co))
        val labor = listOf(punch("${ChangeOrderClock.taskFor(co)} — done"), punch("CO-12 · Fence"), punch("Framing"), punch("CO-1 · x", est = 8))
        val hours = ChangeOrderClock.hours(co, labor, day)
        assertEquals(2.0, hours, 0.0)
        assertNull(ChangeOrderClock.coNumberOf("Framing"))
        val filled = ChangeOrderClock.withClockedLabor(emptyList(), hours)
        assertEquals(2.0, filled.single().laborHours, 0.0)
        assertEquals(3.0, ChangeOrderClock.withClockedLabor(filled, 3.0).single().laborHours, 0.0)
        val typed = listOf(ChangeOrderItem(itemName = "Labor", laborHours = 5.0))
        assertEquals(typed, ChangeOrderClock.withClockedLabor(typed, hours))

        val tm = pnl(won.copy(isTimeAndMaterials = true), cos = listOf(co.copy(itemsJson = ChangeOrderItem.encodeListToJson(filled)))).jobRows.single()
        assertEquals(1, tm.approvedChangeOrderCount)
        assertTrue("2 h x $100 + markup", tm.quotedRevenue.toDouble() >= 200.0)
    }
}
