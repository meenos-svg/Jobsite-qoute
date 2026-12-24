package com.example.cad

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
/**
 * Exact drawings and the PDF they print on, copied from the CAD web app (repo Jobsite-CAD, `Cad.kt` and `RoomSheets.kt`),
 * only the parts a deck needs. [Deck] is that app's `Deck.kt`. A fix in one has to be copied to the other.
 *
 * A drawing is kept in real inches (x to the right, y up). No AI and no other app: the numbers go in and the lines come out.
 */
object Cad {
    /** Layers, as named in the DXF. */
    const val FRAME = "FRAME"     // lumber, slab edges, the stair
    const val DIM = "DIM"         // dimension lines and their text
    const val NOTE = "NOTE"       // labels and notes
    const val HIDDEN = "HIDDEN"   // floor lines, references
    const val FIXTURE = "FIXTURE" // tub, toilet, vanity, the door's swing

    private val MC = MathContext(20, RoundingMode.HALF_EVEN)

    data class Seg(val x1: Double, val y1: Double, val x2: Double, val y2: Double, val layer: String)
    /** Text centred on ([x], [y]), [size] tall in drawing inches, turned [angle] degrees anticlockwise. */
    data class Label(val x: Double, val y: Double, val text: String, val size: Double, val angle: Double = 0.0, val layer: String = NOTE,
                     /** Starts at [x] instead of being centred on it (a table's cells). */ val left: Boolean = false, val bold: Boolean = false)

    /** A schedule: [heads] over [rows], the columns sharing its width by [widths]. */
    data class Table(val title: String, val heads: List<String>, val widths: List<Int>, val rows: List<List<String>>)

    /** Another sheet of the set, as a small picture of its page: its number, its name and the PDF page it starts on. [near]: beside the drawing itself. */
    data class Thumb(val no: String, val name: String, val page: Int, val near: Boolean)

    data class Drawing(
        val kind: String, val title: String, val segs: List<Seg>, val labels: List<Label>,
        /** One plain line for the chat and team mode: what was drawn and its key numbers. */
        val summary: String,
        /** Take-off and warnings, shown under the drawing and printed on the PDF. */
        val notes: List<String>,
        /** The call that made it ("wall 12 16 8"), so it can be made again. */
        val call: String,
        /** The same members as real-size 3D pieces, for [Cad3d] (inches; x along, y depth, z up). */
        val parts: List<Part> = emptyList(),
        /** The separate sheets of a drawing that has more than one (a bathroom's plan and walls); empty for the rest. */
        val sheets: List<Drawing> = emptyList(),
        /** The schedules on this sheet. A sheet can be nothing but these, with no [segs]. */
        val tables: List<Table> = emptyList(),
        /** The sheet's number in its set ("A-1"), empty when it isn't in one. */
        val no: String = "",
        /** On the page every other one is found from: the rest of the set. Only the PDF shows them. */
        val thumbs: List<Thumb> = emptyList(),
        /** The front page of a set: what's in it and what's still open. */
        val cover: Drawing? = null,
        /** Printed across the top of every page, like a sample's warning. */
        val stamp: String = "",
    ) {
        val minX get() = min(segs.minOfOrNull { min(it.x1, it.x2) } ?: Double.MAX_VALUE, labels.minOfOrNull { it.x - extent(it).first } ?: Double.MAX_VALUE)
        val maxX get() = max(segs.maxOfOrNull { max(it.x1, it.x2) } ?: -Double.MAX_VALUE, labels.maxOfOrNull { it.x + extent(it).first } ?: -Double.MAX_VALUE)
        val minY get() = min(segs.minOfOrNull { min(it.y1, it.y2) } ?: Double.MAX_VALUE, labels.minOfOrNull { it.y - extent(it).second } ?: Double.MAX_VALUE)
        val maxY get() = max(segs.maxOfOrNull { max(it.y1, it.y2) } ?: -Double.MAX_VALUE, labels.maxOfOrNull { it.y + extent(it).second } ?: -Double.MAX_VALUE)
        /** File name without extension: "wall-12ft-16oc". */
        val fileName: String get() {
            val name = call.lowercase().replace(Regex("[^a-z0-9.]+"), "-").trim('-')
            // a long call is cut short, with a code from all of it so two different drawings never share a name
            return if (name.length <= 80) name else name.take(40).trim('-') + "-" + Integer.toHexString(call.hashCode())
        }
    }

    /**
     * One member in 3D, in inches with x along the wall (or plan), y into it, z up. A [box] spans its two corners; a
     * [profile] (x, z points, anticlockwise) is pushed through y from [y0] to [y1], for a cut stringer.
     */
    data class Part(val name: String, val kind: String, val x0: Double, val y0: Double, val z0: Double, val x1: Double, val y1: Double, val z1: Double,
                    val profile: List<Pair<Double, Double>>? = null)

    /** Kinds of part, for colour: lumber, plate, ribbon, rim, tread, stringer, concrete, floor. */
    internal fun box(name: String, kind: String, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) =
        Part(name, kind, min(x0, x1), min(y0, y1), min(z0, z1), max(x0, x1), max(y0, y1), max(z0, z1))

