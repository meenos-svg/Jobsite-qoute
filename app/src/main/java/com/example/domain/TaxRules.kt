package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * Lines that are fees or services, not materials, so no sales tax is charged on them:
 * permits, plan review, inspection fees, engineering, dumpsters / roll-offs, landfill fees,
 * and an excavator or concrete cutter hired with its operator.
 * Decided from the item name, so it works the same on every phone with no new setting.
 */
object TaxRules {

    private val nonTaxable = listOf(
        Regex("""\bpermits?\b"""),
        Regex("""\bplan review\b"""),
        Regex("""\binspection fees?\b"""),
        Regex("""\bengineer(ing|'s)?\b"""),
        Regex("""\bdumpsters?\b"""),
        Regex("""\broll[- ]?offs?\b"""),
        Regex("""\blandfill\b"""),
        Regex("""\btipping fees?\b"""),
        Regex("""\bdisposal fees?\b"""),
        Regex("""\bexcavator (with|and) (an? )?(operator|laborer)\b"""),
        Regex("""\bconcrete cutter\b""")
    )

    fun isNonTaxable(item: EstimateLineItemEntity): Boolean = isNonTaxableName(item.itemName)

    fun isNonTaxableName(name: String): Boolean {
        val text = name.lowercase(Locale.US)
        return nonTaxable.any { it.containsMatchIn(text) }
    }
}
