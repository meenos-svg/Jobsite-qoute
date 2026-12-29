package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ChangeOrderStatus(
    val wireValue: String,
    val label: String,
    val shortLabel: String
) {
    PENDING_APPROVAL("pending_approval", "Pending Approval", "Pending"),
    APPROVED("approved", "Approved", "Approved"),
    DECLINED("declined", "Declined", "Declined");

    companion object {
        fun fromWire(value: String?): ChangeOrderStatus = when (value?.trim()?.lowercase()) {
            "approved" -> APPROVED
            "declined" -> DECLINED
            else -> PENDING_APPROVAL
        }
    }
}

/**
 * Single line item inside a Change Order (pulled from the shared Price Book or custom entry).
 * Stored as JSON in Room and as a validated list of maps in Firestore so Change Orders remain
 * cleanly separated from the job's original approved scope items.
 */
data class ChangeOrderItem(
    val category: String = "General",
    val itemName: String = "",
    val qty: Double = 1.0,
    val unit: String = "each",
    val wastePct: Double = 0.0,
    val unitMaterialCost: Double = 0.0,
    val laborHours: Double = 0.0,
    val matchedSkuCode: String? = null,
    val lowesItemNumber: String = ""
) {
    fun toEstimateLineItemEntity(estimateId: Long = 0L, syntheticId: Long = 0L): EstimateLineItemEntity =
        EstimateLineItemEntity(
            id = syntheticId,
            estimateId = estimateId,
            category = category.trim().ifBlank { "General" },
            itemName = itemName.trim().ifBlank { "Change Order Item" },
            qty = qty.coerceAtLeast(0.0),
            unit = unit.trim().ifBlank { "each" },
            wastePct = wastePct.coerceIn(0.0, 200.0),
            unitMaterialCost = unitMaterialCost.coerceAtLeast(0.0),
            laborHours = laborHours.coerceAtLeast(0.0),
            matchedSkuCode = matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }
        )

    fun toFirestoreMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "category" to category.trim().ifBlank { "General" }.take(80),
            "itemName" to itemName.trim().ifBlank { "Change Order Item" }.take(200),
            "qty" to qty.coerceIn(0.0, 1_000_000.0),
            "unit" to unit.trim().ifBlank { "each" }.take(40),
            "wastePct" to wastePct.coerceIn(0.0, 200.0),
            "unitMaterialCost" to unitMaterialCost.coerceIn(0.0, 10_000_000.0),
            "laborHours" to laborHours.coerceIn(0.0, 100_000.0),
            "matchedSkuCode" to matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.take(80),
            "lowesItemNumber" to lowesItemNumber.trim().take(80)
        )
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    companion object {
        fun fromPriceBook(
            item: PriceBookItemEntity,
            qty: Double = 1.0,
            wastePct: Double = 10.0
        ): ChangeOrderItem {
            val normalizedId = PriceBookIdNormalizer.normalize(item.lowes_item_number)
            return ChangeOrderItem(
                category = item.category.ifBlank { "General" },
                itemName = item.itemName,
                qty = qty.coerceAtLeast(0.0),
                unit = item.unit.ifBlank { "each" },
                wastePct = wastePct.coerceIn(0.0, 200.0),
                unitMaterialCost = item.unitCost.coerceAtLeast(0.0),
                // The Price Book holds hours per unit; a change order line holds hours for the whole line
                laborHours = item.defaultLaborHrs.coerceAtLeast(0.0) * qty.coerceAtLeast(0.0),
                matchedSkuCode = normalizedId.takeIf { it.isNotBlank() },
                lowesItemNumber = normalizedId
            )
        }

        fun fromFirestoreMap(map: Map<String, Any?>): ChangeOrderItem {
            val rawLowes = (map["lowesItemNumber"] as? String)?.trim()
                ?.ifBlank { (map["lowes_item_number"] as? String)?.trim() }
                .orEmpty()
            val rawMatched = (map["matchedSkuCode"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            val resolvedLowes = rawLowes.ifBlank { rawMatched.orEmpty() }
            return ChangeOrderItem(
                category = (map["category"] as? String)?.trim()?.ifBlank { "General" } ?: "General",
                itemName = (map["itemName"] as? String)?.trim()?.ifBlank { "Change Order Item" } ?: "Change Order Item",
                qty = (map["qty"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                unit = (map["unit"] as? String)?.trim()?.ifBlank { "each" } ?: "each",
                wastePct = (map["wastePct"] as? Number)?.toDouble()?.coerceIn(0.0, 200.0) ?: 0.0,
                unitMaterialCost = (map["unitMaterialCost"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                laborHours = (map["laborHours"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
                matchedSkuCode = rawMatched ?: resolvedLowes.takeIf { it.isNotBlank() },
                lowesItemNumber = resolvedLowes
            )
        }

        fun encodeListToJson(items: List<ChangeOrderItem>): String =
            ChangeOrderJsonCodec.encodeValue(items.take(200).map { it.toFirestoreMap() })

        fun decodeListFromJson(raw: String?): List<ChangeOrderItem> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val parsed = ChangeOrderJsonCodec.decodeArray(raw) ?: return emptyList()
                parsed.mapNotNull { entry ->
                    @Suppress("UNCHECKED_CAST")
                    (entry as? Map<String, Any?>)?.let { fromFirestoreMap(it) }
                }
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Mid-job Change Order tracked separately from the original approved scope of an active job.
 * - `Pending Approval`: visible as a proposed extra without altering the active job total,
 *   Material Shopping List, or P&L baseline.
 * - `Approved`: automatically adds items to the Material Shopping List, updates the client-facing
 *   Revised Contract Total (Original Bid + Approved Change Orders), and adds revenue/cost to admin P&L.
 */
@Entity(
    tableName = "change_orders",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class ChangeOrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val coNumber: String,
    val title: String,
    val reasonNote: String = "",
    val status: String = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
    val itemsJson: String = "[]",
    val photoIdsJson: String = "[]",
    val createdBy: String = "",
    val createdByUid: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val approvedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun statusEnum(): ChangeOrderStatus = ChangeOrderStatus.fromWire(status)

    val isApproved: Boolean
        get() = statusEnum() == ChangeOrderStatus.APPROVED

    val isPendingApproval: Boolean
        get() = statusEnum() == ChangeOrderStatus.PENDING_APPROVAL

    /** The office said no. It stays on the job for the record and counts toward nothing. */
    val isDeclined: Boolean
        get() = statusEnum() == ChangeOrderStatus.DECLINED

    fun items(): List<ChangeOrderItem> = ChangeOrderItem.decodeListFromJson(itemsJson)

    fun parsedItems(): List<ChangeOrderItem> = items()

    fun photoIds(): List<String> = decodePhotoIdsJson(photoIdsJson)

    companion object {
        fun encodePhotoIdsJson(ids: List<String>): String {
            val clean = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
            return ChangeOrderJsonCodec.encodeValue(clean)
        }

        fun decodePhotoIdsJson(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val parsed = ChangeOrderJsonCodec.decodeArray(raw) ?: return emptyList()
                parsed.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotBlank() } }
                    .distinct()
                    .take(12)
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Pure-Kotlin RFC-8259 JSON codec for Change Order items so serialization works identically
 * on Android and pure JVM unit tests without `org.json` Android stubs.
 */
private object ChangeOrderJsonCodec {

    fun encodeValue(value: Any?): String = buildString {
        appendValue(this, value)
    }

    private fun appendValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Double -> if (value.isFinite()) sb.append(value) else sb.append("0.0")
            is Float -> if (value.isFinite()) sb.append(value) else sb.append("0.0")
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

    fun decodeArray(input: String): List<Any?>? {
        val parser = Parser(input)
        val parsed = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) return null
        @Suppress("UNCHECKED_CAST")
        return parsed as? List<Any?>
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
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
                result[key] = parseValue()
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
            return if (isFloating) token.toDouble() else (token.toLongOrNull() ?: token.toDouble())
        }

        private fun parseBoolean(): Boolean = when {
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
