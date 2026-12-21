package com.example.domain

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * Writes every estimate as one plain-text example for training the phone AI (Field Brain):
 * the contractor's own site notes, the finished scope, the materials and what to verify on site.
 *
 * Client names, job addresses, phone numbers and emails are taken out, and prices are never
 * written, because a model trained on this text can repeat it word for word.
 */
object TrainingNotesExporter {

    data class Result(val text: String, val included: Int, val skipped: Int)

    const val CLIENT_PLACEHOLDER = "the client"
    const val ADDRESS_PLACEHOLDER = "the property"
    const val PHONE_PLACEHOLDER = "[phone]"
    const val EMAIL_PLACEHOLDER = "[email]"

    fun export(estimates: List<EstimateEntity>, lineItems: List<EstimateLineItemEntity>): Result {
        val itemsByEstimate = lineItems.groupBy { it.estimateId }
        val blocks = mutableListOf<String>()
        var skipped = 0
        estimates.sortedWith(compareBy({ it.createdAt }, { it.id })).forEach { estimate ->
            val block = buildExample(estimate, itemsByEstimate[estimate.id].orEmpty())
            if (block == null) skipped++ else blocks += block
        }
        val text = buildString {
            appendLine("# JobSite Quote training notes: ${blocks.size} jobs")
            appendLine("# Client names, addresses, phone numbers, emails and prices are left out.")
            appendLine()
            blocks.forEachIndexed { index, block ->
                appendLine("=== JOB ${index + 1} ===")
                appendLine(block)
            }
        }
        return Result(text = text, included = blocks.size, skipped = skipped)
    }

    /** One job as text, or null when there is nothing to learn from (no site notes, or no scope and no items). */
    fun buildExample(estimate: EstimateEntity, items: List<EstimateLineItemEntity>): String? {
        val notes = scrub(estimate.scopeNotes, estimate).replace(Regex("\\s+"), " ").trim()
        if (notes.isBlank()) return null
        val narrative = scrub(ScopeFreshness.strip(estimate.proposalScopeNarrative), estimate)
            .lines().joinToString("\n") { it.trimEnd() }.trim()
        val ordered = items.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        if (narrative.isBlank() && ordered.isEmpty()) return null

        val title = scrub(estimate.projectTitle, estimate).replace(Regex("\\s+"), " ").trim()
        return buildString {
            if (title.isNotBlank() && !title.equals(ADDRESS_PLACEHOLDER, ignoreCase = true)) {
                appendLine("TITLE: $title")
            }
            appendLine("NOTE: $notes")
            if (narrative.isNotBlank()) {
                appendLine("SCOPE:")
                appendLine(narrative)
            }
            if (ordered.isNotEmpty()) {
                appendLine("MATERIALS:")
                ordered.forEach { item ->
                    val name = scrub(item.itemName, estimate).replace(Regex("\\s+"), " ").trim()
                    if (name.isBlank()) return@forEach
                    val parts = mutableListOf("${formatNumber(item.qty)} ${item.unit.trim()}".trim(), name)
                    if (item.category.isNotBlank()) parts += item.category.trim()
                    if (item.laborHours > 0.0) parts += "${formatNumber(item.laborHours)} labor hrs"
                    appendLine("- " + parts.joinToString(" | "))
                }
            }
            val checks = ordered.filter { it.needsVerification }
            if (checks.isNotEmpty()) {
                appendLine("WATCH FOR:")
                checks.forEach { item ->
                    val name = scrub(item.itemName, estimate).replace(Regex("\\s+"), " ").trim()
                    val note = scrub(item.verificationNote, estimate).replace(Regex("\\s+"), " ").trim()
                    appendLine("- " + if (note.isBlank()) "Verify on site: $name" else "$name: $note")
                }
            }
        }.trimEnd()
    }

