package com.example.data

import java.util.UUID

/**
 * Tri-state status for each milestone / inspection item in a job's checklist.
 */
enum class ChecklistItemStatus(val wireValue: String, val label: String) {
    PENDING("pending", "Pending"),
    COMPLETED("completed", "Complete"),
    NOT_APPLICABLE("na", "N/A");

    companion object {
        fun fromWire(value: String?): ChecklistItemStatus = when (value?.trim()?.lowercase()) {
            "completed", "complete", "done", "checked", "passed" -> COMPLETED
            "na", "n/a", "not_applicable", "skipped" -> NOT_APPLICABLE
            else -> PENDING
        }
    }
}

/**
 * Single milestone or inspection step on a job checklist, with team audit trail
 * recording who checked it off (or marked it N/A) and when.
 */
data class JobChecklistItem(
    val id: String,
    val title: String,
    val status: String = ChecklistItemStatus.PENDING.wireValue,
    val isCustom: Boolean = false,
    val completedByUid: String = "",
    val completedByName: String = "",
    val completedAtMs: Long? = null,
    val note: String = ""
) {
    fun statusEnum(): ChecklistItemStatus = ChecklistItemStatus.fromWire(status)

    val isCompleted: Boolean
        get() = statusEnum() == ChecklistItemStatus.COMPLETED

    val isNotApplicable: Boolean
        get() = statusEnum() == ChecklistItemStatus.NOT_APPLICABLE

    fun toFirestoreMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any?>(
            "id" to id.trim().take(80).ifBlank { "item_${UUID.randomUUID().toString().take(8)}" },
            "title" to title.trim().take(160).ifBlank { "Milestone" },
            "status" to statusEnum().wireValue,
            "isCustom" to isCustom,
            "completedByUid" to completedByUid.trim().take(128),
            "completedByName" to completedByName.trim().take(120),
            "completedAtMs" to completedAtMs?.takeIf { it > 0L },
            "note" to note.trim().take(400)
        )
        @Suppress("UNCHECKED_CAST")
        return map.filterValues { it != null } as Map<String, Any>
    }

    companion object {
        fun fromFirestoreMap(map: Map<String, Any?>): JobChecklistItem? {
            val rawTitle = (map["title"] as? String)?.trim().orEmpty()
            if (rawTitle.isBlank()) return null
            val rawId = (map["id"] as? String)?.trim().orEmpty()
                .ifBlank { "item_${rawTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(32)}" }
            val status = ChecklistItemStatus.fromWire(map["status"] as? String).wireValue
            val isCustom = (map["isCustom"] as? Boolean) ?: false
            val byUid = (map["completedByUid"] as? String)?.trim().orEmpty()
            val byName = (map["completedByName"] as? String)?.trim().orEmpty()
            val atMs = (map["completedAtMs"] as? Number)?.toLong()?.takeIf { it > 0L }
            val note = (map["note"] as? String)?.trim().orEmpty()
            return JobChecklistItem(
                id = rawId,
                title = rawTitle,
                status = status,
                isCustom = isCustom,
                completedByUid = byUid,
                completedByName = byName,
                completedAtMs = atMs,
                note = note
            )
        }
    }
}

/**
 * Deterministic completion summary for displaying progress bars and badges
 * (e.g., "4 of 6 Complete" or "4 of 5 Complete • 1 N/A").
 */
data class JobChecklistProgress(
    val completedCount: Int,
    val applicableCount: Int,
    val naCount: Int,
    val totalCount: Int
) {
    val remainingCount: Int
        get() = (applicableCount - completedCount).coerceAtLeast(0)

    val progressFraction: Float
        get() = when {
            applicableCount > 0 -> (completedCount.toFloat() / applicableCount.toFloat()).coerceIn(0f, 1f)
            naCount > 0 -> 1f
            else -> 0f
        }

    val isAllDone: Boolean
        get() = totalCount > 0 && remainingCount == 0

    val summaryLabel: String
        get() = when {
            applicableCount == 0 && naCount > 0 -> "All N/A ($naCount)"
            naCount > 0 -> "$completedCount of $applicableCount Complete • $naCount N/A"
            else -> "$completedCount of $applicableCount Complete"
        }

    val compactLabel: String
        get() = when {
            applicableCount == 0 && naCount > 0 -> "N/A"
            naCount > 0 -> "$completedCount/$applicableCount ($naCount N/A)"
            else -> "$completedCount/$applicableCount"
        }
}

