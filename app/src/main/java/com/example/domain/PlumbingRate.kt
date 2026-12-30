package com.example.domain

import java.util.Locale

/**
 * Which work is charged at the plumbing rate. The line's section decides: everything under Plumbing is, and a bathroom or
 * General line is when its name is plainly plumbing. Any other section never is, so moving a line changes its rate.
 * The office web page has the same rules in calc.js.
 */
object PlumbingRate {
    /** What the company charges for an hour of plumbing (Phillip, 2026-12-29). */
    const val STARTING = 92.0

    private val MIXED_SECTIONS = setOf("", "general", "bath & shower", "bath", "bathroom", "kitchen")
    private val PLUMBING = Regex(
        """\b(plumb(er|ers|ing)|toilets?|faucets?|(shower|mixing|shut-?off|supply|diverter) valves?|shut-?offs?|water heaters?|p-?traps?|pex|""" +
            """(supply|water|drain|sewer|waste) (lines?|pipes?)|(shower|tub|sink|floor) drains?|closet flanges?|hose bibbs?|sump pumps?|garbage disposals?)\b"""
    )
    /** Outside drainage, and things that only sit near plumbing. */
    private val NOT_PLUMBING = Regex(
        """\b(egress|window wells?|well drain|french drains?|footing drains?|gutters?|downspouts?|yard|demo|demolition|tear[- ]?(out|off)|""" +
            """paper holders?|grab bars?|caulk\w*|paint\w*|tiles?|drywall)\b"""
    )

    fun isPlumbing(category: String, itemName: String): Boolean {
        val section = category.trim().lowercase(Locale.US)
        if ("plumbing" in section && "electrical" !in section) return true
        if (section !in MIXED_SECTIONS) return false
        val name = itemName.lowercase(Locale.US)
        return PLUMBING.containsMatchIn(name) && !NOT_PLUMBING.containsMatchIn(name)
    }

    /** A punch on the time clock: its note starts with the task that was picked. */
    fun isPlumbingPunch(note: String): Boolean = note.trim().startsWith("plumbing", ignoreCase = true)
}
