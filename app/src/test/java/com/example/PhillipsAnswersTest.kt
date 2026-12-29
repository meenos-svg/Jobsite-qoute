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
import com.example.domain.PriceBookMatcher
import com.example.domain.PnlTimeframeFilter
import com.example.domain.ProfitLossCalculator
import com.example.domain.WalkEstimate
import android.os.Looper
import com.example.data.GeminiAiService
import com.example.data.PriceLookupRequest
import com.example.data.parsePriceResults
import com.example.data.pricesTogetherPrompt
import com.example.ui.AiTaskState
import com.example.ui.JobSiteViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.Shadows.shadowOf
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
        val lines = listOf(line(1, 1), line(2, 1, cost = 0.0, hours = 0.0), line(3, 1, cost = 0.0, hours = 2.0, sku = null).copy(itemName = "Labor: painting"), line(4, 1, sku = null))
        assertEquals(listOf(1L, 2L), OldPrices.find(lines, listOf(bookItem(4.0, now - 15 * day)), now).map { it.line.id })
        assertEquals(listOf(2L), OldPrices.find(lines, listOf(bookItem(4.0, now)), now).map { it.line.id })
        // Says what's wrong; a price typed on the line, or a Price Book item with no price, doesn't flag it
        assertEquals(listOf("price is 15 days old", "no price"), OldPrices.find(lines, listOf(bookItem(4.0, now - 15 * day)), now).map { it.why })
        assertEquals(listOf(2L), OldPrices.find(lines, listOf(bookItem(9.0, now - 15 * day)), now).map { it.line.id })
        assertEquals(listOf(2L), OldPrices.find(lines, listOf(bookItem(0.0, now - 15 * day)), now).map { it.line.id })
        val guess = bookItem(4.0, now - 15 * day).copy(sourceNote = "AI Estimate • ${OldPrices.AI_GUESS_NOTE}")
        assertEquals("AI guess, never looked up", OldPrices.find(lines, listOf(guess), now).first().why)
    }

    @Test
    fun aChangedItemNumberStopsPullingTheOldItemsPrice() = runBlocking {
        val book = listOf(bookItem(6.0), bookItem(9.0).copy(lowes_item_number = "00142891", itemName = "Cedar post"))
        assertEquals("00142891", PriceBookMatcher.itemNumberToSave(" Lowe's #142891 ", "100", book))
        assertEquals("5550123", PriceBookMatcher.itemNumberToSave("5550123", "100", book))
        assertNull(PriceBookMatcher.itemNumberToSave("", "100", book))
        assertEquals("CUSTOM-4F2A", PriceBookMatcher.itemNumberToSave("", "CUSTOM-4F2A", book))

        // Same name as the old item and no price yet: it still must not take item 100's price or number back
        repo.updateLineItem(line(10, 1, cost = 0.0, sku = "5550123"))
        repo.applyPriceBookUpdatesToDrafts(book)
        assertEquals(0.0, price(1), 0.0)
        assertEquals("5550123", repo.getLineItemsSnapshot(1).single().matchedSkuCode)

        repo.updateLineItem(line(10, 1, cost = 4.0, sku = "142891"))
        repo.applyPriceBookUpdatesToDrafts(book)
        assertEquals(9.0, price(1), 0.0)
        assertEquals("00142891", repo.getLineItemsSnapshot(1).single().matchedSkuCode)
    }

    @Test
    fun aForgottenPriceIsCaughtEvenWhenTheLineHasLabor() {
        fun flag(name: String, hours: Double = 4.0, cost: Double = 0.0, sku: String? = null, unit: String = "each", note: String = "") =
            OldPrices.missing(line(1, 1, cost = cost, hours = hours, sku = sku).copy(itemName = name, unit = unit, verificationNote = note))
        val door = flag("32x80 Steel Entry Door")!!
        assertEquals("labor only, no material price", door.why)
        assertFalse("could be labor, so no paid lookup puts a price on it", door.canLookUp)
        assertEquals("no price", flag("32x80 Steel Entry Door", hours = 0.0)!!.why)
        assertNull(flag("32x80 Steel Entry Door", cost = 279.0))
        listOf("Labor: hang doors and set windows", "Tape and finish", "Selective Bathroom Demolition & Debris Haul-Off").forEach { assertNull(it, flag(it)) }
        assertNull(flag("Crew", unit = "hours"))
        // An item number or the walk-through's own note says it has something to buy, whatever the name says
        assertTrue(flag("Paint, 5 gal", sku = "00012345")!!.canLookUp)
        assertTrue(flag("Replace smoke detector", note = "${WalkEstimate.FROM} ${WalkEstimate.NO_PRICE}")!!.canLookUp)
    }

    @Test
    fun sharingASentQuoteStillWarnsAboutAMissingPriceButNotAnOldOne() = runBlocking {
        val now = System.currentTimeMillis()
        val vm = JobSiteViewModel(repo, GeminiAiService())
        suspend fun settle(done: suspend () -> Boolean) = withTimeout(10_000) {
            while (!done()) { shadowOf(Looper.getMainLooper()).idle(); delay(20) }
        }
        repo.upsertPriceBookItems(listOf(bookItem(4.0, now - 15 * day)))
        repo.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        var shared = 0
        vm.checkPricesThenSend(1) { shared++ }
        settle { shared == 1 }
        assertNull(vm.oldPriceWarning.value)
        repo.updateLineItem(line(10, 1, cost = 0.0, hours = 0.0).copy(itemName = "Custom door"))
        vm.checkPricesThenSend(1) { shared++ }
        settle { vm.oldPriceWarning.value != null }
        val warning = vm.oldPriceWarning.value!!
        assertEquals(listOf("Custom door: no price"), warning.missing)
        assertFalse("a sent quote is locked, so nothing to refresh", warning.canRefresh)
        assertEquals(1, shared)
        vm.sendWithOldPrices()
        assertEquals(2, shared)
    }

    @Test
    fun sendingOnlyLooksAtPricesOnThatQuote() = runBlocking {
        val now = System.currentTimeMillis()
        val vm = JobSiteViewModel(repo, GeminiAiService())
        suspend fun settle(done: suspend () -> Boolean) = withTimeout(10_000) {
            while (!done()) { shadowOf(Looper.getMainLooper()).idle(); delay(20) }
        }
        suspend fun status(id: Long) = repo.getEstimate(id)!!.estimateStatus()
        // Old prices in the Price Book that this quote doesn't use don't hold it up or start any lookups
        repo.updateLineItem(line(10, 1, sku = "FRESH"))
        repo.upsertPriceBookItems(listOf(bookItem(4.0, now).copy(lowes_item_number = "FRESH"), bookItem(4.0, now - 15 * day)))
        vm.updateEstimateStatus(1, EstimateStatus.PROPOSAL_SENT)
        settle { vm.laborWarning.value != null }
        assertNull(vm.oldPriceWarning.value)
        assertEquals("the man-hours come up before it goes out", EstimateStatus.DRAFT, status(1))
        vm.sendWithLabor()
        settle { status(1) == EstimateStatus.PROPOSAL_SENT }
        assertTrue(vm.uiState.value.priceLookupAiState is AiTaskState.Idle)
        // An old price on the quote asks first, and Send anyway sends it
        vm.updateEstimateStatus(2, EstimateStatus.PROPOSAL_SENT)
        settle { vm.oldPriceWarning.value != null }
        assertEquals(1, vm.oldPriceWarning.value!!.old.size)
        assertEquals(EstimateStatus.DRAFT, status(2))
        vm.sendWithOldPrices()
        settle { vm.laborWarning.value != null }
        vm.sendWithLabor()
        settle { status(2) == EstimateStatus.PROPOSAL_SENT }
    }

    @Test
    fun fixesFromTheCheckChangeTheQuoteAndTheOpenWindow() = runBlocking {
        val vm = JobSiteViewModel(repo, GeminiAiService(), userRole = com.example.data.CompanyRoles.ADMIN)
        suspend fun settle(done: suspend () -> Boolean) = withTimeout(10_000) {
            while (!done()) { shadowOf(Looper.getMainLooper()).idle(); delay(20) }
        }
        repo.updateLineItem(line(10, 1, cost = 0.0, sku = null).copy(itemName = "Tear out drywall", category = "Demo"))
        vm.checkPricesThenSend(1) {}
        settle { vm.laborWarning.value != null }
        assertTrue(vm.laborWarning.value!!.check.dump != null)
        settle { vm.uiState.value.cloudSyncState.isAdmin }
        vm.addDump(1, vm.laborWarning.value!!.check.dump!!, 200.0, 0.0)
        settle { vm.laborWarning.value!!.check.dump == null }
        assertEquals(200.0, repo.getLineItemsSnapshot(1).single { it.id != 10L }.unitMaterialCost, 0.0)
        vm.useCheckHours(repo.getLineItemsSnapshot(1).single { it.id == 10L }, 6.0)
        settle { vm.laborWarning.value!!.check.hours == 6.0 }
        assertNull("the 0 he typed for hauling is an answer", vm.laborWarning.value!!.check.dump)
        vm.okayHours(repo.getLineItemsSnapshot(1).single { it.id == 10L })
        settle { vm.laborWarning.value!!.check.lines.single { it.item.id == 10L }.okayed }
        // No rates of its own: the company's change. With its own, only this quote's do
        vm.setCheckRate(1, 65.0, 5.0)
        settle { vm.laborWarning.value!!.check.rate == 65.0 }
        assertEquals(65.0, repo.settingsFlow.first().hourlyLaborRate, 0.0)
        repo.setQuoteOwnRates(1, repo.settingsFlow.first())
        vm.setCheckRate(1, 80.0, 0.0)
        settle { vm.laborWarning.value!!.check.rate == 80.0 }
        assertTrue(vm.laborWarning.value!!.check.rateIsThisQuotes)
        assertEquals(65.0, repo.settingsFlow.first().hourlyLaborRate, 0.0)
    }

    @Test
    fun aYesToTheLaborLastsUntilTheQuoteChanges() = runBlocking {
        val vm = JobSiteViewModel(repo, GeminiAiService())
        suspend fun settle(done: suspend () -> Boolean) = withTimeout(10_000) {
            while (!done()) { shadowOf(Looper.getMainLooper()).idle(); delay(20) }
        }
        repo.updateLineItem(line(10, 1, sku = null))
        var shared = 0
        vm.checkPricesThenSend(1) { shared++ }
        settle { vm.laborWarning.value != null }
        vm.dismissLaborWarning()
        assertEquals("going back sends nothing", 0, shared)
        vm.checkPricesThenSend(1) { shared++ }
        settle { vm.laborWarning.value != null }
        vm.sendWithLabor()
        assertEquals(1, shared)
        vm.checkPricesThenSend(1) { shared++ }
        settle { shared == 2 }
        repo.updateLineItem(line(10, 1, sku = null, hours = 9.0))
        vm.checkPricesThenSend(1) { shared++ }
        settle { vm.laborWarning.value != null }
        assertEquals(9.0, vm.laborWarning.value!!.check.hours, 0.001)
        assertEquals(2, shared)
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

    // Budget: 2 boards x $100 = $200 of materials, 10 hours x the $50 a worker costs = $500 of labor (the client pays $100)
    private val won = EstimateEntity(id = 9, projectTitle = "Deck", status = EstimateStatus.WON_IN_PROGRESS.wireValue)

    @Test
    fun receiptsAndClockedHoursComeOutOfTheBudgetWhileTheJobIsOpen() {
        fun cost(est: EstimateEntity, spent: Double? = null, hours: Double = 0.0) = pnl(est, spent, hours).jobRows.single().actualJobCost.toDouble()
        assertEquals(700.0, cost(won), 0.0)
        assertEquals("$50 of $200 used", 700.0, cost(won, spent = 50.0), 0.0)
        assertEquals("$150 left", 150.0, pnl(won, 50.0).jobRows.single().materialVariance.toDouble(), 0.0)
        assertEquals("past the budget", 800.0, cost(won, spent = 300.0), 0.0)
        assertEquals("clocked what was quoted", 700.0, cost(won, hours = 10.0), 0.0)
        val over = pnl(won.copy(), hours = 23.0, crew = 50.0).jobRows.single()
        assertEquals(1350.0, over.actualJobCost.toDouble(), 0.0)
        assertTrue(over.isOverBudget)
        val done = won.copy(status = EstimateStatus.COMPLETED.wireValue)
        assertEquals("finished = what was really spent", 550.0, cost(done, spent = 50.0, hours = 10.0), 0.0)
        assertEquals("nothing logged keeps the budget", 700.0, cost(done), 0.0)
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

    private fun ask(id: String, name: String) = PriceLookupRequest(id, name, "Framing", "each")

    @Test
    fun pricesAskedForTogetherLandOnTheirOwnItems() {
        val asked = listOf(ask("00142891", "2x4x8 Stud"), ask("CUSTOM-AB12", "2x6x8 Stud"), ask("555", "Joist hanger"), ask("777", "Deck screws"))
        fun item(id: String, name: String, cost: Double) = """{"lowes_item_number":"$id","item_name":"$name","unit_cost":$cost,"standard_spec":"","unit":"each"}"""
        // Out of order; one swapped name; one never asked for; one with no price; one left out
        val answer = listOf(
            item("CUSTOM-AB12", "2x6x8 stud", 6.5), item("142891", "2x4x8 Stud", 3.98), item("555", "2x4x8 Stud", 99.0),
            item("999", "Ladder", 200.0), item("777", "Deck screws", 0.0), item("00142891", "2x4x8 Stud", 50.0)
        ).joinToString(prefix = "{\"items\":[", postfix = "]}")
        assertEquals(listOf("CUSTOM-AB12" to 6.5, "00142891" to 3.98), parsePriceResults(answer, asked).map { it.lowesItemNumber to it.unitCost })
        val prompt = pricesTogetherPrompt(asked, "ZIP code 12345")
        assertTrue(asked.all { it.lowesItemNumber in prompt && it.itemName in prompt })
    }
}
