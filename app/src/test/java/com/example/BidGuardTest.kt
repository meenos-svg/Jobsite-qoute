package com.example

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.InvoiceEntity
import com.example.data.LaborEntryEntity
import com.example.domain.BidGuard
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.TmInvoiceCalculator
import com.example.domain.TmInvoiceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class BidGuardTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    private val job = EstimateEntity(id = 1, projectTitle = "Back deck", status = EstimateStatus.WON_IN_PROGRESS.wireValue)

    /** One punch never counts for more than 24 hours, so long totals are split into days. */
    private fun punch(hours: Double, note: String = "", running: Boolean = false): List<LaborEntryEntity> =
        generateSequence(hours) { it - 20.0 }.takeWhile { it > 0.0 }.mapIndexed { i, left ->
            val end = now - i * 24 * hour
            LaborEntryEntity(
                estimateId = 1, workerUid = "a", workerName = "Mike", note = note,
                startedAt = end - (minOf(left, 20.0) * hour).toLong(), endedAt = if (running) null else end
            )
        }.toList()

    private fun alerts(
        labor: List<LaborEntryEntity>, est: EstimateEntity = job, cos: List<ChangeOrderEntity> = emptyList(), quoted: Double = 40.0, answered: Int = 0
    ) = BidGuard.hoursAlerts(listOf(est), labor, cos, mapOf(1L to quoted), mapOf(1L to answered), now)

    @Test
    fun asksNearTheBidAndCountsRunningClocks() {
        assertTrue(alerts(punch(31.9)).isEmpty())
        assertTrue(alerts(punch(32.0)).single().askAboutExtra)
        assertTrue(alerts(punch(30.0) + punch(3.0, running = true)).single().askAboutExtra)
        assertEquals(3.0, alerts(punch(43.0)).single().over, 1e-6)
    }

    @Test
    fun noStaysQuietUntilAnotherTenthIsUsed() {
        assertTrue(alerts(punch(35.0), answered = 8).isEmpty())
        assertTrue(alerts(punch(36.0), answered = 8).single().askAboutExtra)
    }

    @Test
    fun jobsWithNoBidOrNotRunningAreLeftAlone() {
        val labor = punch(60.0)
        assertTrue(alerts(labor, job.copy(isTimeAndMaterials = true)).isEmpty())
        assertTrue(alerts(labor, job.copy(projectTitle = EstimateEntity.TM_TITLE_PREFIX + "Smith")).isEmpty())
        assertTrue(alerts(labor, job.copy(status = EstimateStatus.COMPLETED.wireValue)).isEmpty())
        assertTrue(alerts(labor, quoted = 0.0).isEmpty())
    }

    @Test
    fun hoursOnAnUnapprovedChangeOrderAreKeptApart() {
        val co = ChangeOrderEntity(id = 9, estimateId = 1, coNumber = "CO-1", title = "Move the outlet")
        val labor = punch(30.0) + punch(6.0, note = "CO-1 · Move the outlet")
        val waiting = alerts(labor, cos = listOf(co)).single()
        assertEquals(30.0, waiting.clocked, 1e-6)
        assertEquals(listOf(BidGuard.Unapproved("CO-1", 6.0)), waiting.unapproved)
        assertTrue(!waiting.askAboutExtra)
        // Approved: its hours are in the quoted number too, so they count with the rest
        assertTrue(alerts(labor, cos = listOf(co.copy(status = "approved")), quoted = 46.0).isEmpty())
    }

    private fun invoice(hours: Double, periodStart: Long? = null) = TmInvoiceCalculator.build(
        punch(hours), emptyList(),
        TmInvoiceOptions(invoiceNumber = "INV-2", laborRatePerHour = 100.0, materialMarkupPct = 0.0, periodStartMs = periodStart), now
    )
    private fun saved(number: String, total: Double, issued: Long, periodStart: Long? = 1L) =
        InvoiceEntity(id = issued, estimateId = 1, invoiceNumber = number, issuedAt = issued, periodStartMs = periodStart, total = total)
    private val agreed = JobChangeOrdersSummary(originalBidTotal = BigDecimal("4000.00"), approvedGrandTotalDelta = BigDecimal("500.00"))

    @Test
    fun invoiceOverTheBidPlusApprovedChangeOrdersWarns() {
        assertNull(BidGuard.overBid(job, invoice(45.0), emptyList(), agreed))
        assertEquals(BigDecimal("100.00"), BidGuard.overBid(job, invoice(46.0), emptyList(), agreed)!!.over)
        assertNull(BidGuard.overBid(job.copy(isTimeAndMaterials = true), invoice(46.0), emptyList(), agreed))
        assertNull(BidGuard.overBid(job, invoice(46.0), emptyList(), JobChangeOrdersSummary()))
    }

    @Test
    fun earlierInvoicesCountOnce() {
        val earlier = listOf(saved("INV-0", 900.0, 1), saved("INV-1", 3000.0, 2, periodStart = null), saved("INV-1B", 1000.0, 3))
        // An all-time invoice already covers what came before it
        assertNull(BidGuard.overBid(job, invoice(45.0), earlier, agreed))
        // 3000 all-time + 1000 after it + 1000 now
        val week = BidGuard.overBid(job, invoice(10.0, periodStart = 1L), earlier, agreed)!!
        assertEquals(BigDecimal("5000.00"), week.billed)
        // Saving the same invoice again replaces it
        assertNull(BidGuard.overBid(job, invoice(10.0, periodStart = 1L), listOf(saved("inv-2", 4000.0, 1)), agreed))
    }
}
