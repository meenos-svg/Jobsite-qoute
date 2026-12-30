package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.zip.CRC32

/**
 * Knows whether the written Scope of Work still matches the quote's line items.
 *
 * When the scope is written (by the AI or saved by hand), a fingerprint of the line items is kept
 * as a hidden last line of the scope text: `⟦items:XXXXXXXX⟧`. It travels with the scope text through
 * the database and cloud sync, so no new field is needed. Every place that shows the scope uses
 * [forDisplay], which removes that line.
 */
object ScopeFreshness {

    private val markerRegex = Regex("""\n?⟦items:([0-9a-f]{8})⟧\s*$""")
    private val totalDaysRegex = Regex("""^(\s*• Total: about )(\d+)( working days?)\s*$""")

    private val phaseDaysRegex = Regex("""^(\s*• .+: )(\d+(?:\.\d+)?) working days?\s*$""")

    /** Fingerprint of what the scope depends on: each line's name, quantity, unit, labor and price. */
    fun fingerprint(items: List<EstimateLineItemEntity>): String {
        val text = items.sortedBy { it.id }.joinToString("\n") {
            listOf(
                it.itemName.trim().lowercase(),
                it.qty.toString(),
                it.unit.trim().lowercase(),
                it.laborHours.toString(),
                it.unitMaterialCost.toString(),
                it.hiddenInClientProposal.toString()
            ).joinToString("|")
        }
        val crc = CRC32().apply { update(text.toByteArray(Charsets.UTF_8)) }
        return crc.value.toString(16).padStart(8, '0')
    }

    /** The fingerprint saved with this scope, or null if the scope was written before tracking existed. */
    fun savedFingerprint(narrative: String): String? =
        markerRegex.find(narrative)?.groupValues?.get(1)

    /** Scope text without the hidden fingerprint line. */
    fun strip(narrative: String): String = narrative.replace(markerRegex, "").trimEnd()

    /** Scope text with the fingerprint of these line items as its hidden last line. */
    fun stamp(narrative: String, items: List<EstimateLineItemEntity>): String {
        val clean = strip(narrative)
        if (clean.isBlank()) return ""
        return "$clean\n⟦items:${fingerprint(items)}⟧"
    }

    /**
     * True when there is a written scope and the line items changed since it was written.
     * A scope with no fingerprint (written before this check existed) counts as out of date.
     */
    fun isStale(narrative: String, items: List<EstimateLineItemEntity>): Boolean {
        if (strip(narrative).isBlank()) return false
        val saved = savedFingerprint(narrative) ?: return true
        return saved != fingerprint(items)
    }

    /**
     * Scope text ready to show or print: fingerprint removed, the timeline total raised if the labor on the quote now
     * needs more days than the scope says, and the phases above it made to add up to that total.
     */
    fun forDisplay(narrative: String, totalLaborHours: Double): String {
        val minDays = ProposalTimeline.minimumWorkingDays(totalLaborHours)
        val lines = strip(narrative).lines().toMutableList()
        lines.indices.forEach { at ->
            val m = totalDaysRegex.find(lines[at]) ?: return@forEach
            val total = maxOf(m.groupValues[2].toIntOrNull() ?: return@forEach, minDays)
            lines[at] = "${m.groupValues[1]}${ProposalTimeline.formatDays(total.toDouble())}"
            val phases = (at - 1 downTo 0).takeWhile { phaseDaysRegex.matches(lines[it]) }.reversed()
            val found = phases.map { phaseDaysRegex.find(lines[it])!! }
            ProposalTimeline.spread(found.map { it.groupValues[2].toDouble() }, total).forEachIndexed { i, days ->
                lines[phases[i]] = found[i].groupValues[1] + ProposalTimeline.formatDays(days)
            }
        }
        return lines.joinToString("\n")
    }
}
