package com.example.domain

/**
 * Splits one thing typed or said on the quote, like "Bathroom, 8 by 10. New tub", into the room and what it needs.
 * Plain word rules, no AI. With no room up front it goes under [NO_ROOM], and none of the words are dropped.
 */
object RoomWords {
    const val NO_ROOM = "Job"

    private const val BEFORE = "master|main|guest|kids|kid's|powder|half|full|front|back|side|left|right|upstairs|downstairs|basement|" +
        "first floor|second floor|third floor|1st floor|2nd floor|3rd floor|hall|big|small|spare|laundry|attic|garage"
    // Longest first, so "laundry room" isn't cut to "laundry"
    private const val ROOMS = "living room|dining room|family room|laundry room|utility room|powder room|sun room|sunroom|mud room|mudroom|crawl space|crawlspace|" +
        "bathroom|bedroom|kitchen|hallway|basement|staircase|laundry|outside|foyer|office|closet|garage|pantry|stairs|porch|attic|entry|patio|shed|hall|bath|deck|roof|den|room|whole job"
    private const val AFTER = """(?=\s*(?:[,:;\n]|\.(?!\d)|needs\b|$))"""
    private val ROOM = Regex("""^(?:(?:in|for|the|my|on)\s+)*((?:(?:$BEFORE)\s+){0,3}(?:$ROOMS)(?:\s+\d{1,2}$AFTER)?)\b""", RegexOption.IGNORE_CASE)
    /** "Addition: frame two walls" */
    private val LABEL = Regex("""^([^\n:.,;]{1,40}):\s*(?=\S)""")

    fun split(said: String): Pair<String, String> {
        val text = said.trim()
        val label = LABEL.find(text)?.takeIf { it.groupValues[1].trim().split(Regex("\\s+")).size <= 4 }
        val (name, end) = label?.let { it.groupValues[1] to it.range.last + 1 }
            ?: ROOM.find(text)?.let { it.groupValues[1] to it.range.last + 1 }
            ?: return NO_ROOM to text
        val work = text.substring(end).trimStart(' ', ',', '.', ':', ';', '-', '\n')
        return name.trim().replaceFirstChar { it.uppercase() } to work.ifBlank { text }
    }
}

/** Adds what he said to the room it names: the one already there by that name, or a new one. */
fun WalkSheet.addSaid(said: String): WalkSheet {
    if (said.isBlank()) return this
    val (name, work) = RoomWords.split(said)
    val i = rooms.indexOfFirst { it.name.trim().equals(name, ignoreCase = true) }
    if (i < 0) return copy(rooms = rooms + WalkSheet.Room(name, work, WalkSheet.newId()))
    val r = rooms[i]
    return withRoom(i, r.copy(notes = listOf(r.notes.trimEnd(), work).filter { it.isNotBlank() }.joinToString("\n")))
}
