package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which Lowe's Item #s a person checked (true), and which came from a search and nobody has yet (false). Kept on this phone only. */
class NumberChecks(context: Context) {
    private val prefs = context.getSharedPreferences("item_number_checks", Context.MODE_PRIVATE)
    private val _marks = MutableStateFlow(prefs.all.mapNotNull { (number, ok) -> (ok as? Boolean)?.let { number to it } }.toMap())
    val marks: StateFlow<Map<String, Boolean>> = _marks.asStateFlow()

    fun confirm(numbers: Collection<String?>) = save(numbers.map(::key).filter { it.isNotBlank() }.associateWith { true })

    /** A search came up with [number]. One a person already checked stays checked. */
    fun fromSearch(number: String?) {
        val key = key(number)
        if (key.isNotBlank() && _marks.value[key] != true) save(mapOf(key to false))
    }

    /** A person says [number] is right for this item, whatever the Price Book calls it. */
    fun confirmFor(number: String?, itemName: String) {
        if (key(number).isBlank()) return
        save(mapOf(key(number) to true, forItem(number, itemName) to true))
    }

    /** A person says [number] is wrong for this item, so searches stop offering it. */
    fun wrongFor(number: String?, itemName: String) {
        if (key(number).isBlank()) return
        save(mapOf(key(number) to false, forItem(number, itemName) to false))
    }

    /** "Not at my store": searches stop offering [number] for anything. */
    fun notSoldHere(number: String?) {
        if (key(number).isNotBlank()) save(mapOf(notSold(number) to false))
    }

    @Synchronized
    private fun save(new: Map<String, Boolean>) {
        if (new.isEmpty()) return
        prefs.edit().apply { new.forEach { (number, ok) -> putBoolean(number, ok) } }.apply()
        _marks.value = _marks.value + new
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _marks.value = emptyMap()
    }

    companion object {
        fun notSold(number: String?): String = "store|" + key(number)

        /** One number on one item, by the item's plain name. */
        fun forItem(number: String?, itemName: String): String =
            key(number) + "|" + com.example.domain.StoreNumbers.productName(itemName).lowercase().split(Regex("[^a-z0-9/.]+")).filter { it.isNotBlank() }.joinToString(" ")

        /** Leading zeros don't make it another number. Our own CUSTOM-XXXX codes aren't store numbers. */
        fun key(number: String?): String =
            PriceBookIdNormalizer.normalize(number).takeUnless { PriceBookIdNormalizer.isCustomId(it) }?.trimStart('0').orEmpty()
    }
}
