package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.HoursCushion
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.QuoteRates
import com.example.data.SettingsStore
import com.example.domain.EstimateCalculator
import com.example.domain.PlumbingRate
import com.example.domain.RateSwitch
import com.example.domain.TmInvoiceCalculator
import com.example.domain.TmInvoiceOptions
import com.example.ui.RateSwitchDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** $65 an hour, $92 for plumbing, and quotes already made stay where they are. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlumbingRateTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository
    private val old = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0, materialMarkupPct = 0.0, taxRatePct = 0.0)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        runBlocking { repo.updateSettings(old.copy(plumbingLaborRate = PlumbingRate.STARTING)); repo.setHoursCushionPct(0.0) }
    }

    @After
    fun tearDown() = db.close()

    private fun lines(estimateId: Long) = listOf(
        EstimateLineItemEntity(id = estimateId * 10, estimateId = estimateId, category = "Framing", itemName = "Labor: wall", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 10.0),
        EstimateLineItemEntity(id = estimateId * 10 + 1, estimateId = estimateId, category = "Plumbing", itemName = "Labor: rough-in", qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 5.0)
    )

    private suspend fun total(id: Long) =
        EstimateCalculator.calculate(repo.getLineItemsSnapshot(id), repo.getEstimate(id)!!.ratesFor(repo.settingsFlow.first())).grandTotal.toPlainString()

    private suspend fun oldQuote(id: Long, status: EstimateStatus = EstimateStatus.DRAFT, lockedRates: String = "") {
        db.estimateDao().insertEstimate(EstimateEntity(id = id, clientName = "", jobAddress = "", projectTitle = "Old $id", scopeNotes = "", status = status.wireValue, lockedRates = lockedRates))
        db.estimateDao().insertLineItems(lines(id))
    }

    @Test
    fun knowsPlumbingFromTheSectionThenTheName() {
        listOf("Plumbing" to "Anything", "Bath & Shower" to "Install toilet", "General" to "Replace kitchen faucet", "" to "50 gal water heater")
            .forEach { (c, n) -> assertTrue("$c: $n", PlumbingRate.isPlumbing(c, n)) }
        listOf(
            "Demo" to "Remove toilet", "Bath & Shower" to "Toilet paper holder", "General" to "Egress well drain, 4-in pipe, grate and filter fabric",
            "Egress window" to "Egress well drain", "Bath & Shower" to "Tub surround", "Concrete" to "Drain pipe", "Framing" to "2x4 stud"
        ).forEach { (c, n) -> assertFalse("$c: $n", PlumbingRate.isPlumbing(c, n)) }
    }

    @Test
    fun savedNextToTheCushionWhereOlderVersionsSkipIt() {
        val both = QuoteRates.lock(old.copy(plumbingLaborRate = 92.0, hoursCushion = HoursCushion(10.0, mapOf(7L to 4.0))), null, false, 100L)
        assertEquals(92.0, QuoteRates.plumbing(both)!!, 0.0)
        assertEquals(HoursCushion(10.0, mapOf(7L to 4.0)), QuoteRates.cushion(both))
        assertEquals(9, both.split("|").size)
        val alone = QuoteRates.lock(old.copy(plumbingLaborRate = 92.0), null, false, 100L)
        assertTrue(alone, alone.endsWith("|100~0.0~p:92.0"))
        assertEquals(HoursCushion.NONE, QuoteRates.cushion(alone))
        assertNull(QuoteRates.plumbing(QuoteRates.lock(old, null, false, 100L)))
    }

    @Test
    fun theSwitchMovesNewQuotesAndLeavesOldOnesAlone() = runBlocking {
        oldQuote(1)
        oldQuote(2, EstimateStatus.PROPOSAL_SENT)
        oldQuote(3, EstimateStatus.PROPOSAL_SENT, QuoteRates.lock(old, 5L, false, 5L))
        oldQuote(4, lockedRates = QuoteRates.lock(old.copy(hourlyLaborRate = 100.0), null, true, 5L))
        db.estimateDao().insertEstimate(EstimateEntity(id = 5, clientName = "", jobAddress = "", projectTitle = "Empty", scopeNotes = ""))
        val before = (1L..4L).map { total(it) }
        assertEquals("one rate for everything until now", listOf("1125.00", "1125.00", "1125.00", "1500.00"), before)

        assertEquals(setOf(1L, 5L), repo.switchCompanyRate(RateSwitch.NEW).toSet())

        assertEquals(before, (1L..4L).map { total(it) })
        assertEquals(65.0, repo.settingsFlow.first().hourlyLaborRate, 0.0)
        db.estimateDao().insertLineItems(lines(5))
        assertEquals("nothing was on it yet, so it's a new quote", "1110.00", total(5))
        val new = repo.createNewEstimate("New")
        db.estimateDao().insertLineItems(lines(new))
        assertEquals("10 hrs at 65 and 5 at 92", "1110.00", total(new))
        assertEquals("a copy is a new quote", "1110.00", total(repo.duplicateEstimate(1)!!))

        // Sent, it keeps 92 when the plumbing rate changes later, and the company's own copy without one wipes nothing
        repo.updateEstimateStatus(new, EstimateStatus.PROPOSAL_SENT)
        repo.updateSettings(repo.settingsFlow.first().copy(plumbingLaborRate = 120.0))
        repo.updateSettings(repo.settingsFlow.first().copy(plumbingLaborRate = null))
        assertEquals("1110.00", total(new))
        assertEquals(120.0, repo.settingsFlow.first().plumbingLaborRate!!, 0.0)

        // Back to the company's rates by hand: today's, plumbing's too
        repo.setQuoteOwnRates(1, null)
        assertEquals("1250.00", total(1))
    }

    @Test
    fun hourlyInvoicePutsPlumbingOnItsOwnLine() {
        val hour = 3_600_000L
        fun punch(id: Long, start: Long, hours: Long, note: String) =
            LaborEntryEntity(id = id, estimateId = 1, workerUid = "a", workerName = "Al", startedAt = start, endedAt = start + hours * hour, note = note)
        val day = 1_800_000_000_000L
        val punches = listOf(punch(1, day, 3, "Framing"), punch(2, day + 3 * hour, 2, "Plumbing"))
        val options = TmInvoiceOptions(invoiceNumber = "X", laborRatePerHour = 65.0, materialMarkupPct = 0.0, plumbingRatePerHour = 92.0)
        val inv = TmInvoiceCalculator.build(punches, emptyList(), options)
        assertEquals("379.00", inv.laborTotal.toPlainString())
        assertEquals(listOf("Al", "Al, plumbing"), inv.laborLines.map { it.worker })
        assertEquals("325.00", TmInvoiceCalculator.build(punches, emptyList(), options.copy(plumbingRatePerHour = null)).laborTotal.toPlainString())
    }

    @Test
    fun asksAnAdminOnceAndOnlyAtTheOldRate() {
        assertTrue(RateSwitch.offer(old, isAdmin = true, keptOld = false))
        assertFalse(RateSwitch.offer(old, isAdmin = false, keptOld = false))
        assertFalse(RateSwitch.offer(old, isAdmin = true, keptOld = true))
        assertFalse(RateSwitch.offer(old.copy(hourlyLaborRate = 65.0), isAdmin = true, keptOld = false))
        var switched = 0
        compose.setContent { RateSwitchDialog(92.0, onSwitch = { switched++ }, onKeep = {}) }
        compose.onNodeWithTag("rate_switch_yes").performClick()
        assertEquals(1, switched)
    }
}
