package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.DeckPlan

/**
 * Deck plans saved by hand, one per quote (kept on this phone). A quote with no saved plan gets the one
 * [com.example.domain.DeckPlanReader] reads from its lines.
 */
object DeckPlanStore {
    private const val PREFS = "deck_plans"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun load(estimateId: Long): DeckPlan? = prefs?.getString(key(estimateId), null)?.let { DeckPlan.parse(it) }

    fun save(estimateId: Long, plan: DeckPlan) {
        prefs?.edit()?.putString(key(estimateId), plan.copy(fromQuote = false).encode())?.apply()
    }

    /** Back to the plan read from the quote. */
    fun clear(estimateId: Long) {
        prefs?.edit()?.remove(key(estimateId))?.apply()
    }

    private fun key(id: Long) = "plan_$id"
}