    /** Takes this job's client name and address out of [raw], then any phone, email or street address left in it. */
    fun scrub(raw: String, estimate: EstimateEntity): String {
        if (raw.isBlank()) return ""
        // Emails and phones go first, so a name inside an email address is not half-replaced.
        var text = EMAIL.replace(raw, EMAIL_PLACEHOLDER)
        text = PHONE.replace(text, PHONE_PLACEHOLDER)
        addressParts(estimate.jobAddress).forEach { part ->
            text = flexibleLiteral(part).replace(text, ADDRESS_PLACEHOLDER)
        }
        val fullName = estimate.clientName.trim()
        if (isRealClientName(fullName)) {
            text = flexibleLiteral(fullName).replace(text, CLIENT_PLACEHOLDER)
            nameTokens(fullName).forEach { token ->
                text = Regex("(?<![A-Za-z])" + Regex.escape(token) + "(?![A-Za-z])", RegexOption.IGNORE_CASE)
                    .replace(text, CLIENT_PLACEHOLDER)
            }
        }
        text = STREET.replace(text) { match ->
            val middleWords = match.groupValues[1].trim().lowercase(Locale.US).split(Regex("\\s+"))
            if (middleWords.any { it in NOT_STREET_NAME_WORDS }) match.value else ADDRESS_PLACEHOLDER
        }
        text = STATE_ZIP.replace(text, "")
        text = text.replace("$CLIENT_PLACEHOLDER $CLIENT_PLACEHOLDER", CLIENT_PLACEHOLDER)
        return text.replace(Regex("[ \\t]{2,}"), " ")
    }

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString()
        else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    /** The literal text, matched without caring about letter case or how many spaces sit between words. */
    private fun flexibleLiteral(literal: String): Regex =
        Regex(
            literal.trim().split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) },
            RegexOption.IGNORE_CASE
        )

    private fun addressParts(address: String): List<String> {
        val full = address.trim()
        if (full.length < 5) return emptyList()
        val street = full.substringBefore(',').trim()
        val streetIsUsable = street.length >= 5 && street.any(Char::isDigit) && street.any(Char::isLetter)
        return listOfNotNull(full, street.takeIf { streetIsUsable && it != full })
    }

    private fun isRealClientName(name: String): Boolean =
        name.length >= 3 && !name.equals("Valued Client", ignoreCase = true)

    /** Single words of the name worth removing by themselves. Trade words and colors are kept ("mason", "white"). */
    private fun nameTokens(fullName: String): List<String> =
        fullName.split(Regex("[^A-Za-z']+"))
            .filter { it.length >= 3 && it.lowercase(Locale.US) !in WORDS_KEPT_EVEN_IF_A_NAME }

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

    private val PHONE = Regex("(?<!\\d)(?:\\+?1[\\s.-]?)?\\(?\\d{3}\\)?[\\s.-]?\\d{3}[\\s.-]?\\d{4}(?!\\d)")

    /** A house number, one to four name words, then a street word: "40 Walker Rd", "8 Frank Custer Drive". */
    private val STREET = Regex(
        "(?<![\\w/.-])\\d{1,6}\\s+((?:[A-Za-z][A-Za-z.']*\\s+){1,4})" +
            "(?:street|st|road|rd|avenue|ave|drive|dr|lane|ln|boulevard|blvd|highway|hwy|pike|court|circle|terrace|trail)\\b\\.?",
        RegexOption.IGNORE_CASE
    )

    /** Words that show the match is a measurement or a sentence ("2 posts along the drive"), not a street name. */
    private val NOT_STREET_NAME_WORDS = setOf(
        "the", "a", "an", "of", "to", "for", "along", "at", "in", "on", "by", "and", "or", "with", "from", "into",
        "per", "each", "ft", "feet", "foot", "inch", "inches", "sq", "x", "yd", "yards", "lf"
    )

    private val STATE_ZIP = Regex(
        ",?\\s*\\b(?:AL|AK|AZ|AR|CA|CO|CT|DE|DC|FL|GA|HI|ID|IL|IN|IA|KS|KY|LA|ME|MD|MA|MI|MN|MS|MO|MT|NE|NV|NH|NJ|NM|NY|" +
            "NC|ND|OH|OK|OR|PA|RI|SC|SD|TN|TX|UT|VT|VA|WA|WV|WI|WY)\\.?,?\\s+\\d{5}(?:-\\d{4})?\\b"
    )

    private val WORDS_KEPT_EVEN_IF_A_NAME = setOf(
        "mason", "carpenter", "painter", "plumber", "roofer", "tile", "tiler", "glass", "wood", "woods", "stone",
        "brick", "deck", "door", "hall", "wall", "rail", "post", "beam", "sill", "frame", "porch", "storm", "frost",
        "white", "black", "brown", "green", "gray", "grey", "silver", "gold", "rose", "the", "and", "client"
    )
}