    /** Rough half-width and half-height a label takes (text about 0.6 of its height per letter). */
    private fun extent(l: Label): Pair<Double, Double> {
        val w = l.text.length * l.size * (if (l.left) 0.6 else 0.3); val h = l.size * 0.6
        return if (abs(l.angle) > 45) h to w else w to h
    }

    // --------------------------------------------------------------------------------------- formatting ---

    /** Inches as a builder writes them, to the nearest 1/16: 7 3/4", 12'-0", 9'-7 1/2". */
    fun ftIn(inches: Double, feet: Boolean = true): String {
        val sixteenths = (inches * 16).roundToLong()
        val neg = sixteenths < 0
        val s = abs(sixteenths)
        val ft = if (feet && s >= 12 * 16) s / (12 * 16) else 0
        val rem = s - ft * 12 * 16
        val whole = rem / 16
        var num = rem % 16; var den = 16L
        while (num != 0L && num % 2 == 0L) { num /= 2; den /= 2 }
        // after feet the inches always show, so 8'-0 1/2" can't be read as 8'-1/2"
        val showWhole = whole > 0 || num == 0L || ft > 0
        val inch = (if (showWhole) "$whole" else "") + (if (num != 0L) (if (showWhole) " " else "") + "$num/$den" else "") + "\""
        return (if (neg) "-" else "") + if (ft > 0) "$ft'-$inch" else inch
    }

    /** A plain number with no needless zeros: 12, 7.75, 2.469. */
    fun plain(x: Double, places: Int = 3): String = BigDecimal(x).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    // ------------------------------------------------------------------------------------------- building ---

    internal class Pen(val text: Double) {
        val segs = mutableListOf<Seg>(); val labels = mutableListOf<Label>(); val parts = mutableListOf<Part>()
        fun line(x1: Double, y1: Double, x2: Double, y2: Double, layer: String = FRAME) { segs += Seg(x1, y1, x2, y2, layer) }
        fun rect(x: Double, y: Double, w: Double, h: Double, layer: String = FRAME) {
            line(x, y, x + w, y, layer); line(x + w, y, x + w, y + h, layer); line(x + w, y + h, x, y + h, layer); line(x, y + h, x, y, layer)
        }
        fun label(x: Double, y: Double, t: String, size: Double = text, angle: Double = 0.0, layer: String = NOTE) { labels += Label(x, y, t, size, angle, layer) }

        /**
         * A dimension from (x1,y1) to (x2,y2), drawn [off] away to the left of the direction of travel (negative: right),
         * with extension lines, 45° ticks and its length as text above the line.
         */
        fun dim(x1: Double, y1: Double, x2: Double, y2: Double, off: Double, text: String? = null) {
            val dx = x2 - x1; val dy = y2 - y1; val len = hypot(dx, dy)
            if (len < 1e-9) return
            val ux = dx / len; val uy = dy / len          // along
            val nx = -uy; val ny = ux                     // left of along
            val gap = this.text * 0.3; val over = this.text * 0.4
            val s = if (off >= 0) 1 else -1
            // extension lines from just off the object to just past the dimension line
            line(x1 + nx * gap * s, y1 + ny * gap * s, x1 + nx * (off + over * s), y1 + ny * (off + over * s), DIM)
            line(x2 + nx * gap * s, y2 + ny * gap * s, x2 + nx * (off + over * s), y2 + ny * (off + over * s), DIM)
            val ax = x1 + nx * off; val ay = y1 + ny * off; val bx = x2 + nx * off; val by = y2 + ny * off
            line(ax, ay, bx, by, DIM)
            val t = this.text * 0.35
            for ((px, py) in listOf(ax to ay, bx to by)) line(px - (ux + nx) * t, py - (uy + ny) * t, px + (ux + nx) * t, py + (uy + ny) * t, DIM)
            var ang = Math.toDegrees(atan2(dy, dx))
            if (ang > 90.0001) ang -= 180 else if (ang < -89.9999) ang += 180
            // text sits on the outer side of the dimension line, reading left to right or bottom to top
            val side = if (off >= 0) 1 else -1
            label((ax + bx) / 2 + nx * this.text * 0.75 * side, (ay + by) / 2 + ny * this.text * 0.75 * side, text ?: ftIn(len), this.text, ang, DIM)
        }
    }

