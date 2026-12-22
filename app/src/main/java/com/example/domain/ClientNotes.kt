package com.example.domain

/**
 * What a client may see of a line's verification note. The checks and the scanner leave reminders for the estimator in
 * those notes ("Typical retail price; confirm with your supplier."), and the proposal prints the notes of every line
 * marked for site verification.
 */
object ClientNotes {
    private val forEstimatorOnly = Regex(
        """typical retail price|confirm with your supplier|\bthe quote has\b|\bconfirm unit price\b""",
        RegexOption.IGNORE_CASE
    )
    private val sentenceEnd = Regex("""(?<=[.!?])\s+""")

    /** [note] without the sentences meant only for the estimator; [fallback] when nothing else is left. */
    fun forClient(note: String, fallback: String): String =
        note.trim().split(sentenceEnd).filterNot { forEstimatorOnly.containsMatchIn(it) }.joinToString(" ").trim().ifBlank { fallback }
}
