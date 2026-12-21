package com.example.domain

import kotlin.math.exp

/**
 * Time-based progress for AI tasks, which don't report a real percentage.
 * The bar reaches about 60% at the usual finish time, then keeps creeping toward
 * [MAX_FRACTION] so it never shows "done" before the answer actually arrives.
 */
object AiProgress {
    const val MAX_FRACTION = 0.95f

    /** Usual run times in seconds, used to pace the bar. */
    const val ESTIMATE_SECONDS = 45
    const val QUOTE_CHECK_SECONDS = 35
    const val SCOPE_WRITER_SECONDS = 25

    fun fraction(elapsedMs: Long, expectedSeconds: Int): Float {
        if (elapsedMs <= 0L || expectedSeconds <= 0) return 0f
        val t = elapsedMs / 1000.0 / expectedSeconds
        return (MAX_FRACTION * (1.0 - exp(-t))).toFloat().coerceIn(0f, MAX_FRACTION)
    }

    /** True once the task has run 1.5x its usual time. */
    fun isSlow(elapsedMs: Long, expectedSeconds: Int): Boolean =
        expectedSeconds > 0 && elapsedMs > expectedSeconds * 1500L

    fun elapsedLabel(elapsedMs: Long): String {
        val s = (elapsedMs / 1000L).coerceAtLeast(0L)
        return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
    }
}
