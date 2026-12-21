package com.example

import com.example.domain.AiProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProgressTest {

    @Test
    fun barStartsEmptyAndNeverFills() {
        assertEquals(0f, AiProgress.fraction(0L, 30), 0f)
        assertTrue(AiProgress.fraction(10 * 60_000L, 30) <= AiProgress.MAX_FRACTION)
    }

    @Test
    fun barIsAboutSixtyPercentAtUsualTime() {
        assertEquals(0.60f, AiProgress.fraction(30_000L, 30), 0.01f)
    }

    @Test
    fun barOnlyMovesForward() {
        var last = 0f
        for (ms in 0L..120_000L step 1_000L) {
            val f = AiProgress.fraction(ms, 30)
            assertTrue(f >= last)
            last = f
        }
    }

    @Test
    fun slowFlagAfterOneAndAHalfTimesUsual() {
        assertFalse(AiProgress.isSlow(44_000L, 30))
        assertTrue(AiProgress.isSlow(46_000L, 30))
    }

    @Test
    fun elapsedLabels() {
        assertEquals("9s", AiProgress.elapsedLabel(9_400L))
        assertEquals("1m 5s", AiProgress.elapsedLabel(65_000L))
    }
}