    /**
     * Draws [t] on [p], [width] wide with its top left at ([x], [top]), in letters [size] tall. Only as many rows as fit above
     * [floor], from row [from]; gives where it stopped going down and the next row still to draw.
     */
    internal fun table(p: Pen, t: Table, x: Double, top: Double, width: Double, size: Double, from: Int = 0, floor: Double = -Double.MAX_VALUE): Pair<Double, Int> {
        val step = size * 1.3; val pad = size * 0.5; val all = t.widths.sum().toDouble()
        val xs = t.widths.runningFold(x) { at, w -> at + width * w / all }
        fun cells(row: List<String>, bold: Boolean) = row.mapIndexed { i, c ->
            val most = ((xs[i + 1] - xs[i] - 2 * pad) / (size * (if (bold) 0.64 else 0.5))).toInt().coerceAtLeast(3)
            val out = mutableListOf<String>(); var line = ""
            for (w in c.split(' ')) if (line.isNotEmpty() && line.length + 1 + w.length > most) { out += line; line = w } else line = if (line.isEmpty()) w else "$line $w"
            out + line
        }
        fun high(c: List<List<String>>) = c.maxOf { it.size } * step + pad
        var y = top - size * 1.4
        p.labels += Label(x, y + size * 0.2, t.title.uppercase() + if (from > 0) " (CONTINUED)" else "", size * 1.15, left = true, bold = true)
        y -= size * 0.7
        val start = y; var next = from
        fun put(row: List<String>, bold: Boolean) {
            p.line(x, y, x + width, y)
            val c = cells(row, bold)
            c.forEachIndexed { i, lines -> lines.forEachIndexed { k, l -> p.labels += Label(xs[i] + pad, y - pad / 2 - step * (k + 0.5), l, size, left = true, bold = bold || i == 0 && t.heads.size > 1) } }
            y -= high(c)
        }
        if (t.heads.any { it.isNotEmpty() }) put(t.heads.map { it.uppercase() }, true)
        while (next < t.rows.size && (y - high(cells(t.rows[next], false)) >= floor || next == from && from > 0)) put(t.rows[next++], false)
        p.line(x, y, x + width, y)
        for (v in xs) p.line(v, start, v, y)
        return y to next
    }

    /** Text height for a drawing about [size] inches across. */
    /** How wide each letter from space to ~ is in Helvetica, in thousandths of its size. */
    private val LETTERS = intArrayOf(
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556,
        556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556, 333, 556, 556, 500, 556, 556, 278, 556,
        556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584)

    /** How wide [text] is at size 1. */
    internal fun wide(text: String, bold: Boolean = false) = text.sumOf { LETTERS.getOrElse(it.code - 32) { 556 } } / 1000.0 * if (bold) 1.06 else 1.0

    internal fun textFor(size: Double) = (size / 45.0).coerceIn(1.5, 12.0)

    /**
     * How members are laid out along a wall or rim. Standard: every [oc] inches from the [fromRight] end, measured to
     * the member's centre or ([edges]) its near edge, with flush members at both ends. As-found: [at] lists every
     * member's measured position from that end (to centre or near edge), nothing added.
     */
    data class Layout(val oc: Double = 16.0, val fromRight: Boolean = false, val edges: Boolean = false, val at: List<Double>? = null) {
        fun describe() = (if (at != null) "as-found (${at.size} measured)" else "${plain(oc)}\" o.c.") +
            (if (fromRight) ", from the right end" else "") + (if (edges) ", to edges" else "")
    }

    /** Centres of the members along [length], in drawing x (left end is 0), for [lay] and member thickness [t]. */
    fun layout(length: Double, lay: Layout, t: Double = 1.5): List<Double> {
        val fromStart: List<Double> = if (lay.at != null) {
            lay.at.map { if (lay.edges) it + t / 2 else it }
        } else {
            val out = mutableListOf(t / 2)
            var k = 1
            while (true) {
                val c = k * lay.oc + if (lay.edges) t / 2 else 0.0
                if (c + t / 2 > length - t + 1e-9) break   // would hit the end member
                out += c; k++
            }
            if (length - t / 2 > out.last() + 1e-9) out += length - t / 2
            out
        }
        return fromStart.map { if (lay.fromRight) length - it else it }.sorted()
    }

    /** A spacing as framers say it: 16", 19 3/16", and feet past two feet. */
    fun space(inches: Double) = ftIn(inches, feet = inches >= 24)

