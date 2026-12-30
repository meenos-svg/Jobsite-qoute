package com.example.domain

import com.example.data.EstimateLineItemEntity

/**
 * What a client may see of a line's verification note. The checks, the AI and the scanner leave reminders for the
 * estimator in those notes ("Starting numbers, not from your Price Book."), and the proposal prints the notes of every
 * line marked for site verification. It works on the words, so quotes saved with those reminders are covered too.
 *
 * A new reminder written into a line's note has to be caught here; ClientNotesTest holds the ones there are.
 */
object ClientNotes {
    private val forEstimatorOnly = Regex(
        """typical retail price|confirm with your supplier|\bconfirm unit price\b|\bthe quote\b|\bon the quote\b|\bprice book\b|\bstarting (?:prices?|numbers?)\b|\brough (?:number|rule|price)\b|""" +
            """\bitem (?:number|#)|\blowe'?s\b|\bstore price\b|\bAI (?:price|hours|estimate)\b|\bno (?:price|hours) yet\b|\bman-?hours?\b|\bestimated hours\b|\bthe size wasn't given\b|""" +
            """\bfrom the walk-through\.|\btick it\b|\bthis fills in\b|\bsupplies in the price\b|\bturns in the receipt\b|\bnever mix bleach\b|\bpoison gas\b|\bheader table\b|\bdump fees\b|""" +
            """\b(?:staging|scaffold\w*) (?:adds?|isn't)\b|\b(?:ladders and staging)\b|% longer\b|\btake (?:this|it) off if\b|\bchange it if\b|\bskip (?:it|this) if\b|\bnotes call for\b|\bcutter's price\b""",
        RegexOption.IGNORE_CASE
    )
    /** The second half of a reminder: "Check them." */
    private val checkIt = Regex("""^check (?:it|them|this|the price|the pack size|the hours)\.?$""", RegexOption.IGNORE_CASE)
    /** How an amount was worked out: "12 ft x 28 ft = 336 sq ft". */
    private val math = Regex("""\d[^=]*=\s*\$?\d""")
    private val sentenceEnd = Regex("""(?<=[.!?])\s+""")

    private fun kept(note: String): String = note.trim().split(sentenceEnd).mapNotNull { s ->
        when {
            forEstimatorOnly.containsMatchIn(s) || checkIt.matches(s.trim()) -> null
            math.containsMatchIn(s) -> s.split(";").filterNot { math.containsMatchIn(it) }.joinToString(";").trim().takeIf { it.any(Char::isLetter) }?.replaceFirstChar { it.uppercase() }
            else -> s
        }
    }.joinToString(" ").trim()

    /** [note] without the parts meant only for the estimator; [fallback] when nothing else is left. */
    fun forClient(note: String, fallback: String): String = kept(note).ifBlank { fallback }

    /** The line has something for the client to know about. A line marked only so the estimator checks its price doesn't. */
    fun shows(item: EstimateLineItemEntity): Boolean = item.needsVerification && (item.verificationNote.isBlank() || kept(item.verificationNote).isNotBlank())
}
