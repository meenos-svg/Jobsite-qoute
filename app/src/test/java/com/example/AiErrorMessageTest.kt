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
}
