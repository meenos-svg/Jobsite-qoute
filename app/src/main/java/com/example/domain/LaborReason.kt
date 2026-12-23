package com.example.domain

import java.util.Locale
import kotlin.math.abs

/**
 * How a line's labor hours were figured, as short math: "34 studs x 5 min + 20 min layout". It keeps the [hours] and
 * [qty] it was figured for, so once either changes on the line it stops passing for the reason behind the new number.
 */
data class LaborReason(val steps: String, val hours: Double, val qty: Double, val fromPriceBook: Boolean = false) {

    /** What to show under a line. [check] = something doesn't line up and is worth a look. */
    data class Shown(val text: String, val check: Boolean = false)

    fun explain(lineHours: Double, lineQty: Double): Shown {
        val who = if (fromPriceBook) "Your Price Book" else "The AI"
        val qtyMoved = abs(lineQty - qty) > SAME
        if (abs(lineHours - hours) > SAME) {
            val scaled = qtyMoved && qty > 0.0 && abs(lineHours - hours * lineQty / qty) <= SAME
            return if (scaled) Shown("$steps = ${n(hours)} hrs for ${n(qty)}, scaled to ${n(lineQty)} = ${n(lineHours)} hrs")
            else Shown("Hours were changed to ${n(lineHours)}. $who had ${n(hours)}: $steps")
        }
        val total = LaborMath.hours(steps)
        val math = when {
            total == null -> Shown("$steps (${n(hours)} hrs)")
            abs(total - hours) <= SAME -> Shown("$steps = ${n(hours)} hrs")
            abs(total - hours) <= maxOf(0.1, hours * 0.1) -> Shown("$steps = ${n(total)} hrs, rounded to ${n(hours)}")
            else -> Shown("$steps adds up to ${n(total)} hrs, but the line says ${n(hours)}. Check it.", check = true)
        }
        return if (qtyMoved) Shown("${math.text} These hours are for ${n(qty)}, the quantity is ${n(lineQty)} now.", check = true) else math
    }

    companion object {
        private const val SAME = 0.006
        const val MAX_STEPS = 160

        /** From the AI's own words, or null when it gave none. */
        fun fromAi(steps: String, hours: Double, qty: Double): LaborReason? {
            val clean = steps.replace(Regex("\\s+"), " ").trim().trimEnd('.').replace(ANSWER, "").take(MAX_STEPS).trim()
            return if (clean.isEmpty() || clean.equals("null", ignoreCase = true) || hours <= 0.0) null else LaborReason(clean, hours, qty)
        }

        /** Hours that are a Price Book item's own labor times the quantity. */
        fun fromPriceBook(hoursEach: Double, qty: Double, unit: String): LaborReason? =
            if (hoursEach <= 0.0 || qty <= 0.0) null
            else LaborReason("${n(qty)} ${unit.trim().ifBlank { "each" }} x ${n(hoursEach * 60)} min", hoursEach * qty, qty, fromPriceBook = true)

        /** "= 3.2 hrs" on the end repeats the line's own hours. */
        private val ANSWER = Regex("""\s*(=|≈)\s*[\d.,]+\s*(min|mins|minutes|hr|hrs|hour|hours|h)?\s*$""", RegexOption.IGNORE_CASE)

        private fun n(v: Double) = EstimateCalculator.formatDecimal(v)
    }
}

/** Adds up "34 studs x 5 min + 20 min layout", so the app can tell when the AI's steps don't match its hours. */
object LaborMath {
    private val PLUS = Regex("""\s*\+\s*""")
    private val TIMES = Regex("""\s+(?:x|×|\*|@|at)\s+""", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("""^(\d+(?:\.\d+)?|\.\d+)(?![\d./])""")
    private val TIME = Regex("""^(\d+(?:\.\d+)?|\.\d+)\s*(minutes|minute|mins|min|hours|hour|hrs|hr|h|m)\b""")

    /** Null when it isn't written in a way that can be added up. */
    fun hours(steps: String): Double? {
        val text = steps.lowercase(Locale.US).replace(Regex("""(?<=\d),(?=\d{3})"""), "")
        return text.split(PLUS).sumOf { minutes(it.trim()) ?: return null } / 60.0
    }

    /** One step: counts times exactly one length of time. */
    private fun minutes(step: String): Double? {
        var times = 0
        val product = step.split(TIMES).fold(1.0) { sofar, part ->
            val time = TIME.find(part.trim())
            if (time != null) {
                times++
                sofar * time.groupValues[1].toDouble() * (if (time.groupValues[2].startsWith("h")) 60.0 else 1.0)
            } else {
                sofar * (NUMBER.find(part.trim())?.groupValues?.get(1)?.toDouble() ?: return null)
            }
        }
        return product.takeIf { times == 1 }
    }
}
