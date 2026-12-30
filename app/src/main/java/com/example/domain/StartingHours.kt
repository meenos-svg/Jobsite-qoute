package com.example.domain

import java.util.Locale

/**
 * Man-hours to start from for work that would otherwise sit at zero, per unit on the line. They are rough, on the high
 * side on purpose, and only ever offered: finished jobs, the Price Book and what the contractor types all come first.
 *
 * Doors, windows and batts lean on a North Dakota weatherization labor study, cabinets on an online cabinet calculator,
 * and crown on a JLC job write-up. The rest are plain starting guesses, not measured from any crew.
 */
object StartingHours {
    const val WHY = "a starting number for this kind of work, not from your jobs"
    const val NOTE = "Hours are a starting number, change them if they look off."

    private class Rate(pattern: String, vararg val per: Pair<String, Double>) { val re = Regex(pattern) }

    private const val SF = "sq ft"
    private const val LF = "ln ft"
    private const val EA = "each"

    /** First match wins, so the narrower names come first. */
    private val RATES = listOf(
        Rate("""\bready[- ]?mix\b|\bconcrete\b""", "cu yd" to 3.0, SF to 0.04),
        Rate("""\bcrown\b""", LF to 0.10, EA to 1.2),
        Rate("""\b(wainscot\w*|bead ?board|shiplap)\b""", SF to 0.06, EA to 0.5),
        Rate("""\bstair treads?\b""", EA to 1.0),
        Rate("""\b(handrails?|railings?|chair rail)\b""", LF to 0.25, EA to 2.0),
        Rate("""\b(shower|wall|tub|surround|backsplash|mosaic)\b.*\btiles?\b|\btiles?\b.*\b(shower|wall|surround|backsplash)\b|\bbacksplash\b""", SF to 0.25),
        Rate("""\b(tiles?|porcelain|ceramic)\b""", SF to 0.15),
        Rate("""\bcarpet\b""", SF to 0.02),
        Rate("""\bhardwood\b""", SF to 0.045, "box" to 0.9),
        Rate("""\b(flooring|lvp|lvt|vinyl plank|laminate|engineered wood|sheet vinyl|planks?)\b""", SF to 0.025, "box" to 0.5),
        Rate("""\b(batts?|insulation)\b""", SF to 0.025, "roll" to 1.0, "bag" to 0.75, "sheet" to 0.5),
        Rate("""\bsoffit\b""", LF to 0.12, EA to 0.6),
        Rate("""\bfascia\b""", LF to 0.08, EA to 0.7),
        Rate("""\bsiding\b""", "box" to 3.0, "square" to 3.0, "board" to 0.4, SF to 0.03),
        Rate("""\bdownspouts?\b""", LF to 0.06, EA to 0.5),
        Rate("""\bgutters?\b""", LF to 0.10, EA to 0.9),
        Rate("""\bstorm (door|window)s?\b""", EA to 2.0),
        Rate("""\bskylights?\b""", EA to 8.0),
        Rate("""\b(patio|sliding|french)\b.*\bdoors?\b|\bpatio sliders?\b""", EA to 8.0),
        Rate("""\b(exterior|entry|front|steel|fiberglass)\b.*\bdoors?\b""", EA to 6.0),
        Rate("""\bbi-?folds?\b""", EA to 1.5),
        Rate("""\bdoors?\b""", EA to 2.0),
        Rate("""\bwindows?\b""", EA to 3.0),
        Rate("""\b(tall|pantry)\b.*\bcabinets?\b""", EA to 2.0),
        Rate("""\b(wall|upper)\b.*\bcabinets?\b""", EA to 1.25),
        Rate("""\b(cabinets?|islands?)\b""", EA to 1.5, LF to 0.75),
        Rate("""\bcounter ?tops?\b""", LF to 0.5, SF to 0.2, EA to 4.0),
        Rate("""\bvanit(y|ies)\b""", EA to 3.0),
        Rate("""\btoilets?\b""", EA to 2.0),
        Rate("""\bwater heaters?\b""", EA to 5.0),
        Rate("""\bfaucets?\b""", EA to 1.5),
        Rate("""\bsinks?\b""", EA to 2.0),
        Rate("""\b(surrounds?|showers?)\b""", EA to 8.0),
        Rate("""\b(bath ?tubs?|tubs?)\b""", EA to 8.0),
        Rate("""\b(dishwashers?|range hoods?|garbage disposals?|hose bibbs?)\b""", EA to 2.0),
        Rate("""\bsump pumps?\b""", EA to 3.0),
        Rate("""\bpex\b""", LF to 0.05),
        Rate("""\b(copper|pvc|drain|supply) pipe\b""", LF to 0.12, EA to 1.2)
    )
    private val PAINT = Regex("""\b((?:re)?paint(?:ing)?|primer|stain|enamel|polyurethane|varnish|deck sealer)\b""")
    private val TRIM_PAINT = Regex("""\b(trim|semi-?gloss|enamel|doors?|cabinets?)\b""")
    private val MUD = Regex("""\bjoint compound\b""")
    private val GALLONS = Regex("""(\d+(?:\.\d+)?)\s*-?\s*gal""")

    /** Cutting in and rolling a gallon takes about this long, over roughly 350 sq ft. */
    private const val PAINT_GALLON = 2.0
    private const val TRIM_GALLON = 4.0
    /** Taping, three coats and sanding for the 450 sq ft of board a 4.5 gallon bucket does. */
    private const val MUD_GALLON = 8.0 / 4.5

    private fun unit(u: String) = when (val x = u.trim().lowercase(Locale.US)) {
        "sqft", "sf" -> SF
        "lf", "ft" -> LF
        "ea", "piece", "pc", "" -> EA
        "yd", "yard", "yards" -> "cu yd"
        "gallon", "gallons" -> "gal"
        else -> x
    }

    /** Null when no one number per unit makes sense. */
    fun perUnit(unit: String, itemName: String): Double? {
        val name = itemName.lowercase(Locale.US)
        val u = unit(unit)
        val gallons = GALLONS.find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: when (u) { "gal" -> 1.0; "quart", "qt" -> 0.25; else -> null }
        if (MUD.containsMatchIn(name)) return (gallons ?: 4.5) * MUD_GALLON
        if (PAINT.containsMatchIn(name)) return if (u == SF) 0.015 else gallons?.let { it * if (TRIM_PAINT.containsMatchIn(name)) TRIM_GALLON else PAINT_GALLON }
        val rate = RATES.firstOrNull { it.re.containsMatchIn(name) } ?: return null
        return rate.per.firstOrNull { it.first == u }?.second
    }
}
