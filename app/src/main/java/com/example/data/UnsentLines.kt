package com.example.data

import android.content.Context
import java.util.concurrent.atomic.AtomicLong

/**
 * Quote lines changed or deleted on this phone that the cloud hasn't confirmed yet. Kept on disk, so an edit made with
 * no signal still wins over the older cloud copy after the app is closed and opened again. Lines carry no edit time of
 * their own in the cloud, so without this list the app can't tell a newer local line from an older cloud one.
 */
class UnsentLines(context: Context) {

    /** [changed]: line id to a stamp. [deleted]: line id to its quote's id and a stamp. A new edit gets a new stamp. */
    data class Marks(val changed: Map<Long, Long> = emptyMap(), val deleted: Map<Long, Pair<Long, Long>> = emptyMap()) {
        val isEmpty: Boolean get() = changed.isEmpty() && deleted.isEmpty()

        fun without(lineIds: Set<Long>) = Marks(changed.filterKeys { it !in lineIds }, deleted.filterKeys { it !in lineIds })
    }

    private val prefs = context.getSharedPreferences("unsent_quote_lines", Context.MODE_PRIVATE)
    private val lastStamp = AtomicLong(System.currentTimeMillis())

    private fun stamp(): Long = lastStamp.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }

    @Synchronized
    fun markChanged(lineIds: Collection<Long>) {
        if (lineIds.isEmpty()) return
        val s = stamp()
        val edit = prefs.edit()
        lineIds.forEach { edit.putString("c$it", "$s").remove("d$it") }
        edit.apply()
    }

    @Synchronized
    fun markDeleted(estimateId: Long, lineIds: Collection<Long>) {
        if (lineIds.isEmpty()) return
        val s = stamp()
        val edit = prefs.edit()
        lineIds.forEach { edit.putString("d$it", "$estimateId|$s").remove("c$it") }
        edit.apply()
    }

    @Synchronized
    fun marks(): Marks {
        val changed = mutableMapOf<Long, Long>()
        val deleted = mutableMapOf<Long, Pair<Long, Long>>()
        prefs.all.forEach { (key, value) ->
            val id = key.drop(1).toLongOrNull() ?: return@forEach
            val text = value as? String ?: return@forEach
            if (key.startsWith("c")) {
                text.toLongOrNull()?.let { changed[id] = it }
            } else if (key.startsWith("d")) {
                val estimateId = text.substringBefore('|').toLongOrNull()
                val s = text.substringAfter('|').toLongOrNull()
                if (estimateId != null && s != null) deleted[id] = estimateId to s
            }
        }
        return Marks(changed, deleted)
    }

    /** Drops [sent] marks the cloud has confirmed. A line edited again since [sent] was read keeps its newer mark. */
    @Synchronized
    fun clear(sent: Marks) {
        if (sent.isEmpty) return
        val now = marks()
        val edit = prefs.edit()
        sent.changed.forEach { (id, s) -> if (now.changed[id] == s) edit.remove("c$id") }
        sent.deleted.forEach { (id, d) -> if (now.deleted[id] == d) edit.remove("d$id") }
        edit.apply()
    }

    @Synchronized
    fun clearAll() = prefs.edit().clear().apply()
}

object LineSync {
    /** True when the phone's own version of a line (an unsent edit or delete) must win over the cloud copy. */
    fun keepLocal(lineId: Long, local: EstimateLineItemEntity?, unsent: UnsentLines.Marks): Boolean =
        if (local == null) lineId in unsent.deleted else lineId in unsent.changed
}
