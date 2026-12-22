package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.LaborEntryEntity

/**
 * Hours clocked onto a change order. The form is filed first, then people clock into it: the punch's task is
 * "CO-2 · Move the outlet", and those hours fill in the form's labor.
 */
object ChangeOrderClock {
    const val LABOR_ITEM = "Clocked labor"
    private val CO_TASK = Regex("""^CO-\d+\b""", RegexOption.IGNORE_CASE)

    fun taskFor(co: ChangeOrderEntity): String = "${co.coNumber} · ${co.title.replace("—", "-").trim()}".take(80)

    /** "CO-2" for a punch on change order 2, null for regular work. */
    fun coNumberOf(note: String): String? = CO_TASK.find(note.trim())?.value?.uppercase()

    fun hours(co: ChangeOrderEntity, labor: List<LaborEntryEntity>, nowMs: Long): Double = JobActuals.clockedHours(
        labor.filter { it.estimateId == co.estimateId && coNumberOf(it.note) == co.coNumber.trim().uppercase() }, nowMs
    )

    /** Puts the clocked hours on the form. Labor somebody typed in themselves is left alone. */
    fun withClockedLabor(items: List<ChangeOrderItem>, hours: Double): List<ChangeOrderItem> {
        val rounded = Math.round(hours * 100.0) / 100.0
        val existing = items.indexOfFirst { it.itemName == LABOR_ITEM }
        return when {
            rounded <= 0.0 -> items
            existing >= 0 -> items.mapIndexed { i, item -> if (i == existing) item.copy(laborHours = rounded) else item }
            items.any { it.laborHours > 0.0 } -> items
            else -> items + ChangeOrderItem(category = "Labor", itemName = LABOR_ITEM, qty = 1.0, unit = "job", laborHours = rounded)
        }
    }
}
