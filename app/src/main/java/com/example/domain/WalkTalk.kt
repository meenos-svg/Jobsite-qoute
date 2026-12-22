package com.example.domain

import com.example.domain.WalkSheet.F
import com.example.domain.WalkSheet.Task
import java.util.Locale

/**
 * Fills the walk-through's boxes from talking ("kitchen is 12 by 14 with 8 foot ceilings, tear out the plaster, hang
 * drywall on the walls"). Plain word rules, no AI: a number only gets into a box if it was said, and everything said is
 * kept word for word in the room's notes, so what the rules don't catch isn't lost.
 */
object WalkTalk {
    /** [filled] names each box that changed, with the old value when one was replaced. */
    data class Result(
        val sheet: WalkSheet,
        val room: Int,
        val filled: List<String>,
        /** What was said but could mean more than one thing. The box is left alone. */
        val asks: List<String> = emptyList()
    )

    private const val ROCK = """(?:sheet\s?rock(?:ing|ed)?|dry\s?wall(?:ing|ed)?|gyp(?:sum)?(?:\s?board)?|(?:blue|green)\s?board|rock(?:ing)?(?!\s+(?:fireplace|veneer|chimney|foundation|hearth|wool)))"""

    /** Jobsite words, and what voice typing makes of them, turned into the words the rules look for. */
    private val slang: List<Pair<Regex, String>> = listOf(
        // misheard
        """(?<=\d)(\s*(?:'|ft|feet|foot)?)\s+(?:buy|bye|bi)\s+(?=\d)""" to "$1 by ",
        """\b(?:to|too|2)\s+(?:by|buy|bye|bi)\s+(?:4|for|force|fours?)s?\b""" to "2x4",
        """\b(?:to|too|2)\s+(?:by|buy|bye|bi)\s+(?:6|sick|six|sex)(?:es|s)?\b""" to "2x6",
        """\b(?:to|too|2)\s+(?:by|buy|bye|bi)(?:s|'s)\b""" to "2 bys",
        """\bate\s+(?=foot|feet|ft)""" to "8 ",
        """\b(?:tare|tair)\s+(?=out|up|down|off|the)""" to "tear ",
        """\bpain\s+(?=the|walls?|ceilings?|trim|it)""" to "paint ",
        """\bbath\s+room\b""" to "bathroom", """\bbed\s+room\b""" to "bedroom", """\bhall\s+way\b""" to "hallway",
        // trade words
        """\b$ROCK\b""" to "drywall",
        """\bhang(?:ing)?\s+(?:the\s+|new\s+)?board\b""" to "hang drywall", """\bboard\s+(?=the\s+(?:walls?|lid|ceiling))""" to "drywall ",
        """\blids?\b""" to "ceiling",
        """\bfoots\b|\bfooters?\b""" to "foot",
        """\bo\.?\s?c\.?(?=\s|,|$)|\bon\s+cent(?:er|re)s?\b|\bcenters\b""" to "center",
        """\b(?:yank|strip)(?:ing)?\s+(?:out\s+|off\s+|up\s+|down\s+)?""" to "tear out ",
        """\b(?:bust|get\s+rid\s+of|haul)(?:ing)?\s+(?=(?:out|off|up|down|the|all|that|them)\b)(?!off\s+(?:the\s+)?(?:debris|trash|junk))""" to "tear out ",
        """\btear\s+out\s+(?:out|off|up|down)\b""" to "tear out",
        """\b(?:slap|throw|stick|drop|pop)(?:ing|ping)?\s+(?:in|up)\b""" to "install",
        """\b(?:vinyl|click|floating)\s+floor(?:ing|s)?\b|\bvinyl\b(?!\s+(?:plank|siding|window))""" to "lvp",
        """\ba\s+(?:couple|pair)(?:\s+of)?\b|\bcouple\s+of\b|\bcouple\b(?=\s+(?:new\s+)?(?:doors?|windows?|openings?))""" to "2",
        """\bain't\b|\baint\b""" to "not",
        """\bbetween\s+(?:the\s+)?([\w ]+?)\s+and\s+(?:the\s+)?(?=(?:master |living |dining |family |laundry |half )?(?:room|bath|bathroom|bedroom|kitchen|hall|hallway|closet|basement|garage)\b)""" to "between $1 / ",
        """\bdrywall\s+([^,.;]*?\b(?:walls?|ceiling)\b[^,.;]*?)\s+(?:and|n|&|then)\s+paint(?:\s+(?:it|them|em|it all))?\s*(?=[,.;]|$)""" to "drywall $1 . paint $1 ",
        // "rock and paint the walls" is both, on the same surfaces; "walls and lid need rock" is said backwards
        """\bdrywall\s+(?:and|n|&)\s+(?:re)?paint(?:ing)?\s+([^,.;]+)""" to "drywall $1 . paint $1",
        """\bpaint(?:ing)?\s+(?:and|n|&)\s+drywall\s+([^,.;]+)""" to "drywall $1 . paint $1",
        """\b((?:(?:walls?|ceilings?|trim)(?:'s)?\s+(?:and\s+(?:the\s+)?)?)+)(?:all\s+)?(?:gotta\s+|(?:has|have|need|needs)\s+to\s+)?(?:be|needs?|gets?|getting|wants?)\s+(?:some\s+|new\s+)*(drywall|paint)(?:ed)?\b""" to "$2 $1 ."
    ).map { (re, to) -> Regex(re) to to }