/**
 * Pure-Kotlin manager for pre-populating standard residential construction milestones,
 * toggling completion / N/A with audit trails, adding/deleting custom items, and serializing
 * cleanly for Room SQLite + shared company Firestore sync.
 */
object JobChecklistManager {

    const val MAX_CHECKLIST_ITEMS: Int = 50

    val QUICK_CUSTOM_SUGGESTIONS: List<String> = listOf(
        "Dumpster Delivered",
        "Utility Locate (811) Complete",
        "Framing Inspection Passed",
        "Electrical / Plumbing Trim-Out",
        "Punch List Resolved",
        "Final Cleanup & Haul-Off"
    )

    fun defaultItems(): List<JobChecklistItem> = listOf(
        JobChecklistItem(
            id = "default_site_measurements",
            title = "Site Measurements & Photos Verified",
            isCustom = false
        ),
        JobChecklistItem(
            id = "default_materials_ordered",
            title = "Materials Ordered / Staged",
            isCustom = false
        ),
        JobChecklistItem(
            id = "default_permit_pulled",
            title = "Permit Pulled (if required)",
            isCustom = false
        ),
        JobChecklistItem(
            id = "default_rough_in_inspection",
            title = "Rough-In Inspection Passed",
            isCustom = false
        ),
        JobChecklistItem(
            id = "default_final_inspection",
            title = "Final Inspection Passed",
            isCustom = false
        ),
        JobChecklistItem(
            id = "default_final_walkthrough",
            title = "Final Walkthrough & Client Sign-Off",
            isCustom = false
        )
    )

