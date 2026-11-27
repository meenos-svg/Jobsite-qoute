package com.example

import com.example.data.GeminiAiService
import com.example.data.GeminiByokRestClient
import com.example.data.GeminiRestPart
import com.example.data.validateCustomGeminiApiKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiByokClientTest {

    @Test
    fun validateCustomGeminiApiKey_acceptsAqAndStandardPrefixesOnly() {
        val aqCandidate = "AQ." + "sample_token_value_123456"
        val standardCandidate = "AIza" + "SySampleTestValue_987654"

        assertEquals(aqCandidate, validateCustomGeminiApiKey("  $aqCandidate  ").getOrThrow())
        assertEquals(standardCandidate, validateCustomGeminiApiKey(standardCandidate).getOrThrow())

        assertTrue(validateCustomGeminiApiKey("").isFailure)
        assertTrue(validateCustomGeminiApiKey("   ").isFailure)
        assertTrue(validateCustomGeminiApiKey("AQ.short").isFailure)
        assertTrue(validateCustomGeminiApiKey("sk-openai-1234567890abcdef").isFailure)
        assertTrue(validateCustomGeminiApiKey("AQ.has space inside 123456").isFailure)
    }

    @Test
    fun buildRequestJson_encodesMultimodalSchemaThinkingAndSearchTools() {
        val payload = GeminiByokRestClient.buildRequestJson(
            parts = listOf(
                GeminiRestPart(inlineDataBytes = byteArrayOf(1, 2, 3, 4), mimeType = "image/jpeg"),
                GeminiRestPart(text = "Price this 2x4 stud")
            ),
            responseSchema = GeminiByokRestClient.batchPriceResponseSchemaJson(),
            maxOutputTokens = 2048,
            useGoogleSearch = true,
            thinkingLevel = "LOW"
        )

        val contents = payload.getJSONArray("contents")
        assertEquals(1, contents.length())
        val parts = contents.getJSONObject(0).getJSONArray("parts")
        assertEquals(2, parts.length())
        val inline = parts.getJSONObject(0).getJSONObject("inline_data")
        assertEquals("image/jpeg", inline.getString("mime_type"))
        assertTrue(inline.getString("data").isNotBlank())
        assertEquals("Price this 2x4 stud", parts.getJSONObject(1).getString("text"))

        val genConfig = payload.getJSONObject("generationConfig")
        assertEquals(2048, genConfig.getInt("maxOutputTokens"))
        assertEquals("application/json", genConfig.getString("responseMimeType"))
        assertNotNull(genConfig.optJSONObject("responseSchema"))
        assertEquals("LOW", genConfig.getJSONObject("thinkingConfig").getString("thinkingLevel"))

        val tools = payload.getJSONArray("tools")
        assertEquals(1, tools.length())
        assertNotNull(tools.getJSONObject(0).optJSONObject("google_search"))
    }

    @Test
    fun parseSuccessResponse_skipsThoughtPartsAndExtractsGroundingMetadata() {
        val body = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "internal reasoning" },
                      { "text": "{\"items\":[{\"unit_cost\":4.25}]}" }
                    ]
                  },
                  "groundingMetadata": {
                    "webSearchQueries": ["lowes 2x4 stud price"],
                    "groundingChunks": [
                      { "web": { "uri": "https://www.lowes.com/pd/123", "title": "Lowe's 2x4" } },
                      { "web": { "uri": "https://www.lowes.com/pd/123", "title": "Duplicate URL" } }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiByokRestClient.parseSuccessResponse(httpCode = 200, responseBody = body)
        assertEquals(200, parsed.httpCode)
        assertEquals("""{"items":[{"unit_cost":4.25}]}""", parsed.text)
        assertEquals(listOf("lowes 2x4 stud price"), parsed.searchQueries)
        assertEquals(1, parsed.sources.size)
        assertEquals("Lowe's 2x4", parsed.sources.first().title)
        assertEquals("https://www.lowes.com/pd/123", parsed.sources.first().uri)
    }

    @Test
    fun parseGoogleErrorMessage_extractsExactStatusAndMessage() {
        val errJson = """
            {
              "error": {
                "code": 400,
                "message": "API key not valid. Please pass a valid API key.",
                "status": "INVALID_ARGUMENT"
              }
            }
        """.trimIndent()

        val formatted = GeminiByokRestClient.parseGoogleErrorMessage(400, errJson)
        assertEquals("HTTP 400 INVALID_ARGUMENT: API key not valid. Please pass a valid API key.", formatted)
        assertTrue(GeminiByokRestClient.parseGoogleErrorMessage(503, "").contains("HTTP 503"))
    }

    @Test
    fun geminiAiService_activeCustomKeyTracksSetAndClear() {
        val service = GeminiAiService()
        assertFalse(service.hasActiveCustomApiKey())
        assertNull(service.getActiveCustomApiKey())

        val sampleKey = "AQ." + "admin_custom_key_9999"
        service.setActiveCustomApiKey("  $sampleKey  ")
        assertTrue(service.hasActiveCustomApiKey())
        assertEquals(sampleKey, service.getActiveCustomApiKey())

        service.setActiveCustomApiKey("   ")
        assertFalse(service.hasActiveCustomApiKey())
        assertNull(service.getActiveCustomApiKey())
    }
}
