package com.example.domain

import com.example.data.EstimateEntity
import java.util.Locale

/** Takes the client's name, the address, phone numbers and emails out of a job's text before the AI is asked about it. */
object PrivateDetails {

    const val CLIENT_PLACEHOLDER = "the client"
    const val ADDRESS_PLACEHOLDER = "the property"
    const val PHONE_PLACEHOLDER = "[phone]"
    const val EMAIL_PLACEHOLDER = "[email]"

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
