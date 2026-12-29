package com.example.domain

import com.example.data.CloudCompanyFinancialRecord
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A purchase that belongs to the business and not to a job: tools, blades, truck stuff. */
data class OverheadReceipt(val id: String, val vendor: String, val date: String, val amount: BigDecimal, val notes: String) {
    val yearMonth: String get() = date.take(7)
}

/**
 * Overhead receipts live with the company's admin-only financial records (record type "overhead"), so crew can't read
 * them and the database rules don't change. The id carries the purchase day: overhead_receipt_2026-12-29_1798568772265.
 */
object OverheadReceipts {
    const val ID_PREFIX = "overhead_receipt_"
    private val ID = Regex("^$ID_PREFIX(\\d{4}-\\d{2}-\\d{2})_\\d+$")

    fun isReceipt(record: CloudCompanyFinancialRecord): Boolean = record.id.startsWith(ID_PREFIX)

    fun record(vendor: String, date: String, amount: Double, notes: String, nowMs: Long): CloudCompanyFinancialRecord =
        CloudCompanyFinancialRecord(
            id = "$ID_PREFIX${isoDay(date, nowMs)}_$nowMs",
            recordType = CloudCompanyFinancialRecord.RECORD_TYPE_OVERHEAD,
            title = vendor.trim().ifBlank { "Supply Receipt" },
            monthlyOverheadCost = amount,
            notes = notes.trim()
        )

    /** Newest purchase first. */
    fun list(records: List<CloudCompanyFinancialRecord>): List<OverheadReceipt> = records.mapNotNull { r ->
        val day = ID.matchEntire(r.id)?.groupValues?.get(1) ?: return@mapNotNull null
        OverheadReceipt(r.id, r.title, day, BigDecimal.valueOf(r.monthlyOverheadCost).setScale(2, RoundingMode.HALF_UP), r.notes)
    }.sortedByDescending { it.id }

    /** Receipts print the day every which way. Anything unreadable counts as today. */
    fun isoDay(raw: String, nowMs: Long): String {
        val text = raw.trim()
        val iso = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(text)?.groupValues?.let { Triple(it[1], it[2], it[3]) }
        val us = Regex("^(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4}|\\d{2})(?!\\d)").find(text)?.groupValues
            ?.let { Triple(if (it[3].length == 2) "20${it[3]}" else it[3], it[1], it[2]) }
        val (y, m, d) = iso ?: us ?: return today(nowMs)
        if (m.toInt() !in 1..12 || d.toInt() !in 1..31) return today(nowMs)
        return String.format(Locale.US, "%s-%02d-%02d", y, m.toInt(), d.toInt())
    }

    private fun today(nowMs: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
}
