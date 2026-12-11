package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Phone AI": sends the app's AI requests to Field Brain, the on-device AI (Gemma) running on this same
 * phone, through its OpenAI-style local API at http://127.0.0.1:<port>. Nothing leaves the phone.
 *
 * Every AI feature already goes through [GeminiByokRestClient.generateContent]; that call checks
 * [shouldHandle] first and comes here. Requests that need live Google Search (price lookups) always
 * stay on Gemini, because the phone AI can't browse the web.
 */
object LocalAi {
    enum class Mode(val label: String, val help: String) {
        OFF("Off — use Gemini", "All AI runs on Gemini with your saved key."),
        FIRST("Phone AI first, Gemini backup", "Tries Field Brain on this phone; if it's off, busy or fails, uses Gemini."),
        ONLY("Phone AI only", "Everything stays on this phone. Price lookups that need the internet still use Gemini if a key is saved.")
    }

    /** Stands in for an API key when the phone AI is on but no Gemini key is saved. */
    const val NO_GEMINI_KEY = "phone-ai-only"

    private const val PREFS = "local_ai"
    private const val MAX_IMAGES = 4

    @Volatile var mode: Mode = Mode.OFF
        private set
    @Volatile var port: Int = 8088
        private set
    @Volatile var apiKey: String = ""
        private set

    val isOn: Boolean get() = mode != Mode.OFF

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching { Mode.valueOf(p.getString("mode", Mode.OFF.name)!!) }.getOrDefault(Mode.OFF)
        port = p.getInt("port", 8088).coerceIn(1024, 65535)
        apiKey = p.getString("apiKey", "").orEmpty()
    }

    fun save(context: Context, newMode: Mode, newPort: Int, newApiKey: String) {
        mode = newMode
        port = newPort.coerceIn(1024, 65535)
        apiKey = newApiKey.trim()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("mode", mode.name).putInt("port", port).putString("apiKey", apiKey).apply()
    }

    /** On-device answers are slower than Gemini's; AI time limits stretch while the phone AI is on. */
    fun scaleTimeout(ms: Long): Long = if (isOn) ms * 4 else ms

    fun shouldHandle(useGoogleSearch: Boolean): Boolean = isOn && !useGoogleSearch

    private fun base() = "http://127.0.0.1:$port"

    /** The text for Field Brain: the prompt, plus the JSON shape to answer in when one is required. */
    internal fun promptText(parts: List<GeminiRestPart>, responseSchema: JSONObject?): String = buildString {
        append(parts.mapNotNull { it.text?.trim()?.takeIf { t -> t.isNotEmpty() } }.joinToString("\n\n"))
        if (responseSchema != null) {
            append("\n\nAnswer with ONLY valid JSON — no markdown, no ``` fences, no explanation — matching this JSON schema exactly:\n")
            append(responseSchema.toString())
        }
    }

    /** OpenAI-style chat body with the photos inline (Field Brain takes up to 4). */
    internal fun requestBody(parts: List<GeminiRestPart>, responseSchema: JSONObject?): String {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", promptText(parts, responseSchema)))
        parts.mapNotNull { p -> p.inlineDataBytes?.let { it to (p.mimeType ?: "image/jpeg") } }
            .filter { (_, mime) -> mime.startsWith("image/") }
            .take(MAX_IMAGES)
            .forEach { (bytes, mime) ->
                val b64 = java.util.Base64.getEncoder().encodeToString(bytes)
                content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")))
            }
        return JSONObject()
            .put("temperature", if (responseSchema != null) 0.2 else 0.5)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            .toString()
    }

    /** The answer text from Field Brain's reply, cleaned so the app's JSON parsing works. */
    internal fun answerText(body: String): String {
        val o = JSONObject(body)
        o.optJSONObject("error")?.let { throw IllegalStateException("Field Brain: ${it.optString("message", "error")}") }
        val raw = o.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        return cleanup(raw)
    }

    /** Strips thinking blocks and ```json fences that small models like to add. */
    internal fun cleanup(raw: String): String {
        var t = raw.replace(Regex("<think>[\\s\\S]*?(</think>|$)"), "").trim()
        Regex("```(?:json)?\\s*([\\s\\S]*?)```").find(t)?.let { t = it.groupValues[1].trim() }
        return t
    }

    /** Sends one request to Field Brain. Throws with a plain-English reason if it can't answer. */
    suspend fun generate(parts: List<GeminiRestPart>, responseSchema: JSONObject?, timeoutMs: Long): GeminiRestResponse =
        withContext(Dispatchers.IO) {
            val conn = (URL("${base()}/v1/chat/completions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 3_000
                readTimeout = timeoutMs.coerceIn(30_000L, 900_000L).toInt()
                setRequestProperty("Content-Type", "application/json")
                apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            try {
                conn.outputStream.use { it.write(requestBody(parts, responseSchema).toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                when (code) {
                    200 -> GeminiRestResponse(text = answerText(body), httpCode = 200)
                    401 -> throw IllegalStateException("Field Brain says the API key is wrong. Match it in AI settings.")
                    503 -> throw IllegalStateException("Field Brain isn't ready: ${runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("load a model first")}")
                    else -> throw IllegalStateException("Field Brain error $code: ${body.take(200)}")
                }
            } catch (e: java.net.ConnectException) {
                throw IllegalStateException("Field Brain isn't running. Open Field Brain and turn on Local API.", e)
            } finally {
                conn.disconnect()
            }
        }

    /** Quick check for the settings screen. */
    suspend fun check(): String = withContext(Dispatchers.IO) {
        try {
            val conn = (URL("${base()}/health").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000; readTimeout = 5_000
                apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            conn.disconnect()
            if (code == 401) return@withContext "✗ Wrong API key — copy the key from Field Brain."
            val o = JSONObject(body)
            val model = o.optString("model", "none")
            if (model == "none" || model.isBlank()) "⚠ Connected, but no model is loaded. In Field Brain: Model & API → Load."
            else "✓ Connected to Field Brain • ${o.optString("engine")} • $model" + if (o.optBoolean("busy")) " (busy)" else ""
        } catch (e: java.net.ConnectException) {
            "✗ Can't reach Field Brain on port $port. Open Field Brain → Model & API → turn on Local API."
        } catch (e: Exception) {
            "✗ ${e.message ?: "Couldn't reach Field Brain."}"
        }
    }
}