    /** Stair side view: risers no taller than [maxRiserIn], each tread [treadIn] deep. */
    fun stairs(riseIn: BigDecimal, maxRiserIn: BigDecimal = BigDecimal("7.75"), treadIn: BigDecimal = BigDecimal(10)): Drawing? {
        if (riseIn.toDouble() < 12 || riseIn.toDouble() > 12 * 20 || maxRiserIn.toDouble() < 4 || maxRiserIn.toDouble() > 12 || treadIn.toDouble() < 6 || treadIn.toDouble() > 24) return null
        // the number of risers is worked exactly, so 77.5 at 7.75 is 10, not 11
        val n = riseIn.divide(maxRiserIn, MC).setScale(0, RoundingMode.CEILING).toInt()
        if (n < 2) return null
        val R = riseIn.toDouble(); val r = R / n; val T = treadIn.toDouble()
        val run = (n - 1) * T
        val p = Pen(textFor(max(R, run)))
        // floors
        p.line(-T * 1.5, 0.0, run + T * 0.2, 0.0, HIDDEN)
        p.line(run, R, run + T * 2, R, HIDDEN)
        // the step profile: up a riser, along a tread
        var x = 0.0; var y = 0.0
        for (i in 1..n) {
            p.line(x, y, x, y + r); y += r
            if (i < n) { p.line(x, y, x + T, y); x += T }
        }
        // stringer: a 2x12 (11 1/4") with its top edge on the nosing line
        val board = 11.25
        val slope = r / T
        val k = hypot(1.0, slope)
        // bottom edge: y = r + slope*x - board*k ; meets the floor at x0, meets the plumb cut at x = run
        val b0 = r - board * k
        val x0 = -b0 / slope
        val yTop = b0 + slope * run
        p.line(x0, 0.0, run, yTop)
        p.line(run, yTop, run, R - r)
        val throat = board - r * T / hypot(r, T)
        // 3D: two cut stringers 36" apart (outside to outside) with 1" treads on them
        val outline = mutableListOf(x0 to 0.0, run to yTop, run to R - r)
        for (i in n - 1 downTo 1) { outline += (i * T) to (i * r); outline += ((i - 1) * T) to (i * r) }
        outline += 0.0 to r; outline += 0.0 to 0.0
        val ccw = outline   // bottom edge up and to the right, then back down the steps: anticlockwise in (x, z)
        val wide = 36.0
        p.parts += Part("stringer 1", "stringer", 0.0, 0.0, 0.0, run, 1.5, R, ccw)
        p.parts += Part("stringer 2", "stringer", 0.0, wide - 1.5, 0.0, run, wide, R, ccw)
        for (i in 1 until n) p.parts += box("tread $i", "tread", (i - 1) * T, 0.0, i * r - 1.0, i * T, wide, i * r)
        // dimensions
        p.dim(run, 0.0, 0.0, 0.0, p.text * 3, ftIn(run) + " RUN")
        p.dim(-T * 1.5, 0.0, -T * 1.5, R, p.text * 2, ftIn(R) + " RISE")
        p.dim(0.0, r, T, r, p.text * 1.8, ftIn(T, feet = false))
        p.dim(0.0, 0.0, 0.0, r, p.text * 1.5, ftIn(r, feet = false))
        val angle = Math.toDegrees(atan2(r, T))
        val slopeLen = hypot(R, run)
        p.label(run / 2 + board, R / 2 - board, "${plain(angle, 1)}°", p.text)
        p.label(run / 2, -p.text * 8, "STAIR SECTION", p.text * 1.3)
        val notes = mutableListOf(
            "$n risers at ${ftIn(r)} (${plain(r, 4)}\"), ${n - 1} treads at ${ftIn(T)}; total run ${ftIn(run)}.",
            "Slope ${plain(angle, 1)}°; rise and run diagonal ${ftIn(slopeLen)}. Stringers drawn as 2x12; throat ${ftIn(throat)}.",
            "Top tread is the upper floor; the stringer's plumb cut is against the header.",
        )
        if (r > 7.75 + 1e-9) notes += "⚠ Riser ${ftIn(r)} is over the IRC 7 3/4\" maximum (R311.7.5.1)."
        if (T < 10 - 1e-9) notes += "⚠ Tread ${ftIn(T)} is under the IRC 10\" minimum (R311.7.5.2)."
        if (throat < 3.5) notes += "⚠ Throat under 3 1/2\": the 2x12 is cut too deep; check with your engineer or use a deeper stringer."
        notes += "Nosings, headroom and the landing aren't drawn."
        return Drawing("stairs", "Stairs ${ftIn(R)} rise", p.segs, p.labels,
            "${ftIn(R)} total rise: $n risers at ${ftIn(r)}, ${n - 1} treads at ${ftIn(T)}, total run ${ftIn(run)}, ${plain(angle, 1)}°.",
            notes, "stairs ${riseIn.toPlainString()} ${maxRiserIn.toPlainString()} ${treadIn.toPlainString()}", p.parts)
    }

    /** [note] in lines of at most [chars] letters, broken between words; lines after the first are set in a little. */
    fun wrap(note: String, chars: Int): List<String> {
        val most = max(chars, 24)
        val out = mutableListOf<String>(); var line = ""
        for (w in note.split(' ')) {
            if (line.isNotBlank() && line.length + 1 + w.length > most) { out += line; line = "   $w" } else line = if (line.isEmpty()) w else "$line $w"
        }
        return out + line
    }

    /** Plain ASCII for DXF and PDF text: × to x, ° to %%d (DXF) or " deg", ⚠ to "!". */
    fun ascii(s: String, dxf: Boolean = true): String = s.replace("×", "x").replace("°", if (dxf) "%%d" else " deg").replace("⚠", "!").replace("…", "...")
        .replace("—", "-").replace("–", "-").filter { it.code in 32..126 }

    // ---------------------------------------------------------------------------------------------- PDF ---

    /** Architectural scales tried, largest first: paper inches per real foot, and how they're written. */
    val SCALES = listOf(
        3.0 to "3\" = 1'-0\"", 1.5 to "1 1/2\" = 1'-0\"", 1.0 to "1\" = 1'-0\"", 0.75 to "3/4\" = 1'-0\"", 0.5 to "1/2\" = 1'-0\"",
        0.375 to "3/8\" = 1'-0\"", 0.25 to "1/4\" = 1'-0\"", 0.1875 to "3/16\" = 1'-0\"", 0.125 to "1/8\" = 1'-0\"",
        0.09375 to "3/32\" = 1'-0\"", 0.0625 to "1/16\" = 1'-0\"", 0.03125 to "1/32\" = 1'-0\"",
    )

    /** The largest scale at which [d] fits a [w]×[h]-point box, or null (then the PDF fits it and says not to scale). */
    fun scaleFor(d: Drawing, w: Double, h: Double): Pair<Double, String>? =
        SCALES.firstOrNull { (s, _) -> val k = s * 72 / 12; (d.maxX - d.minX) * k <= w && (d.maxY - d.minY) * k <= h }

