package com.example.data

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

private const val GEMINI_REST_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"

data class GeminiRestPart(
    val text: String? = null,
    val inlineDataBytes: ByteArray? = null,
    val mimeType: String? = null
)

data class GeminiRestResponse(
    val text: String,
    val httpCode: Int,
    val searchQueries: List<String> = emptyList(),
    val sources: List<GroundingSource> = emptyList(),
    val pages: List<com.example.domain.PageRead> = emptyList()
)

data class GeminiKeyTestResult(
    val success: Boolean,
    val httpCode: Int?,
    val modelUsed: String,
    val message: String
)

/**
 * Lightweight native HTTPS client for Admin BYOK Gemini calls (`AQ.` and `AIza` keys).
 * Always passes the API key strictly in the `x-goog-api-key` HTTP header (never in URL query params
 * and never written to logs) targeting the official Gemini Developer API endpoint.
 */
internal object GeminiByokRestClient {

    suspend fun generateContent(
        apiKey: String,
        modelName: String,
        parts: List<GeminiRestPart>,
        responseSchema: JSONObject? = null,
        maxOutputTokens: Int = 4096,
        useGoogleSearch: Boolean = false,
        thinkingLevel: String? = "LOW",
        timeoutMs: Long = 45_000L,
        openPages: Boolean = false
    ): GeminiRestResponse = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Custom Gemini API key is blank." }

        // Phone AI (Field Brain) handles everything except live web searches when it's turned on.
        if (LocalAi.shouldHandle(useGoogleSearch)) {
            try {
                return@withContext LocalAi.generate(parts, responseSchema, timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val canUseGemini = LocalAi.mode == LocalAi.Mode.FIRST && cleanKey != LocalAi.NO_GEMINI_KEY
                if (!canUseGemini) throw e
                // fall through to Gemini as the backup
            }
        }
        if (cleanKey == LocalAi.NO_GEMINI_KEY) {
            throw IllegalStateException(
                if (useGoogleSearch) "This needs an internet price search, which needs a Gemini key. Add one in AI settings."
                else "Turn on Phone AI or add a Gemini key in AI settings."
            )
        }

        val requestBody = buildRequestJson(
            parts = parts,
            responseSchema = responseSchema,
            maxOutputTokens = maxOutputTokens,
            useGoogleSearch = useGoogleSearch,
            thinkingLevel = thinkingLevel,
            openPages = openPages
        )

        // The socket read timeout is set a little LONGER than the overall time budget, so a slow answer
        // ends as a TimeoutCancellationException (callers then switch to the fast fallback model)
        // instead of a raw SocketTimeoutException that looked like a dropped connection.
        val body = requestBody.toString()
        var attempt = 0
        var result: GeminiRestResponse? = null
        while (result == null) {
            attempt++
            try {
                result = withTimeout(timeoutMs) {
                    executeHttpPostAbortable(
                        apiKey = cleanKey,
                        modelName = modelName,
                        requestBody = body,
                        timeoutMs = (timeoutMs + 5_000L).toInt().coerceIn(5_000, 185_000)
                    )
                }
            } catch (e: java.io.IOException) {
                // Brief signal blips (reset connection, handshake failure, DNS hiccup): retry quietly.
                if (attempt >= MAX_NETWORK_ATTEMPTS || !isTransientNetworkError(e)) throw e
                delay(1_500L * attempt)
            }
        }
        checkNotNull(result)
    }

    private const val MAX_NETWORK_ATTEMPTS = 3

    /** Network failures worth retrying (not slow answers and not API errors). */
    internal fun isTransientNetworkError(e: Throwable): Boolean {
        var c: Throwable? = e
        while (c != null) {
            when (c) {
                is java.net.ConnectException, is java.net.UnknownHostException, is javax.net.ssl.SSLException,
                is java.io.EOFException, is java.net.NoRouteToHostException -> return true
                is java.net.SocketTimeoutException -> return c.message?.contains("connect", ignoreCase = true) == true
                is java.net.SocketException -> return true
            }
            c = c.cause
        }
        return false
    }

