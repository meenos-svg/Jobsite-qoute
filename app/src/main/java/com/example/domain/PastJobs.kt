package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What finished jobs really took, held up against a quote being priced. It only uses the contractor's own jobs, always
 * says how many a number rests on, and never changes a quote: the hours it finds are there to take or leave.
 */
object PastJobs {

    /** A finished job with clocked hours. [quotedMaterials] is before markup; [receipts] is null when none were saved. */
    data class Job(
        val id: Long,
        val title: String,
        val quotedHours: Double,
        val clockedHours: Double,
        val quotedMaterials: BigDecimal,
        val receipts: BigDecimal?
    ) {
        /** So few hours were clocked that some of the work can't have been. It proves nothing about how long work takes. */
        val clockLooksShort: Boolean get() = clockedHours < quotedHours * SHORT_CLOCK
    }

    /**
     * How long a line's work took before. [hours] is that pace at this line's quantity. [measured] = the crew picked this
     * kind of work when clocking in; otherwise it's the line's share of the whole job's hours.
     */
    data class LineHistory(val hours: Double, val jobs: List<String>, val measured: Boolean) {
        fun isSlowerThan(quoted: Double): Boolean = hours > quoted * CLOSE

        /** Slower on more than one job. A single job is a hint, not a pattern. */
        fun provesShort(quoted: Double): Boolean = jobs.size >= 2 && isSlowerThan(quoted)
    }

    /** [similar] = finished jobs with mostly the same kinds of work, closest first. [lines] is by line id. */
    data class Result(val similar: List<Job> = emptyList(), val lines: Map<Long, LineHistory> = emptyMap()) {
        private val counted get() = similar.filter { !it.clockLooksShort }
        val jobCount: Int get() = counted.size
        /** Clocked ÷ quoted hours over all the similar jobs. Null with none to go by. */
        val ratio: Double? get() = counted.takeIf { it.isNotEmpty() }?.let { jobs -> jobs.sumOf { it.clockedHours } / jobs.sumOf { it.quotedHours } }
    }

    /** Under half the quoted hours is far likelier a clock nobody started than a crew twice as fast as the quote. */
    private const val SHORT_CLOCK = 0.5
    /** Hours within this much of each other count as the same. */
    private const val CLOSE = 1.05
    /** How much of the work has to be the same kind for a job to be "like this one". */
    private const val ALIKE = 0.5
    private const val MAX_SIMILAR = 4

    private class Finished(val job: Job, val lines: List<EstimateLineItemEntity>, val check: LaborCheck.Result, val doneMs: Long, val spots: Map<Long, RoomPace.Spot>)

    fun find(
        quoteId: Long,
        quoteLines: List<EstimateLineItemEntity>,
        estimates: List<EstimateEntity>,
        allLines: List<EstimateLineItemEntity>,
        changeOrders: List<ChangeOrderEntity>,
        punches: List<LaborEntryEntity>,
        receipts: List<JobReceiptEntity>,
        nowMs: Long,
        taskOf: (LaborEntryEntity) -> String,
        /** What the contractor picked for a line's room and coats, on any job. */
        picks: Map<Long, RoomPace.Pick> = emptyMap()
    ): Result {
        val linesBy = allLines.groupBy { it.estimateId }
        val ordersBy = changeOrders.filter { it.isApproved }.groupBy { it.estimateId }
        val punchesBy = punches.groupBy { it.estimateId }
        val receiptsBy = receipts.groupBy { it.estimateId }
        val finished = estimates
            .filter { it.id != quoteId && JobActuals.isFinished(it) && !it.isTimeAndMaterials && it.estimateStatus() != EstimateStatus.DENIED }
            .mapNotNull { est ->
                val mine = punchesBy[est.id].orEmpty()
                val lines = linesBy[est.id].orEmpty()
                val orders = ordersBy[est.id].orEmpty()
                val check = LaborCheck.forJob(lines, orders, mine, nowMs, taskOf) ?: return@mapNotNull null
                val priced = lines + orders.flatMap { co -> co.items().map { it.toEstimateLineItemEntity(est.id) } }
                val job = Job(
                    est.id, est.projectTitle.ifBlank { est.clientName.ifBlank { est.jobAddress.ifBlank { "Untitled job" } } },
                    check.estimated, check.clocked, EstimateCalculator.calculate(priced, GlobalSettings()).materialSubtotal,
                    receiptsBy[est.id]?.fold(BigDecimal.ZERO) { sum, r -> sum + BigDecimal.valueOf(r.totalAmount.coerceAtLeast(0.0)) }
                        ?.setScale(2, RoundingMode.HALF_UP)?.takeIf { it.signum() > 0 }
                )
                Finished(job, lines, check, mine.maxOf { it.endedAt ?: it.startedAt }, RoomPace.spots(lines, est.projectTitle, est.scopeNotes, picks))
            }
            .sortedByDescending { it.doneMs }

        val quoteMix = mix(quoteLines)
        val similar = finished.map { it to alike(quoteMix, mix(it.lines)) }.filter { it.second >= ALIKE }
            .sortedByDescending { it.second }.take(MAX_SIMILAR).map { it.first.job }
        val usable = finished.filter { !it.job.clockLooksShort }
        val quote = estimates.firstOrNull { it.id == quoteId }
        val spots = RoomPace.spots(quoteLines, quote?.projectTitle.orEmpty(), quote?.scopeNotes.orEmpty(), picks)
        return Result(similar, quoteLines.mapNotNull { line -> history(line, usable, spots[line.id])?.let { line.id to it } }.toMap())
    }

