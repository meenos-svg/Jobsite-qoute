package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * Lines that don't fit the job: thinset with no tile, a vanity in a bedroom, tearing out drywall where the notes say
 * paneling. Plain word rules, no AI, and only ever a question: the contractor removes a line or keeps it. It stays
 * quiet unless the thing a line goes with is missing from the title, the notes and every other line.
 */
object FitCheck {
    /** [line] doesn't seem to belong, and [why]. */
    data class Odd(val line: EstimateLineItemEntity, val why: String)

    /** [title] = the title or first line of the notes disagrees with the rest; its [titleKey] is what "It's right" saves. */
    data class Result(
        val odd: List<Odd> = emptyList(),
        val title: String? = null,
        val titleKey: String = "",
        val duplicates: List<Pair<EstimateLineItemEntity, EstimateLineItemEntity>> = emptyList()
    ) {
        val isEmpty: Boolean get() = odd.isEmpty() && title == null && duplicates.isEmpty()
    }

    private fun r(s: String) = Regex(s)

    /** Parts only good for one kind of work. [goesWith] anywhere else on the quote makes the line fine. */
    private class Part(val part: Regex, val goesWith: Regex, val why: String)

    private val PARTS = listOf(
        Part(
            r("""\b(thin-?\s?set|tile (?:mortar|adhesive|spacers?|trim|edging|leveling)|(?:un)?sanded grout|tile grout|grout(?! non)|backer ?board|cement board|durock|hardie ?backer)\b"""),
            r("""\b(?<!ceiling )(?<!carpet )(tiles?|tiled|tiling|porcelain|ceramic|travertine|marble|backsplash|shower|tub surround|mosaic)\b"""),
            "It's for setting tile, and there's no tile on this quote or in the notes."
        ),
        Part(r("""\b(carpet pad(?:ding)?|tack ?strips?|carpet seam\w*)\b"""), r("""\b(carpet(?:s|ing|ed)?)\b"""), "It goes under carpet, and there's no new carpet on this quote or in the notes."),
        Part(
            r("""\b(joint compound|joint tape|drywall (?:tape|mud|screws?|compound)|corner bead)\b"""),
            r("""\b(drywall\w*|sheet ?rock\w*|gypsum|greenboard|plaster\w*|patch\w*|skim)\b"""),
            "It's for finishing drywall, and there's no drywall on this quote or in the notes."
        ),
        Part(
            r("""\b(shingles?|drip edge|ice (?:and|&) water|ridge (?:vent|cap)|roofing (?:nails?|felt|cement)|starter strip)\b"""),
            r("""\b(re-?roof\w*|roof(?:s|ing)?|shingles?)\b"""),
            "It's for a roof, and there's no roof work on this quote or in the notes."
        )
    )
    private val FIXTURE = r("""\b(toilet|wax ring|vanity|bath ?tub|tub (?:surround|drain|filler)|shower (?:pan|base|door|valve|head|kit|surround|drain)|bath(?:room)? (?:fan|exhaust))\b""")
    private val COMING_OUT = r("""\b(demo|demolition|demolish\w*|tear(?:ing)?[- ]?(?:out|off|up|down)|rip(?:ping)?[- ]?(?:out|up)|remov\w+|dispos\w*|haul\w*)\b""")
    /** Concrete work has grout and mortar of its own. */
    private val MASONRY = r("""\b(non-?shrink|masonry|brick|block|anchoring|concrete)\b""")
    /** Always his call, wherever it goes: he uses these in any wet area, and basements are all damp. */
    private val MOISTURE = r("""\b(moisture|mold|mildew|water)[- ]?(?:resistant|proof\w*|barrier)|\b(waterproof\w*|greenboard|green board|purple board|vapor (?:barrier|retarder)|poly(?:ethylene)?|plastic sheeting|visqueen|dehumidif\w+)\b""")

    private val DRYWALL = r("""\b(drywall|sheet ?rock|gypsum|plaster)\b""")
    private val PANELING = r("""\b(panel+ing|wood panels?|wall panels?)\b""")

    private val ROOMS = listOf(
        "bathroom" to r("""\b(bath(?:room)?s?|powder room|en-?suite|half bath)\b"""),
        "bedroom" to r("""\bbedrooms?\b"""),
        "kitchen" to r("""\bkitchens?\b"""),
        "living room" to r("""\b(living|family|great) rooms?\b"""),
        "dining room" to r("""\bdining rooms?\b"""),
        "laundry" to r("""\blaundry\b"""),
        "deck" to r("""\b(deck|porch)\b"""),
        "garage" to r("""\bgarage\b"""),
        "office" to r("""\b(home )?office\b""")
    )

