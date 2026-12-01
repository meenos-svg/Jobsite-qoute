package com.example

import com.example.ui.userFacingAiError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiErrorMessageTest {

    @Test
    fun dnsFailure_becomesPlainEnglish() {
        val raw = IllegalStateException(
            "Unable to resolve host \"generativelanguage.googleapis.com\": No address associated with hostname",
            java.net.UnknownHostException("generativelanguage.googleapis.com")
        )
        val msg = userFacingAiError(raw, "fallback")
        assertTrue(msg.startsWith("Can't reach the AI servers"))
    }

    @Test
    fun otherErrors_keepTheirMessage() {
        assertEquals("No scope found", userFacingAiError(IllegalStateException("No scope found"), "fallback"))
        assertEquals("fallback", userFacingAiError(IllegalStateException(), "fallback"))
    }

    @Test
    fun appCheckFailure_explainsHowToApproveThePhone() {
        val msg = userFacingAiError(IllegalStateException("Firebase App Check token is invalid."), "fallback")
        assertTrue(msg.contains("Manage debug tokens"))
    }

    @Test
    fun slowAnswer_isNotCalledADroppedConnection() {
        val slow = userFacingAiError(IllegalStateException("x", java.net.SocketTimeoutException("Read timed out")), "fallback")
        assertTrue(slow.contains("took too long"))
        val dropped = userFacingAiError(IllegalStateException("x", java.net.SocketException("Connection reset")), "fallback")
        assertTrue(dropped.contains("dropped"))
        assertTrue(com.example.data.GeminiByokRestClient.isTransientNetworkError(java.net.SocketException("Connection reset")))
        assertTrue(!com.example.data.GeminiByokRestClient.isTransientNetworkError(java.net.SocketTimeoutException("Read timed out")))
    }
}
