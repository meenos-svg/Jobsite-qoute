package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.domain.PastJobs
import com.example.ui.laborTaskOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PastJobsTest {
    private val hour = 3_600_000L
    private var nextId = 100L

    private fun line(job: Long, name: String, qty: Double, unit: String, hours: Double, category: String = "Demo", cost: Double = 0.0) =
        EstimateLineItemEntity(id = nextId++, estimateId = job, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours)

    private fun job(id: Long, title: String, status: String = "completed", tm: Boolean = false) =
        EstimateEntity(id = id, projectTitle = title, status = status, isTimeAndMaterials = tm)

    private fun punch(job: Long, hours: Double, task: String = "") =
        LaborEntryEntity(id = nextId++, estimateId = job, workerUid = "w", workerName = "W", startedAt = 0, endedAt = (hours * hour).toLong(), note = task)

    private val quoted = line(1, "Tear out and dispose of existing drywall", 550.0, "sq ft", 7.5)

    private fun find(jobs: List<EstimateEntity>, lines: List<EstimateLineItemEntity>, punches: List<LaborEntryEntity>, receipts: List<JobReceiptEntity> = emptyList(), quote: List<EstimateLineItemEntity> = listOf(quoted)) =
        PastJobs.find(1, quote, jobs + job(1, "New", "draft"), lines + quote, emptyList(), punches, receipts, 100 * hour, ::laborTaskOf)

    @Test
    fun usesThePaceOfTheSameWorkOnAFinishedJob() {
        val r = find(
            listOf(job(2, "Smith bath")), listOf(line(2, "Tear out drywall", 200.0, "sq ft", 3.0, cost = 0.5)), listOf(punch(2, 5.0)),
            listOf(JobReceiptEntity(estimateId = 2, vendorName = "Lowe's", totalAmount = 130.0))
        )
        val past = r.lines.getValue(quoted.id)
        assertEquals("200 sq ft in 5 hrs is 13.75 for 550", 13.8, past.hours, 0.001)
        assertEquals(listOf("Smith bath"), past.jobs)
        assertTrue(past.isSlowerThan(7.5))
        assertFalse("one job is only a hint", past.provesShort(7.5))
        val smith = r.similar.single()
        assertEquals("100.00", smith.quotedMaterials.toPlainString())
        assertEquals("130.00", smith.receipts!!.toPlainString())
    }

    @Test
    fun poolsJobsByHowMuchWorkEachDid() {
        val r = find(
            listOf(job(2, "A"), job(3, "B")),
            listOf(line(2, "Tear out drywall", 100.0, "sq ft", 1.0), line(3, "Tear out drywall", 300.0, "sq ft", 4.0)),
            listOf(punch(2, 2.0), punch(3, 6.0))
        )
        val past = r.lines.getValue(quoted.id)
        assertEquals(11.0, past.hours, 0.001)
        assertTrue(past.provesShort(7.5))
        assertEquals(1.6, r.ratio!!, 0.001)
    }

    @Test
    fun pickedWorkBeatsTheWholeJobsAverage() {
        val lines = listOf(line(2, "Tear out drywall", 550.0, "sq ft", 5.0), line(2, "Hang drywall", 550.0, "sq ft", 10.0, category = "Drywall"))
        val picked = find(listOf(job(2, "A")), lines, listOf(punch(2, 10.0, "Demolition"), punch(2, 10.0, "Drywall"))).lines.getValue(quoted.id)
        assertEquals(10.0, picked.hours, 0.001)
        assertTrue(picked.measured)
        val blank = find(listOf(job(2, "A")), lines, listOf(punch(2, 10.0, "Demolition"), punch(2, 10.0))).lines.getValue(quoted.id)
        assertEquals("20 clocked for 15 quoted", 6.7, blank.hours, 0.001)
        assertFalse(blank.measured)
    }

    @Test
    fun leavesOutJobsThatProveNothing() {
        val same = { id: Long -> line(id, "Tear out drywall", 200.0, "sq ft", 10.0) }
        val r = find(
            listOf(job(2, "Barely clocked"), job(3, "Still going", "won_in_progress"), job(4, "Hourly", tm = true), job(5, "Lost", "denied"), job(6, "No clock")),
            (2L..6L).map(same), (2L..5L).map { punch(it, if (it == 2L) 3.0 else 20.0) }
        )
        assertEquals(listOf("Barely clocked"), r.similar.map { it.title })
        assertTrue(r.similar.single().clockLooksShort)
        assertNull(r.ratio)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun differentWorkAndLumpsDontMatch() {
        val r = find(
            listOf(job(2, "A")),
            listOf(line(2, "Hang drywall", 200.0, "sq ft", 5.0, category = "Drywall"), line(2, "Tear out drywall", 1.0, "job", 5.0, category = "Drywall")),
            listOf(punch(2, 12.0))
        )
        assertTrue(r.similar.isEmpty() && r.lines.isEmpty())
        val lump = line(1, "Labor: framing", 1.0, "each", 8.0, category = "Framing")
        assertTrue(find(listOf(job(2, "A")), listOf(line(2, "Labor: framing", 1.0, "each", 4.0, category = "Framing")), listOf(punch(2, 9.0)), quote = listOf(lump)).lines.isEmpty())
        val tub = line(1, "Tear out old tub", 1.0, "each", 1.0)
        assertEquals(3.0, find(listOf(job(2, "A")), listOf(line(2, "Tear out old tub", 1.0, "each", 2.0)), listOf(punch(2, 3.0)), quote = listOf(tub)).lines.getValue(tub.id).hours, 0.001)
    }
}