    private fun plain(text: String): String = slang.fold(text) { t, (re, to) -> re.replace(t, to) }

    private const val N = """(\d+(?:\.\d+)?)"""
    private const val FT = """(?:'|ft\b\.?|feet\b|foot\b)"""

    private val kinds = listOf(
        "master bedroom" to "Master bedroom", "master bathroom" to "Master bath", "master bath" to "Master bath", "half bath" to "Half bath", "powder room" to "Half bath",
        "mud room" to "Mudroom", "mudroom" to "Mudroom", "spare room" to "Spare room", "family room" to "Family room", "utility room" to "Utility room",
        "office" to "Office", "den" to "Den", "attic" to "Attic", "living room" to "Living room", "dining room" to "Dining room", "laundry room" to "Laundry", "laundry" to "Laundry", "bathroom" to "Bathroom", "bath" to "Bathroom",
        "bedroom" to "Bedroom", "kitchen" to "Kitchen", "hallway" to "Hall", "hall" to "Hall", "closet" to "Closet", "basement" to "Basement",
        "garage" to "Garage", "outside" to "Outside", "room" to "Room")
    private val kindWords = kinds.joinToString("|") { it.first }

    /** A room name counts as moving to that room only at the start, or after words that mean it ("in the kitchen", "next is the bath"). */
    private val roomCall = Regex("""(?:^|[.;,]\s*|\b(?:and|then|now|okay|ok)\s+)(?:(?:and|then|now|next|okay|ok|so|up)\s+)*(?:(add|new|another)\s+(?:(?:a|an|another|new)\s+)?|(?:in|for|to)\s+(?:the\s+)?|(?:next\s+)?(?:room\s+)?is\s+(?:the\s+)?|the\s+)?\b($kindWords)\b(?:\s+(?:number\s+)?(\d)\b(?!\s*(?:$FT|by\b|x\b|\.|inch|in\b|doors?|windows?|hours?)))?""")

