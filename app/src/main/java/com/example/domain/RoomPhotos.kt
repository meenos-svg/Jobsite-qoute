package com.example.domain

/**
 * Files job photos under walk-through rooms. The photos live in the quote's normal gallery; the room's name goes on the
 * front of the caption ("Kitchen: rot under the window"), so everyone who sees the gallery knows where it was taken.
 */
object RoomPhotos {
    /** The room a photo is filed under, and the room name last written on its caption. */
    data class Tag(val roomId: String, val label: String)

    fun caption(room: String, note: String): String =
        listOf(room.trim(), note.trim()).filter { it.isNotBlank() }.joinToString(": ")

    /** The caption without the room name in front. */
    fun note(caption: String, room: String?): String {
        val c = caption.trim()
        val name = room?.trim().orEmpty()
        return when {
            name.isBlank() -> c
            c == name -> ""
            c.startsWith("$name: ") -> c.removePrefix("$name: ").trim()
            else -> c
        }
    }

    fun encode(tags: Map<Long, Tag>): String =
        tags.entries.joinToString("\n") { (id, t) -> "$id\t${t.roomId}\t${t.label.replace(Regex("[\t\r\n]"), " ")}" }

    fun parse(text: String): Map<Long, Tag> = text.lines().mapNotNull { line ->
        val p = line.split("\t")
        val id = p[0].toLongOrNull()
        if (id == null || p.size < 3) null else id to Tag(p[1], p[2])
    }.toMap()
}
