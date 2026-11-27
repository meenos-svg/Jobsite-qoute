package com.example

import com.example.data.BATCH_ITEM_FAILURE_PAUSE_MS
import com.example.data.BATCH_ITEM_TIMEOUT_MS
import com.example.data.executeFaultTolerantBatch
import com.example.data.executeSequentiallyWithPacing
import com.example.data.formatMaskedApiKey
import com.example.data.isRateLimitError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiDiagnosticAndPacingTest {

    @Test
    fun formatMaskedApiKey_returnsMaskedLastFourOrMissing() {
        assertEquals("MISSING", formatMaskedApiKey(null))
        assertEquals("MISSING", formatMaskedApiKey(""))
        assertEquals("MISSING", formatMaskedApiKey("   "))
        assertEquals("••••FXUg", formatMaskedApiKey("SAMPLE_PROJECT_KEY_1234FXUg"))
        assertEquals("••••9876", formatMaskedApiKey("  abcd9876  "))
    }

    @Test
    fun isRateLimitError_detects429AndNestedCauses() {
        assertTrue(isRateLimitError(IllegalStateException("HTTP 429 Too Many Requests")))
        assertTrue(isRateLimitError(RuntimeException("wrapper", IllegalStateException("RESOURCE_EXHAUSTED"))))
        assertTrue(isRateLimitError(IllegalStateException("Rate limit exceeded")))
        assertFalse(isRateLimitError(IllegalStateException("JSON parse error")))
    }

    @Test
    fun executeSequentiallyWithPacing_runsInOrderWithInterItemDelay() = runTest {
        val items = listOf("Stud", "Drywall", "Screws")
        val timestamps = mutableListOf<Long>()
        val progressLog = mutableListOf<String>()

        val (results, error) = executeSequentiallyWithPacing(
            items = items,
            paceDelayMs = 650L,
            rateLimitRetryDelayMs = 1_500L,
            onProgress = { idx, total, name -> progressLog.add("$idx/$total:$name") }
        ) { item ->
            timestamps.add(currentTime)
            "priced:$item"
        }

        assertNull(error)
        assertEquals(listOf("priced:Stud", "priced:Drywall", "priced:Screws"), results)
        assertEquals(listOf("1/3:Stud", "2/3:Drywall", "3/3:Screws"), progressLog)
        assertEquals(listOf(0L, 650L, 1_300L), timestamps)
    }

    @Test
    fun executeSequentiallyWithPacing_retriesOnceOn429AndContinuesOnSingleFailure() = runTest {
        val items = listOf("ItemA", "ItemB", "ItemC")
        var itemAAttempts = 0

        val (results, lastError) = executeSequentiallyWithPacing(
            items = items,
            paceDelayMs = 500L,
            rateLimitRetryDelayMs = 1_500L
        ) { item ->
            when (item) {
                "ItemA" -> {
                    itemAAttempts++
                    if (itemAAttempts == 1) {
                        throw IllegalStateException("429 RESOURCE_EXHAUSTED")
                    }
                    "ok:ItemA"
                }
                "ItemB" -> throw IllegalStateException("Item not found")
                else -> "ok:ItemC"
            }
        }

        assertEquals(2, itemAAttempts)
        assertEquals(listOf("ok:ItemA", "ok:ItemC"), results)
        assertNotNull(lastError)
        assertEquals("Item not found", lastError?.message)
        // Expected virtual time: 1500ms retry on ItemA + 500ms before ItemB + 500ms before ItemC = 2500ms
        assertEquals(2_500L, currentTime)
    }

    @Test
    fun executeFaultTolerantBatch_skipsHungItemAfter15sPauses500msAndContinuesQueue() = runTest {
        val items = listOf("Item1", "HungItem2", "FailedItem3", "Item4")
        val timestamps = mutableListOf<Pair<String, Long>>()
        val failedCallbacks = mutableListOf<Pair<String, String>>()

        val batchResult = executeFaultTolerantBatch(
            items = items,
            perItemTimeoutMs = BATCH_ITEM_TIMEOUT_MS,
            paceDelayMs = 650L,
            failurePauseMs = BATCH_ITEM_FAILURE_PAUSE_MS,
            onItemFailed = { item, reason -> failedCallbacks.add(item to reason) }
        ) { item ->
            timestamps.add(item to currentTime)
            when (item) {
                "HungItem2" -> {
                    // Simulate a stalled Gemini/network response exceeding 15s
                    delay(60_000L)
                    "never"
                }
                "FailedItem3" -> throw IllegalStateException("HTTP 503 Service Unavailable")
                else -> "ok:$item"
            }
        }

        assertFalse(batchResult.canceled)
        assertEquals(listOf("ok:Item1", "ok:Item4"), batchResult.results)
        assertEquals(2, batchResult.failures.size)
        assertEquals("HungItem2", batchResult.failures[0].item)
        assertEquals("Timed out after 15s", batchResult.failures[0].reason)
        assertEquals("FailedItem3", batchResult.failures[1].item)
        assertEquals("HTTP 503 Service Unavailable", batchResult.failures[1].reason)
        assertEquals(
            listOf("HungItem2" to "Timed out after 15s", "FailedItem3" to "HTTP 503 Service Unavailable"),
            failedCallbacks
        )
        // Virtual timeline:
        // Item1 @ 0ms -> +650ms pace
        // HungItem2 @ 650ms -> times out at 15_650ms -> +500ms failure pause
        // FailedItem3 @ 16_150ms -> fails immediately -> +500ms failure pause
        // Item4 @ 16_650ms -> succeeds
        assertEquals(
            listOf("Item1" to 0L, "HungItem2" to 650L, "FailedItem3" to 16_150L, "Item4" to 16_650L),
            timestamps
        )
    }

    @Test
    fun executeFaultTolerantBatch_cancelsImmediatelyAndPreservesRefreshedItems() = runTest {
        val items = listOf("Item1", "Item2", "Item3", "Item4")
        val savedSoFar = mutableListOf<String>()

        val job = launch {
            executeFaultTolerantBatch(
                items = items,
                perItemTimeoutMs = BATCH_ITEM_TIMEOUT_MS,
                paceDelayMs = 500L,
                failurePauseMs = 500L,
                onItemSucceeded = { _, res -> savedSoFar.add(res) }
            ) { item ->
                if (item == "Item3") {
                    delay(10_000L) // In-flight when user clicks Stop
                }
                "saved:$item"
            }
        }

        // Let Item1 (0ms) + 500ms pause + Item2 (500ms) + 500ms pause + Item3 start (1000ms) run
        advanceTimeBy(1_200L)
        assertEquals(listOf("saved:Item1", "saved:Item2"), savedSoFar)

        // User taps Stop while Item3 is in-flight
        job.cancel()
        job.join()

        // Item1 and Item2 were already captured; Item3 and Item4 were aborted cleanly
        assertEquals(listOf("saved:Item1", "saved:Item2"), savedSoFar)
        assertTrue(job.isCancelled)
    }
}
