package com.example

import com.example.data.GeminiRestPart
import com.example.data.LocalAi
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalAiTest {
    @Test
    fun bodyIsOpenAiStyleWithPhotosAndJsonInstructions() {
        val schema = JSONObject().put("type", "OBJECT")
        val parts = listOf(
            GeminiRestPart(text = "Estimate this deck"),
            GeminiRestPart(inlineDataBytes = byteArrayOf(1, 2, 3), mimeType = "image/png")
        )
        val body = JSONObject(LocalAi.requestBody(parts, schema))
        val content = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        val text = content.getJSONObject(0).getString("text")
        assertTrue(text.startsWith("Estimate this deck"))
        assertTrue(text.contains("ONLY valid JSON"))
        assertTrue(text.contains("\"OBJECT\""))
        assertEquals("data:image/png;base64,AQID", content.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test
    fun atMostFourPhotos() {
        val parts = listOf(GeminiRestPart(text = "x")) + List(6) { GeminiRestPart(inlineDataBytes = byteArrayOf(1), mimeType = "image/jpeg") }
        val content = JSONObject(LocalAi.requestBody(parts, null)).getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals(5, content.length())
    }

    @Test
    fun answerStripsThinkingAndFences() {
        val reply = JSONObject().put(
            "choices",
            org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", "<think>hmm</think>\n```json\n{\"a\":1}\n```")))
        )
        assertEquals("{\"a\":1}", LocalAi.answerText(reply.toString()))
    }

    @Test(expected = IllegalStateException::class)
    fun errorReplyThrows() {
        LocalAi.answerText("{\"error\":{\"message\":\"no model\"}}")
    }
}
