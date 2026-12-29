package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.LaborEntryEntity
import java.util.Locale

/**
 * A finished job's estimated hours next to what was clocked. People clock into a job and may pick the kind of work, never
 * a single item, so this goes no finer than that: clocked hours stay under what was picked and are never shared out.
 */
object LaborCheck {
    const val NOT_PICKED = "No kind of work picked"

    data class Row(val name: String, val estimated: Double, val clocked: Double) {
        val difference: Double get() = clocked - estimated
    }

    data class Result(val estimated: Double, val clocked: Double, val rows: List<Row>) {
        val difference: Double get() = clocked - estimated
        fun rowFor(category: String): Row? = rows.firstOrNull { sameWork(it.name) == sameWork(category.ifBlank { "General" }) }
        val notPicked: Double get() = rows.firstOrNull { it.name == NOT_PICKED }?.clocked ?: 0.0
        /** False when nobody picked a kind of work, so there's only the whole job to compare. */
        val hasKinds: Boolean get() = rows.any { it.clocked > 0.0 && it.name != NOT_PICKED }
    }

    /** Clock choices that go by another name on a quote. */
    private val SAME_WORK = mapOf("paint" to "painting", "demolition" to "demo")

    /** One name for a kind of work, however it was written on the quote or the clock. */
    fun sameWork(name: String): String = name.trim().lowercase(Locale.US).let { SAME_WORK[it] ?: it }

    /** [taskOf] reads the kind of work off a punch. Null when there's nothing to compare. */
    fun forJob(
        lines: List<EstimateLineItemEntity>,
        changeOrders: List<ChangeOrderEntity>,
        punches: List<LaborEntryEntity>,
        nowMs: Long,
        taskOf: (LaborEntryEntity) -> String
    ): Result? {
        val names = linkedMapOf<String, String>()
        val estimated = mutableMapOf<String, Double>()
        val clocked = mutableMapOf<String, Double>()
        fun key(name: String): String = sameWork(name).also { names.putIfAbsent(it, name.trim()) }

        lines.filter { it.laborHours.isFinite() && it.laborHours > 0.0 }
            .forEach { estimated.merge(key(it.category.ifBlank { "General" }), it.laborHours, Double::plus) }

        val done = punches.filter { !it.isRunning }
        val punchedOrders = done.mapNotNull { ChangeOrderClock.coNumberOf(it.note) }.toSet()
        changeOrders.filter { it.isApproved }.forEach { co ->
            val number = co.coNumber.trim().uppercase(Locale.US)
            co.items().filter { it.laborHours.isFinite() && it.laborHours > 0.0 }.forEach { item ->
                // Nobody clocked onto this change order, so its work is in with the rest
                estimated.merge(key(if (number in punchedOrders) number else item.category.ifBlank { "General" }), item.laborHours, Double::plus)
            }
        }
        done.forEach { p ->
            clocked.merge(key(ChangeOrderClock.coNumberOf(p.note) ?: taskOf(p).ifBlank { NOT_PICKED }), p.hours(nowMs), Double::plus)
        }

        val totalEstimated = estimated.values.sum()
        val totalClocked = clocked.values.sum()
        if (totalEstimated <= 0.0 || totalClocked <= 0.0) return null
        val rows = names.map { (k, name) -> Row(name, estimated[k] ?: 0.0, clocked[k] ?: 0.0) }
            .filter { it.estimated > 0.0 || it.clocked > 0.0 }
            .sortedWith(compareBy<Row> { it.name == NOT_PICKED }.thenByDescending { maxOf(it.estimated, it.clocked) })
        return Result(totalEstimated, totalClocked, rows)
    }
}