    /**
     * Lightweight connectivity check against `gemini-3.8-flash` with `gemini-3.5-flash-lite` fallback.
     * Never logs the API key and returns either "Connected (200 OK)" or the exact Google API error.
     */
    suspend fun testConnection(
        apiKey: String,
        primaryModel: String,
        fallbackModel: String
    ): GeminiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val validation = validateCustomGeminiApiKey(cleanKey)
        if (validation.isFailure) {
            return@withContext GeminiKeyTestResult(
                success = false,
                httpCode = null,
                modelUsed = primaryModel,
                message = validation.exceptionOrNull()?.message ?: "Invalid Gemini API key format."
            )
        }

        val probeParts = listOf(GeminiRestPart(text = "Reply with OK."))
        try {
            val res = generateContent(
                apiKey = cleanKey,
                modelName = primaryModel,
                parts = probeParts,
                responseSchema = null,
                maxOutputTokens = 16,
                useGoogleSearch = false,
                thinkingLevel = null,
                timeoutMs = 15_000L
            )
            GeminiKeyTestResult(
                success = true,
                httpCode = res.httpCode,
                modelUsed = primaryModel,
                message = "Connected (${res.httpCode} OK) • $primaryModel"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: Exception) {
            // If key itself is invalid/unauthorized (400/401/403), surface Google's exact error immediately.
            val errMsg = primaryErr.message.orEmpty()
            val isAuthError = errMsg.contains("HTTP 400") ||
                errMsg.contains("HTTP 401") ||
                errMsg.contains("HTTP 403") ||
                errMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                errMsg.contains("API key not valid", ignoreCase = true)
            if (isAuthError) {
                return@withContext GeminiKeyTestResult(
                    success = false,
                    httpCode = extractHttpCode(errMsg),
                    modelUsed = primaryModel,
                    message = errMsg.ifBlank { "Google API rejected this key." }
                )
            }
            // Otherwise try fallback model (e.g., timeout, transient 503, or model unavailable)
            try {
                val fallbackRes = generateContent(
                    apiKey = cleanKey,
                    modelName = fallbackModel,
                    parts = probeParts,
                    responseSchema = null,
                    maxOutputTokens = 16,
                    useGoogleSearch = false,
                    thinkingLevel = null,
                    timeoutMs = 15_000L
                )
                GeminiKeyTestResult(
                    success = true,
                    httpCode = fallbackRes.httpCode,
                    modelUsed = fallbackModel,
                    message = "Connected (${fallbackRes.httpCode} OK) • $fallbackModel"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (fallbackErr: Exception) {
                val msg = fallbackErr.message?.takeIf { it.isNotBlank() }
                    ?: primaryErr.message?.takeIf { it.isNotBlank() }
                    ?: "Connection test failed."
                GeminiKeyTestResult(
                    success = false,
                    httpCode = extractHttpCode(msg),
                    modelUsed = fallbackModel,
                    message = msg
                )
            }
        }
    }

    internal fun buildRequestJson(
        parts: List<GeminiRestPart>,
        responseSchema: JSONObject?,
        maxOutputTokens: Int,
        useGoogleSearch: Boolean,
        thinkingLevel: String?,
        openPages: Boolean = false
    ): JSONObject {
        val partsArray = JSONArray()
        parts.forEach { part ->
            when {
                part.text != null -> {
                    partsArray.put(JSONObject().put("text", part.text))
                }
                part.inlineDataBytes != null && !part.mimeType.isNullOrBlank() -> {
                    val encoded = Base64.encodeToString(part.inlineDataBytes, Base64.NO_WRAP)
                    partsArray.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", part.mimeType)
                                .put("data", encoded)
                        )
                    )
                }
            }
        }

        val genConfig = JSONObject().put("maxOutputTokens", maxOutputTokens)
        if (responseSchema != null) {
            genConfig.put("responseMimeType", "application/json")
            genConfig.put("responseSchema", responseSchema)
        }
        if (!thinkingLevel.isNullOrBlank()) {
            genConfig.put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
        }

        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", partsArray)))
            .put("generationConfig", genConfig)

        if (useGoogleSearch) {
            val tools = JSONArray().put(JSONObject().put("google_search", JSONObject()))
            if (openPages) tools.put(JSONObject().put("url_context", JSONObject()))
            body.put("tools", tools)
        }
        return body
    }

