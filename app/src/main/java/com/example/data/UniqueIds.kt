package com.example.data

import java.security.SecureRandom

/**
 * IDs for records created on this phone (estimates, line items, clients, receipts, change orders).
 *
 * Cloud documents are named from these IDs (e.g. "est_<id>"), so they must never collide across
 * phones or reinstalls — a plain 1, 2, 3 counter restarts after a reinstall and would let two jobs
 * share one cloud document (mixing their photos and items). These are time-based with a random
 * part: unique in practice, still sortable, and small enough to stay exact in Firestore numbers.
 */
object UniqueIds {
    private val random = SecureRandom()
    private const val EPOCH_2024_MS = 1_704_067_200_000L
    private const val RANDOM_SLOTS = 1024L

    @Volatile private var last = 0L

    @Synchronized
    fun next(): Long {
        val millis = (System.currentTimeMillis() - EPOCH_2024_MS).coerceAtLeast(1L)
        var candidate = millis * RANDOM_SLOTS + random.nextInt(RANDOM_SLOTS.toInt())
        // Never hand out the same or a smaller id twice in one session
        if (candidate <= last) candidate = last + 1
        last = candidate
        return candidate
    }

    /** Keeps an explicit id (cloud records, undo/restore); replaces 0 with a fresh unique id. */
    fun orNew(id: Long): Long = if (id == 0L) next() else id
}
