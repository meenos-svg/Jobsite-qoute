package com.example.data

import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator

/**
 * Immutable line-item baseline captured when a quote is converted to an active field job
 * ("Mark Quote Won -> Start Job"). Preserves exact quoted quantities, order quantities with waste,
 * SKU / Lowe's numbers, unit cost, and labor hours.
 */
data class ApprovedScopeItem(
    val category: String = "General",
    val itemName: String = "Line Item",
    val qty: Double = 0.0,
    val billedQty: Double = 0.0,
    val unit: String = "each",
    val wastePct: Double = 0.0,
    val unitMaterialCost: Double = 0.0,
    val laborHours: Double = 0.0,
    val matchedSkuCode: String? = null,
    val lowesItemNumber: String = "",
    val needsVerification: Boolean = false,
    val verificationNote: String = ""
) {
    fun toFirestoreMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "category" to category.take(80),
            "itemName" to itemName.take(200),
            "qty" to qty.coerceIn(0.0, 1_000_000.0),
            "billedQty" to billedQty.coerceIn(0.0, 1_000_000.0),
            "unit" to unit.take(40),
            "wastePct" to wastePct.coerceIn(0.0, 200.0),
            "unitMaterialCost" to unitMaterialCost.coerceIn(0.0, 10_000_000.0),
            "laborHours" to laborHours.coerceIn(0.0, 100_000.0),
            "matchedSkuCode" to matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.take(80),
            "lowesItemNumber" to lowesItemNumber.trim().take(80),
            "needsVerification" to needsVerification,
            "verificationNote" to verificationNote.trim().take(500)
        )
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    companion object {
        fun fromFirestoreMap(map: Map<String, Any?>): ApprovedScopeItem = ApprovedScopeItem(
            category = (map["category"] as? String)?.ifBlank { "General" } ?: "General",
            itemName = (map["itemName"] as? String)?.ifBlank { "Line Item" } ?: "Line Item",
            qty = (map["qty"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            billedQty = (map["billedQty"] as? Number)?.toDouble()?.coerceAtLeast(0.0)
                ?: (map["qty"] as? Number)?.toDouble()?.coerceAtLeast(0.0)
                ?: 0.0,
            unit = (map["unit"] as? String)?.ifBlank { "each" } ?: "each",
            wastePct = (map["wastePct"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            unitMaterialCost = (map["unitMaterialCost"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            laborHours = (map["laborHours"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            matchedSkuCode = (map["matchedSkuCode"] as? String)?.trim()?.takeIf { it.isNotBlank() },
            lowesItemNumber = (map["lowesItemNumber"] as? String)?.trim().orEmpty(),
            needsVerification = map["needsVerification"] as? Boolean ?: false,
            verificationNote = (map["verificationNote"] as? String).orEmpty()
        )
    }
}

/**
 * Locked baseline snapshot of the original `approved_scope` captured at the moment a quote is
 * marked Won and converted into an active field job. Preserves original items, quantities,
 * quoted material cost, quoted labor hours, and quoted total so the baseline bid is never lost.
 */
data class ApprovedScopeSnapshot(
    val lockedAtMs: Long = 0L,
    val lockedByUid: String = "",
    val lockedByName: String = "",
    val projectTitle: String = "",
    val clientName: String = "",
    val jobAddress: String = "",
    val scopeNotes: String = "",
    val quotedMaterialCost: Double = 0.0,
    val quotedLaborHours: Double = 0.0,
    val quotedLaborCost: Double = 0.0,
    val quotedPreTaxTotal: Double = 0.0,
    val quotedTotal: Double = 0.0,
    val items: List<ApprovedScopeItem> = emptyList()
) {
    val itemCount: Int
        get() = items.size

    fun toJson(): String = ApprovedScopeJsonCodec.encodeValue(toFirestoreMap())

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "lockedAtMs" to lockedAtMs.coerceAtLeast(0L),
        "lockedByUid" to lockedByUid.trim().take(128),
        "lockedByName" to lockedByName.trim().take(120),
        "projectTitle" to projectTitle.trim().take(200),
        "clientName" to clientName.trim().take(200),
        "jobAddress" to jobAddress.trim().take(300),
        "scopeNotes" to scopeNotes.trim().take(10000),
        "quotedMaterialCost" to quotedMaterialCost.coerceIn(0.0, 1_000_000_000.0),
        "quotedLaborHours" to quotedLaborHours.coerceIn(0.0, 1_000_000.0),
        "quotedLaborCost" to quotedLaborCost.coerceIn(0.0, 1_000_000_000.0),
        "quotedPreTaxTotal" to quotedPreTaxTotal.coerceIn(0.0, 1_000_000_000.0),
        "quotedTotal" to quotedTotal.coerceIn(0.0, 1_000_000_000.0),
        "itemCount" to items.size.coerceIn(0, 500),
        "items" to items.take(500).map { it.toFirestoreMap() }
    )

    companion object {
        fun captureFrom(
            estimate: EstimateEntity,
            calculation: EstimateCalculation,
            priceBook: List<PriceBookItemEntity>,
            lockedByUid: String,
            lockedByName: String,
            lockedAtMs: Long = System.currentTimeMillis()
        ): ApprovedScopeSnapshot {
            val pbById = priceBook.associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
            val capturedItems = calculation.lines.map { calcLine ->
                val item = calcLine.item
                val normalizedRef = PriceBookIdNormalizer.normalize(item.matchedSkuCode)
                val pb = normalizedRef.takeIf { it.isNotBlank() }?.let { pbById[it] }
                val resolvedLowes = pb?.lowes_item_number?.trim()?.ifBlank { normalizedRef } ?: normalizedRef
                ApprovedScopeItem(
                    category = item.category.ifBlank { "General" },
                    itemName = item.itemName.ifBlank { "Line Item" },
                    qty = item.qty.coerceAtLeast(0.0),
                    billedQty = calcLine.billedQty.toDouble().coerceAtLeast(0.0),
                    unit = item.unit.ifBlank { "each" },
                    wastePct = item.wastePct.coerceAtLeast(0.0),
                    unitMaterialCost = item.unitMaterialCost.coerceAtLeast(0.0),
                    laborHours = item.laborHours.coerceAtLeast(0.0),
                    matchedSkuCode = resolvedLowes.takeIf { it.isNotBlank() },
                    lowesItemNumber = resolvedLowes,
                    needsVerification = item.needsVerification,
                    verificationNote = item.verificationNote
                )
            }
            return ApprovedScopeSnapshot(
                lockedAtMs = lockedAtMs,
                lockedByUid = lockedByUid.trim(),
                lockedByName = lockedByName.trim().ifBlank { "Team Member" },
                projectTitle = estimate.projectTitle.trim().ifBlank { "Active Job #${estimate.id}" },
                clientName = estimate.clientName.trim(),
                jobAddress = estimate.jobAddress.trim(),
                scopeNotes = estimate.scopeNotes.trim(),
                quotedMaterialCost = calculation.materialSubtotal.toDouble().coerceAtLeast(0.0),
                quotedLaborHours = calculation.totalLaborHours.coerceAtLeast(0.0),
                quotedLaborCost = calculation.laborSubtotal.toDouble().coerceAtLeast(0.0),
                quotedPreTaxTotal = calculation.subtotalBeforeTax.toDouble().coerceAtLeast(0.0),
                quotedTotal = calculation.grandTotal.toDouble().coerceAtLeast(0.0),
                items = capturedItems
            )
        }

        fun captureFromEntities(
            estimate: EstimateEntity,
            lineItems: List<EstimateLineItemEntity>,
            settings: GlobalSettings,
            priceBook: List<PriceBookItemEntity>,
            lockedByUid: String,
            lockedByName: String,
            lockedAtMs: Long = System.currentTimeMillis()
        ): ApprovedScopeSnapshot {
            val calc = EstimateCalculator.calculate(lineItems, settings)
            return captureFrom(
                estimate = estimate,
                calculation = calc,
                priceBook = priceBook,
                lockedByUid = lockedByUid,
                lockedByName = lockedByName,
                lockedAtMs = lockedAtMs
            )
        }

        fun fromJson(raw: String?): ApprovedScopeSnapshot? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val parsed = ApprovedScopeJsonCodec.decodeObject(raw) ?: return null
                fromFirestoreMap(parsed)
            }.getOrNull()
        }

        fun fromFirestoreMap(map: Map<String, Any?>?): ApprovedScopeSnapshot? {
            if (map.isNullOrEmpty()) return null
            val rawItems = map["items"] as? List<*> ?: emptyList<Any>()
            val parsedItems = rawItems.mapNotNull { entry ->
                @Suppress("UNCHECKED_CAST")
                (entry as? Map<String, Any?>)?.let { ApprovedScopeItem.fromFirestoreMap(it) }
            }
            return ApprovedScopeSnapshot(
                lockedAtMs = (map["lockedAtMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                lockedByUid = (map["lockedByUid"] as? String).orEmpty(),
                lockedByName = (map["lockedByName"] as? String).orEmpty(),
                projectTitle = (map["projectTitle"] as? String).orEmpty(),
                clientName = (map["clientName"] as? String).orEmpty(),
                jobAddress = (map["jobAddress"] as? String).orEmpty(),
                scopeNotes = (map["scopeNotes"] as? String).orEmpty(),
                quotedMaterialCost = (map["quotedMaterialCost"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                quotedLaborHours = (map["quotedLaborHours"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                quotedLaborCost = (map["quotedLaborCost"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                quotedPreTaxTotal = (map["quotedPreTaxTotal"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                quotedTotal = (map["quotedTotal"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                items = parsedItems
            )
        }
    }
}

/**
 * Pure-Kotlin RFC-8259 JSON codec for [ApprovedScopeSnapshot] so serialization works identically
 * on Android and pure JVM unit tests without `org.json` Android stubs or extra library plugins.
 */
private object ApprovedScopeJsonCodec {

    fun encodeValue(value: Any?): String = buildString {
        appendValue(this, value)
    }

    private fun appendValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Double -> {
                if (value.isFinite()) sb.append(value) else sb.append("0.0")
            }
            is Float -> {
                if (value.isFinite()) sb.append(value) else sb.append("0.0")
            }
            is Number -> sb.append(value.toString())
            is String -> appendEscapedString(sb, value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (k !is String) continue
                    if (!first) sb.append(',')
                    first = false
                    appendEscapedString(sb, k)
                    sb.append(':')
                    appendValue(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in value) {
                    if (!first) sb.append(',')
                    first = false
                    appendValue(sb, item)
                }
                sb.append(']')
            }
            else -> appendEscapedString(sb, value.toString())
        }
    }

    private fun appendEscapedString(sb: StringBuilder, text: String) {
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        sb.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    fun decodeObject(input: String): Map<String, Any?>? {
        val parser = Parser(input)
        val parsed = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) return null
        @Suppress("UNCHECKED_CAST")
        return parsed as? Map<String, Any?>
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) {
                pos++
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) error("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected character '${src[pos]}' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek('}')) {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                result[key] = value
                skipWhitespace()
                if (peek(',')) {
                    pos++
                } else {
                    expect('}')
                    return result
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val result = ArrayList<Any?>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (peek(',')) {
                    pos++
                } else {
                    expect(']')
                    return result
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) error("Unterminated escape sequence")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) error("Incomplete unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> error("Invalid escape '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string literal")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek('-')) pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloating = false
            if (peek('.')) {
                isFloating = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (peek('e') || peek('E')) {
                isFloating = true
                pos++
                if (peek('+') || peek('-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloating) {
                token.toDouble()
            } else {
                token.toLongOrNull() ?: token.toDouble()
            }
        }

        private fun parseBoolean(): Boolean {
            return when {
                src.startsWith("true", pos) -> {
                    pos += 4
                    true
                }
                src.startsWith("false", pos) -> {
                    pos += 5
                    false
                }
                else -> error("Invalid boolean at index $pos")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            error("Invalid null at index $pos")
        }

        private fun peek(expected: Char): Boolean = pos < src.length && src[pos] == expected

        private fun expect(expected: Char) {
            if (pos >= src.length || src[pos] != expected) {
                error("Expected '$expected' at index $pos")
            }
            pos++
        }
    }
}