    fun fill(sheet: WalkSheet, room: Int, spoken: String): Result {
        val said = spoken.trim()
        if (said.isBlank()) return Result(sheet, room, emptyList())
        val text = plain(WalkNumbers.digits(said))
        val asks = mutableListOf<String>()
        var s = sheet
        var at = room
        val filled = mutableListOf<String>()
        val calls = roomCall.findAll(text).toList()
        // Words before the first room name belong to the room that's open
        val chunks = buildList {
            val first = calls.firstOrNull()?.range?.first ?: text.length
            if (text.substring(0, first).isNotBlank()) add(null to text.substring(0, first))
            calls.forEachIndexed { i, c -> add(c to text.substring(c.range.last + 1, calls.getOrNull(i + 1)?.range?.first ?: text.length)) }
        }
        for ((call, words) in chunks) {
            if (call != null) {
                val name = kinds.first { it.first == call.groupValues[2] }.second
                val number = call.groupValues[3]
                val wanted = if (number.isBlank() || number == "1") name else "$name $number"
                val found = s.rooms.indexOfFirst { it.name.equals(wanted, ignoreCase = true) }
                // "the room is 12 by 14" means the open one
                val openRoom = name == "Room" && number.isBlank() && call.groupValues[1].isBlank() && at in s.rooms.indices
                if (openRoom) Unit
                else if (found >= 0 && call.groupValues[1].isBlank()) at = found
                else { s = s.addRoom(if (found >= 0) name else wanted); at = s.rooms.lastIndex; filled += "Added ${s.rooms[at].name}" }
            }
            if (at !in s.rooms.indices) { s = s.addRoom("Room"); at = s.rooms.lastIndex; filled += "Added ${s.rooms[at].name}" }
            val heard = room(s.rooms[at], words)
            val r = heard.room
            val changes = heard.filled
            asks += heard.asks.map { "${s.rooms[at].name}: $it" }
            heard.spacing?.let { v ->
                val old = s[WalkSheet.Job.SPACING]
                if (old != v) { s = s.with(WalkSheet.Job.SPACING, v); filled += "Stud spacing $v in" + if (old.isBlank()) "" else ", was $old" }
            }
            heard.coats?.let { v -> if (s[WalkSheet.Job.COATS] != v) { s = s.with(WalkSheet.Job.COATS, v); filled += "Coats of paint $v" } }
            // His own words, kept as said when they're all for one room
            val keep = if (chunks.size == 1) said else (call?.value.orEmpty() + words).trim(' ', ',', '.', ';')
            s = s.withRoom(at, if (keep.isBlank()) r else r.copy(notes = listOf(r.notes, keep).filter { it.isNotBlank() }.joinToString("\n")))
            filled += changes.map { "${s.rooms[at].name}: $it" }
        }
        if (filled.isNotEmpty() && WalkNumbers.saidAbout(said)) asks += "You said \"about\". Measure it before the quote goes out."
        return Result(s, at, filled, asks.distinct())
    }

    /** 11.25, not 11.3: inches have to survive. */
    private fun two(v: Double): String = java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    private class Heard(val room: WalkSheet.Room, val filled: List<String>, val asks: List<String>, val spacing: String?, val coats: String?)