    private fun low(s: String) = s.lowercase(Locale.US)
    private fun rooms(text: String): Set<String> = ROOMS.filter { it.second.containsMatchIn(text) }.map { it.first }.toSet()

    fun keepKey(line: EstimateLineItemEntity): String = "${line.id}:${DuplicateLineItemChecker.normalizeName(line.itemName)}"

    /** [kept] = the [keepKey]s and title keys already said to be right. [notDuplicates] = pairs already said to be two lines on purpose. */
    fun check(
        lines: List<EstimateLineItemEntity>, title: String, scopeNotes: String, estimateId: Long,
        kept: Set<String> = emptySet(), notDuplicates: Set<String> = emptySet()
    ): Result {
        val notes = (if (WalkNotes.has(scopeNotes)) WalkNotes.forClient(scopeNotes) + "\n" + WalkNotes.inside(scopeNotes) else scopeNotes).trim()
        val words = low(title + "\n" + notes)
        // What's coming out isn't a reason for new parts
        val newWork = WalkSizes.newWork(words)
        fun isPart(line: EstimateLineItemEntity) = PARTS.any { it.part.containsMatchIn(low(line.itemName)) }
        val realWork = lines.filter { !isPart(it) && !comesOut(it) }.joinToString("\n") { low(it.itemName) + " " + low(it.category) }
        val heads = low(title + "\n" + notes.lines().first())
        val named = rooms(words)

        val odd = lines.filter { keepKey(it) !in kept }.mapNotNull { line ->
            val name = low(line.itemName)
            val why = when {
                MOISTURE.containsMatchIn(name) -> null
                comesOut(line) -> wrongTearOut(name, low(notes), lines)
                else -> PARTS.firstOrNull { it.part.containsMatchIn(name) }?.let { p ->
                    // Shingles on their own are the roof
                    val fine = MASONRY.containsMatchIn(name) || p.goesWith.containsMatchIn(newWork) || p.goesWith.containsMatchIn(realWork) ||
                        (p === PARTS.last() && lines.count { p.part.containsMatchIn(low(it.itemName)) } > 1)
                    if (fine) null else p.why
                } ?: "It's for a bathroom, and the notes only name ${named.joinToString(" and ")}.".takeIf {
                    FIXTURE.containsMatchIn(name) && named.isNotEmpty() && "bathroom" !in named && "bathroom" !in rooms(heads)
                }
            }
            why?.let { Odd(line, it) }
        }

        val clash = titleClash(title, notes)
        val key = "title:$estimateId:${DuplicateLineItemChecker.normalizeName(clash.orEmpty())}"
        val seen = mutableSetOf<String>()
        val duplicates = DuplicateLineItemChecker.flags(lines, notDuplicates).flatMap { (id, flag) ->
            val line = lines.first { it.id == id }
            flag.others.map { line to it }
        }.filter { (a, b) -> seen.add(DuplicateLineItemChecker.pairKey(a, b)) }
        return Result(odd, clash.takeIf { key !in kept }, key, duplicates)
    }

    private fun comesOut(line: EstimateLineItemEntity) = COMING_OUT.containsMatchIn(low(line.itemName)) || low(line.category.trim()) == "demo"

    /** Drywall coming off walls the notes say are paneling. */
    private fun wrongTearOut(name: String, notes: String, lines: List<EstimateLineItemEntity>): String? {
        if (!DRYWALL.containsMatchIn(name) || PANELING.containsMatchIn(name) || !PANELING.containsMatchIn(notes)) return null
        val saysDrywallComesOut = notes.split(Regex("[.;,\\n]")).any { COMING_OUT.containsMatchIn(it) && DRYWALL.containsMatchIn(it) }
        if (saysDrywallComesOut || lines.any { comesOut(it) && PANELING.containsMatchIn(low(it.itemName)) }) return null
        return "It tears out drywall, but the notes say paneling."
    }

    /** The title, or the first line of the notes, naming a room the rest never does. */
    private fun titleClash(title: String, notes: String): String? {
        val said = rooms(low(notes))
        val named = rooms(low(title))
        if (named.isNotEmpty() && said.isNotEmpty() && named.none { it in said }) {
            return "The title says ${named.joinToString(" and ")}, but the notes say ${said.joinToString(" and ")}."
        }
        val first = notes.lines().firstOrNull().orEmpty()
        // A walk-through's first line is only the first of its rooms
        if (first.isBlank() || WalkSheet.ROOM_KINDS.any { first.trim().startsWith(it, ignoreCase = true) }) return null
        val top = rooms(low(first))
        val rest = rooms(low(notes.substringAfter("\n", "")))
        return if (top.isNotEmpty() && rest.isNotEmpty() && top.none { it in rest }) "The first line of the notes says ${top.joinToString(" and ")}, but the rest says ${rest.joinToString(" and ")}." else null
    }
}
