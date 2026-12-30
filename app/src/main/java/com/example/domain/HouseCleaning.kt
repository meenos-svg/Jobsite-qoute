package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * A cleaner at the end of the job, so Phillip isn't the one mopping (30 Dec 2026). The hours go by how much there is to
 * clean and how dusty the work was, and are charged at the quote's labor rate like any other hours. The supplies go on the
 * same line, so the customer sees one price for cleaning. The cleaner buys them and turns the receipt in to the office, so
 * the line stays off the list to buy.
 */
object HouseCleaning {
    /**
     * Square feet one person cleans in an hour after construction: 200, 150 and 100 from Day One Business Kits' pricing
     * guide; Fixr says 100 to 200. Published numbers, not this cleaner's, so replace them once some jobs are clocked.
     */
    enum class Dust(val label: String, val sqFtPerHour: Int) { LIGHT("Light dust", 200), NORMAL("Normal", 150), HEAVY("Drywall dust", 100) }

    /** Phillip's own example was a four hour clean. A small job still takes the trip, the bathroom and the floors. */
    const val LEAST_HOURS = 4
    const val SQFT_PER_SET = 2000.0

    /** [sqFt] is 0 when nobody has said. */
    data class Job(val sqFt: Double = 0.0, val dust: Dust = Dust.NORMAL) {
        /** One set of supplies does this much floor, a guess. */
        val sets: Int get() = if (sqFt.isFinite()) ceil(sqFt / SQFT_PER_SET - 1e-9).toInt().coerceIn(1, 10) else 1
        /** To the next half hour, since hours should never come up short. */
        val hours: Double get() = maxOf(LEAST_HOURS.toDouble(), if (sqFt.isFinite()) ceil(sqFt / dust.sqFtPerHour * 2 - 1e-9) / 2 else 0.0)
    }

    /** What gets used up. The list is from after-construction cleaning guides (Pro Housekeepers, Angi); the prices are rough. */
    enum class Supply(val label: String, val price: Double) {
        CLOTHS("Microfiber cloths", 12.0), MOPS("Mop heads", 15.0), FLOOR("Floor cleaner", 10.0), ALL_PURPOSE("All-purpose cleaner", 5.0), GLASS("Glass cleaner", 5.0),
        BLEACH("Bleach", 6.0), VACUUM("Fine-dust vacuum bags", 20.0), GLOVES("Gloves", 5.0), MASKS("Dust masks", 10.0), SCRAPER("Paint and sticker scraper", 6.0)
    }

    /** Washington State Department of Health: don't mix bleach with ammonia, acids or other cleaners. */
    const val BLEACH_WARNING = "Never mix bleach with ammonia, vinegar or any other cleaner. It makes a poison gas."

    private const val NAME = "Clean the house after the job"
    private val CLEANER = Regex("""\bhouse ?clean\w*|\bclean (the )?house\b|\bmaids?\b|\bclean(ing|ers?) (service|crew|company)\b|\b(final|post-?construction|professional|deep) clean(ing)?\b(?![- ]?up)""")
    private val DRYWALL = Regex("""\b(drywall|sheet ?rock|gypsum|plaster\w*|joint compound|sand(ing)?|skim coat)\b""")
    private val NOT_DUSTY = Regex("""\b(screws?|tape|corner bead|sand mix|play sand|sand bags?)\b""")

    private fun low(s: String) = s.lowercase(Locale.US)

    fun isCleaner(name: String): Boolean = CLEANER.containsMatchIn(low(name))
    /** The app's own cleaning line. What's on it to buy, the cleaner buys. */
    fun cleanerBuys(name: String): Boolean = name.trim().equals(NAME, ignoreCase = true)

    /** The floor area and the dust, as far as the quote says. */
    fun read(lines: List<EstimateLineItemEntity>, notes: String): Job = Job(
        sqFt = FloorPlanReader.read(lines, notes)?.sqFt?.takeIf { it.isFinite() && it > 0.0 }
            ?: lines.filter { low(it.category.trim()) == "flooring" && low(it.unit.trim()) in setOf("sq ft", "sqft", "sf") }.maxOfOrNull { it.qty } ?: 0.0,
        dust = when {
            lines.any { val n = low(it.itemName); DRYWALL.containsMatchIn(n) && !NOT_DUSTY.containsMatchIn(n) } -> Dust.HEAVY
            lines.any { JobSupplies.isDemo(it) || JobSupplies.cutsWood(it) } -> Dust.NORMAL
            else -> Dust.LIGHT
        }
    )

    /** One line for the hours and [picked] together. [typed] = he put the hours in himself, so they aren't a guess any more. The note says what's in it, for the cleaner. */
    fun line(estimateId: Long, job: Job, hours: Double, typed: Boolean, picked: List<Supply>) = EstimateLineItemEntity(
        estimateId = estimateId, category = "General", itemName = NAME, qty = 1.0, unit = "each", wastePct = 0.0, unitMaterialCost = suppliesPrice(job, picked), laborHours = hours,
        confidence = (if (typed) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM).wireValue, needsVerification = !typed,
        verificationNote = listOfNotNull(
            when {
                typed -> null
                job.sqFt > 0.0 -> "Estimated hours: ${EstimateCalculator.formatDecimal(job.sqFt)} sq ft at ${job.dust.sqFtPerHour} sq ft an hour, $LEAST_HOURS hours at least."
                else -> "Estimated hours. The size wasn't given."
            },
            if (picked.isEmpty()) null else "Supplies in the price: " + picked.joinToString(", ") { it.label } + ". The cleaner buys them and turns in the receipt.",
            BLEACH_WARNING.takeIf { Supply.BLEACH in picked }
        ).joinToString(" ")
    )

    fun suppliesPrice(job: Job, picked: List<Supply>): Double = picked.sumOf { it.price } * job.sets
}
