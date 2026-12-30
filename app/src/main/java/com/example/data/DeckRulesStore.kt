package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.DeckFacts

/**
 * Phillip's deck rules, kept in JobSite on this phone. Each one is saved as thing | kind | value and read with
 * [DeckFacts.fromRules], so the limits there apply (a value that breaks one is skipped and the built-in stays).
 * Rules not saved here use the built-in value.
 */
object DeckRulesStore {
    private const val PREFS = "deck_rules"
    private const val RULES = "rules"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The saved rules (each one a card he set). */
    fun load(): List<DeckFacts.Card> = decode(prefs?.getString(RULES, null).orEmpty())

    /** The deck check's facts: saved rules over the built-in ones. */
    fun facts(): DeckFacts = DeckFacts.fromRules(load())

    /** Sets one rule (replacing any saved value for the same thing and kind). */
    fun put(card: DeckFacts.Card) = save(load().filterNot { it.thing == card.thing && it.kind == card.kind } + card.copy(checked = true))

    /** Back to the built-in value for one rule. */
    fun reset(thing: String, kind: String) = save(load().filterNot { it.thing == thing && it.kind == kind })

    fun resetAll() = save(emptyList())

    private fun save(cards: List<DeckFacts.Card>) {
        prefs?.edit()?.putString(RULES, encode(cards))?.apply()
    }

    internal fun encode(cards: List<DeckFacts.Card>): String =
        cards.joinToString("\n") { listOf(it.thing, it.kind, it.text).joinToString("|") { s -> s.replace("|", " ").replace("\n", " ") } }

    internal fun decode(text: String): List<DeckFacts.Card> = text.lines().mapNotNull { l ->
        val p = l.split("|")
        if (p.size >= 3 && p[0].isNotBlank() && p[1].isNotBlank()) DeckFacts.Card(p[0], p[1], p[2]) else null
    }
}