    /**
     * The drawing as a PDF on US Letter, landscape, in vector lines, printed to a true architectural scale
     * when one fits ("1/4\" = 1'-0\""), with a title block and the take-off notes. Notes and warnings that don't fit in the
     * title block go on pages of their own after it. A drawing with [Drawing.sheets] gets a page for each. Hand-written
     * PDF 1.4, no library.
     */
    fun pdf(d: Drawing, date: String = ""): ByteArray {
        val pages = (listOfNotNull(d.cover) + d.sheets.ifEmpty { listOf(d) }).flatMap { pdfPages(it.copy(stamp = d.stamp), date) }
        if (d.sheets.isEmpty()) return pdfFile(d.title, pages)
        // a set's pages say how many there are, so a missing one is noticed, and each has the way back to the whole floor plan
        val x = 792.0 - 36 - NO_W + 10; val home = d.sheets.firstOrNull { it.thumbs.isNotEmpty() }?.no?.let { no -> pages.indexOfFirst { it.no == no } + 1 }
        return pdfFile(d.title, pages.mapIndexed { i, p ->
            val back = home?.takeIf { it != i + 1 }
            Page(p.no, p.body, p.links + listOfNotNull(back?.let { Link(x - 4, 49.0, x + 70, 63.0, "PG $it") }), "0 0 0 rg\nBT /F1 7 Tf ${plain(x)} 43 Td ${pdfText("Page ${i + 1} of ${pages.size}")} Tj ET\n" +
                (if (back == null) "" else "${PDF_COLORS[DIM]} rg\nBT /F1 7 Tf ${plain(x)} 53 Td ${pdfText("${if (d.kind == Deck.WORD) "Overall" else "Floor"} plan: PG $back")} Tj ET\n"))
        })
    }

    /** How many pages [d] takes in a PDF. */
    internal fun pageCount(d: Drawing): Int = pdfPages(d, "").size

    /** Somewhere to tap on a page, in points, that goes to a sheet ("S-5") or a page ("PG 28"). */
    private class Link(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val to: String)
    /** One page: its commands in [body], its sheet's number when it's the first of it, and in [foot] what isn't in a small picture of it. */
    private class Page(val no: String, val body: String, val links: List<Link> = emptyList(), val foot: String = "")
    private val GOES = Regex("""\b[ASPEG]-\d+\b|\bPG \d+\b""")

    /** Points across for a small picture beside a drawing. */
    private const val THUMB = 90.0
    /** Points across for a numbered sheet's own box, in the title block's right corner. */
    private const val NO_W = 84.0

    private fun pdfText(s: String) = "(" + ascii(s, dxf = false).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")"

    private val PDF_COLORS = mapOf(FRAME to "0 0 0", DIM to "0.08 0.4 0.75", NOTE to "0 0 0", HIDDEN to "0.5 0.5 0.5", FIXTURE to "0 0.41 0.36")

    /** [segs] and [labels] as page commands: [k] points to an inch, moved by ([ox], [oy]). Letters are never under [least] points. */
    private fun pdfDraw(segs: List<Seg>, labels: List<Label>, k: Double, ox: Double, oy: Double, least: Double, thin: Boolean = false, links: MutableList<Link>? = null): String {
        val c = StringBuilder()
        fun X(x: Double) = plain(ox + x * k, 3)
        fun Y(y: Double) = plain(oy + y * k, 3)
        val widths = mapOf(FRAME to if (thin) 0.5 else 0.9, DIM to 0.4, NOTE to 0.4, HIDDEN to 0.4, FIXTURE to 0.6)
        for (layer in listOf(HIDDEN, FIXTURE, FRAME, DIM)) {
            val ss = segs.filter { it.layer == layer }
            if (ss.isEmpty()) continue
            c.append("${PDF_COLORS[layer]} RG ${widths[layer]} w ${if (layer == HIDDEN) "[6 3] 0 d" else "[] 0 d"}\n")
            ss.forEach { c.append("${X(it.x1)} ${Y(it.y1)} m ${X(it.x2)} ${Y(it.y2)} l S\n") }
        }
        c.append("[] 0 d\n")
        labels.forEach { l ->
            val size = max(l.size * k, least)
            val t = ascii(l.text, dxf = false)
            val half = if (l.left) 0.0 else wide(t, l.bold) * size / 2
            val a = Math.toRadians(l.angle); val ca = kotlin.math.cos(a); val sa = kotlin.math.sin(a)
            val px = ox + l.x * k - ca * half + sa * size * 0.35; val py = oy + l.y * k - sa * half - ca * size * 0.35
            c.append("BT ${PDF_COLORS[l.layer]} rg /${if (l.bold) "F2" else "F1"} ${plain(size)} Tf ${plain(ca, 5)} ${plain(sa, 5)} ${plain(-sa, 5)} ${plain(ca, 5)} ${plain(px)} ${plain(py)} Tm ${pdfText(l.text)} Tj ET\n")
            if (links != null && l.angle == 0.0) for (g in GOES.findAll(t)) links += Link(px + (g.range.first * 0.54) * size - 3, py - 4, px + (g.range.last + 1) * 0.54 * size + 3, py + size + 2, g.value)
        }
        return c.toString()
    }