    private fun room(start: WalkSheet.Room, words: String): Heard {
        var r = start
        var t = " $words "
        val out = mutableListOf<String>()
        val asks = mutableListOf<String>()
        var spacing: String? = null
        var coats: String? = null
        fun set(f: F, v: String, task: Task? = null) {
            if (task != null && task !in r.tasks) { r = r.copy(tasks = r.tasks + task); out += task.label }
            val old = r[f]
            if (old == v) return
            r = r.with(f, v)
            val label = f.label.substringBefore(" (").substringBefore(", how many")
            out += when {
                v == WalkSheet.YES -> "${task?.label.orEmpty()} ${label.lowercase(Locale.US)}".trim()
                old.isBlank() -> "$label $v"
                else -> "$label $old changed to $v"
            }
        }
        /** Finds [re], hands it over, and takes it out of the text so a later rule can't read it again. */
        fun take(re: String, use: (MatchResult) -> Unit): Boolean {
            val m = Regex(re).find(t) ?: return false
            use(m)
            t = t.removeRange(m.range).let { it.substring(0, m.range.first) + " , " + it.substring(m.range.first) }
            return true
        }
        /** "10 foot 6" and "10 ft 6 in" as well as "10 foot". */
        val len = """(\d+(?:\.\d+)?\s*-?\s*$FT(?:\s*\d{1,2}(?=\s*(?:inches|inch|in\b|"|long|wall|[,.;]|$))(?:\s*(?:inches|inch|in\b|"))?)?)"""
        fun ftOf(x: String) = WalkNumbers.feet(x.replace("-", " "))?.let { two(it) }
        /** One side of a room: "14", "14 foot", "14 foot 6". */
        val side = """(?:\d+(?:\.\d+)?\s*$FT\s*\d{1,2}(?!\d)(?:\s*(?:inches|inch|in\b|"))?(?!\s*(?:doors?|windows?|openings?|new|old|existing|hours?|$FT|\d))|\d+(?:\.\d+)?\s*(?:$FT)?)"""
        val stop = """(?=[,.;]|\s+(?:and|then)\s+(?:then\s+)?(?:drywall|hang|frame|build|put|install|replace|paint|patch|lay|add|new|set|tear|rip|it|there|\d)|\s+(?:lay|install|hang|paint|drywall|frame|replace)\b|\s+(?:then|just|only|but)\b|\s*$)"""

        // "no paint", "not doing the ceiling": stays in the notes, fills nothing
        // "12, no, make that 14": the last one said wins
        val oops = """[\s,]+(?:no|nah|wait|actually|scratch\s+that|i\s+mean|make\s+(?:that|it)|sorry)(?:[\s,]+(?:no|wait|actually|make\s+(?:that|it)|it's|its|that's|i\s+mean))*[\s,]+"""
        t = Regex("""\b\d+(?:\.\d+)?\s*(?:$FT\s*)?(?:by|x)\s*\d+(?:\.\d+)?\s*(?:$FT)?$oops(?=\d+(?:\.\d+)?\s*(?:$FT\s*)?(?:by|x)\s*\d)""").replace(t, " ")
        t = Regex("""\b\d+(?:\.\d+)?(\s*(?:$FT|inch(?:es)?|doors?|windows?|openings?|studs?|hours?))?$oops(?=\d+(?:\.\d+)?(?:\1|\s*(?:$FT|inch|[,.;]|$)))""").replace(t, " ")
        // "2-8 6-8" is the height too
        var tall: String? = null
        // "2-8 door", "3-0", "three oh": feet and inches
        t = Regex("""\b([1-4])(?:\s*-\s*|\s+)(0|o|oh|2|4|6|8|10)(?:\s*(?:x|by)?\s*6\s*-?\s*8)?(?=\s+(?:new\s+)?(?:(?:exterior|outside|entry|interior|inside|bifold|prehung|slab)\s+)*doors?\b)""").replace(t) { m ->
            if (Regex("""6\s*-?\s*8$""").containsMatchIn(m.value.trim()) && m.value.trim().length > 4) tall = "80"
            "${m.groupValues[1].toInt() * 12 + (m.groupValues[2].toIntOrNull() ?: 0)} inch"
        }
        // "15 6 by 20" may be 15'6"
        while (take("""\b\d{1,2}\s+\d{1,2}\s*(?:by|x)\s*\d{1,2}\b(?:\s+\d{1,2}\b)?(?!\s*(?:inch|in\b|"))(?!\s*windows?)""") { asks += "\"${it.value.trim()}\": say it with feet and inches?" }) Unit
        // A hole, a tub or a slab with a size isn't the room
        val thing = """(?:hole|patch|spot|section|tub|shower|opening|vanity|cabinet|island|slab|pad|hatch|skylight)s?"""
        while (take("""\b$N\s*(?:$FT|inch(?:es)?)?\s*(?:by|x)\s*$N\s*(?:$FT|inch(?:es)?)?\s+(?:\w+\s+)?$thing\b|\b(?!opening)$thing\s+(?:(?:is|that's|about)\s+)?(?!2\s*(?:by|x))$N\s*(?:$FT|inch(?:es)?)?\s*(?:by|x)\s*$N\s*(?:$FT|inch(?:es)?)?""") { m ->
                asks += if (Regex("""hole|patch|spot|section""").containsMatchIn(m.value)) "\"${m.value.trim()}\": how many sq ft of patch?" else "\"${m.value.trim()}\" is in the notes. Put it in a box if it goes on the quote."
            }) Unit
        // Sheet and post sizes aren't room sizes
        while (take("""\b(?:5/8|1/2|3/8)(?:\s*(?:inch|in\b|"))?|\b4\s*(?:$FT\s*)?(?:by|x)\s*(?:8|9|10|12|16)s?\s*(?:$FT\s*)?(?:sheets?|boards?|drywall|panels?|plywood|osb)\b|\b[2468]\s*(?:by|x)\s*[2468]\s+(?:posts?|beams?)\b""") {}) Unit
        // "10 or 12 foot", "12 and change": which one?
        while (take("""\b$N\s*(?:or|to|-)\s*$N\s*(?:$FT|inch(?:es)?|doors?|windows?|openings?|studs?|hours?)(?:\s+(?:of\s+)?(?:\w+\s+)?(?:walls?|ceilings?|studs?))?""") { asks += "\"${it.value.trim()}\": which one?" }) Unit
        while (take("""\b$N\s*(?:$FT)?\s+(?:and\s+(?:some\s+)?change|and\s+something|something)(?:\s*(?:by|x)\s*$N\s*(?:$FT)?)?""") { asks += "\"${it.value.trim()}\": what's the exact number?" }) Unit
        while (take("""\b(?:a\s+few|few|some|several|bunch\s+of)\s+(?:new\s+)?(doors|windows|openings|studs)\b""") { asks += "How many ${it.groupValues[1]}?" }) Unit
        while (take("""\b(?:$N|half\s+a|a)\s+days?\s+(?:of|to|for)\s+\w+""") { asks += "\"${it.value.trim()}\": how many hours is that?" }) Unit
        while (take("""\bno\s+(?:new\s+)?(?!\d)\w+""") {}) Unit
        while (take("""\b(?:not|don't|dont|do not|without|skip|leave|except|isn't|never)\b.*?$stop""") {}) Unit

        // Hours first: "6 hours of painting"
        val jobs = listOf("""(?:tear|demo|rip)\w*""" to (F.TEAR_HOURS to Task.TEAR_OUT), """(?:tap|finish|mud)\w*""" to (F.DW_HOURS to Task.DRYWALL),
            """paint\w*""" to (F.PT_HOURS to Task.PAINT), """(?:hang\w*\s+(?:the\s+)?doors?|doors?|windows?)""" to (F.HANG_HOURS to Task.OPENINGS),
            """(?:floor|lay|til)\w*""" to (F.FLOOR_HOURS to Task.FLOOR))
        for ((w, k) in jobs) {
            take("""\b$N\s*(?:hours?|hrs?)\s+(?:(?:for|of|to|on)\s+)?(?:the\s+|do\s+the\s+)?$w(?:\s+out)?""") { set(k.first, it.groupValues[1], k.second) }
        }

        for ((w, k) in jobs) {
            take("""\b$w(?:\s+(?:and|n|&)\s+\w+)?\s+(?:(?:is|for|takes?)\s+)?$N\s*(?:hours?|hrs?)\b""") { set(k.first, it.groupValues[1], k.second) }
        }

        // Tear-out takes the words after it, before "carpet" or "drywall" can look like new work
        while (take("""\b(?:tear(?:ing)?|rip(?:ping)?|pull(?:ing)?|tak(?:e|ing)|demo(?:ing)?|gut(?:ting)?|remov(?:e|ing))\s+(?:out\s+|up\s+|down\s+|off\s+)?(?:the\s+|all\s+the\s+|all\s+)?([a-z].*?)(?:\s+(?:out|up|down|off))?$stop""") { m ->
                val what = m.groupValues[1].trim()
                val old = r[F.TEAR_WHAT]
                if (what in setOf("it", "it all", "everything", "that", "this", "place", "room", "whole room", "whole place") || Regex("""(?:whole\s+)?(?:$kindWords)""").matches(what)) {
                    if (Task.TEAR_OUT !in r.tasks) { r = r.copy(tasks = r.tasks + Task.TEAR_OUT); out += Task.TEAR_OUT.label }
                    if (old.isBlank()) asks += "What all comes out?"
                } else if (what.isNotBlank() && !old.contains(what)) set(F.TEAR_WHAT, if (old.isBlank()) what else "$old, $what", Task.TEAR_OUT)
            }) Unit

        // Windows and doors with sizes, before the room size can grab the numbers
        // "a window 3 foot by 5 foot", "windows 36 by 48"
        Regex("""\b(windows?)\b(?:'s)?[^\d,.;]{0,20}\b(\d{1,3})\s*($FT|inch(?:es)?|in\b|")?\s*(?:by|x)\s*(\d{1,3})\s*($FT|inch(?:es)?|in\b|")?""").find(t)?.let { m ->
            fun inches(n: String, u: String) = n.toInt() * if (Regex(FT).matches(u.ifBlank { m.groupValues[5] })) 12 else 1
            val w = inches(m.groupValues[2], m.groupValues[3])
            val h = inches(m.groupValues[4], m.groupValues[5])
            // The word stays, so "replace 2 windows" still reads
            t = t.replaceRange(m.range, m.groupValues[1] + " ")
            if (w >= 12 && h >= 12) set(F.WINDOW_SIZE, "${w}x$h", Task.OPENINGS) else asks += "\"${m.value.trim()}\": is that feet or inches?"
        }
        // "80 inches tall", "8 foot tall door"
        take("""\b(\d{2,3})\s*(?:inch(?:es)?|in\b|")\s*(?:tall|high)\b""") { tall = it.groupValues[1] } ||
            take("""\b([6-9]|10)\s*$FT\s*(?:tall|high)\s+(?=(?:\w+\s+){0,2}doors?\b)""") { tall = (it.groupValues[1].toInt() * 12).toString() }
        // "left hand", "right swing", "swings out"
        var swing: String? = null
        var opens: String? = null
        take("""\b(left|right)(?:\s*-?\s*hand(?:ed)?(?!\s+side)(?:\s+swing)?|\s*-?\s*swing)\b""") { swing = it.groupValues[1] }
        take("""\b(?:(in|out)\s*-?\s*swing(?:ing)?|(?:swings?|opens?)\s+(in|out))\b""") { opens = it.groupValues[1] + it.groupValues[2] }
        val act = """(?:new|put|hang|install|set|replace|put\s+in|add|swap(?:\s+out)?|needs?)"""
        take("""\b(?:$act\s+)+(?:the\s+)?(\d+)?\s*(?:new\s+)?(?:(\d{2,3})\s*(?:by|x)\s*(\d{2,3})(?:\s*(?:inch|in\b))?\s+)?windows?\b""") { m ->
            if (m.groupValues[2].isNotBlank()) set(F.WINDOW_SIZE, "${m.groupValues[2]}x${m.groupValues[3]}", Task.OPENINGS)
            if (m.groupValues[1].isNotBlank()) set(F.NEW_WINDOWS, m.groupValues[1], Task.OPENINGS)
            else if (Task.OPENINGS !in r.tasks) { r = r.copy(tasks = r.tasks + Task.OPENINGS); out += Task.OPENINGS.label }
        }
        take("""\bwindows?\s+(?:is|are)\s+(\d{2,3})\s*(?:by|x)\s*(\d{2,3})\b""") { set(F.WINDOW_SIZE, "${it.groupValues[1]}x${it.groupValues[2]}", Task.OPENINGS) }
        val kindRe = """(exterior|outside|entry|interior|inside|bifold|bi-fold|sliding|patio|closet)"""
        take("""\b(?:$act\s+)+(?:the\s+|a\s+|an\s+)?(\d+(?!\d|\s*(?:inch|in\b|")))?\s*(?:new\s+)?(?:(\d{2,3})\s*-?\s*(?:inch|in\b|")\s*)?(?:$kindRe\s+)?(?:prehung\s+)?doors?\b""") { m ->
            if (m.groupValues[1].isNotBlank()) set(F.NEW_DOORS, m.groupValues[1], Task.OPENINGS)
            else if (Regex("""\b(a|an)\b""").containsMatchIn(m.value)) set(F.NEW_DOORS, "1", Task.OPENINGS)
            else if (Task.OPENINGS !in r.tasks) { r = r.copy(tasks = r.tasks + Task.OPENINGS); out += Task.OPENINGS.label }
            if (m.groupValues[2].isNotBlank()) set(F.DOOR_WIDTH, m.groupValues[2], Task.OPENINGS)
            when (m.groupValues[3]) {
                "exterior", "outside", "entry" -> DoorPlan.Kind.EXTERIOR
                "interior", "inside" -> DoorPlan.Kind.INTERIOR
                "bifold", "bi-fold" -> DoorPlan.Kind.BIFOLD
                "sliding", "patio" -> DoorPlan.Kind.SLIDER
                else -> null
            }?.let { set(F.DOOR_KIND, it.word, Task.OPENINGS) }
        }

        if (Task.OPENINGS in r.tasks) take("""\b(\d{2})\s*(?:inch(?:es)?|in\b|")\s+wide\b""") { set(F.DOOR_WIDTH, it.groupValues[1], Task.OPENINGS) }

        tall?.let { set(F.DOOR_HEIGHT, it, Task.OPENINGS) }
        swing?.let { set(F.DOOR_SWING, it, Task.OPENINGS) }
        opens?.let { set(F.DOOR_OPENS, it, Task.OPENINGS) }

        // Framing
        val framing = Regex("""\b(?:fram\w*|studs?|2\s*(?:x|by)\s*[46]s?|2\s+bys|center|partition|bearing|new\s+(?:\w+\s+)?wall)\b""").containsMatchIn(t)
        take("""\b(12|16|19\.2|24)\s*(?:"|in\b\.?|inch(?:es)?)?\s*center\b""") { m ->
            if (m.groupValues[1] == "19.2") asks += "19.2 centers aren't in the list. Pick 12, 16 or 24." else spacing = m.groupValues[1]
            if (Task.FRAMING !in r.tasks) { r = r.copy(tasks = r.tasks + Task.FRAMING); out += Task.FRAMING.label }
        }
        take("""\b2\s+bys\b""") {
            if (Task.FRAMING !in r.tasks) { r = r.copy(tasks = r.tasks + Task.FRAMING); out += Task.FRAMING.label }
            if (r[F.STUD].isBlank()) asks += "2 bys: 2x4 or 2x6?"
        }
        take("""\b2\s*(?:by|x)\s*([46])s?\b""") { set(F.STUD, "2x${it.groupValues[1]}", Task.FRAMING) }
        take("""\b(?:replace|sister|swap)\s+(\d+)\s+(?:\w+\s+)?studs?\b""") { set(F.FIX_STUDS, it.groupValues[1], Task.FRAMING) }
        val wallKind = """(?:(?:new|(outside|exterior)|(bearing|load bearing)|inside|interior|partition)\s+)*"""
        val wall = { m: MatchResult ->
            ftOf(m.groupValues[1])?.let { set(F.WALL_FT, it, Task.FRAMING) }
            if (m.groupValues[2].isNotBlank()) set(F.OUTSIDE, WalkSheet.YES, Task.FRAMING)
            if (m.groupValues[3].isNotBlank()) set(F.BEARING, WalkSheet.YES, Task.FRAMING)
        }
        take("""\b$len\s+(?:long\s+)?(?:of\s+)$wallKind\s*wall\b""", wall) ||
            take("""\b(?:frame|framing|build)\s+(?:me\s+)?(?:up\s+|out\s+)?(?:a\s+|an\s+)?(?:new\s+)?$len\s+(?:long\s+)?$wallKind\s*wall\b""", wall) ||
            // One wall with framing words around it is a length; "8 foot walls" is a height
            (framing && (take("""\b$len\s+long\b()()""", wall) || take("""\b$len\s+(?:long\s+)?$wallKind\s*wall\b(?!\s+height)""", wall) ||
                take("""\bwall\s+(?:(?:is|that's|runs|goes|,)\s*)?$len(?!\s*(?:high|tall|by|x))(?:\s+long)?()()""", wall) ||
                take("""(?<=[,.;]|^)\s*$len(?:\s+long)?\s*(?=[,.;]|$)()()""", wall))) ||
            take("""\b$N\s*-?\s*$FT\s+wall\b(?!\s+height)""") { asks += "${it.groupValues[1]} ft wall: is that how long or how high?" }
        take("""\b(\d+)\s+(?:framed\s+|rough\s+)?openings?\b""") { set(F.WALL_OPENINGS, it.groupValues[1], Task.FRAMING) }

        // The room
        // "12 by 14 by 8" is length, width, height
        take("""\b($side)\s*(?:by|x)\s*($side)\s*(?:by|x)\s*($side)""") { m ->
            val d = m.groupValues.drop(1).map { ftOf(it.trim()) }
            if (d.all { it != null }) { set(F.SIZE, "${d[0]} x ${d[1]}"); set(F.HEIGHT, d[2]!!) }
        }
        take("""\b$N\s*-?\s*$FT\s*(?:high\s+|tall\s+)?(?:ceilings?|walls|wall\s+height|high|tall)\b""") { set(F.HEIGHT, it.groupValues[1]) } ||
            take("""\b(?:ceilings?|walls?)(?:'s|\s+(?:is|are|at))\s+($side)(?!\s*(?:by|x))""") { m -> ftOf(m.groupValues[1].trim())?.let { set(F.HEIGHT, it) } }
        take("""\b$side\s*(?:by|x)\s*$side""") { m ->
            // 4 by 8 is a sheet and 2 by 4 is a stick, not a room
            WalkNumbers.size(m.value.trim())?.takeIf { it.first >= 3 && it.second >= 3 && it != (4.0 to 8.0) }?.let {
                set(F.SIZE, "${two(it.first)} x ${two(it.second)}")
            }
        }

        // Drywall and paint: which surfaces
        take("""\b$N\s*(?:square\s+feet|square\s+foot|sq\.?\s*ft\.?)\s+(?:of\s+)?(?:drywall\s+|sheetrock\s+)?patch\w*""") { set(F.DW_PATCH, it.groupValues[1], Task.DRYWALL) }
        take("""\bpatch\w*\b[^\d,.;]{0,30}\b$N\s*(?:square\s+(?:feet|foot)|sq\.?\s*ft\.?)""") { set(F.DW_PATCH, it.groupValues[1], Task.DRYWALL) }
        take("""\b([1-4])\s+coats?\b""") { coats = it.groupValues[1] }
        fun surfaces(verb: String, task: Task, walls: F, ceiling: F, trim: F?) {
            // Only the word itself is used up, so numbers after it can still be asked about
            Regex("""\b($verb)\b.*?(?=[.;]|\b(?:paint|drywall|sheetrock|then|frame|hang|install|lay)\b|\s*$)""").find(t)?.let { m ->
                t = t.removeRange(m.groups[1]!!.range)
                if (task !in r.tasks) { r = r.copy(tasks = r.tasks + task); out += task.label }
                if (Regex("""\b(?:new wall|both sides)\b""").containsMatchIn(m.value) && task == Task.DRYWALL) set(F.DW_NEW_WALL, WalkSheet.YES, task)
                else if (Regex("""\b(walls?|whole room|everything)\b""").containsMatchIn(m.value)) set(walls, WalkSheet.YES, task)
                if (Regex("""\b(ceilings?|whole room|everything)\b""").containsMatchIn(m.value)) set(ceiling, WalkSheet.YES, task)
                if (trim != null && Regex("""\b(trim|baseboards?|casings?)\b""").containsMatchIn(m.value)) set(trim, WalkSheet.YES, task)
            }
        }
        surfaces("""(?:hang\s+|new\s+|put\s+up\s+|install\s+)*(?:the\s+)?(?:drywall|sheetrock)""", Task.DRYWALL, F.DW_WALLS, F.DW_CEILING, null)
        surfaces("""(?:re)?paint(?:ing)?""", Task.PAINT, F.PT_WALLS, F.PT_CEILING, F.PT_TRIM)

        // Floors
        listOf("""(?:lvp|vinyl plank|laminate|plank flooring)""" to FloorPlan.Type.LVP, """hardwoods?""" to FloorPlan.Type.HARDWOOD, """(?:floor tile|tile floors?|tile)""" to FloorPlan.Type.TILE, """carpet""" to FloorPlan.Type.CARPET)
            .firstOrNull { (w, _) -> take("""\b$w\b""") {} }?.let { set(F.FLOOR_KIND, it.second.word, Task.FLOOR) }
        take("""\bnew\s+(?:baseboards?|base\s+trim)\b""") { if (Task.FLOOR in r.tasks) set(F.FLOOR_BASE, WalkSheet.YES, Task.FLOOR) }

        // Doors and windows already there
        take("""\b(\d+)\s+(?:existing\s+|old\s+)?doors?\b""") { set(F.DOORS, it.groupValues[1]) }
        take("""\b(\d+)\s+(?:existing\s+|old\s+)?windows?\b""") { set(F.WINDOWS, it.groupValues[1]) }
        take("""\b(?:and|is|got|has|with|there's)\s+(?:a|an)\s+(?:existing\s+|old\s+)?window\b""") { if (r[F.WINDOWS].isBlank()) set(F.WINDOWS, "1") }
        take("""\b(?:and|is|got|has|with|there's)\s+(?:a|an)\s+(?:existing\s+|old\s+)?door\b""") { if (r[F.DOORS].isBlank()) set(F.DOORS, "1") }
        // "new vanity", "reset the toilet": into the bathroom's own boxes when they're still empty
        r.extras.forEachIndexed { i, e ->
            val words = e.label.lowercase(Locale.US).split(" or ", " ").filter { it.length > 2 && it != "exhaust" }
            if (e.value.isBlank() && words.isNotEmpty()) take("""\b(new|replace|reset|move|keep|swap)\s+(?:out\s+)?(?:the\s+|a\s+)?(?:\w+\s+)?(${words.joinToString("|") { Regex.escape(it) }})\b""") { m ->
                r = r.copy(extras = r.extras.toMutableList().also { it[i] = e.copy(value = m.value.trim()) }); out += "${e.label}: ${m.value.trim()}"
            }
        }
        // Any number left over was heard but has no sure home
        take("""(?<![\d/.x])\b(\d{1,2})\s+(\d{1,2})\b(?!\s*(?:/|doors?|windows?|hours?))""") { m -> asks += "${m.groupValues[1]} ${m.groupValues[2]}: is that the room, ${m.groupValues[1]} x ${m.groupValues[2]}?" }
        Regex("""(?<![\w/.])\d+(?:\.\d+)?(?:\s*(?:$FT|inch(?:es)?|square\s+feet|sheets?|studs?|hours?|days?))?""").findAll(t).map { it.value.trim() }.distinct().forEach {
            asks += "Heard \"$it\" but not what it's for."
        }
        return Heard(r, out.distinct(), asks.distinct(), spacing, coats)
    }
}
