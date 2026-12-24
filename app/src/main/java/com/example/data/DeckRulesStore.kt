package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.DeckFacts

/**
 * Phillip's deck rules, kept in JobSite on this phone (22-24 Dec: "they don't need connected"). Each rule is stored the
 * way it used to come from Verax, as thing | kind | value, and read with [DeckFacts.fromVerax], so the same limits
 * apply (a value that breaks one is skipped and the built-in stays). Rules not saved here use the built-in value.
 *
 * Once, the first time the deck check runs while Verax answers, his checked Verax deck cards are copied in, so the
 * numbers he already OK'd there aren't lost. After that JobSite never asks Verax for deck rules again.
 */
object DeckRulesStore {
    private const val PREFS = "deck_rules"
    private const val RULES = "rules"
    private const val IMPORTED = "imported_from_verax"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The saved rules (each one a card he set or copied in). */
    fun load(): List<DeckFacts.Card> = decode(prefs?.getString(RULES, null).orEmpty())

    /** The deck check's facts: saved rules over the built-in ones. */
    fun facts(): DeckFacts = DeckFacts.fromVerax(load())

    /** Sets one rule (replacing any saved value for the same thing and kind). */
    fun put(card: DeckFacts.Card) = save(load().filterNot { it.thing == card.thing && it.kind == card.kind } + card.copy(checked = true))

    /** Back to the built-in value for one rule. */
    fun reset(thing: String, kind: String) = save(load().filterNot { it.thing == thing && it.kind == kind })

    fun resetAll() = save(emptyList())

    val importedFromVerax: Boolean get() = prefs?.getBoolean(IMPORTED, false) == true

    /**
     * Copies Verax's checked deck cards in, one time. Rules he already set in JobSite win. [veraxCards] is null when
     * Verax didn't answer; then nothing is marked, so it's tried again next time. Returns how many were copied.
     */
    fun importOnce(veraxCards: List<DeckFacts.Card>?, force: Boolean = false): Int {
        if ((importedFromVerax && !force) || veraxCards == null) return 0
        val have = load()
        // only cards the check can read (the same limits), and never the old 5 ft guard post spacing
        val readable = DeckFacts.fromVerax(veraxCards).fromVeraxNames.toSet()
        val byName = DeckFacts.allRules().associate { (name, c) -> name to (c.thing to c.kind) }
        val keys = readable.mapNotNull { byName[it] }.toSet()
        val copy = veraxCards.filter { it.checked && (it.thing to it.kind) in keys && have.none { h -> h.thing == it.thing && h.kind == it.kind } }
            .distinctBy { it.thing to it.kind }
        save(have + copy)
        prefs?.edit()?.putBoolean(IMPORTED, true)?.apply()
        return copy.size
    }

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