    private fun history(line: EstimateLineItemEntity, jobs: List<Finished>, spot: RoomPace.Spot?): LineHistory? {
        val unit = DuplicateLineItemChecker.normalizeUnit(line.unit)
        if (!line.qty.isFinite() || line.qty <= 0.0 || line.laborHours <= 0.0 || unit in NO_PACE) return null
        // "Labor: framing, 1 each" is a lump: the next one can be any size
        if (unit in PIECES && LUMP.containsMatchIn(line.itemName)) return null
        val wanted = DuplicateLineItemChecker.Candidate(line)
        var qty = 0.0
        var hours = 0.0
        var measured = true
        val titles = mutableListOf<String>()
        for (f in jobs) {
            val same = f.lines.filter {
                it.laborHours.isFinite() && it.laborHours > 0.0 && it.qty.isFinite() && it.qty > 0.0 &&
                    DuplicateLineItemChecker.normalizeUnit(it.unit) == unit &&
                    // A bedroom says nothing about how long a bathroom takes
                    RoomPace.samePace(spot, f.spots[it.id]) &&
                    DuplicateLineItemChecker.compare(wanted, DuplicateLineItemChecker.Candidate(it)) != null
            }
            if (same.isEmpty()) continue
            // Only trust the kinds of work people picked when nearly every hour on the job has one
            val picked = f.check.notPicked <= f.check.clocked * 0.1
            val fromKind = same.map { l ->
                f.check.rowFor(l.category)?.takeIf { picked && it.clocked >= it.estimated * SHORT_CLOCK && it.estimated > 0.0 }?.let { it.clocked / it.estimated }
            }
            val whole = f.check.clocked / f.check.estimated
            same.forEachIndexed { i, l -> hours += l.laborHours * (fromKind[i] ?: whole); qty += l.qty }
            if (fromKind.any { it == null }) measured = false
            titles += f.job.title
        }
        if (titles.isEmpty()) return null
        // To the tenth, but never down to nothing on a small line
        val raw = hours / qty * line.qty
        return LineHistory(if (raw >= 0.5) Math.round(raw * 10) / 10.0 else Math.ceil(raw * 100) / 100.0, titles, measured)
    }

    /** Each kind of work's share of the labor hours. */
    private fun mix(lines: List<EstimateLineItemEntity>): Map<String, Double> {
        val work = lines.filter { it.laborHours.isFinite() && it.laborHours > 0.0 }
        val total = work.sumOf { it.laborHours }
        return work.groupBy { LaborCheck.sameWork(it.category.ifBlank { "General" }) }.mapValues { (_, l) -> l.sumOf { it.laborHours } / total }
    }

    private fun alike(a: Map<String, Double>, b: Map<String, Double>): Double = a.entries.sumOf { (kind, share) -> minOf(share, b[kind] ?: 0.0) }

    internal fun percent(ratio: Double): Int = Math.round((ratio - 1.0) * 100.0).toInt()

    /** Sold by time or as a lump, so there's no size to measure a pace by. */
    private val NO_PACE = setOf("hr", "hrs", "hour", "hours", "day", "days", "job", "lot", "lump", "lump sum", "ls", "allowance")
    private val PIECES = setOf("each", "ea")
    private val LUMP = Regex("""\blabor\b""", RegexOption.IGNORE_CASE)
}
