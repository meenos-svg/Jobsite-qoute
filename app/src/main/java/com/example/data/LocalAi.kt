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
    /**
     * Verax facts: AI requests ask Verax for team mode (its checked bank cards go in with the prompt), and the deck
     * check reads its "deck" cards. On by default; an older Verax just ignores it.
     */
    @Volatile var veraxFacts: Boolean = true
        private set

    /** Which Verax brain writes JobSite's answers: a Verax model id, or "" for Verax's own Answering brain. */
    enum class Brain(val id: String, val label: String, val help: String) {
        CONSTRUCTION("construction-ai-v4", "ConstructionAI v4", "Llama 3.1 8B trained on construction. Knows the trade best, but slow: an 8B on the phone can take minutes per quote."),
        VERAX("", "Verax's Answering brain", "Whatever Verax answers its own chat with (usually Gemma). Faster.")
    }
    /** Picked for JobSite only: Verax's own chat keeps its Answering brain. */
    @Volatile var brain: Brain = Brain.CONSTRUCTION
        private set

    val isOn: Boolean get() = mode != Mode.OFF

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching { Mode.valueOf(p.getString("mode", Mode.OFF.name)!!) }.getOrDefault(Mode.OFF)
        port = p.getInt("port", 8088).coerceIn(1024, 65535)
        apiKey = p.getString("apiKey", "").orEmpty()
        veraxFacts = p.getBoolean("veraxFacts", true)
        brain = runCatching { Brain.valueOf(p.getString("brain", Brain.CONSTRUCTION.name)!!) }.getOrDefault(Brain.CONSTRUCTION)
    }

    fun setBrain(context: Context, b: Brain) {
        brain = b
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("brain", b.name).apply()
    }

    fun setVeraxFacts(context: Context, on: Boolean) {
        veraxFacts = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("veraxFacts", on).apply()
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
    internal fun requestBody(parts: List<GeminiRestPart>, responseSchema: JSONObject?, team: Boolean = veraxFacts, model: String = brain.id): String {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", promptText(parts, responseSchema)))
        parts.mapNotNull { p -> p.inlineDataBytes?.let { it to (p.mimeType ?: "image/jpeg") } }
            .filter { (_, mime) -> mime.startsWith("image/") }
            .take(MAX_IMAGES)
            .forEach { (bytes, mime) ->
                val b64 = java.util.Base64.getEncoder().encodeToString(bytes)
                content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")))
            }
        val body = JSONObject()
            .put("temperature", if (responseSchema != null) 0.2 else 0.5)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        // team mode reads words only, so a request with photos goes to Verax's plain chat
        // the picked brain goes with team requests only: a bigger Verax brain can't look at photos
        if (team && content.length() == 1) {
            body.put("team", true)
            if (model.isNotBlank()) body.put("model", model)
        }
        return body.toString()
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
        try {
            send(requestBody(parts, responseSchema), timeoutMs)
        } catch (e: BrainMissing) {
            // the picked brain isn't downloaded in Verax (or Verax is older): its Answering brain answers instead
            send(requestBody(parts, responseSchema, model = ""), timeoutMs)
        }

    /** Verax said the picked brain isn't there. */
    private class BrainMissing(message: String) : IllegalStateException(message)

    private suspend fun send(requestJson: String, timeoutMs: Long): GeminiRestResponse =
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
                conn.outputStream.use { it.write(requestJson.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                if ((code == 400 || code == 503) && JSONObject(requestJson).has("model") &&
                    (body.contains("isn't downloaded") || body.contains("No brain called"))) throw BrainMissing(body.take(200))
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

    // ------------------------------------------------------------------------------- Verax cards ---

    /** Parses GET /v1/cards: the cards, or an empty list for a body without any. */
    internal fun parseCards(body: String): List<com.example.domain.DeckFacts.Card> {
        val arr = JSONObject(body).optJSONArray("cards") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            com.example.domain.DeckFacts.Card(o.optString("thing"), o.optString("kind"), o.optString("value"), o.optString("unit"), o.optBoolean("checked", false))
        }.filter { it.thing.isNotBlank() && it.kind.isNotBlank() }
    }

    private fun get(path: String, readMs: Int): Pair<Int, String> {
        val conn = (URL("${base()}$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 1_500; readTimeout = readMs
            apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        return try {
            val code = conn.responseCode
            code to ((if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
        } finally { conn.disconnect() }
    }

    /**
     * Verax's checked cards in [zone] (GET /v1/cards?zone=deck), or null when Verax facts are off, Verax isn't
     * running, or it's a Verax without the card lookup. Never throws: the caller falls back to its built-in facts.
     */
    suspend fun cards(zone: String): List<com.example.domain.DeckFacts.Card>? = withContext(Dispatchers.IO) {
        if (!veraxFacts) return@withContext null
        runCatching {
            val (code, body) = get("/v1/cards?zone=" + java.net.URLEncoder.encode(zone, "UTF-8"), 5_000)
            if (code == 200) parseCards(body).filter { it.checked } else null
        }.getOrNull()
    }

    /** The deck check's facts: Verax's checked deck cards over the built-in ones, or the built-in set alone. */
    suspend fun deckFacts(): com.example.domain.DeckFacts {
        val cards = cards("deck") ?: return com.example.domain.DeckFacts.DEFAULT
        suggestMissing(cards)
        return com.example.domain.DeckFacts.fromVerax(cards)
    }

    @Volatile private var suggested = false

    /**
     * Once per app run, the built-in deck facts Verax has no checked card for go to Verax's unchecked pile
     * (POST /v1/cards/suggest). They wait there for Phillip's OK; nothing is filed without it.
     */
    private suspend fun suggestMissing(have: List<com.example.domain.DeckFacts.Card>) = withContext(Dispatchers.IO) {
        if (suggested) return@withContext
        suggested = true
        for (c in com.example.domain.DeckFacts.missing(have)) runCatching {
            suggestCard(c.thing, c.kind, c.value, "built into JobSite's deck check; Verax had no checked card for it")
        }
    }

    /** Suggests one card to Verax's unchecked pile. True when Verax took it (it still needs Phillip's OK). */
    suspend fun suggestCard(thing: String, kind: String, value: String, why: String, zone: String = "deck"): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("${base()}/v1/cards/suggest").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 1_500; readTimeout = 5_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "JobSite Quote")
                apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            try {
                val body = JSONObject().put("app", "JobSite Quote").put("thing", thing).put("kind", kind).put("value", value).put("zone", zone).put("why", why)
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode == 200 && JSONObject(conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).optBoolean("added")
            } finally { conn.disconnect() }
        }.getOrDefault(false)
    }

    /** A blueprint from Verax: the PDF bytes and Verax's one-line summary, or null and why it failed. */
    data class Blueprint(val pdf: ByteArray?, val file: String, val message: String)

    /** Has Verax's CAD hands draw the deck (POST /v1/cad, [com.example.domain.DeckBlueprint]). Never throws. */
    suspend fun blueprint(request: JSONObject): Blueprint = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("${base()}/v1/cad").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 1_500; readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "JobSite Quote")
                apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            try {
                conn.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val body = ((if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }).orEmpty()
                when {
                    code == 404 -> Blueprint(null, "", "This Verax can't draw blueprints yet. Update Verax (Field Brain).")
                    code != 200 -> Blueprint(null, "", runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("Verax said $code."))
                    else -> {
                        val o = JSONObject(body)
                        Blueprint(android.util.Base64.decode(o.getString("pdf_base64"), android.util.Base64.DEFAULT),
                            o.optString("file", "verax-deck").ifBlank { "verax-deck" }, o.optString("summary"))
                    }
                }
            } finally { conn.disconnect() }
        }.getOrElse { Blueprint(null, "", "Can't reach Verax on port $port. Open Verax and turn on the Local API.") }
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