    fun parseOrDefault(rawJson: String?): List<JobChecklistItem> {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isBlank()) return defaultItems()
        val parsed = runCatching {
            decodeChecklistJson(trimmed)
        }.getOrNull()
        return if (parsed.isNullOrEmpty()) {
            defaultItems()
        } else {
            parsed.take(MAX_CHECKLIST_ITEMS)
        }
    }

    fun serialize(items: List<JobChecklistItem>): String {
        val normalized = if (items.isEmpty()) defaultItems() else items.take(MAX_CHECKLIST_ITEMS)
        val sb = StringBuilder(normalized.size * 128 + 4)
        sb.append('[')
        normalized.forEachIndexed { index, item ->
            if (index > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"").append(escapeJson(item.id)).append("\",")
            sb.append("\"title\":\"").append(escapeJson(item.title)).append("\",")
            sb.append("\"status\":\"").append(escapeJson(item.statusEnum().wireValue)).append("\",")
            sb.append("\"isCustom\":").append(item.isCustom).append(',')
            sb.append("\"completedByUid\":\"").append(escapeJson(item.completedByUid)).append("\",")
            sb.append("\"completedByName\":\"").append(escapeJson(item.completedByName)).append("\",")
            sb.append("\"completedAtMs\":").append(item.completedAtMs?.toString() ?: "null").append(',')
            sb.append("\"note\":\"").append(escapeJson(item.note)).append('"')
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private fun decodeChecklistJson(input: String): List<JobChecklistItem> {
        val parser = SimpleJsonParser(input)
        val root = parser.parseValue() as? List<*> ?: return emptyList()
        val result = mutableListOf<JobChecklistItem>()
        for (element in root) {
            @Suppress("UNCHECKED_CAST")
            val obj = element as? Map<String, Any?> ?: continue
            JobChecklistItem.fromFirestoreMap(obj)?.let { result += it }
        }
        return result
    }

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '[' -> parseArray()
                '{' -> parseObject()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == ']') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return list
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos < src.length && src[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == '}') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return map
        }

        private fun parseString(): String {
            if (pos >= src.length || src[pos] != '"') return ""
            pos++ // opening '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                if (ch == '"') break
                if (ch == '\\' && pos < src.length) {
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
                            if (pos + 4 <= src.length) {
                                val hex = src.substring(pos, pos + 4)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else {
                if (src.startsWith("false", pos)) pos += 5
                false
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) pos += 4
            return null
        }

        private fun parseNumber(): Number? {
            val start = pos
            while (pos < src.length && src[pos] in "0123456789-+.eE") pos++
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull()
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }

    fun toFirestoreMaps(items: List<JobChecklistItem>): List<Map<String, Any>> =
        items.take(MAX_CHECKLIST_ITEMS).map { it.toFirestoreMap() }

    fun fromFirestoreMaps(rawList: List<Map<String, Any?>>): List<JobChecklistItem> {
        val parsed = rawList.mapNotNull { JobChecklistItem.fromFirestoreMap(it) }
        return if (parsed.isEmpty()) emptyList() else parsed.take(MAX_CHECKLIST_ITEMS)
    }

    fun computeProgress(items: List<JobChecklistItem>): JobChecklistProgress {
        val effective = if (items.isEmpty()) defaultItems() else items
        val total = effective.size
        val na = effective.count { it.isNotApplicable }
        val completed = effective.count { it.isCompleted }
        val applicable = (total - na).coerceAtLeast(0)
        return JobChecklistProgress(
            completedCount = completed,
            applicableCount = applicable,
            naCount = na,
            totalCount = total
        )
    }

    fun toggleCompleted(
        items: List<JobChecklistItem>,
        itemId: String,
        actorUid: String,
        actorName: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<JobChecklistItem> {
        val cleanName = actorName.trim().ifBlank { "Team Member" }
        val cleanUid = actorUid.trim()
        return items.map { item ->
            if (item.id != itemId) {
                item
            } else if (item.isCompleted) {
                item.copy(
                    status = ChecklistItemStatus.PENDING.wireValue,
                    completedByUid = "",
                    completedByName = "",
                    completedAtMs = null
                )
            } else {
                item.copy(
                    status = ChecklistItemStatus.COMPLETED.wireValue,
                    completedByUid = cleanUid,
                    completedByName = cleanName,
                    completedAtMs = nowMs
                )
            }
        }
    }

    fun toggleNotApplicable(
        items: List<JobChecklistItem>,
        itemId: String,
        actorUid: String,
        actorName: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<JobChecklistItem> {
        val cleanName = actorName.trim().ifBlank { "Team Member" }
        val cleanUid = actorUid.trim()
        return items.map { item ->
            if (item.id != itemId) {
                item
            } else if (item.isNotApplicable) {
                item.copy(
                    status = ChecklistItemStatus.PENDING.wireValue,
                    completedByUid = "",
                    completedByName = "",
                    completedAtMs = null
                )
            } else {
                item.copy(
                    status = ChecklistItemStatus.NOT_APPLICABLE.wireValue,
                    completedByUid = cleanUid,
                    completedByName = cleanName,
                    completedAtMs = nowMs
                )
            }
        }
    }

    fun addCustomItem(
        items: List<JobChecklistItem>,
        title: String,
        note: String = ""
    ): List<JobChecklistItem> {
        val cleanTitle = title.trim().take(160)
        if (cleanTitle.isBlank() || items.size >= MAX_CHECKLIST_ITEMS) return items
        val newItem = JobChecklistItem(
            id = "custom_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            title = cleanTitle,
            status = ChecklistItemStatus.PENDING.wireValue,
            isCustom = true,
            note = note.trim().take(400)
        )
        return items + newItem
    }

    fun updateItemNote(
        items: List<JobChecklistItem>,
        itemId: String,
        note: String
    ): List<JobChecklistItem> {
        val cleanNote = note.trim().take(400)
        return items.map { item ->
            if (item.id == itemId) item.copy(note = cleanNote) else item
        }
    }

    fun deleteCustomItem(
        items: List<JobChecklistItem>,
        itemId: String
    ): List<JobChecklistItem> {
        return items.filterNot { it.id == itemId && it.isCustom }
    }
}