    internal fun parseSuccessResponse(httpCode: Int, responseBody: String): GeminiRestResponse {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates")
        val firstCandidate = candidates?.optJSONObject(0)
        val contentObj = firstCandidate?.optJSONObject("content")
        val partsArray = contentObj?.optJSONArray("parts")
        val textBuilder = StringBuilder()
        if (partsArray != null) {
            for (i in 0 until partsArray.length()) {
                val p = partsArray.optJSONObject(i) ?: continue
                // Skip thought-only parts if returned separately
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotEmpty()) {
                    textBuilder.append(t)
                }
            }
        }

        val grounding = firstCandidate?.optJSONObject("groundingMetadata")
        val queries = buildList {
            val qArr = grounding?.optJSONArray("webSearchQueries")
            if (qArr != null) {
                for (i in 0 until qArr.length()) {
                    val q = qArr.optString(i, "").trim()
                    if (q.isNotBlank()) add(q)
                }
            }
        }
        val sources = buildList {
            val chunks = grounding?.optJSONArray("groundingChunks")
            if (chunks != null) {
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val uri = web.optString("uri", "").trim()
                    if (uri.isBlank()) continue
                    val title = web.optString("title", "").trim().ifBlank { uri }
                    add(GroundingSource(title = title, uri = uri))
                }
            }
        }.distinctBy { it.uri }

        val pageArray = firstCandidate?.optJSONObject("urlContextMetadata")?.optJSONArray("urlMetadata")
        val pages = (0 until (pageArray?.length() ?: 0)).mapNotNull { i ->
            val page = pageArray?.optJSONObject(i) ?: return@mapNotNull null
            val status = page.optString("urlRetrievalStatus").removePrefix("URL_RETRIEVAL_STATUS_")
            com.example.domain.PageRead(page.optString("retrievedUrl"), opened = status == "SUCCESS", status = status.lowercase())
        }

        return GeminiRestResponse(
            text = textBuilder.toString(),
            httpCode = httpCode,
            searchQueries = queries,
            sources = sources,
            pages = pages
        )
    }

    internal fun parseGoogleErrorMessage(httpCode: Int, errorBody: String?): String {
        val raw = errorBody?.trim().orEmpty()
        if (raw.isNotBlank()) {
            runCatching {
                val errObj = JSONObject(raw).optJSONObject("error")
                if (errObj != null) {
                    val status = errObj.optString("status", "").trim()
                    val msg = errObj.optString("message", "").trim()
                    val codePart = if (status.isNotBlank()) "HTTP $httpCode $status" else "HTTP $httpCode"
                    if (msg.isNotBlank()) return "$codePart: $msg"
                    return codePart
                }
            }
            return "HTTP $httpCode: ${raw.take(260)}"
        }
        return "HTTP $httpCode: Request failed with empty error body."
    }

    private fun extractHttpCode(message: String): Int? {
        val match = Regex("HTTP\\s+(\\d{3})").find(message) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }

    /**
     * Runs the blocking HTTP call so that a timeout or cancel really stops it. The call runs in a child
     * job, and this coroutine waits on it; when the wait is cancelled (for example by withTimeout), the
     * connection is closed right away, which ends the blocked read. Before, the close only happened once
     * the read finished on its own, so a timed-out request still waited for the full socket timeout.
     */
    private suspend fun executeHttpPostAbortable(
        apiKey: String,
        modelName: String,
        requestBody: String,
        timeoutMs: Int
    ): GeminiRestResponse = coroutineScope {
        val activeConnRef = AtomicReference<HttpsURLConnection?>(null)
        val call = async(Dispatchers.IO) {
            try {
                executeHttpPost(
                    apiKey = apiKey,
                    modelName = modelName,
                    requestBody = requestBody,
                    timeoutMs = timeoutMs,
                    activeConnRef = activeConnRef
                )
            } catch (e: java.io.IOException) {
                // If we closed the socket because of a timeout or cancel, report that, not "Socket closed",
                // so callers see a timeout and don't retry it as a dropped connection.
                ensureActive()
                throw e
            }
        }
        try {
            call.await()
        } catch (e: CancellationException) {
            runCatching { activeConnRef.getAndSet(null)?.disconnect() }
            throw e
        } finally {
            runCatching { activeConnRef.getAndSet(null)?.disconnect() }
        }
    }

    private fun executeHttpPost(
        apiKey: String,
        modelName: String,
        requestBody: String,
        timeoutMs: Int,
        activeConnRef: AtomicReference<HttpsURLConnection?>? = null
    ): GeminiRestResponse {
        val endpoint = URL("$GEMINI_REST_BASE_URL/$modelName:generateContent")
        val conn = (endpoint.openConnection() as HttpsURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs.coerceAtMost(15_000)
            readTimeout = timeoutMs
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            // Pass API key strictly in header — never in query URL
            setRequestProperty("x-goog-api-key", apiKey)
        }
        activeConnRef?.set(conn)

        return try {
            conn.outputStream.use { os ->
                os.write(requestBody.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bodyText = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()

            if (code in 200..299) {
                parseSuccessResponse(httpCode = code, responseBody = bodyText)
            } else {
                val detailedError = parseGoogleErrorMessage(httpCode = code, errorBody = bodyText)
                throw IllegalStateException(detailedError)
            }
        } finally {
            activeConnRef?.compareAndSet(conn, null)
            conn.disconnect()
        }
    }

    // --- Structured JSON Response Schemas (1:1 parity with Firebase AI Logic Schemas) ---

    fun scopeResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "line_items" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "category" to stringSchema("Trade category: Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General"),
                        "item_name" to stringSchema("Specific construction material or scope description including standard dimensions"),
                        "qty" to numberSchema("Estimated net quantity required before waste"),
                        "unit" to stringSchema("Unit of measure such as board, sheet, sq ft, ln ft, box, bag, bucket, roll, or each"),
                        "waste_pct" to numberSchema("Waste percentage: 10 for lumber, decking, drywall, sheathing, and trim; 0 for fasteners, boxes, hardware, and fixtures"),
                        "labor_hours" to numberSchema("Estimated crew labor hours to install or complete this line item"),
                        "labor_hours_math" to stringSchema(LABOR_MATH_FIELD),
                        "confidence" to enumSchema(listOf("high", "medium", "low"), "Estimator confidence based on clarity of photos and notes"),
                        "needs_verification" to boolSchema("True if dimensions, hidden conditions, permits, or finishes must be verified on site before finalizing"),
                        "verification_note" to stringSchema("Short field verification note if needs_verification is true; empty string otherwise"),
                        "matched_lowes_item_number" to stringSchema("Exact lowes_item_number (preserving leading zeros) from Company Price Book if matched; empty string otherwise"),
                        "estimated_unit_cost" to numberSchema("Typical current US big-box retail price in USD for ONE unit; 0 for labor-only lines"),
                        "is_labor_only" to boolSchema("True for pure labor lines with nothing to buy (demo, removal, haul-away, install labor)")
                    ),
                    required = listOf(
                        "category", "item_name", "qty", "unit", "waste_pct",
                        "labor_hours", "confidence", "needs_verification", "verification_note"
                    )
                ),
                description = "Proposed construction estimate line items extracted from jobsite photos and notes"
            ),
            "add_on_suggestions" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "item_name" to stringSchema("Optional upgrade or commonly-missed add-on"),
                        "category" to stringSchema("Trade category"),
                        "qty" to numberSchema("Quantity"),
                        "unit" to stringSchema("Unit of measure"),
                        "labor_hours" to numberSchema("Total labor hours to install"),
                        "labor_hours_math" to stringSchema(LABOR_MATH_FIELD),
                        "estimated_unit_cost" to numberSchema("Typical US retail price per unit in USD"),
                        "reason" to stringSchema("One short sentence on why the client may want it")
                    ),
                    required = listOf("item_name", "qty", "unit")
                ),
                description = "3 to 5 optional upgrades the contractor could offer the client; NOT part of the required scope"
            ),
            "clarifying_questions" to arraySchema(
                items = stringSchema("One short question for the contractor"),
                description = "Up to 5 short questions about missing details that would change materials or quantities"
            )
        ),
        required = listOf("line_items")
    )

    fun scopeModificationResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "assistant_note" to stringSchema("Short 1-sentence summary of the additions and quantity updates proposed"),
            "items_to_add" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "category" to stringSchema("Trade category: Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General"),
                        "item_name" to stringSchema("Specific construction material or scope description including standard dimensions"),
                        "qty" to numberSchema("Net quantity required before waste (must be strictly > 0)"),
                        "unit" to stringSchema("Unit of measure such as board, sheet, sq ft, ln ft, box, bag, bucket, roll, or each"),
                        "waste_pct" to numberSchema("Waste percentage: 10 for lumber, decking, drywall, sheathing, and trim; 0 for fasteners, boxes, buckets, rolls, hardware, and fixtures"),
                        "labor_hours" to numberSchema("Estimated crew labor hours to install or complete this line item"),
                        "confidence" to enumSchema(listOf("high", "medium", "low"), "Estimator confidence"),
                        "needs_verification" to boolSchema("True if dimensions or specs should be verified on site"),
                        "verification_note" to stringSchema("Short field note if needs_verification is true; empty string otherwise"),
                        "matched_lowes_item_number" to stringSchema("Exact lowes_item_number (preserving leading zeros) from Company Price Book if matched; empty string otherwise")
                    ),
                    required = listOf(
                        "category", "item_name", "qty", "unit", "waste_pct",
                        "labor_hours", "confidence", "needs_verification", "verification_note"
                    )
                ),
                description = "ONLY brand-new missing line items to append to the quote (never duplicate untouched existing items)"
            ),
            "items_to_update" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "line_item_id" to JSONObject().put("type", "INTEGER").put("description", "Exact numeric ID of the existing Scope Line Item to update"),
                        "new_qty" to numberSchema("Updated net quantity for this existing line item (must be strictly > 0; never 0 to delete)"),
                        "new_labor_hours" to numberSchema("Updated labor hours if proportionally scaled or explicitly requested; omit or pass negative to keep existing labor hours unchanged"),
                        "reason" to stringSchema("Short reason such as 'Doubled per request' or 'Increased by 4'")
                    ),
                    required = listOf("line_item_id", "new_qty", "reason")
                ),
                description = "ONLY existing line items whose quantity or labor hours were explicitly requested to change"
            )
        ),
        required = listOf("assistant_note", "items_to_add", "items_to_update")
    )

    fun laborHoursResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "lines" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "line" to JSONObject().put("type", "INTEGER").put("description", "The line's number"),
                        "hours" to numberSchema("Most likely man-hours for the whole quantity, without padding"),
                        "hours_low" to numberSchema("Man-hours when all goes well"),
                        "hours_high" to numberSchema("Man-hours on a bad day"),
                        "why" to stringSchema("One short reason")
                    ),
                    required = listOf("line", "hours", "hours_low", "hours_high", "why")
                ),
                description = "One entry for every line of the quote"
            )
        ),
        required = listOf("lines")
    )

    fun batchPriceResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "items" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "lowes_item_number" to stringSchema("Exact lowes_item_number (or CUSTOM-XXXX ID) provided in the input, preserving leading zeros"),
                        "discovered_lowes_item_number" to stringSchema("Lowe's numeric Item # shown on the lowes.com product page, if input was CUSTOM-XXXX and it was seen in the search results; else empty string"),
                        "item_name" to stringSchema("The material's item_name copied exactly from the request, not the store's product title"),
                        "store_product_name" to stringSchema("Title of the store product that was priced"),
                        "unit_cost" to numberSchema("Current store price in USD for one unit; 0 if the product was found but its price wasn't"),
                        "standard_spec" to stringSchema("Standard retail spec or pack size found"),
                        "unit" to stringSchema("Pricing unit (board, sheet, box, each, sq ft, ln ft)"),
                        "default_labor_hrs" to numberSchema("Typical labor hours per unit if applicable, else 0"),
                        "lowes_choices" to arraySchema(
                            items = objSchema(
                                properties = mapOf(
                                    "title" to stringSchema("Product title on lowes.com"),
                                    "item_number" to stringSchema("The number after 'Item #'"),
                                    "model_number" to stringSchema("The number after 'Model #', or empty string if it wasn't seen"),
                                    "price" to numberSchema("Price in USD for one unit, or 0 if no price was shown"),
                                    "url" to stringSchema("Address of the lowes.com product page")
                                ),
                                required = listOf("title", "item_number", "model_number", "price", "url")
                            ),
                            description = "Only when asked for: Lowe's products that could be this material, best first"
                        )
                    ),
                    required = listOf("lowes_item_number", "item_name", "unit_cost", "standard_spec", "unit")
                ),
                description = "Updated retail material price lookup results"
            )
        ),
        required = listOf("items")
    )

    fun lowesFindSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "products" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "title" to stringSchema("Product title on lowes.com"),
                        "item_number" to stringSchema("The number after 'Item #' on the page, or empty string if it wasn't seen"),
                        "model_number" to stringSchema("The number after 'Model #', or empty string if it wasn't seen"),
                        "price" to numberSchema("Price in USD shown for one, or 0 if no price was shown"),
                        "url" to stringSchema("Address of the lowes.com product page")
                    ),
                    required = listOf("title", "item_number", "model_number", "price", "url")
                ),
                description = "Matching Lowe's products, best first"
            ),
            "note" to stringSchema("One short sentence on what was seen")
        ),
        required = listOf("products", "note")
    )

    fun receiptResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "vendor_name" to stringSchema("Hardware store, lumberyard, or supplier name"),
            "receipt_date" to stringSchema("Date shown on the receipt or quote, or empty string if unreadable"),
            "total_paid" to numberSchema("Final total paid for the whole purchase in USD, after every discount and including tax; 0 if not shown"),
            "items" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "lowes_item_number" to stringSchema("Lowe's item number printed on receipt or quote, or empty string"),
                        "item_name" to stringSchema("Clean material description from receipt line"),
                        "category" to stringSchema("Construction category"),
                        "qty" to numberSchema("Quantity purchased or quoted"),
                        "unit" to stringSchema("Unit of measure"),
                        "unit_cost" to numberSchema("Exact unit price in USD for one unit"),
                        "labor_hours_per_unit" to numberSchema("Typical professional install labor hours for ONE unit; 0 for consumables")
                    ),
                    required = listOf("item_name", "category", "qty", "unit", "unit_cost")
                ),
                description = "Line items extracted from store receipt or pro desk quote"
            )
        ),
        required = listOf("vendor_name", "receipt_date", "items")
    )

    fun proposalScopeResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "polished_project_title" to stringSchema("Clean, professional client-facing project title"),
            "project_overview" to stringSchema("Professional 2-3 sentence executive summary"),
            "phases" to arraySchema(
                items = objSchema(
                    properties = mapOf(
                        "phase_title" to stringSchema("Sequential phase header"),
                        "summary" to stringSchema("1 concise sentence summarizing the goal of this phase"),
                        "tasks" to arraySchema(stringSchema("Concrete work deliverable"), "2 to 5 work deliverables"),
                        "working_days" to numberSchema("Working days for this phase on a 2-person crew, 8-hour days; whole or half days")
                    ),
                    required = listOf("phase_title", "summary", "tasks", "working_days")
                ),
                description = "Logical construction phases"
            ),
            "site_protection_and_cleanup" to stringSchema("Surface protection, safety, and broom-clean cleanup"),
            "estimated_schedule_note" to stringSchema("One short sentence on what can move the dates (weather, inspections, deliveries); no day counts"),
            "assumptions_and_exclusions" to arraySchema(stringSchema("Practical assumption or exclusion"), "3 to 6 assumptions and exclusions")
        ),
        required = listOf(
            "polished_project_title", "project_overview", "phases",
            "site_protection_and_cleanup", "estimated_schedule_note", "assumptions_and_exclusions"
        )
    )

    fun voiceMemoTranscriptionSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "suggested_title" to stringSchema("Concise 3 to 6 word contractor label summarizing the memo"),
            "transcript" to stringSchema("Clean, accurate verbatim transcription of the contractor's spoken jobsite notes")
        ),
        required = listOf("suggested_title", "transcript")
    )

    fun barcodeLookupResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "found" to boolSchema("True if matched to a real construction or hardware product"),
            "lowes_item_number" to stringSchema("Lowe's numeric Item # if found, else cleaned barcode identifier"),
            "item_name" to stringSchema("Specific building material or hardware product name"),
            "category" to stringSchema("Trade category"),
            "unit" to stringSchema("Pricing unit"),
            "unit_cost" to numberSchema("Current ballpark US retail unit price in USD (0 if unknown)"),
            "default_labor_hrs" to numberSchema("Typical install labor hours per single unit"),
            "standard_spec" to stringSchema("Short brand, model, or pack size summary")
        ),
        required = listOf(
            "found", "lowes_item_number", "item_name", "category",
            "unit", "unit_cost", "default_labor_hrs", "standard_spec"
        )
    )

    fun retailItemLookupResponseSchemaJson(): JSONObject = objSchema(
        properties = mapOf(
            "found" to boolSchema("True only if a matching product was found at the store(s) you were told to search"),
            "store" to stringSchema("Store the price came from: Lowe's, Home Depot, Menards, or the store name"),
            "lowes_item_number" to stringSchema("Lowe's numeric Item # (leading zeros kept) if the product is from Lowe's, else empty string"),
            "item_name" to stringSchema("Specific product name with size or pack count"),
            "category" to stringSchema("Trade category"),
            "unit" to stringSchema("Pricing unit"),
            "unit_cost" to numberSchema("Current US retail price in USD for one unit"),
            "default_labor_hrs" to numberSchema("Typical install labor hours per single unit"),
            "standard_spec" to stringSchema("Short brand, model, or pack size summary"),
            "product_url" to stringSchema("Product page link at that store, or empty string")
        ),
        required = listOf(
            "found", "store", "lowes_item_number", "item_name", "category", "unit",
            "unit_cost", "default_labor_hrs", "standard_spec", "product_url"
        )
    )

    private fun objSchema(properties: Map<String, JSONObject>, required: List<String>): JSONObject {
        val propsJson = JSONObject()
        properties.forEach { (k, v) -> propsJson.put(k, v) }
        val reqArr = JSONArray()
        required.forEach { reqArr.put(it) }
        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", propsJson)
            .put("required", reqArr)
    }

    private fun arraySchema(items: JSONObject, description: String): JSONObject =
        JSONObject()
            .put("type", "ARRAY")
            .put("items", items)
            .put("description", description)

    private fun stringSchema(description: String): JSONObject =
        JSONObject().put("type", "STRING").put("description", description)

    private fun enumSchema(values: List<String>, description: String): JSONObject {
        val arr = JSONArray()
        values.forEach { arr.put(it) }
        return JSONObject()
            .put("type", "STRING")
            .put("enum", arr)
            .put("description", description)
    }

    private fun numberSchema(description: String): JSONObject =
        JSONObject().put("type", "NUMBER").put("description", description)

    private fun boolSchema(description: String): JSONObject =
        JSONObject().put("type", "BOOLEAN").put("description", description)
}
