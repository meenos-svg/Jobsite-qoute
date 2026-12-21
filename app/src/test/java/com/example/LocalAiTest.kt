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
    fun teamFlagOnlyForWordsOnlyRequests() {
        val words = JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "Estimate this deck")), null, team = true))
        assertTrue(words.getBoolean("team"))
        val photo = JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "x"), GeminiRestPart(inlineDataBytes = byteArrayOf(1), mimeType = "image/jpeg")), null, team = true))
        assertTrue(!photo.has("team"))
        assertTrue(!JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "x")), null, team = false)).has("team"))
        // the picked Verax brain rides with team requests only, never with photos
        assertEquals("construction-ai-v4", JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "x")), null, team = true, model = "construction-ai-v4")).getString("model"))
        assertTrue(!photo.has("model"))
        assertTrue(!JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "x")), null, team = true, model = "")).has("model"))
        assertTrue(!JSONObject(LocalAi.requestBody(listOf(GeminiRestPart(text = "x")), null, team = false, model = "construction-ai-v4")).has("model"))
    }

    @Test
    fun parsesVeraxCards() {
        val body = """{"cards":[{"thing":"fourbyfour","kind":"maxheight","value":"8","unit":"feet","text":"8 feet","zone":"deck","checked":true},
            {"thing":"sixbysix","kind":"cap","value":"lpc6z","unit":"","zone":"deck","checked":false}]}"""
        val cs = LocalAi.parseCards(body)
        assertEquals(2, cs.size)
        assertEquals("8 feet", cs[0].text); assertTrue(cs[0].checked); assertTrue(!cs[1].checked)
        assertEquals(0, LocalAi.parseCards("{}").size)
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