    /** The page or pages [d] is on: the drawing, its schedules, and its notes when they don't fit in the title block. */
    private fun pdfPages(d: Drawing, date: String): List<Page> {
        val pw = 792.0; val ph = 612.0; val m = 36.0; val block = 96.0
        val bw = pw - 2 * m; val bh = ph - 2 * m - block - if (d.stamp.isEmpty()) 0.0 else 14.0
        val inset = 12.0; val letters = 7.5; val drawn = d.segs.isNotEmpty(); val set = d.no.isNotEmpty()
        val lines = if (set) 6 else 5
        val short = d.notes.map { wrap(it, if (set) 112 else 118) }
        val fits = short.sumOf { it.size } <= lines
        // in a set what doesn't fit the title block is a list on the sheet, like a schedule; otherwise it's on pages of its own
        val schedules = d.tables + if (set && !fits) listOf(Table("Notes", listOf(""), listOf(100), d.notes.map { listOf(it) })) else emptyList()
        /** The schedules from row [from] of table [at], as low as the title block, under [top]; and the first row left over. */
        fun tables(at: Int, from: Int, top: Double): Triple<Pen, Double, Pair<Int, Int>?> {
            val p = Pen(letters); var y = top; var row = from
            for (i in at until schedules.size) {
                val t = schedules[i]
                // a new schedule starts only where its title, its heads and a row or two have room
                if (y < top && y - 60 < m + block + inset) return Triple(p, y, i to row)
                val (end, next) = table(p, t, m + inset, y - 4, bw - 2 * inset, letters, row, m + block + inset - 0.01)
                if (next < t.rows.size) return Triple(p, end, i to next)
                y = end - letters; row = 0
            }
            return Triple(p, y, null)
        }
        // small pictures of other sheets stand down both sides of the drawing
        val near = d.thumbs.filter { it.near }.take(10); val clear = bw - 24 - if (near.isEmpty()) 0.0 else 2 * (THUMB + 14)
        fun fit(h: Double) = (scaleFor(d, clear, h - 24)) to min(clear / (d.maxX - d.minX), (h - 24) / (d.maxY - d.minY))
        val top = m + block + bh
        // schedules go under the drawing when that hardly shrinks it, and on a page of their own when it would
        val whole = if (schedules.isEmpty()) null else tables(0, 0, top).takeIf { it.third == null }?.let { top - it.second + inset }
        fun k(f: Pair<Pair<Double, String>?, Double>) = f.first?.let { it.first * 72 / 12 } ?: f.second
        val under = if (drawn && whole != null && bh - whole > 100 && k(fit(bh - whole)) >= k(fit(bh)) * 0.75) whole else 0.0
        val room = bh - under
        val f = if (drawn) fit(room) else null

        fun frame(scale: String, name: String, notes: List<String>): String {
            val c = StringBuilder("1 J 1 j\n")
            // border and title block
            c.append("0 G 1 w ${plain(m)} ${plain(m)} ${plain(bw)} ${plain(ph - 2 * m)} re S\n")
            c.append("${plain(m)} ${plain(m + block)} m ${plain(pw - m)} ${plain(m + block)} l S\n")
            if (d.stamp.isNotEmpty()) c.append("0.75 0.1 0.1 rg\nBT /F2 10 Tf ${plain(pw / 2 - d.stamp.length * 3.1)} ${plain(ph - m - 12)} Td ${pdfText(d.stamp)} Tj ET\n")
            c.append("0 0 0 rg\n")
            c.append("BT /F2 13 Tf ${plain(m + 10)} ${plain(m + block - 18)} Td ${pdfText(name)} Tj ET\n")
            val side = pw - m - 230 - if (set) 72 else 0
            if (scale.isNotEmpty()) c.append("BT /F1 9 Tf ${plain(side)} ${plain(m + block - 18)} Td ${pdfText("Scale: $scale")} Tj ET\n")
            c.append("BT /F1 9 Tf ${plain(side)} ${plain(m + block - 31)} Td ${pdfText("Jobsite CAD - exact math")} Tj ET\n")
            if (date.isNotEmpty()) c.append("BT /F1 9 Tf ${plain(side)} ${plain(m + block - 44)} Td ${pdfText(date)} Tj ET\n")
            if (set) {
                c.append("${plain(pw - m - NO_W)} ${plain(m)} m ${plain(pw - m - NO_W)} ${plain(m + block)} l S\n")
                c.append("BT /F1 7 Tf ${plain(pw - m - NO_W + 10)} ${plain(m + block - 14)} Td (SHEET) Tj ET\n")
                c.append("BT /F2 24 Tf ${plain(pw - m - NO_W / 2 - d.no.length * 6.6)} ${plain(m + block / 2 - 8)} Td ${pdfText(d.no)} Tj ET\n")
                // the job is written in by hand
                if (d.stamp.isEmpty()) c.append("BT /F1 9 Tf ${plain(side)} ${plain(m + 10)} Td (Job:) Tj ET\n0.4 w ${plain(side + 22)} ${plain(m + 9)} m ${plain(pw - m - NO_W - 10)} ${plain(m + 9)} l S\n")
            }
            var ny = m + block - 34
            notes.forEach { n -> c.append("BT /F1 ${if (set) "7.5" else "8"} Tf ${plain(m + 10)} ${plain(ny)} Td ${pdfText(n)} Tj ET\n"); ny -= if (set) 9.6 else 11.0 }
            c.append("BT /F1 7 Tf ${plain(m + 10)} ${plain(m + 6)} Td ${pdfText("Check all dimensions on site. Not an engineered drawing.")} Tj ET\n")
            return c.toString()
        }

        // too many for the title block: the whole notes that fit, and all of them on the next page
        val block1 = if (fits) short.flatten() else {
            val first = mutableListOf<String>()
            if (under == 0.0) for (n in short) { if (first.size + n.size > 4) break; first += n }
            first + "All notes and warnings are ${if (!set) "on the next page" else if (under > 0) "above" else "on this sheet's next page"}."
        }
        val pages = mutableListOf<Page>()
        /** A page of this sheet: [draw] adds its commands, and what can be tapped on it to the list it's given. */
        fun page(start: String, draw: (MutableList<Link>) -> String) { val links = mutableListOf<Link>(); val body = start + draw(links); pages += Page(if (pages.isEmpty()) d.no else "", body, links) }
        /** The page [t] starts on, small, its top left corner at ([x], [y]), with its number and name under it. */
        fun thumb(t: Thumb, x: Double, y: Double, wide: Double, links: MutableList<Link>): String {
            val z = wide / bw; val high = (ph - 2 * m - block) * z; val letter = wide / 15
            links += Link(x, y - high - letter * 2.6, x + wide, y, t.no)
            fun words(s: String, f: String, down: Double) = "BT /$f ${plain(letter)} Tf ${plain(x)} ${plain(y - high - letter * down)} Td ${pdfText(s)} Tj ET\n"
            return "q ${plain(x)} ${plain(y - high)} ${plain(wide)} ${plain(high)} re W n ${plain(z, 5)} 0 0 ${plain(z, 5)} ${plain(x - m * z)} ${plain(y - high - (m + block) * z)} cm /T${t.no} Do Q\n" +
                "[] 0 d ${PDF_COLORS[DIM]} RG 0.5 w ${plain(x)} ${plain(y - high)} ${plain(wide)} ${plain(high)} re S\n${PDF_COLORS[DIM]} rg\n" + words("${t.no}   PG ${t.page}", "F2", 1.15) + "0 0 0 rg\n" + words(if (t.name.length <= 29) t.name else t.name.take(27) + "..", "F1", 2.3)
        }
        if (f != null) {
            val scale = k(f)
            val ox = m + (bw - (d.maxX - d.minX) * scale) / 2 - d.minX * scale
            val oy = m + block + under + (room - (d.maxY - d.minY) * scale) / 2 - d.minY * scale
            page(frame(f.first?.second ?: "NOT TO SCALE (fit to page)", d.title, block1)) { links -> pdfDraw(d.segs, d.labels, scale, ox, oy, 5.0, links = links) +
                (if (under > 0) tables(0, 0, m + block + under).first.let { pdfDraw(it.segs, it.labels, 1.0, 0.0, 0.0, 0.0, thin = true, links = links) } else "") +
                near.mapIndexed { i, t -> val left = i < (near.size + 1) / 2; val row = if (left) i else i - (near.size + 1) / 2
                    thumb(t, if (left) m + 10 else pw - m - 10 - THUMB, top - 10 - row * (room - 6) / 5, THUMB, links) }.joinToString("") }
            // then every sheet of the set the same way
            val across = 6; val wide = (bw - 24) / across - 10
            d.thumbs.chunked(across * 4).forEachIndexed { n, some -> page(frame("", "Every sheet at a glance" + if (n > 0) ", continued" else "", if (n == 0) listOf("Tap a picture to go to its page. PG is the page of this PDF.") else emptyList())) { links ->
                some.mapIndexed { i, t -> thumb(t, m + 12 + i % across * (wide + 10) + 5, top - 12 - i / across * (bh - 8) / 4, wide, links) }.joinToString("") } }
        }
        if (schedules.isNotEmpty() && under == 0.0) {
            var at: Pair<Int, Int>? = 0 to 0
            while (at != null) {
                val (p, _, next) = tables(at.first, at.second, top)
                page(frame("", d.title + if (drawn) ", continued" else "", if (pages.isEmpty()) block1 else emptyList())) { links -> pdfDraw(p.segs, p.labels, 1.0, 0.0, 0.0, 0.0, thin = true, links = links) }
                at = next
            }
        }
        if (!fits && !set) d.notes.flatMap { wrap(it, 145) }.chunked(36).forEach { lines ->
            val s = StringBuilder("0 0 0 rg\nBT /F2 13 Tf ${plain(m)} ${plain(ph - m - 12)} Td ${pdfText(d.title + ": notes")} Tj ET\n")
            lines.forEachIndexed { i, n -> s.append("BT /F1 9 Tf ${plain(m)} ${plain(ph - m - 36 - i * 13.0)} Td ${pdfText(n)} Tj ET\n") }
            if (d.stamp.isNotEmpty()) s.append("0.75 0.1 0.1 rg\nBT /F2 10 Tf ${plain(pw / 2 - d.stamp.length * 3.1)} ${plain(m + 7)} Td ${pdfText(d.stamp)} Tj ET\n")
            page(s.toString()) { "" }
        }
        return pages
    }

    private class Stream(val body: ByteArray, val about: String = "")

    /** A PDF file of [pages]. */
    private fun pdfFile(title: String, pages: List<Page>): ByteArray {
        val pw = 792.0; val ph = 612.0
        fun pstr(s: String) = pdfText(s)
        // objects: 1 catalog, 2 pages, 3 and 4 fonts, 5 info, then each page and its content, then the pages that are also shown small, each once
        val small = pages.indices.filter { i -> pages[i].no.isNotEmpty() && pages.any { "/T${pages[i].no} Do" in it.body } }
        val fonts = "/Font << /F1 3 0 R /F2 4 0 R >>"
        fun shown(which: List<Int>) = if (which.isEmpty()) "" else " /XObject << ${which.joinToString(" ") { "/T${pages[it].no} ${6 + pages.size * 2 + small.indexOf(it)} 0 R" }} >>"
        fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)
        fun target(l: Link) = (if (l.to.startsWith("PG ")) l.to.drop(3).toInt() - 1 else pages.indexOfFirst { it.no == l.to }).takeIf { it in pages.indices }
        fun links(i: Int) = pages[i].links.mapNotNull { l -> target(l)?.takeIf { it != i }?.let { "<< /Type /Annot /Subtype /Link /Border [0 0 0] /Rect [${plain(l.x0)} ${plain(l.y0)} ${plain(l.x1)} ${plain(l.y1)}] /Dest [${6 + it * 2} 0 R /Fit] >>" } }.let { if (it.isEmpty()) "" else " /Annots [${it.joinToString(" ")}]" }
        val objs: List<Any> = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [${pages.indices.joinToString(" ") { "${6 + it * 2} 0 R" }}] /Count ${pages.size} >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>",
            "<< /Title ${pstr(title)} /Producer (Jobsite CAD) >>",
        ) + pages.flatMapIndexed { i, page -> listOf(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${plain(pw)} ${plain(ph)}] /Contents ${7 + i * 2} 0 R /Resources << $fonts${shown(small.filter { it == i || "/T${pages[it].no} Do" in page.body })} >>${links(i)} >>",
            Stream(ascii((if (i in small) "/T${page.no} Do\n" else page.body) + page.foot)),
        ) } + small.map { Stream(ascii(pages[it].body), "/Type /XObject /Subtype /Form /BBox [0 0 ${plain(pw)} ${plain(ph)}] /Resources << $fonts >> ") }
        val out = java.io.ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        w("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        objs.forEachIndexed { i, o ->
            offsets += out.size()
            w("${i + 1} 0 obj\n")
            if (o is Stream) { w("<< ${o.about}/Length ${o.body.size} >>\nstream\n"); out.write(o.body); w("\nendstream\n") } else w("$o\n")
            w("endobj\n")
        }
        val xref = out.size()
        w("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { w(String.format("%010d 00000 n \n", it)) }
        w("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R /Info 5 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    /**
     * A set with its PDF page numbers in it: [first] and the cover are made again once the pages are counted, since they're
     * what says where the rest is. Every other sheet stays as it is in [sheets].
     */
    fun paged(sheets: List<Cad.Drawing>, stamp: String, cover: (Map<String, Int>) -> Cad.Drawing, first: ((Map<String, Int>) -> Cad.Drawing)? = null): Pair<Cad.Drawing, List<Cad.Drawing>> {
        fun count(d: Cad.Drawing) = Cad.pageCount(d.copy(stamp = stamp))
        val fixed = sheets.drop(if (first == null) 0 else 1); val counts = fixed.map { count(it) }
        var pages = emptyMap<String, Int>(); var front = cover(pages); var lead = first?.invoke(pages)
        // the numbers can move a line to the next page, and that moves the numbers
        for (n in 0 until 4) {
            var at = 1 + count(front); val now = linkedMapOf(front.no to 1)
            lead?.let { now[it.no] = at; at += count(it) }
            fixed.forEachIndexed { i, d -> now[d.no] = at; at += counts[i] }
            if (now == pages) break
            pages = now; front = cover(pages); lead = first?.invoke(pages)
        }
        return front to listOfNotNull(lead) + fixed
    }

    /**
     * The code each state builds homes to, looked up 23 Dec 2026 from the states' own pages where they say (Phillip: "We're
     * licensed in PA WV and MD"). [island]: its electrical edition still wants an outlet at a kitchen island.
     */
    class Code(val key: String, val state: String, val home: String, val electric: String, val plumbing: String, val local: String, val island: Boolean = true)
    val CODES = listOf(
        Code("pa", "Pennsylvania", "2021 IRC with the state's changes, since January 1, 2026", "The 2021 IRC's own electrical chapters for a house; the city of York lists the 2020 NEC", "The 2021 IRC's plumbing chapters; the city of York lists the 2021 IPC", "Most towns run it themselves, and Philadelphia has its own rules. Ask the town who inspects."),
        Code("wv", "West Virginia", "2018 IRC in the rule the state fire marshal posts", "2020 NEC in that rule", "2018 IPC in that rule", "It's only enforced where the county or city has adopted it. Some have moved up already: Buckhannon went to the 2024 IRC and 2023 NEC in 2026. Ask which one yours is on."),
        Code("md", "Maryland", "2021 IRC with the state's changes", "2017 NEC in the state's list of March 2026", "2021 IPC in that list", "Each county changes it to suit. Baltimore County and the WSSC area run their own plumbing. Ask the county."))
}
