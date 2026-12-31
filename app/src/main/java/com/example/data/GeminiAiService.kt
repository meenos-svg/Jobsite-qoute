package com.example.data

import android.util.Log
import com.example.domain.DoorHand
import com.example.domain.LowesCandidate
import com.example.domain.LowesFind
import com.example.domain.LowesFirstLookup
import com.example.domain.PageRead
import com.example.domain.RawScopeModificationResult
import com.example.domain.RawScopeModificationUpdate
import com.example.domain.RetailStore
import com.example.domain.StoreNumbers
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.UrlRetrievalStatus
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "GeminiAiService"
private const val PRIMARY_MODEL_NAME = "gemini-3.8-flash"
private const val FAST_FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
// Room for deck takeoffs and quote checks, which add hardware and connector lines.
private const val SCOPE_MAX_OUTPUT_TOKENS = 8192
private const val LABOR_HOURS_MAX_TOKENS = 16384
internal const val LABOR_MATH_FIELD = "Your short math for labor_hours in minutes: count x time each, then each extra and what it is for, like \"34 studs x 5 min + 20 min layout\"; empty string when labor_hours is 0"
private const val SCOPE_EXTRACTION_TIMEOUT_MS = 120_000L
private const val SCOPE_PRIMARY_WAIT_BEFORE_FALLBACK_MS = 70_000L
private const val PRIMARY_STREAM_TIMEOUT_MS = 90_000L
private const val FALLBACK_STREAM_TIMEOUT_MS = 45_000L
private const val AI_TIMEOUT_MS = 90_000L
internal const val BATCH_ITEM_TIMEOUT_MS = 15_000L
// AI Find (Add Item): each store search gets this long on the main model, then one try on the fast model.
private const val ITEM_LOOKUP_PRIMARY_TIMEOUT_MS = 40_000L
private const val ITEM_LOOKUP_FALLBACK_TIMEOUT_MS = 30_000L
private const val ITEM_LOOKUP_TIMEOUT_MESSAGE =
    "The search took too long. Check your signal and try again, try more specific words, or add it as a Custom item."
// Prices looked up together in one call, and how long that call gets
internal const val PRICES_PER_CALL = 15

/** The search worked, but had no price for the item. */
internal const val NO_PRICE_FOUND = "No price found"
private const val PRICE_CALL_TIMEOUT_MS = 90_000L
// Thinking counts toward this too, and an answer cut off partway loses every item in it
private const val PRICE_CALL_MAX_TOKENS = 16_384
private const val LOWES_FIND_MAX_TOKENS = 8_192
internal const val BATCH_ITEM_PACE_DELAY_MS = 650L
internal const val BATCH_ITEM_FAILURE_PAUSE_MS = 500L
internal const val RATE_LIMIT_RETRY_DELAY_MS = 1_500L

/**
 * Read-only diagnostic summary of the active Firebase AI Logic configuration
 * shown to Company Admins in Business Info & Settings.
 */
data class ActiveGeminiDiagnostic(
    val maskedKey: String,
    val isMissing: Boolean,
    val projectId: String,
    val authMode: String = "Firebase AI Logic (App Check)"
)

internal fun formatMaskedApiKey(rawKey: String?): String {
    val trimmed = rawKey?.trim().orEmpty()
    if (trimmed.isBlank()) return "MISSING"
    return "••••${trimmed.takeLast(4)}"
}

fun resolveActiveGeminiDiagnostic(): ActiveGeminiDiagnostic {
    val options = runCatching { FirebaseApp.getInstance().options }.getOrNull()
    val rawKey = options?.apiKey?.trim().orEmpty()
    val projectId = options?.projectId?.trim().orEmpty().ifBlank { "Unconfigured" }
    return ActiveGeminiDiagnostic(
        maskedKey = formatMaskedApiKey(rawKey),
        isMissing = rawKey.isBlank(),
        projectId = projectId
    )
}

internal fun isRateLimitError(error: Throwable): Boolean {
    var cursor: Throwable? = error
    var depth = 0
    while (cursor != null && depth < 4) {
        val msg = cursor.message.orEmpty()
        if (
            msg.contains("429", ignoreCase = true) ||
            msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
            msg.contains("rate limit", ignoreCase = true) ||
            msg.contains("too many requests", ignoreCase = true)
        ) {
            return true
        }
        cursor = cursor.cause
        depth++
    }
    return false
}

internal data class BatchItemFailure<T>(
    val item: T,
    val reason: String,
    val error: Throwable
)

internal data class FaultTolerantBatchResult<T, R>(
    val results: List<R>,
    val failures: List<BatchItemFailure<T>>,
    val canceled: Boolean
)

internal suspend fun <T, R> executeFaultTolerantBatch(
    items: List<T>,
    perItemTimeoutMs: Long = BATCH_ITEM_TIMEOUT_MS,
    paceDelayMs: Long = BATCH_ITEM_PACE_DELAY_MS,
    failurePauseMs: Long = BATCH_ITEM_FAILURE_PAUSE_MS,
    rateLimitRetryDelayMs: Long = RATE_LIMIT_RETRY_DELAY_MS,
    onProgress: (completedIndexOneBased: Int, total: Int, item: T) -> Unit = { _, _, _ -> },
    onItemSucceeded: suspend (item: T, result: R) -> Unit = { _, _ -> },
    onItemFailed: (item: T, reason: String) -> Unit = { _, _ -> },
    block: suspend (T) -> R
): FaultTolerantBatchResult<T, R> {
    val results = mutableListOf<R>()
    val failures = mutableListOf<BatchItemFailure<T>>()
    var canceled = false

    for (index in items.indices) {
        if (!currentCoroutineContext().isActive) {
            canceled = true
            break
        }
        val item = items[index]
        onProgress(index + 1, items.size, item)

        var itemSucceeded = false
        try {
            val result = withTimeout(perItemTimeoutMs) {
                block(item)
            }
            results.add(result)
            onItemSucceeded(item, result)
            itemSucceeded = true
        } catch (timeout: TimeoutCancellationException) {
            if (!currentCoroutineContext().isActive) {
                canceled = true
                break
            }
            val secs = (perItemTimeoutMs / 1000L).coerceAtLeast(1L)
            val reason = "Timed out after ${secs}s"
            failures.add(BatchItemFailure(item, reason, timeout))
            onItemFailed(item, reason)
        } catch (ce: CancellationException) {
            canceled = true
            break
        } catch (firstErr: Exception) {
            if (isRateLimitError(firstErr) && rateLimitRetryDelayMs >= 0L && currentCoroutineContext().isActive) {
                try {
                    if (rateLimitRetryDelayMs > 0L) {
                        delay(rateLimitRetryDelayMs)
                    }
                    val retryResult = withTimeout(perItemTimeoutMs) {
                        block(item)
                    }
                    results.add(retryResult)
                    onItemSucceeded(item, retryResult)
                    itemSucceeded = true
                } catch (retryTimeout: TimeoutCancellationException) {
                    if (!currentCoroutineContext().isActive) {
                        canceled = true
                        break
                    }
                    val secs = (perItemTimeoutMs / 1000L).coerceAtLeast(1L)
                    val reason = "Timed out after ${secs}s"
                    failures.add(BatchItemFailure(item, reason, retryTimeout))
                    onItemFailed(item, reason)
                } catch (retryCe: CancellationException) {
                    canceled = true
                    break
                } catch (retryErr: Exception) {
                    val reason = retryErr.message?.trim().orEmpty().ifBlank { "Lookup failed" }
                    failures.add(BatchItemFailure(item, reason, retryErr))
                    onItemFailed(item, reason)
                }
            } else {
                val reason = firstErr.message?.trim().orEmpty().ifBlank { "Lookup failed" }
                failures.add(BatchItemFailure(item, reason, firstErr))
                onItemFailed(item, reason)
            }
        }

        if (canceled) break

        if (index < items.lastIndex) {
            val pauseMs = if (itemSucceeded) paceDelayMs else failurePauseMs
            if (pauseMs > 0L) {
                try {
                    delay(pauseMs)
                } catch (ce: CancellationException) {
                    canceled = true
                    break
                }
            }
        }
    }

    return FaultTolerantBatchResult(
        results = results,
        failures = failures,
        canceled = canceled
    )
}

internal fun pricesTogetherPrompt(items: List<PriceLookupRequest>, near: String, withChoices: Boolean = false, oneSearchEach: Boolean = false, lowesOnly: Boolean = false): String = buildString {
    appendLine("Look up the current price at Lowe's (lowes.com) for each of these ${items.size} construction materials.")
    if (near.isNotBlank()) appendLine("Use the price at the Lowe's store closest to $near.")
    appendLine("Search for every material on its own, for example: site:lowes.com 2x4x8 stud. Turn contractor wording into the words a store uses, and don't stop after the first few materials.")
    // Google bills by the search, not by the request
    if (oneSearchEach) appendLine("Use one search for each material. Search again only for one whose first search showed nothing from Lowe's.")
    appendLine("Stores title lumber by the inch and by species: a 2x4x8 SPF stud is \"2-in x 4-in x 96-in Kiln-dried Spruce Pine Fir Stud\". Several brands or species of the same basic board count as the same item; use the one the closest store carries.")
    appendLine("Return one entry in `items` for each material. Copy its lowes_item_number and item_name exactly as given, so each price stays with its own material. The store's own title goes in store_product_name.")
    appendLine("unit_cost is the USD price for one of the unit given. If the store sells it by the pack or by another length, work out the price for one unit. If you found the product but not its price, set unit_cost to 0 and still give its number. If you didn't find the product, leave that material out. Never guess.")
    appendLine("When lowes_item_number is numeric, price that exact Lowe's Item #. When it starts with CUSTOM-, find this item or its closest standard equivalent at Lowe's, in the same size, and put its numeric Lowe's Item # in discovered_lowes_item_number.")
    appendLine("The Item # is the one written after \"Item #\" on the lowes.com product page. It is not the Model # next to it, the UPC, or the number at the end of the web address. If you didn't see it, leave it empty.")
    if (withChoices) {
        appendLine("In `lowes_choices`, also list up to 3 lowes.com products of the same size and kind for each CUSTOM- material, best first, with the Item # you saw for each. If you aren't sure which one is meant, list them anyway: the contractor picks. Leave out any whose Item # you didn't see, and use price 0 when no price was shown.")
        appendLine("Left hand and right hand doors are different items. When the material doesn't say which hand, list both.")
    }
    if (items.any { com.example.domain.ProductKind.isWetDrywall(it.itemName) }) appendLine(com.example.domain.ProductKind.WET_DRYWALL_HINT)
    if (lowesOnly) appendLine("A Lowe's price shown in the Google results counts, even when the product page hides it. Only use Lowe's own price and Item #, never another store's. If Lowe's doesn't carry a material, leave it out.")
    else appendLine("Only if Lowe's doesn't carry it, use Home Depot or Menards and leave discovered_lowes_item_number empty.")
    appendLine()
    appendLine("Materials:")
    items.forEach { appendLine(JSONObject().put("lowes_item_number", it.lowesItemNumber).put("item_name", it.itemName).put("category", it.category).put("unit", it.unit)) }
}

/** The Lowe's items one answer gives for [itemName]. A door of the other hand is left out when the name says which one it is. */
private fun lowesChoices(answer: JSONObject, number: String, title: String, price: Double, itemName: String, sources: List<GroundingSource>): List<LowesCandidate> {
    val seenLowes = LowesFirstLookup.hasLowesEvidence(sources, null)
    val listed = LowesFind.products(answer.optJSONArray("lowes_choices"), mutableListOf()) { _, _ -> seenLowes }
    val main = LowesFind.products(JSONArray().put(JSONObject().put("title", title).put("item_number", number).put("price", if (price.isNaN()) 0.0 else price)), mutableListOf()) { _, _ -> seenLowes }
    return (main.filter { it.title.isNotBlank() && listed.none { l -> PriceBookIdNormalizer.sameNumber(l.itemNumber, it.itemNumber) } } + listed)
        .filterNot { it.title.isBlank() || DoorHand.isOpposite(itemName, it.title) || com.example.domain.ProductKind.differ(itemName, it.title) }.take(4)
}

/**
 * Reads the prices out of an answer. With more than one item asked for, a price only counts when its number is one that
 * was asked for and the name that came back with it is that item's, so prices can't land on each other's items. The store's
 * own title counts as the name when that item is the closest one to it. [queries] and [sources] are what the search looked at.
 * [withChoices] also keeps the Lowe's items that aren't sure enough to use, for the contractor to pick from.
 */
internal fun parsePriceResults(
    jsonString: String,
    reqs: List<PriceLookupRequest>,
    queries: List<String> = emptyList(),
    sources: List<GroundingSource> = emptyList(),
    withChoices: Boolean = false
): List<PriceLookupResult> {
    val array = JSONObject(jsonString).optJSONArray("items") ?: throw IllegalStateException("Missing items array in price lookup response.")
    val single = reqs.singleOrNull()
    fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
    val asItems = reqs.mapIndexed { i, r -> PriceBookItemEntity("$i", r.itemName, r.category, r.unit, 0.0, 0.0) }
    fun closest(name: String) = com.example.domain.PriceBookMatcher.findBestMatch(name, "", priceBook = asItems)?.let { reqs[it.lowes_item_number.toInt()] }
    val seen = mutableSetOf<String>()
    return buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val answeredId = PriceBookIdNormalizer.normalize(
                obj.optString("lowes_item_number", "").trim().ifBlank { obj.optString("sku_code", "").trim() }.ifBlank { single?.lowesItemNumber.orEmpty() }
            )
            val name = obj.optString("item_name", "").trim()
            val req = single ?: reqs.firstOrNull {
                PriceBookIdNormalizer.normalize(it.lowesItemNumber).trimStart('0') == answeredId.trimStart('0') &&
                    (plain(it.itemName) == plain(name) || closest(name) === it)
            } ?: continue
            val itemId = if (single != null) answeredId else PriceBookIdNormalizer.normalize(req.lowesItemNumber)
            val cost = obj.optDouble("unit_cost", 0.0)
            val rawNumber = obj.optString("discovered_lowes_item_number", "").trim()
                .takeUnless { PriceBookIdNormalizer.normalize(it) in LowesFind.notItemNumbers(obj.optJSONArray("lowes_choices")) }
                ?.takeUnless { com.example.domain.ProductKind.differ(req.itemName, obj.optString("store_product_name").ifBlank { req.itemName }) }.orEmpty()
            val storeName = obj.optString("store_product_name", "").trim()
            val choices = if (withChoices && PriceBookIdNormalizer.isCustomId(req.lowesItemNumber)) lowesChoices(obj, rawNumber, storeName, cost, req.itemName, sources) else emptyList()
            val title = storeName.ifBlank { choices.firstOrNull { PriceBookIdNormalizer.sameNumber(it.itemNumber, rawNumber) }?.title.orEmpty() }
            val discovered = StoreNumbers.trusted(rawNumber, queries, sources).takeIf { DoorHand.fits(req.itemName, title) }.orEmpty()
            // The product was found without a price: its number is still worth keeping
            val price = if (cost.isNaN() || cost < 0.0) 0.0 else cost
            if (itemId.isBlank() || (price <= 0.0 && discovered.isBlank() && choices.isEmpty())) continue
            if (single == null && !seen.add(itemId)) continue
            add(
                PriceLookupResult(
                    lowesItemNumber = itemId,
                    itemName = name.ifBlank { req.itemName },
                    unitCost = price,
                    standardSpec = listOf(storeName, obj.optString("standard_spec", "").trim())
                        .filter { it.isNotBlank() }.distinct().joinToString(" • ").take(180),
                    unit = obj.optString("unit", "").trim().ifBlank { req.unit },
                    defaultLaborHrs = if (obj.has("default_labor_hrs") && !obj.isNull("default_labor_hrs")) {
                        obj.optDouble("default_labor_hrs", -1.0).takeIf { !it.isNaN() && it >= 0.0 }
                    } else null,
                    discoveredLowesItemNumber = discovered,
                    choices = choices
                )
            )
        }
    }
}

internal suspend fun <T, R> executeSequentiallyWithPacing(
    items: List<T>,
    paceDelayMs: Long = BATCH_ITEM_PACE_DELAY_MS,
    rateLimitRetryDelayMs: Long = RATE_LIMIT_RETRY_DELAY_MS,
    onProgress: (completedIndexOneBased: Int, total: Int, item: T) -> Unit = { _, _, _ -> },
    block: suspend (T) -> R
): Pair<List<R>, Throwable?> {
    val results = mutableListOf<R>()
    var lastError: Throwable? = null
    items.forEachIndexed { index, item ->
        if (index > 0 && paceDelayMs > 0L) {
            delay(paceDelayMs)
        }
        onProgress(index + 1, items.size, item)
        try {
            results.add(block(item))
        } catch (timeout: TimeoutCancellationException) {
            if (!currentCoroutineContext().isActive) throw timeout
            lastError = timeout
        } catch (e: CancellationException) {
            throw e
        } catch (firstErr: Exception) {
            if (isRateLimitError(firstErr) && rateLimitRetryDelayMs >= 0L) {
                if (rateLimitRetryDelayMs > 0L) {
                    delay(rateLimitRetryDelayMs)
                }
                try {
                    results.add(block(item))
                } catch (retryTimeout: TimeoutCancellationException) {
                    if (!currentCoroutineContext().isActive) throw retryTimeout
                    lastError = retryTimeout
                } catch (e: CancellationException) {
                    throw e
                } catch (retryErr: Exception) {
                    lastError = retryErr
                }
            } else {
                lastError = firstErr
            }
        }
    }
    return results to lastError
}

class GeminiAiService {

    private val activeCustomApiKeyRef = AtomicReference<String?>(null)

    fun setActiveCustomApiKey(apiKey: String?) {
        activeCustomApiKeyRef.set(apiKey?.trim()?.takeIf { it.isNotBlank() })
    }

    fun getActiveCustomApiKey(): String? =
        activeCustomApiKeyRef.get()?.takeIf { it.isNotBlank() }

    fun hasActiveCustomApiKey(): Boolean = getActiveCustomApiKey() != null

    /**
     * The saved custom Gemini key, used for every AI request when present (the owner's choice).
     * Null only when no key is saved, in which case the built-in Firebase AI is used.
     * No silent fallback: if the key's server can't be reached, the request fails with a clear
     * network message instead of switching to the built-in AI (which needs App Check approval).
     */
    private fun requestApiKeyIfReachable(): String? = getActiveCustomApiKey()

    /**
     * Tests either a candidate BYOK key (when supplied), the currently active Admin custom key,
     * or the built-in Firebase AI Logic default backend against `gemini-3.8-flash` (with
     * `gemini-3.5-flash-lite` fallback).
     */
    suspend fun testApiKey(candidateKey: String? = null): GeminiKeyTestResult = withContext(Dispatchers.IO) {
        val targetKey = candidateKey?.trim()?.takeIf { it.isNotBlank() } ?: getActiveCustomApiKey()
        if (targetKey != null) {
            return@withContext GeminiByokRestClient.testConnection(
                apiKey = targetKey,
                primaryModel = PRIMARY_MODEL_NAME,
                fallbackModel = FAST_FALLBACK_MODEL_NAME
            )
        }

        // Built-in default Firebase AI Logic + App Check connectivity test
        try {
            val primaryProbe = Firebase.ai.generativeModel(
                modelName = PRIMARY_MODEL_NAME,
                generationConfig = generationConfig { maxOutputTokens = 16 }
            )
            withTimeout(15_000L) {
                primaryProbe.generateContent("Reply with OK.")
            }
            GeminiKeyTestResult(
                success = true,
                httpCode = 200,
                modelUsed = PRIMARY_MODEL_NAME,
                message = "Connected (200 OK) • Built-in Default ($PRIMARY_MODEL_NAME)"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: Exception) {
            try {
                val fallbackProbe = Firebase.ai.generativeModel(
                    modelName = FAST_FALLBACK_MODEL_NAME,
                    generationConfig = generationConfig { maxOutputTokens = 16 }
                )
                withTimeout(15_000L) {
                    fallbackProbe.generateContent("Reply with OK.")
                }
                GeminiKeyTestResult(
                    success = true,
                    httpCode = 200,
                    modelUsed = FAST_FALLBACK_MODEL_NAME,
                    message = "Connected (200 OK) • Built-in Default ($FAST_FALLBACK_MODEL_NAME)"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (fallbackErr: Exception) {
                GeminiKeyTestResult(
                    success = false,
                    httpCode = null,
                    modelUsed = FAST_FALLBACK_MODEL_NAME,
                    message = formatApiError(
                        fallbackErr,
                        formatApiError(primaryErr, "Built-in Firebase AI Logic connection test failed.")
                    )
                )
            }
        }
    }

    private val scopeItemSchema = Schema.obj(
        properties = mapOf(
            "category" to Schema.string(
                description = "Trade category: Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General"
            ),
            "item_name" to Schema.string(
                description = "Specific construction material or scope description including standard dimensions"
            ),
            "qty" to Schema.double(
                description = "Estimated net quantity required before waste"
            ),
            "unit" to Schema.string(
                description = "Unit of measure such as board, sheet, sq ft, ln ft, box, bag, bucket, roll, or each"
            ),
            "waste_pct" to Schema.double(
                description = "Waste percentage: 10 for lumber, decking, drywall, sheathing, and trim; 0 for fasteners, boxes, hardware, and fixtures"
            ),
            "labor_hours" to Schema.double(
                description = "Estimated crew labor hours to install or complete this line item"
            ),
            "labor_hours_math" to Schema.string(description = LABOR_MATH_FIELD),
            "confidence" to Schema.enumeration(
                values = listOf("high", "medium", "low"),
                description = "Estimator confidence based on clarity of photos and notes"
            ),
            "needs_verification" to Schema.boolean(
                description = "True if dimensions, hidden conditions, permits, or finishes must be verified on site before finalizing"
            ),
            "verification_note" to Schema.string(
                description = "Short field verification note if needs_verification is true; empty string otherwise"
            ),
            "estimated_unit_cost" to Schema.double(
                description = "Typical current US big-box retail price in USD for ONE unit of this material; 0 for labor-only lines"
            ),
            "is_labor_only" to Schema.boolean(
                description = "True for pure labor lines with nothing to buy (demo, removal, haul-away, install labor)"
            ),
            "matched_lowes_item_number" to Schema.string(
                description = "Exact lowes_item_number (preserving leading zeros) from the provided Company Price Book if this item matches a saved catalog material; empty string otherwise"
            )
        ),
        optionalProperties = listOf("matched_lowes_item_number", "estimated_unit_cost", "is_labor_only", "labor_hours_math")
    )

    private val scopeResponseSchema = Schema.obj(
        properties = mapOf(
            "line_items" to Schema.array(
                items = scopeItemSchema,
                description = "Proposed construction estimate line items extracted from jobsite photos and notes"
            ),
            "clarifying_questions" to Schema.array(
                items = Schema.string(),
                description = "Up to 5 short questions for the contractor about missing details that would change materials or quantities"
            ),
            "add_on_suggestions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "item_name" to Schema.string(description = "Optional upgrade or commonly-missed add-on"),
                        "category" to Schema.string(description = "Trade category"),
                        "qty" to Schema.double(description = "Quantity"),
                        "unit" to Schema.string(description = "Unit of measure"),
                        "labor_hours" to Schema.double(description = "Total labor hours to install"),
                        "labor_hours_math" to Schema.string(description = LABOR_MATH_FIELD),
                        "estimated_unit_cost" to Schema.double(description = "Typical US retail price per unit in USD"),
                        "reason" to Schema.string(description = "One short sentence on why the client may want it")
                    ),
                    optionalProperties = listOf("labor_hours_math")
                ),
                description = "3 to 5 optional upgrades the contractor could offer the client; NOT part of the required scope"
            )
        ),
        optionalProperties = listOf("clarifying_questions", "add_on_suggestions")
    )

    private val scopeModificationResponseSchema = Schema.obj(
        properties = mapOf(
            "assistant_note" to Schema.string(
                description = "Short 1-sentence summary of the additions and quantity updates proposed"
            ),
            "items_to_add" to Schema.array(
                items = scopeItemSchema,
                description = "ONLY brand-new missing line items to append to the quote (never repeat untouched existing items)"
            ),
            "items_to_update" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "line_item_id" to Schema.integer(
                            description = "Exact numeric ID of the existing Scope Line Item to update"
                        ),
                        "new_qty" to Schema.double(
                            description = "Updated net quantity for this existing line item (must be strictly > 0; never 0 to delete)"
                        ),
                        "new_labor_hours" to Schema.double(
                            description = "Updated labor hours if proportionally scaled or explicitly requested; omit or pass negative to keep existing labor hours unchanged"
                        ),
                        "reason" to Schema.string(
                            description = "Short reason such as 'Doubled per request' or 'Increased by 4'"
                        )
                    ),
                    optionalProperties = listOf("new_labor_hours")
                ),
                description = "ONLY existing line items whose quantity or labor hours were explicitly requested to change"
            )
        )
    )

    private val lowesFindSchema = Schema.obj(
        properties = mapOf(
            "products" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Product title on lowes.com"),
                        "item_number" to Schema.string(description = "The number after 'Item #' on the page, or empty string if it wasn't seen"),
                        "model_number" to Schema.string(description = "The number after 'Model #', or empty string if it wasn't seen"),
                        "price" to Schema.double(description = "Price in USD shown for one, or 0 if no price was shown"),
                        "url" to Schema.string(description = "Address of the lowes.com product page")
                    )
                ),
                description = "Matching Lowe's products, best first"
            ),
            "note" to Schema.string(description = "One short sentence on what was seen")
        )
    )

    private val batchPriceResponseSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "lowes_item_number" to Schema.string(description = "Exact lowes_item_number (or CUSTOM-XXXX ID) provided in the input list, preserving leading zeros"),
                        "discovered_lowes_item_number" to Schema.string(description = "Lowe's numeric Item # shown on the lowes.com product page, if the input was a CUSTOM-XXXX item and it was seen in the search results; otherwise empty string"),
                        "item_name" to Schema.string(description = "The material's item_name copied exactly from the request, not the store's product title"),
                        "store_product_name" to Schema.string(description = "Title of the store product that was priced"),
                        "unit_cost" to Schema.double(description = "Current store price in USD for one unit; 0 if the product was found but its price wasn't"),
                        "standard_spec" to Schema.string(description = "Standard retail spec or pack size found"),
                        "unit" to Schema.string(description = "Pricing unit (board, sheet, box, each, sq ft, ln ft)"),
                        "default_labor_hrs" to Schema.double(description = "Typical labor hours per unit if applicable, else 0"),
                        "lowes_choices" to Schema.array(
                            items = Schema.obj(
                                properties = mapOf(
                                    "title" to Schema.string(description = "Product title on lowes.com"),
                                    "item_number" to Schema.string(description = "The number after 'Item #'"),
                                    "model_number" to Schema.string(description = "The number after 'Model #', or empty string if it wasn't seen"),
                                    "price" to Schema.double(description = "Price in USD for one unit, or 0 if no price was shown"),
                                    "url" to Schema.string(description = "Address of the lowes.com product page")
                                )
                            ),
                            description = "Only when asked for: Lowe's products that could be this material, best first"
                        )
                    ),
                    optionalProperties = listOf("default_labor_hrs", "discovered_lowes_item_number", "store_product_name", "lowes_choices")
                ),
                description = "Updated retail material price lookup results"
            )
        )
    )

    private val receiptResponseSchema = Schema.obj(
        properties = mapOf(
            "vendor_name" to Schema.string(description = "Hardware store, lumberyard, or supplier name"),
            "receipt_date" to Schema.string(description = "Date shown on the receipt or quote, or empty string if unreadable"),
            "total_paid" to Schema.double(description = "Final total paid for the whole purchase in USD, after every discount and including tax; 0 if not shown"),
            "summary" to Schema.string(description = "One plain sentence on what was bought, 20 words or fewer, no prices"),
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "lowes_item_number" to Schema.string(description = "Lowe's item number printed on a Lowe's receipt or quote (preserving leading zeros, e.g., 00142891), or empty string if not from Lowe's or absent"),
                        "item_name" to Schema.string(description = "Clean material description from receipt line"),
                        "category" to Schema.string(description = "Construction category: Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General"),
                        "qty" to Schema.double(description = "Quantity purchased or quoted"),
                        "unit" to Schema.string(description = "Unit of measure (board, sheet, box, bag, bucket, ln ft, sq ft, each)"),
                        "unit_cost" to Schema.double(description = "Exact unit price in USD for one unit"),
                        "labor_hours_per_unit" to Schema.double(description = "Typical professional install labor hours for ONE unit of this item; 0 for consumables or supplies used within another item's install"),
                        "plain_words" to Schema.string(description = "What the item is and what it's for, in everyday words, 10 words or fewer")
                    ),
                    optionalProperties = listOf("lowes_item_number", "labor_hours_per_unit", "plain_words")
                ),
                description = "Line items extracted from the store receipt or pro desk quote"
            )
        ),
        optionalProperties = listOf("total_paid", "summary")
    )

    private val proposalScopeResponseSchema = Schema.obj(
        properties = mapOf(
            "polished_project_title" to Schema.string(
                description = "Clean, professional client-facing project title (e.g., 'Pressure-Treated Rear Deck Rebuild & Framing')"
            ),
            "project_overview" to Schema.string(
                description = "Professional 2-3 sentence executive summary explaining the overall project objective and workmanship standard"
            ),
            "phases" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "phase_title" to Schema.string(
                            description = "Sequential phase header such as 'Phase 1: Site Preparation & Protection'"
                        ),
                        "summary" to Schema.string(
                            description = "1 concise sentence summarizing the goal of this phase"
                        ),
                        "tasks" to Schema.array(
                            items = Schema.string(
                                description = "Specific, clear deliverable bullet written in professional contractor proposal language"
                            ),
                            description = "2 to 5 concrete work deliverables for this phase"
                        ),
                        "working_days" to Schema.double(
                            description = "Working days for this phase on a 2-person crew, 8-hour days; whole or half days"
                        )
                    )
                ),
                description = "Logical construction phases from preparation through final installation and cleanup"
            ),
            "site_protection_and_cleanup" to Schema.string(
                description = "Concise statement covering surface/floor protection, jobsite safety, and broom-clean debris removal"
            ),
            "estimated_schedule_note" to Schema.string(
                description = "One short sentence on what can move the dates (weather, inspections, material delivery); no day counts, the app lists them"
            ),
            "assumptions_and_exclusions" to Schema.array(
                items = Schema.string(
                    description = "Clear, client-friendly assumption, permit/inspection responsibility, or hidden-condition exclusion"
                ),
                description = "3 to 6 practical contractor assumptions and exclusions"
            )
        )
    )

    private val voiceMemoTranscriptionSchema = Schema.obj(
        properties = mapOf(
            "suggested_title" to Schema.string(
                description = "Concise 3 to 6 word contractor label summarizing the memo (e.g., 'Back Deck Joist & Rail Notes')"
            ),
            "transcript" to Schema.string(
                description = "Clean, accurate verbatim transcription of the contractor's spoken jobsite notes, preserving exact dimensions, quantities, materials, and trade terms"
            )
        )
    )

    private val barcodeLookupResponseSchema = Schema.obj(
        properties = mapOf(
            "found" to Schema.boolean(
                description = "True if the barcode, UPC, EAN, Lowe's item #, or product URL could be matched to a real construction or hardware product"
            ),
            "lowes_item_number" to Schema.string(
                description = "Lowe's numeric Item # if found (preserving leading zeros), otherwise the cleaned UPC/barcode identifier or empty string"
            ),
            "item_name" to Schema.string(
                description = "Specific building material or hardware product name including dimensions or pack size"
            ),
            "category" to Schema.string(
                description = "Trade category: Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General"
            ),
            "unit" to Schema.string(
                description = "Pricing unit such as board, sheet, box, bag, bucket, roll, bundle, ln ft, sq ft, gal, tube, or each"
            ),
            "unit_cost" to Schema.double(
                description = "Current ballpark US retail unit price in USD (0 if unknown)"
            ),
            "default_labor_hrs" to Schema.double(
                description = "Typical crew installation labor hours per single unit (0 for fasteners/consumables)"
            ),
            "standard_spec" to Schema.string(
                description = "Short brand, model, or pack size summary"
            )
        )
    )

    private val retailItemLookupResponseSchema = Schema.obj(
        properties = mapOf(
            "found" to Schema.boolean(description = "True only if a matching product was found at the store(s) you were told to search"),
            "store" to Schema.string(description = "Store the price came from: Lowe's, Home Depot, Menards, or the store name"),
            "lowes_item_number" to Schema.string(description = "Lowe's numeric Item # (leading zeros kept) if the product is from Lowe's, else empty string"),
            "item_name" to Schema.string(description = "Specific product name with size or pack count"),
            "category" to Schema.string(description = "Trade category"),
            "unit" to Schema.string(description = "Pricing unit such as board, sheet, box, bag, bucket, roll, bundle, ln ft, sq ft, gal, tube, or each"),
            "unit_cost" to Schema.double(description = "Current US retail price in USD for one unit"),
            "default_labor_hrs" to Schema.double(description = "Typical install labor hours per single unit (0 for fasteners/consumables)"),
            "standard_spec" to Schema.string(description = "Short brand, model, or pack size summary"),
            "product_url" to Schema.string(description = "Product page link at that store, or empty string")
        )
    )

    // Note: Keep temperature at Gemini 3's default (1.0) — overriding temperature < 1.0
    // on Gemini 3 models can cause generation loops and timeouts.
    private val scopeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scopeResponseSchema
                maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val scopeFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scopeResponseSchema
                maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS
            }
        )
    }

    private val laborHoursModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = Schema.obj(
                    properties = mapOf(
                        "lines" to Schema.array(
                            items = Schema.obj(
                                properties = mapOf(
                                    "line" to Schema.integer(description = "The line's number"),
                                    "hours" to Schema.double(description = "Most likely man-hours for the whole quantity, without padding"),
                                    "hours_low" to Schema.double(description = "Man-hours when all goes well"),
                                    "hours_high" to Schema.double(description = "Man-hours on a bad day"),
                                    "why" to Schema.string(description = "One short reason")
                                )
                            )
                        )
                    )
                )
                maxOutputTokens = LABOR_HOURS_MAX_TOKENS
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val scopeModificationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scopeModificationResponseSchema
                maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val scopeModificationFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scopeModificationResponseSchema
                maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS
            }
        )
    }

    private val groundedPriceModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            tools = listOf(Tool.googleSearch()),
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = batchPriceResponseSchema
                maxOutputTokens = PRICE_CALL_MAX_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private fun lowesFindModel(openPages: Boolean) = Firebase.ai.generativeModel(
        modelName = PRIMARY_MODEL_NAME,
        tools = listOfNotNull(Tool.googleSearch(), if (openPages) Tool.urlContext() else null),
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = lowesFindSchema
            maxOutputTokens = LOWES_FIND_MAX_TOKENS
            thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
        }
    )

    private val receiptModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = receiptResponseSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val proposalScopeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = proposalScopeResponseSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val proposalScopeFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = proposalScopeResponseSchema
                maxOutputTokens = 4096
            }
        )
    }

    private val voiceMemoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = voiceMemoTranscriptionSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val voiceMemoFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = voiceMemoTranscriptionSchema
                maxOutputTokens = 2048
            }
        )
    }

    private val groundedBarcodeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            tools = listOf(Tool.googleSearch()),
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = barcodeLookupResponseSchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val groundedRetailItemFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FAST_FALLBACK_MODEL_NAME,
            tools = listOf(Tool.googleSearch()),
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = retailItemLookupResponseSchema
                maxOutputTokens = 1024
            }
        )
    }

    private val groundedRetailItemModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            tools = listOf(Tool.googleSearch()),
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = retailItemLookupResponseSchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    suspend fun extractScopeFromPhotosAndNotes(
        photoJpegBytes: List<ByteArray>,
        projectTitle: String,
        scopeNotes: String,
        priceBook: List<PriceBookItemEntity> = emptyList(),
        photoCaptions: List<String> = emptyList(),
        onProgress: (String) -> Unit = {},
        onClarifyingQuestions: (List<String>) -> Unit = {},
        onAddOnSuggestions: (List<AddOnSuggestion>) -> Unit = {},
        /** A walk-through quote's own lines: their counts stand and nothing on them is listed again. */
        existingLines: List<com.example.data.EstimateLineItemEntity> = emptyList(),
        /** The notes hold his room-by-room walk-through: read it his way and never guess a size. */
        walkThrough: Boolean = false,
        /** Only ask what's missing; builds no list. */
        questionsOnly: Boolean = false
    ): List<ExtractedLineItem> = withContext(Dispatchers.IO) {
        // Show the AI the Price Book items that fit this job, not just the first ones in the book.
        val shownPriceBook = com.example.domain.PriceBookMatcher.relevantFor(
            jobText = listOf(projectTitle, scopeNotes, photoCaptions.joinToString(" ")).joinToString(" "),
            priceBook = priceBook,
            limit = 80
        )
        val jobText = listOf(projectTitle, scopeNotes, photoCaptions.joinToString(" ")).joinToString(" ")
        val maxLineItems = com.example.domain.EstimatingRules.maxLineItemsFor(jobText) +
            existingLines.count { com.example.domain.WalkEstimate.needsPrice(it) || com.example.domain.WalkEstimate.needsHours(it) }
        val promptText = buildString {
            appendLine("You are a senior residential construction estimator performing a fast field walkthrough takeoff.")
            appendLine("Analyze the attached jobsite photos and field notes and return a practical JSON scope of 5 to $maxLineItems line items.")
            appendLine("Rules:")
            appendLine("- The Field Scope Notes are the contractor's explicit scope and take priority over the photos. EVERY fixture, material, and task named in the notes MUST appear as its own line item(s). Never drop something the notes mention, even if it is not visible in a photo or not in the Price Book.")
            appendLine("- For each thing being replaced, include removal/demo and disposal of the existing item as well as the new item and its installation (e.g., tear out old tub, haul away, install new tub).")
            appendLine("- Include the supporting materials a pro would need: backer board/substrate, waterproofing, drywall/patch, adhesives, sealant, drain/trap parts, valves and trim kits, as applicable.")
            appendLine("- Use the trade that fits the job (bathroom, kitchen, flooring, roofing, decking, etc.); do not default to framing items.")
            appendLine("- Break the work into clear material and trade line items with realistic quantities and units (board, sheet, sq ft, ln ft, box, bag, bucket, roll, each).")
            appendLine("- Set waste_pct = 10 for lumber, decking boards, drywall sheets, plywood/OSB, sheathing, and trim; set waste_pct = 0 for fasteners, screws, nails, hangers, brackets, boxes, and hardware.")
            appendLine("- Provide realistic total labor_hours for installing each line item.")
            appendLine("- labor_hours_math: after you set labor_hours, show how you got it in under 100 characters, in minutes: the count x the time each, then + each extra and what it's for (\"34 studs x 5 min + 20 min layout\"). It must add up to labor_hours. Leave it empty when labor_hours is 0. It explains the hours; it never changes them.")
            appendLine("- Set confidence to 'high' when clearly visible or stated, 'medium' when inferred from standard code, and 'low' when uncertain.")
            appendLine("- Set needs_verification = true with a brief verification_note whenever hidden framing, footing depth, exact dimensions, permits, or finishes must be confirmed on site.")
            appendLine("- When a size, model, or finish is unknown, still add the line item with a typical standard choice (e.g., 60 in alcove tub), but set confidence = low, mark needs_verification, and ask about it in clarifying_questions. Never present a guess as certain.")
            appendLine("- clarifying_questions: up to 5 short, specific questions whose answers would change materials or quantities (e.g., tub size and drain side, surround type, wall dimensions). Leave empty if nothing important is missing.")
            appendLine("- estimated_unit_cost: for every material line give a realistic current US big-box retail price per ONE unit (USD). Set is_labor_only = true and estimated_unit_cost = 0 for pure labor lines like demo, removal, haul-away, or install labor.")
            appendLine("- add_on_suggestions: 3 to 5 optional upgrades or commonly forgotten extras the contractor could offer (e.g., shower niche, grab bar, new exhaust fan, upgraded trim kit). Keep these OUT of line_items.")
            appendLine("Company Estimating Rules (follow these; they override the line-item count if needed to stay within $maxLineItems):")
            appendLine(com.example.domain.EstimatingRules.promptBlock(jobText))
            if (priceBook.isNotEmpty()) {
                appendLine("- Check the Company Price Book below FIRST for every material. When a listed item fits, use that item: copy its exact `lowes_item_number` (preserving leading zeros) into `matched_lowes_item_number`, use its item_name as the line's item_name, and use its unit. Only write a new item of your own when nothing listed fits, and leave `matched_lowes_item_number` empty for it. Never skip a needed item because it is not in the Price Book.")
            }
            appendLine("- For a material, item_name is the product as a store sells it (type and size), without where it goes on this job: \"2x4x8 SPF Stud\", not \"2x4x8 SPF Stud for Bathroom Partition Walls\". Never carry a room or wall from a Price Book name onto a job that doesn't have it.")
            appendLine("- When the notes or answers give a prehung door's hand, put it in its item_name (\"36-in x 80-in Prehung Interior Door, Left Hand\"). Doors of different hands are separate items. Never guess the hand: leave it out of the name when it isn't given.")
            if (walkThrough) appendLine(com.example.domain.WalkEstimate.RULES)
            if (existingLines.isNotEmpty()) {
                appendLine("ALREADY ON THE QUOTE (item_name | quantity | what it still needs). The contractor put these there himself. These rules override every rule above:")
                appendLine("- His counts are final. Do NOT list these items again, under the same name or another name, split them up, or list their labor again.")
                appendLine("- Only exception: for each line marked NEEDS, return one item with EXACTLY the same item_name, quantity and unit, and fill in only what it needs (labor_hours is the total for that quantity).")
                appendLine("- Otherwise return only what is still missing to finish the work described in the notes: materials, fasteners, disposal, protection, trades.")
                appendLine("- Anything under \"Still needed\" in the notes is not known. Do not guess it, and do not add a line that depends on it.")
                appendLine(com.example.domain.WalkEstimate.promptBlock(existingLines))
            }
            if (questionsOnly) {
                appendLine("THIS TIME ONLY ASK. Return line_items and add_on_suggestions as empty arrays. In clarifying_questions, ask up to 5 things the contractor most likely forgot on the walk-through, the ones that change the materials or the work the most.")
                appendLine("- Compare the rooms, the photos and the notes with what this kind of work normally takes. Use \"Still needed\" too.")
                appendLine("- Ask for missing room sizes and counts first. One question can ask for the size of several rooms.")
                appendLine("- One thing per question, under 20 words, plain jobsite words, and name the room. Never ask about prices or labor hours, or anything the notes already answer or say was skipped.")
                appendLine("- Return an empty clarifying_questions array if nothing important is missing.")
            }
            if (projectTitle.isNotBlank()) {
                appendLine("Project Title: $projectTitle")
            }
            if (scopeNotes.isNotBlank()) {
                appendLine("Field Scope Notes: $scopeNotes")
            } else {
                appendLine("Field Scope Notes: (None provided; infer concisely from the photos and flag uncertain measurements with needs_verification = true.)")
            }
            if (photoCaptions.isNotEmpty()) {
                appendLine("Attached Photo Captions:")
                photoCaptions.forEachIndexed { idx, caption ->
                    appendLine("- Photo ${idx + 1}: $caption")
                }
            }
            if (priceBook.isNotEmpty()) {
                appendLine("Company Price Book (lowes_item_number | item_name | category | unit):")
                shownPriceBook.forEach { pb ->
                    appendLine("- ${pb.lowes_item_number} | ${StoreNumbers.productName(pb.itemName)} | ${pb.category} | ${pb.unit}")
                }
            }
        }

        val requestContent = content {
            photoJpegBytes.forEach { bytes -> inlineData(bytes, "image/jpeg") }
            text(promptText)
        }

        val customApiKey = requestApiKeyIfReachable()
        val totalKb = (photoJpegBytes.sumOf { it.size } / 1024).coerceAtLeast(if (photoJpegBytes.isEmpty()) 0 else 1)
        val startMs = System.currentTimeMillis()
        var chunksReceived = 0
        var charsReceived = 0
        var activeModelName = PRIMARY_MODEL_NAME

        Log.d(
            TAG,
            "Starting scope extraction with $PRIMARY_MODEL_NAME (photos=${photoJpegBytes.size}, payload=${totalKb}KB, priceBook=${priceBook.size}, byok=${customApiKey != null})"
        )

        try {
            val jsonString = withTimeout(SCOPE_EXTRACTION_TIMEOUT_MS) {
                if (customApiKey != null) {
                    val restParts = buildList {
                        photoJpegBytes.forEach { bytes ->
                            add(GeminiRestPart(inlineDataBytes = bytes, mimeType = "image/jpeg"))
                        }
                        add(GeminiRestPart(text = promptText))
                    }
                    try {
                        onProgress(
                            if (photoJpegBytes.isNotEmpty()) {
                                "Analyzing ${photoJpegBytes.size} photo(s) (${totalKb} KB) with Custom Gemini Key…"
                            } else {
                                "Analyzing field notes with Custom Gemini Key…"
                            }
                        )
                        val res = GeminiByokRestClient.generateContent(
                            apiKey = customApiKey,
                            modelName = PRIMARY_MODEL_NAME,
                            parts = restParts,
                            responseSchema = GeminiByokRestClient.scopeResponseSchemaJson(),
                            maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS,
                            useGoogleSearch = false,
                            thinkingLevel = "LOW",
                            timeoutMs = SCOPE_PRIMARY_WAIT_BEFORE_FALLBACK_MS
                        )
                        charsReceived = res.text.length
                        res.text
                    } catch (primaryTimeout: TimeoutCancellationException) {
                        val elapsedMs = System.currentTimeMillis() - startMs
                        val remainingMs = (SCOPE_EXTRACTION_TIMEOUT_MS - elapsedMs - 500L)
                        if (remainingMs < 5_000L) throw primaryTimeout
                        activeModelName = FAST_FALLBACK_MODEL_NAME
                        onProgress("Switching to fast Gemini Flash-Lite…")
                        val fallbackRes = GeminiByokRestClient.generateContent(
                            apiKey = customApiKey,
                            modelName = FAST_FALLBACK_MODEL_NAME,
                            parts = restParts,
                            responseSchema = GeminiByokRestClient.scopeResponseSchemaJson(),
                            maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS,
                            useGoogleSearch = false,
                            thinkingLevel = null,
                            timeoutMs = remainingMs
                        )
                        charsReceived = fallbackRes.text.length
                        fallbackRes.text
                    }
                } else {
                    try {
                        onProgress(
                            if (photoJpegBytes.isNotEmpty()) {
                                "Analyzing ${photoJpegBytes.size} photo(s) (${totalKb} KB) with Gemini Flash…"
                            } else {
                                "Analyzing field notes with Gemini Flash…"
                            }
                        )
                        collectStreamText(
                            model = scopeModel,
                            request = requestContent,
                            timeoutMs = SCOPE_PRIMARY_WAIT_BEFORE_FALLBACK_MS,
                            extendTimeoutOnceStreaming = true,
                            maxTotalTimeoutMs = SCOPE_EXTRACTION_TIMEOUT_MS - 1_000L
                        ) { chunks, chars ->
                            chunksReceived = chunks
                            charsReceived = chars
                            onProgress("Receiving scope items… ($chars chars)")
                        }
                    } catch (primaryTimeout: TimeoutCancellationException) {
                        val elapsedMs = System.currentTimeMillis() - startMs
                        val remainingMs = (SCOPE_EXTRACTION_TIMEOUT_MS - elapsedMs - 500L)
                        if (remainingMs < 5_000L) {
                            throw primaryTimeout
                        }
                        Log.w(
                            TAG,
                            "Primary model ($PRIMARY_MODEL_NAME) produced no response after ${elapsedMs}ms " +
                                "(photos=${photoJpegBytes.size}, ${totalKb}KB, chunks=$chunksReceived, chars=$charsReceived); " +
                                "retrying with $FAST_FALLBACK_MODEL_NAME (${remainingMs}ms remaining)"
                        )
                        activeModelName = FAST_FALLBACK_MODEL_NAME
                        chunksReceived = 0
                        charsReceived = 0
                        onProgress("Switching to fast Gemini Flash-Lite…")
                        collectStreamText(
                            model = scopeFallbackModel,
                            request = requestContent,
                            timeoutMs = remainingMs
                        ) { chunks, chars ->
                            chunksReceived = chunks
                            charsReceived = chars
                            onProgress("Receiving scope items… ($chars chars)")
                        }
                    }
                }
            }

            Log.d(
                TAG,
                "Scope extraction completed via $activeModelName in ${System.currentTimeMillis() - startMs}ms " +
                    "(photos=${photoJpegBytes.size}, ${totalKb}KB, chars=$charsReceived, byok=${customApiKey != null})"
            )
            if (jsonString.isBlank()) {
                throw IllegalStateException("Gemini ($activeModelName) returned an empty response.")
            }

            val root = JSONObject(jsonString)
            onClarifyingQuestions(parseClarifyingQuestions(root))
            if (questionsOnly) return@withContext emptyList()
            val array = root.optJSONArray("line_items")
                ?: throw IllegalStateException("Missing line_items array in Gemini JSON response.")
            onAddOnSuggestions(parseAddOnSuggestions(root))

            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val category = obj.optString("category", "General").ifBlank { "General" }
                    val itemName = obj.optString("item_name", "").trim()
                    if (itemName.isBlank()) continue
                    val unit = obj.optString("unit", "each").ifBlank { "each" }
                    // On a walk-through 0 means he hasn't given the size yet, and it has to stay 0
                    val sizeNeeded = walkThrough && obj.optDouble("qty", 1.0) == 0.0
                    val qty = if (sizeNeeded) 0.0 else obj.optDouble("qty", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it }
                    val rawWaste = if (obj.has("waste_pct") && !obj.isNull("waste_pct")) {
                        obj.optDouble("waste_pct", ConstructionCategories.defaultWastePct(category, unit, itemName))
                    } else {
                        ConstructionCategories.defaultWastePct(category, unit, itemName)
                    }
                    val laborHours = if (sizeNeeded) 0.0 else obj.optDouble("labor_hours", 0.5).let { if (it.isNaN() || it < 0.0) 0.0 else it }
                    val confidence = ConfidenceLevel.fromWire(obj.optString("confidence", "medium"))
                    val needsVerification = sizeNeeded || obj.optBoolean("needs_verification", false)
                    val note = obj.optString("verification_note", "").trim()
                    val matchedLowes = PriceBookIdNormalizer.normalize(
                        obj.optString("matched_lowes_item_number", "").trim()
                    ).takeIf { it.isNotBlank() }
                    val estimatedUnitCost = obj.optDouble("estimated_unit_cost", 0.0)
                        .let { if (it.isNaN() || it < 0.0) 0.0 else it }
                    val isLaborOnly = obj.optBoolean("is_labor_only", false)

                    add(
                        ExtractedLineItem(
                            category = category,
                            itemName = itemName,
                            qty = qty,
                            unit = unit,
                            wastePct = rawWaste.coerceIn(0.0, 50.0),
                            laborHours = laborHours,
                            confidence = confidence,
                            needsVerification = needsVerification,
                            verificationNote = if (needsVerification && note.isBlank()) {
                                "Confirm exact field measurements and site conditions."
                            } else {
                                note
                            },
                            matchedLowesItemNumber = matchedLowes,
                            estimatedUnitCost = estimatedUnitCost,
                            isLaborOnly = isLaborOnly,
                            laborMath = obj.optString("labor_hours_math", "")
                        )
                    )
                }
            }
        } catch (e: TimeoutCancellationException) {
            val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(1L)
            Log.e(
                TAG,
                "Scope extraction timed out after ${elapsedSec}s on $activeModelName " +
                    "(photos=${photoJpegBytes.size}, ${totalKb}KB, chunks=$chunksReceived, chars=$charsReceived)",
                e
            )
            throw IllegalStateException(
                "Gemini request timed out after ${elapsedSec}s ($activeModelName, ${photoJpegBytes.size} photo(s), ${totalKb} KB). " +
                    "Check signal strength or try with fewer photos.",
                e
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = formatApiError(e, "Failed to extract scope from photos and notes.")
            Log.e(
                TAG,
                "Scope extraction API failure on $activeModelName after ${System.currentTimeMillis() - startMs}ms " +
                    "(photos=${photoJpegBytes.size}, ${totalKb}KB): $detail",
                e
            )
            throw IllegalStateException(detail, e)
        }
    }

    private fun formatApiError(error: Throwable, fallback: String): String {
        val messages = mutableListOf<String>()
        var cursor: Throwable? = error
        var depth = 0
        while (cursor != null && depth < 4) {
            val msg = cursor.localizedMessage?.trim().orEmpty()
            if (msg.isNotBlank() && msg !in messages) {
                messages.add(msg)
            }
            cursor = cursor.cause
            depth++
        }
        val primary = messages.firstOrNull()
        val secondary = messages.getOrNull(1)
        return when {
            primary.isNullOrBlank() -> "${error::class.java.simpleName}: $fallback"
            secondary != null && !primary.contains(secondary, ignoreCase = true) && primary.length < 100 ->
                "$primary ($secondary)"
            else -> primary
        }
    }

    private suspend fun collectStreamText(
        model: GenerativeModel,
        request: Content,
        timeoutMs: Long,
        extendTimeoutOnceStreaming: Boolean = false,
        maxTotalTimeoutMs: Long = timeoutMs,
        onChunk: (chunks: Int, chars: Int) -> Unit
    ): String {
        val sb = StringBuilder()
        var chunkCount = 0
        if (!extendTimeoutOnceStreaming) {
            withTimeout(timeoutMs) {
                model.generateContentStream(request).collect { chunk ->
                    val text = chunk.text.orEmpty()
                    if (text.isNotEmpty()) {
                        chunkCount += 1
                        sb.append(text)
                        onChunk(chunkCount, sb.length)
                    }
                }
            }
            return sb.toString()
        }

        // Enforce fast first-chunk timeout, then allow streaming to complete up to maxTotalTimeoutMs.
        val startedAt = System.currentTimeMillis()
        var timedOutWaitingForFirstChunk = false
        withTimeout(maxTotalTimeoutMs) {
            coroutineScope {
                var firstChunkSeen = false
                lateinit var collectorJob: Job
                val watchdog = launch {
                    delay(timeoutMs)
                    if (!firstChunkSeen) {
                        timedOutWaitingForFirstChunk = true
                        collectorJob.cancel()
                    }
                }
                collectorJob = launch {
                    try {
                        model.generateContentStream(request).collect { chunk ->
                            val text = chunk.text.orEmpty()
                            if (text.isNotEmpty()) {
                                firstChunkSeen = true
                                watchdog.cancel()
                                chunkCount += 1
                                sb.append(text)
                                onChunk(chunkCount, sb.length)
                            }
                        }
                    } finally {
                        watchdog.cancel()
                    }
                }
                collectorJob.join()
                watchdog.cancel()
            }
        }
        if (timedOutWaitingForFirstChunk) {
            // Trigger standard TimeoutCancellationException for fallback/error handling
            withTimeout(1L) {
                delay(50L)
            }
        }
        Log.v(TAG, "Stream collected $chunkCount chunks in ${System.currentTimeMillis() - startedAt}ms")
        return sb.toString()
    }

    private data class PriceLookupPage(
        val results: List<PriceLookupResult>,
        val queries: List<String>,
        val sources: List<GroundingSource>
    )

    /**
     * Prices [requests] with one call for every [PRICES_PER_CALL] items, so a quote's prices don't each cost a call.
     * The calls run side by side, so a long quote doesn't wait longer than a short one, and callbacks can overlap.
     * A failed call isn't tried again on its own, because that would use more AI without being asked.
     */
    suspend fun lookUpPricesTogether(
        requests: List<PriceLookupRequest>,
        localZipCode: String = "",
        localRegionHint: String = "",
        withChoices: Boolean = false,
        oneSearchEach: Boolean = false,
        lowesOnly: Boolean = false,
        onPage: suspend (results: List<PriceLookupResult>, queries: List<String>, sources: List<GroundingSource>) -> Unit,
        onSkipped: (BatchRefreshSkippedItem) -> Unit
    ): Unit = withContext(Dispatchers.IO) {
        val near = localZipCode.trim().let { if (it.isNotBlank()) "ZIP code $it" else localRegionHint.trim() }
        requests.chunked(PRICES_PER_CALL).forEach { batch -> launch {
            fun skip(req: PriceLookupRequest, reason: String) =
                onSkipped(BatchRefreshSkippedItem(lowesItemNumber = req.lowesItemNumber, itemName = req.itemName, reason = reason))
            try {
                val page = askForPrices(pricesTogetherPrompt(batch, near, withChoices, oneSearchEach, lowesOnly), batch, PRICE_CALL_TIMEOUT_MS, withChoices)
                onPage(page.results, page.queries, page.sources)
                val priced = page.results.filter { it.unitCost > 0.0 }.map { it.lowesItemNumber }.toSet()
                batch.filter { PriceBookIdNormalizer.normalize(it.lowesItemNumber) !in priced }.forEach { skip(it, NO_PRICE_FOUND) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                batch.forEach { skip(it, "The lookup took too long") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Price lookup failed for ${batch.size} items: ${e.message}")
                val reason = formatApiError(e, e.message.orEmpty().ifBlank { "Lookup failed" })
                batch.forEach { skip(it, reason) }
            }
        } }
    }

    /**
     * Looks for one item's Lowe's Item #, opening the product pages the search turns up. Never throws for a failed
     * search: what went wrong comes back in the result, so the screen can say it.
     */
    suspend fun findAtLowes(itemName: String, unit: String, localZipCode: String, localRegionHint: String): LowesFind = withContext(Dispatchers.IO) {
        val near = localZipCode.trim().let { if (it.isNotBlank()) "ZIP code $it" else localRegionHint.trim() }
        val prompt = LowesFind.prompt(itemName, unit, near)
        try {
            try {
                askLowesFind(prompt, openPages = true)
            } catch (e: Exception) {
                // Google refuses opening pages for some keys and models. A refused call isn't billed, so search without it
                if ("HTTP 400" !in e.message.orEmpty()) throw e
                Log.w(TAG, "Opening pages was refused: ${e.message}")
                val plain = askLowesFind(prompt, openPages = false)
                plain.copy(rejected = plain.rejected + "opening pages: ${e.message.orEmpty().take(120)}")
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            LowesFind(error = "it took longer than ${PRICE_CALL_TIMEOUT_MS / 1000} seconds")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Find at Lowe's failed: ${e.message}")
            LowesFind(error = formatApiError(e, "no answer").take(240))
        }
    }

    private suspend fun askLowesFind(prompt: String, openPages: Boolean): LowesFind {
        val key = requestApiKeyIfReachable()
        if (key != null) {
            val res = GeminiByokRestClient.generateContent(
                apiKey = key,
                modelName = PRIMARY_MODEL_NAME,
                parts = listOf(GeminiRestPart(text = prompt)),
                responseSchema = GeminiByokRestClient.lowesFindSchemaJson(),
                maxOutputTokens = LOWES_FIND_MAX_TOKENS,
                useGoogleSearch = true,
                thinkingLevel = "LOW",
                timeoutMs = PRICE_CALL_TIMEOUT_MS,
                openPages = openPages
            )
            return LowesFind.parse(res.text, res.searchQueries, res.sources, res.pages, GoogleLinks.follow(LowesFind.googleLinks(res.text, res.pages)))
        }
        val response = withTimeout(PRICE_CALL_TIMEOUT_MS) { lowesFindModel(openPages).generateContent(prompt) }
        val candidate = response.candidates.firstOrNull()
        val sources = candidate?.groundingMetadata?.groundingChunks.orEmpty().mapNotNull { chunk ->
            val uri = chunk.web?.uri?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            GroundingSource(title = chunk.web?.title?.takeIf { it.isNotBlank() } ?: uri, uri = uri)
        }
        val pages = candidate?.urlContextMetadata?.urlMetadata.orEmpty().map {
            PageRead(it.retrievedUrl.orEmpty(), opened = it.urlRetrievalStatus == UrlRetrievalStatus.SUCCESS, status = it.urlRetrievalStatus.name.lowercase())
        }
        val answer = response.text.orEmpty()
        return LowesFind.parse(answer, candidate?.groundingMetadata?.webSearchQueries.orEmpty(), sources, pages, GoogleLinks.follow(LowesFind.googleLinks(answer, pages)))
    }

    /** Sends one search-backed price call and reads every price in the answer. */
    private suspend fun askForPrices(
        promptText: String,
        reqs: List<PriceLookupRequest>,
        timeoutMs: Long,
        withChoices: Boolean = false
    ): PriceLookupPage {
        val what = reqs.singleOrNull()?.itemName ?: "${reqs.size} items"
        val customApiKey = requestApiKeyIfReachable()
        val jsonString: String
        val queries: List<String>
        val sources: List<GroundingSource>

        if (customApiKey != null) {
            val restResponse = GeminiByokRestClient.generateContent(
                apiKey = customApiKey,
                modelName = PRIMARY_MODEL_NAME,
                parts = listOf(GeminiRestPart(text = promptText)),
                responseSchema = GeminiByokRestClient.batchPriceResponseSchemaJson(),
                maxOutputTokens = PRICE_CALL_MAX_TOKENS,
                useGoogleSearch = true,
                thinkingLevel = "LOW",
                timeoutMs = timeoutMs
            )
            jsonString = restResponse.text.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Empty price lookup response for $what.")
            queries = restResponse.searchQueries
            sources = restResponse.sources
        } else {
            val response = withTimeout(timeoutMs) {
                groundedPriceModel.generateContent(promptText)
            }
            jsonString = response.text
                ?: throw IllegalStateException("Empty price lookup response for $what.")
            val groundingMetadata = response.candidates.firstOrNull()?.groundingMetadata
            queries = groundingMetadata?.webSearchQueries.orEmpty()
            sources = groundingMetadata?.groundingChunks
                .orEmpty()
                .mapNotNull { chunk ->
                    val web = chunk.web ?: return@mapNotNull null
                    val uri = web.uri?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                    GroundingSource(title = title, uri = uri)
                }
                .distinctBy { it.uri }
        }

        return PriceLookupPage(results = parsePriceResults(jsonString, reqs, queries, sources, withChoices), queries = queries, sources = sources)
    }

    private fun parseAddOnSuggestions(root: JSONObject): List<AddOnSuggestion> {
        val arr = root.optJSONArray("add_on_suggestions") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("item_name", "").trim()
                if (name.isBlank()) continue
                add(
                    AddOnSuggestion(
                        itemName = name,
                        category = obj.optString("category", "General").ifBlank { "General" },
                        qty = obj.optDouble("qty", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it },
                        unit = obj.optString("unit", "each").ifBlank { "each" },
                        laborHours = obj.optDouble("labor_hours", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                        estimatedUnitCost = obj.optDouble("estimated_unit_cost", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                        reason = obj.optString("reason", "").trim(),
                        laborMath = obj.optString("labor_hours_math", "")
                    )
                )
            }
        }.distinctBy { it.itemName.lowercase() }.take(5)
    }

    private fun parseClarifyingQuestions(root: JSONObject): List<String> {
        val arr = root.optJSONArray("clarifying_questions") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val q = arr.optString(i, "").trim()
                if (q.isNotBlank()) add(q)
            }
        }.distinct().take(5)
    }

    suspend fun scanReceiptOrQuote(
        receiptJpegBytes: ByteArray,
        mimeType: String = "image/jpeg"
    ): ReceiptScanOutcome =
        withContext(Dispatchers.IO) {
            val promptText = """
                Extract all construction material line items from this hardware store receipt, pro desk quote, or material list (photo or PDF, possibly several pages).
                For each item, extract:
                - lowes_item_number (if this is a Lowe's receipt or quote, extract the exact printed Lowe's Item # preserving leading zeros; otherwise empty string)
                - item_name (clean readable material description)
                - category (Demo, Framing, Decking, Drywall, Bath & Shower, Tile, Plumbing, Electrical, Flooring, Painting, Cabinets, Roofing, Trim, Fasteners, Fencing, Concrete, Hardware, Doors & Windows, Siding, Insulation, Landscaping, or General)
                - qty (numeric quantity)
                - unit (board, sheet, box, bag, bucket, ln ft, sq ft, each)
                - unit_cost (exact price per SINGLE unit in USD, not the extended line total)
                - labor_hours_per_unit (typical residential contractor install labor hours for ONE unit, e.g. 0.25 for a sheet of drywall hung, 6 for a bathtub set; use 0 for fasteners, adhesives, caulk and other supplies used within another item's install)
                Do not list sales tax, discounts, subtotals, change due, or payment lines as items.
                Also read total_paid: the final total for the whole purchase, after every discount and including tax. Not the amount of cash handed over, not the subtotal, and not "you saved". Use 0 if it isn't shown.
            """.trimIndent() + if (mimeType == "application/pdf") "" else "\n" + """
                The office reads this too, and they don't know building materials. For them, also give:
                - plain_words for each item: what it is and what it's normally used for, in everyday words, 10 words or fewer, with no abbreviations or brand names (e.g. "treated boards for building outdoor decks"). If you can't tell what an item is, write "not sure what this is" instead of guessing.
                - summary: one plain sentence on what was bought overall, 20 words or fewer. Don't mention prices, and don't guess which job it was for.
            """.trimIndent()

            val customApiKey = requestApiKeyIfReachable()
            try {
                val jsonString = if (customApiKey != null) {
                    GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = PRIMARY_MODEL_NAME,
                        parts = listOf(
                            GeminiRestPart(inlineDataBytes = receiptJpegBytes, mimeType = mimeType),
                            GeminiRestPart(text = promptText)
                        ),
                        responseSchema = GeminiByokRestClient.receiptResponseSchemaJson(),
                        maxOutputTokens = 8192,
                        useGoogleSearch = false,
                        thinkingLevel = "LOW",
                        timeoutMs = AI_TIMEOUT_MS
                    ).text
                } else {
                    collectStreamText(
                        model = receiptModel,
                        request = content {
                            inlineData(receiptJpegBytes, mimeType)
                            text(promptText)
                        },
                        timeoutMs = AI_TIMEOUT_MS
                    ) { _, _ -> }
                }

                if (jsonString.isBlank()) {
                    throw IllegalStateException("Gemini returned an empty receipt scan response.")
                }
                val root = JSONObject(jsonString)
                val vendor = root.optString("vendor_name", "Supplier Receipt").ifBlank { "Supplier Receipt" }
                val date = root.optString("receipt_date", "").trim()
                val array = root.optJSONArray("items")
                    ?: throw IllegalStateException("No items found in receipt scan response.")

                val usedIds = mutableSetOf<String>()
                val scannedItems = buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val name = obj.optString("item_name", "").trim()
                        val unitCost = obj.optDouble("unit_cost", 0.0)
                        if (name.isBlank() || unitCost.isNaN() || unitCost <= 0.0) continue
                        val category = obj.optString("category", "General").ifBlank { "General" }
                        val rawLowes = obj.optString("lowes_item_number", "").trim()
                            .ifBlank { obj.optString("sku_code", "").trim() }
                        val resolvedId = PriceBookIdNormalizer.resolveOrGenerate(
                            raw = rawLowes,
                            seed = "$category|$name",
                            existingIds = usedIds
                        )
                        usedIds.add(resolvedId)
                        val qty = obj.optDouble("qty", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it }
                        val unit = obj.optString("unit", "each").ifBlank { "each" }
                        val laborPerUnit = obj.optDouble("labor_hours_per_unit", 0.0)
                            .let { if (it.isNaN() || it < 0.0) 0.0 else it.coerceAtMost(80.0) }

                        add(
                            ScannedReceiptItem(
                                lowesItemNumber = resolvedId,
                                itemName = name,
                                category = category,
                                qty = qty,
                                unit = unit,
                                unitCost = unitCost,
                                laborHoursPerUnit = laborPerUnit,
                                plainWords = obj.optString("plain_words", "").trim().take(120)
                            )
                        )
                    }
                }

                ReceiptScanOutcome(
                    vendorName = vendor,
                    receiptDate = date,
                    items = scannedItems,
                    paidTotal = root.optDouble("total_paid", 0.0).let { if (it.isFinite() && it > 0.0) it else 0.0 },
                    summary = root.optString("summary", "").trim().take(300)
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Receipt scan timed out", e)
                throw IllegalStateException("Scan timed out. Please retry.", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Receipt scan failed", e)
                throw IllegalStateException(e.localizedMessage ?: "Failed to scan receipt or quote.", e)
            }
        }

    suspend fun arrangeDetailedProposalScope(
        estimate: EstimateEntity,
        lineItems: List<EstimateLineItemEntity>,
        totalLaborHours: Double,
        emergencyMultiplier: Double,
        contractorCompany: String,
        extraNotes: String = "",
        onProgress: (String) -> Unit = {}
    ): ProposalScopeDraft = withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("You are a seasoned licensed general contractor preparing a polished, client-ready Scope of Work for a written construction proposal.")
            appendLine("Reword the contractor's own field notes below into a clear, logically sequenced, professional Scope of Work that fills in standard construction details (prep, protection, installation standards, finishing, and cleanup) without inventing prices or unauthorized extra trades.")
            appendLine("Rules:")
            appendLine("- NEVER mention dollar prices, markups, taxes, or labor hours from the notes (pricing is displayed separately in the financial summary).")
            appendLine("- Describe the WORK to be done, in plain language a homeowner understands. Do NOT turn it into a materials list: no line items, item numbers, SKUs, unit counts, or quantities of materials (the itemized pricing lives elsewhere).")
            appendLine("- Base the scope on the contractor's notes. Do not add work the notes don't describe, beyond normal prep, protection and cleanup.")
            appendLine("- Group the work into 3 to 5 logical sequential phases (e.g., Phase 1: Site Preparation & Protection, Phase 2: Demolition / Rough Work, Phase 3: Primary Installation, Phase 4: Finishing & Final Walkthrough).")
            appendLine("- Room sizes or areas from the notes (e.g., 5x8 bathroom) are fine to mention.")
            appendLine("- Fill in standard process details only (work area protection, daily tidiness, final broom-clean handoff, realistic schedule window based on total labor hours). Do NOT add materials or components this way.")
            appendLine(com.example.domain.EstimatingRules.proposalPromptBlock())
            appendLine("- Include any flagged field verification items inside assumptions_and_exclusions along with standard hidden-condition/permit clarifications.")
            appendLine("- working_days for each phase: days on site for a ${com.example.domain.ProposalTimeline.CREW_SIZE}-person crew working ${com.example.domain.ProposalTimeline.HOURS_PER_DAY}-hour days. Base them on the Total Estimated Labor Hours, and add real waits (concrete cure, footing and framing inspections). Use whole or half days. Do not pad.")
            appendLine("- estimated_schedule_note: one short sentence on what can move the dates (weather, inspections, material delivery). Do not repeat the day counts; the app lists them.")
            if (emergencyMultiplier > 1.0) {
                appendLine("- Note clearly in the overview or schedule that this proposal reflects priority/emergency (${emergencyMultiplier}x labor) scheduling.")
            }
            appendLine()
            appendLine("Contractor: ${contractorCompany.ifBlank { "Contractor" }}")
            appendLine("Project Title: ${estimate.projectTitle.ifBlank { "(Not specified — generate a clean professional title)" }}")
            appendLine("Client Name: ${estimate.clientName.ifBlank { "Homeowner / Client" }}")
            appendLine("Job Address: ${estimate.jobAddress.ifBlank { "Property on file" }}")
            appendLine("Contractor's Field Notes: ${estimate.scopeNotes.ifBlank { "(none in the scope box)" }}")
            if (extraNotes.isNotBlank()) {
                appendLine()
                appendLine("More notes from the job (site notes, voice memos, walkthrough, answers):")
                appendLine(extraNotes.trim())
            }
            if (totalLaborHours > 0.0) appendLine("Total Estimated Labor Hours (for the schedule window only): $totalLaborHours hrs")
            if (lineItems.isNotEmpty()) {
                appendLine()
                appendLine("Priced Line Items (the ONLY materials and components you may describe; do not list quantities):")
                lineItems.map { it.itemName.trim() }.filter { it.isNotBlank() }.distinct().take(80)
                    .forEach { appendLine("- $it") }
            }
            val verify = lineItems.filter(com.example.domain.ClientNotes::shows).map { com.example.domain.ClientNotes.forClient(it.verificationNote, "Confirm conditions on site") }.distinct()
            if (verify.isNotEmpty()) {
                appendLine()
                appendLine("Things to verify on site (put in assumptions_and_exclusions, without quantities):")
                verify.take(10).forEach { appendLine("- $it") }
            }
        }

        val customApiKey = requestApiKeyIfReachable()
        val requestContent = content { text(promptText) }
        val startMs = System.currentTimeMillis()
        try {
            val jsonString = if (customApiKey != null) {
                val restParts = listOf(GeminiRestPart(text = promptText))
                try {
                    onProgress("Arranging professional scope with Custom Gemini Key…")
                    GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = PRIMARY_MODEL_NAME,
                        parts = restParts,
                        responseSchema = GeminiByokRestClient.proposalScopeResponseSchemaJson(),
                        maxOutputTokens = 4096,
                        useGoogleSearch = false,
                        thinkingLevel = "LOW",
                        timeoutMs = PRIMARY_STREAM_TIMEOUT_MS
                    ).text
                } catch (primaryTimeout: TimeoutCancellationException) {
                    onProgress("Retrying with fast Gemini Flash-Lite…")
                    GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = FAST_FALLBACK_MODEL_NAME,
                        parts = restParts,
                        responseSchema = GeminiByokRestClient.proposalScopeResponseSchemaJson(),
                        maxOutputTokens = 4096,
                        useGoogleSearch = false,
                        thinkingLevel = null,
                        timeoutMs = FALLBACK_STREAM_TIMEOUT_MS
                    ).text
                }
            } else {
                try {
                    onProgress("Arranging professional scope with Gemini…")
                    collectStreamText(
                        model = proposalScopeModel,
                        request = requestContent,
                        timeoutMs = PRIMARY_STREAM_TIMEOUT_MS
                    ) { _, chars ->
                        onProgress("Drafting proposal scope… ($chars chars)")
                    }
                } catch (primaryTimeout: TimeoutCancellationException) {
                    Log.w(TAG, "Primary model timed out drafting proposal scope; retrying with $FAST_FALLBACK_MODEL_NAME")
                    onProgress("Retrying with fast Gemini Flash-Lite…")
                    collectStreamText(
                        model = proposalScopeFallbackModel,
                        request = requestContent,
                        timeoutMs = FALLBACK_STREAM_TIMEOUT_MS
                    ) { _, chars ->
                        onProgress("Drafting proposal scope… ($chars chars)")
                    }
                }
            }

            Log.d(TAG, "Proposal scope drafted in ${System.currentTimeMillis() - startMs}ms (byok=${customApiKey != null})")
            if (jsonString.isBlank()) {
                throw IllegalStateException("Gemini returned an empty proposal scope response.")
            }

            val root = JSONObject(jsonString)
            val polishedTitle = root.optString("polished_project_title", "").trim()
            val overview = root.optString("project_overview", "").trim()
            val protection = root.optString("site_protection_and_cleanup", "").trim()
            val schedule = root.optString("estimated_schedule_note", "").trim()

            val phasesArray = root.optJSONArray("phases")
            val phases = buildList {
                if (phasesArray != null) {
                    for (i in 0 until phasesArray.length()) {
                        val pObj = phasesArray.optJSONObject(i) ?: continue
                        val pTitle = pObj.optString("phase_title", "").trim()
                        val pSummary = pObj.optString("summary", "").trim()
                        val pDays = pObj.optDouble("working_days", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
                        val tasksArr = pObj.optJSONArray("tasks")
                        val tasks = buildList {
                            if (tasksArr != null) {
                                for (j in 0 until tasksArr.length()) {
                                    val t = tasksArr.optString(j, "").trim()
                                    if (t.isNotBlank()) add(t)
                                }
                            }
                        }
                        if (pTitle.isNotBlank() || tasks.isNotEmpty()) {
                            add(ProposalScopePhase(phaseTitle = pTitle, summary = pSummary, tasks = tasks, workingDays = pDays))
                        }
                    }
                }
            }

            val exclArr = root.optJSONArray("assumptions_and_exclusions")
            val exclusions = buildList {
                if (exclArr != null) {
                    for (i in 0 until exclArr.length()) {
                        val ex = exclArr.optString(i, "").trim()
                        if (ex.isNotBlank()) add(ex)
                    }
                }
            }

            ProposalScopeDraft(
                polishedProjectTitle = polishedTitle,
                projectOverview = overview,
                phases = phases,
                siteProtectionAndCleanup = protection,
                estimatedScheduleNote = schedule,
                assumptionsAndExclusions = exclusions,
                minimumWorkingDays = com.example.domain.ProposalTimeline.minimumWorkingDays(totalLaborHours)
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Proposal scope drafting timed out", e)
            throw IllegalStateException("Scope drafting timed out. Check your connection and retry.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Proposal scope drafting failed", e)
            throw IllegalStateException(e.localizedMessage ?: "Failed to arrange detailed proposal scope.", e)
        }
    }

    suspend fun transcribeVoiceMemo(
        audioBytes: ByteArray,
        projectTitle: String,
        onProgress: (String) -> Unit = {}
    ): VoiceMemoTranscriptionResult = withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("Transcribe this short onsite construction contractor voice memo accurately.")
            if (projectTitle.isNotBlank()) {
                appendLine("Project Context: $projectTitle")
            }
            appendLine("Rules:")
            appendLine("- Preserve exact measurements, lumber sizes (e.g., 2x8, 6x6, 5/8\" Type X), quantities, material names, and client requests.")
            appendLine("- Clean up filler words slightly for readability without omitting any technical detail or scope item.")
            appendLine("- Also generate a concise 3–6 word suggested_title summarizing the verbal note.")
        }.trimIndent()

        val customApiKey = requestApiKeyIfReachable()
        val requestContent = content {
            inlineData(audioBytes, "audio/mp4")
            text(promptText)
        }

        try {
            onProgress(
                if (customApiKey != null) "Transcribing voice memo with Custom Gemini Key…"
                else "Transcribing voice memo with Gemini…"
            )
            val jsonString = if (customApiKey != null) {
                val restParts = listOf(
                    GeminiRestPart(inlineDataBytes = audioBytes, mimeType = "audio/mp4"),
                    GeminiRestPart(text = promptText)
                )
                try {
                    GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = PRIMARY_MODEL_NAME,
                        parts = restParts,
                        responseSchema = GeminiByokRestClient.voiceMemoTranscriptionSchemaJson(),
                        maxOutputTokens = 2048,
                        useGoogleSearch = false,
                        thinkingLevel = "LOW",
                        timeoutMs = PRIMARY_STREAM_TIMEOUT_MS
                    ).text
                } catch (primaryTimeout: TimeoutCancellationException) {
                    onProgress("Retrying transcription with fast Gemini Flash-Lite…")
                    GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = FAST_FALLBACK_MODEL_NAME,
                        parts = restParts,
                        responseSchema = GeminiByokRestClient.voiceMemoTranscriptionSchemaJson(),
                        maxOutputTokens = 2048,
                        useGoogleSearch = false,
                        thinkingLevel = null,
                        timeoutMs = FALLBACK_STREAM_TIMEOUT_MS
                    ).text
                }
            } else {
                try {
                    collectStreamText(
                        model = voiceMemoModel,
                        request = requestContent,
                        timeoutMs = PRIMARY_STREAM_TIMEOUT_MS
                    ) { _, chars ->
                        onProgress("Transcribing audio… ($chars chars)")
                    }
                } catch (primaryTimeout: TimeoutCancellationException) {
                    Log.w(TAG, "Primary voice memo transcription timed out; retrying with $FAST_FALLBACK_MODEL_NAME", primaryTimeout)
                    onProgress("Retrying transcription with fast Gemini Flash-Lite…")
                    collectStreamText(
                        model = voiceMemoFallbackModel,
                        request = requestContent,
                        timeoutMs = FALLBACK_STREAM_TIMEOUT_MS
                    ) { _, chars ->
                        onProgress("Transcribing audio… ($chars chars)")
                    }
                }
            }

            if (jsonString.isBlank()) {
                throw IllegalStateException("Gemini returned an empty transcription.")
            }
            val root = JSONObject(jsonString)
            val suggestedTitle = root.optString("suggested_title", "").trim()
            val transcript = root.optString("transcript", "").trim()
            if (transcript.isBlank()) {
                throw IllegalStateException("No speech was detected in this voice memo.")
            }
            VoiceMemoTranscriptionResult(
                suggestedTitle = suggestedTitle,
                transcript = transcript
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Voice memo transcription timed out", e)
            throw IllegalStateException("Voice memo transcription timed out. Check your connection and retry.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Voice memo transcription failed", e)
            throw IllegalStateException(e.localizedMessage ?: "Failed to transcribe voice memo.", e)
        }
    }

    suspend fun identifyMaterialFromBarcode(
        rawCode: String,
        formatLabel: String,
        lowesItemHint: String,
        nameHint: String
    ): BarcodeLookupResult = withContext(Dispatchers.IO) {
        val promptText = buildString {
            appendLine("Identify this physical building supply or hardware product label scanned by a construction contractor.")
            appendLine("Barcode / QR Format: $formatLabel")
            appendLine("Raw Scanned Value: $rawCode")
            if (lowesItemHint.isNotBlank()) appendLine("Parsed Lowe's Item # / Code Hint: $lowesItemHint")
            if (nameHint.isNotBlank()) appendLine("Parsed Product Name Hint: $nameHint")
            appendLine()
            appendLine("Use Google Search to identify the exact product (preferring Lowe's to obtain the Lowe's Item #, or Home Depot, Menards, Simpson Strong-Tie, lumber/fastener/plumbing/electrical manufacturer) and return:")
            appendLine("- found: true if matched to a real product, false if unrecognized")
            appendLine("- lowes_item_number: Lowe's numeric Item # if found (preserving leading zeros), otherwise the cleaned UPC/barcode identifier")
            appendLine("- item_name: clean material name with size/pack count")
            appendLine("- category: one of ${ConstructionCategories.ALL.joinToString(", ")}")
            appendLine("- unit: board, sheet, box, bag, bucket, roll, bundle, ln ft, sq ft, gal, tube, or each")
            appendLine("- unit_cost: current US retail price in USD per single unit")
            appendLine("- default_labor_hrs: typical install labor hours per single unit (0 for boxes of fasteners/adhesives)")
            appendLine("- standard_spec: brand/model/pack summary")
        }.trimIndent()

        val customApiKey = requestApiKeyIfReachable()
        try {
            val jsonString: String
            val sources: List<GroundingSource>

            if (customApiKey != null) {
                val restRes = GeminiByokRestClient.generateContent(
                    apiKey = customApiKey,
                    modelName = PRIMARY_MODEL_NAME,
                    parts = listOf(GeminiRestPart(text = promptText)),
                    responseSchema = GeminiByokRestClient.barcodeLookupResponseSchemaJson(),
                    maxOutputTokens = 1024,
                    useGoogleSearch = true,
                    thinkingLevel = "LOW",
                    timeoutMs = AI_TIMEOUT_MS
                )
                jsonString = restRes.text.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Gemini returned an empty product lookup response.")
                sources = restRes.sources
            } else {
                val response = withTimeout(AI_TIMEOUT_MS) {
                    groundedBarcodeModel.generateContent(promptText)
                }
                jsonString = response.text
                    ?: throw IllegalStateException("Gemini returned an empty product lookup response.")
                val groundingMetadata = response.candidates.firstOrNull()?.groundingMetadata
                sources = groundingMetadata?.groundingChunks
                    .orEmpty()
                    .mapNotNull { chunk ->
                        val web = chunk.web ?: return@mapNotNull null
                        val uri = web.uri?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                        GroundingSource(title = title, uri = uri)
                    }
                    .distinctBy { it.uri }
            }

            val root = JSONObject(jsonString)
            val found = root.optBoolean("found", true)
            val itemName = root.optString("item_name", "").trim()
            if (!found || itemName.isBlank()) {
                throw IllegalStateException("No matching retail product was found for code \"$rawCode\". You can enter the details manually below.")
            }

            val rawItemId = root.optString("lowes_item_number", "").trim()
                .ifBlank { root.optString("sku_code", "").trim() }
                .ifBlank { lowesItemHint }
            val resolvedItemId = PriceBookIdNormalizer.resolveOrGenerate(raw = rawItemId, seed = itemName)
            val category = root.optString("category", "General").ifBlank { "General" }
            val unit = root.optString("unit", "each").ifBlank { "each" }
            val unitCost = root.optDouble("unit_cost", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
            val laborHrs = root.optDouble("default_labor_hrs", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
            val spec = root.optString("standard_spec", "").trim()

            BarcodeLookupResult(
                lowesItemNumber = resolvedItemId,
                itemName = itemName,
                category = category,
                unit = unit,
                unitCost = unitCost,
                defaultLaborHrs = laborHrs,
                standardSpec = spec,
                sources = sources
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Barcode product lookup timed out", e)
            throw IllegalStateException("Product lookup timed out. Check your connection or enter details manually.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Barcode product lookup failed", e)
            throw IllegalStateException(e.localizedMessage ?: "Could not identify barcode online.", e)
        }
    }

    /**
     * "AI Find" for the Add Item sheet. Searches Lowe's first, and only if Lowe's doesn't
     * carry the item does a second search at Home Depot, Menards, then other suppliers.
     * The Lowe's pass only counts when the search results include a Lowe's page or a real
     * Lowe's Item #, so the AI can't just claim it came from Lowe's.
     */
    suspend fun lookupItemLowesFirst(
        description: String,
        localZipCode: String = "",
        localRegionHint: String = "",
        onProgress: (String) -> Unit = {}
    ): AiItemLookupResult = withContext(Dispatchers.IO) {
        val query = LowesFirstLookup.cleanQuery(description)
        if (query.isBlank()) throw IllegalStateException("Type what you're looking for first.")

        val cleanZip = localZipCode.trim()
        val cleanRegion = localRegionHint.trim()
        val locationLine = when {
            cleanZip.isNotBlank() && cleanRegion.isNotBlank() -> "Use the price at the Lowe's (or other store) closest to ZIP $cleanZip ($cleanRegion)."
            cleanZip.isNotBlank() -> "Use the price at the Lowe's (or other store) closest to US ZIP $cleanZip."
            cleanRegion.isNotBlank() -> "Use the price at the Lowe's (or other store) closest to $cleanRegion."
            else -> ""
        }
        val fieldGuide = buildString {
            appendLine("- item_name: the exact product name with size or pack count")
            appendLine("- category: one of ${ConstructionCategories.ALL.joinToString(", ")}")
            appendLine("- unit: board, sheet, box, bag, bucket, roll, bundle, ln ft, sq ft, gal, tube, or each")
            appendLine("- unit_cost: current price in USD for one unit")
            appendLine("- default_labor_hrs: typical install labor hours per single unit (0 for fasteners/consumables)")
            appendLine("- standard_spec: brand/model/pack summary")
            appendLine("- product_url: the product page link, or empty string")
        }

        try {
            // Pass 1: Lowe's only.
            onProgress("Checking Lowe's…")
            val lowesPrompt = buildString {
                appendLine("A construction contractor wants to add this material to a quote: \"$query\"")
                appendLine(locationLine)
                appendLine()
                appendLine("Search ONLY Lowe's (lowes.com), for example with a search like: site:lowes.com $query")
                appendLine("Pick the Lowe's product that best matches what the contractor typed, and price that exact Lowe's product.")
                appendLine("Be quick: use at most 2 searches. If the request is general (like \"baseboard\"), pick the most common item a contractor would buy (for example, primed MDF baseboard 3-1/4 in x 8 ft) instead of comparing many options.")
                appendLine("Do NOT use Home Depot, Menards, Amazon, or any other store in this answer.")
                appendLine("If Lowe's doesn't carry it or you can't find it on lowes.com, set found = false and leave the other fields empty or 0.")
                appendLine()
                appendLine("Return:")
                appendLine("- found: true only if found at Lowe's")
                appendLine("- store: \"Lowe's\"")
                appendLine("- lowes_item_number: the numeric Lowe's Item # shown on the product page (keep leading zeros). This is NOT the model # or UPC.")
                append(fieldGuide)
            }
            val lowes = runRetailItemSearch(lowesPrompt) { onProgress("Lowe's is slow. Trying a quicker search…") }
            val lowesRoot = lowes.first
            val lowesSources = lowes.second
            val lowesName = lowesRoot.optString("item_name", "").trim()
            val lowesCost = lowesRoot.optDouble("unit_cost", 0.0)
            val lowesNumberRaw = lowesRoot.optString("lowes_item_number", "").trim()
            val lowesUrl = LowesFirstLookup.cleanProductUrl(lowesRoot.optString("product_url", ""))
            if (LowesFirstLookup.acceptLowesHit(
                    found = lowesRoot.optBoolean("found", false),
                    itemName = lowesName,
                    unitCost = lowesCost,
                    lowesItemNumber = lowesNumberRaw,
                    productUrl = lowesUrl,
                    sources = lowesSources
                )
            ) {
                return@withContext buildRetailItemResult(
                    root = lowesRoot,
                    store = RetailStore.LOWES,
                    lowesItemNumber = if (LowesFirstLookup.isLowesItemNumber(lowesNumberRaw) && !LowesFind.isPageNumber(lowesNumberRaw, lowesUrl)) {
                        PriceBookIdNormalizer.normalize(lowesNumberRaw)
                    } else "",
                    sources = lowesSources,
                    lowesMissed = false
                )
            }

            // Pass 2: Lowe's didn't have it, so try other stores.
            onProgress("Not at Lowe's. Checking other stores…")
            val otherPrompt = buildString {
                appendLine("A construction contractor wants to add this material to a quote: \"$query\"")
                appendLine(locationLine)
                appendLine()
                appendLine("Lowe's was already checked and doesn't carry it. Find it at Home Depot first, then Menards, then a building supply house, manufacturer, or other US retailer.")
                appendLine("Price the exact product you pick, from the store you name.")
                appendLine("Be quick: use at most 2 searches. If the request is general, pick the most common item a contractor would buy.")
                appendLine("If nothing close exists anywhere, set found = false.")
                appendLine()
                appendLine("Return:")
                appendLine("- found: true if matched to a real product")
                appendLine("- store: the store name you priced it from")
                appendLine("- lowes_item_number: empty string")
                append(fieldGuide)
            }
            val other = runRetailItemSearch(otherPrompt) { onProgress("Still looking. Trying a quicker search…") }
            val otherRoot = other.first
            val otherName = otherRoot.optString("item_name", "").trim()
            if (!otherRoot.optBoolean("found", false) || otherName.isBlank()) {
                throw IllegalStateException("Couldn't find \"$query\" at Lowe's or other stores. Try different words, or add it as a Custom item.")
            }
            val reportedStore = LowesFirstLookup.storeFrom(otherRoot.optString("store", ""))
                .takeIf { it != RetailStore.LOWES }
                ?: LowesFirstLookup.storeFrom(otherRoot.optString("product_url", "")).takeIf { it != RetailStore.LOWES }
                ?: RetailStore.OTHER
            buildRetailItemResult(
                root = otherRoot,
                store = reportedStore,
                lowesItemNumber = "",
                sources = other.second,
                lowesMissed = true,
                otherStoreName = otherRoot.optString("store", "").trim()
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Lowe's-first item lookup timed out", e)
            throw IllegalStateException(ITEM_LOOKUP_TIMEOUT_MESSAGE, e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            if (isSlowAnswer(e)) {
                Log.e(TAG, "Lowe's-first item lookup timed out (socket)", e)
                throw IllegalStateException(ITEM_LOOKUP_TIMEOUT_MESSAGE, e)
            }
            Log.e(TAG, "Lowe's-first item lookup failed", e)
            throw IllegalStateException(formatApiError(e, "Could not look up that item."), e)
        }
    }

    /**
     * One grounded search for the item lookup. Tries the main model with a short time limit, and if
     * it's too slow, tries the fast model once, so a slow search doesn't leave the user waiting
     * a minute and a half for an error.
     */
    private suspend fun runRetailItemSearch(
        promptText: String,
        onSlow: () -> Unit = {}
    ): Pair<JSONObject, List<GroundingSource>> {
        return try {
            runRetailItemSearchOnce(promptText, useFastModel = false, timeoutMs = ITEM_LOOKUP_PRIMARY_TIMEOUT_MS)
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            onSlow()
            runRetailItemSearchOnce(promptText, useFastModel = true, timeoutMs = ITEM_LOOKUP_FALLBACK_TIMEOUT_MS)
        } catch (e: Exception) {
            if (!isSlowAnswer(e)) throw e
            onSlow()
            runRetailItemSearchOnce(promptText, useFastModel = true, timeoutMs = ITEM_LOOKUP_FALLBACK_TIMEOUT_MS)
        }
    }

    private suspend fun runRetailItemSearchOnce(
        promptText: String,
        useFastModel: Boolean,
        timeoutMs: Long
    ): Pair<JSONObject, List<GroundingSource>> {
        val customApiKey = requestApiKeyIfReachable()
        if (customApiKey != null) {
            val restRes = GeminiByokRestClient.generateContent(
                apiKey = customApiKey,
                modelName = if (useFastModel) FAST_FALLBACK_MODEL_NAME else PRIMARY_MODEL_NAME,
                parts = listOf(GeminiRestPart(text = promptText)),
                responseSchema = GeminiByokRestClient.retailItemLookupResponseSchemaJson(),
                maxOutputTokens = 1024,
                useGoogleSearch = true,
                thinkingLevel = if (useFastModel) null else "LOW",
                timeoutMs = timeoutMs
            )
            val text = restRes.text.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Gemini returned an empty item lookup response.")
            return JSONObject(text) to restRes.sources
        }
        val model = if (useFastModel) groundedRetailItemFallbackModel else groundedRetailItemModel
        val response = withTimeout(timeoutMs) {
            model.generateContent(promptText)
        }
        val text = response.text
            ?: throw IllegalStateException("Gemini returned an empty item lookup response.")
        val sources = response.candidates.firstOrNull()?.groundingMetadata?.groundingChunks
            .orEmpty()
            .mapNotNull { chunk ->
                val web = chunk.web ?: return@mapNotNull null
                val uri = web.uri?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                GroundingSource(title = title, uri = uri)
            }
            .distinctBy { it.uri }
        return JSONObject(text) to sources
    }

    /** A read that ran out of time (not a dropped connection or an API error). */
    private fun isSlowAnswer(e: Throwable): Boolean {
        var c: Throwable? = e
        while (c != null) {
            if (c is TimeoutCancellationException) return true
            if (c is java.net.SocketTimeoutException && c.message?.contains("connect", ignoreCase = true) != true) return true
            c = c.cause
        }
        return false
    }

    private fun buildRetailItemResult(
        root: JSONObject,
        store: RetailStore,
        lowesItemNumber: String,
        sources: List<GroundingSource>,
        lowesMissed: Boolean,
        otherStoreName: String = ""
    ): AiItemLookupResult {
        val unitCost = root.optDouble("unit_cost", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
        val labor = root.optDouble("default_labor_hrs", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
        val spec = root.optString("standard_spec", "").trim()
        val specWithStore = if (store == RetailStore.OTHER && otherStoreName.isNotBlank() && !spec.contains(otherStoreName, ignoreCase = true)) {
            listOf(otherStoreName, spec).filter { it.isNotBlank() }.joinToString(" • ")
        } else spec
        return AiItemLookupResult(
            store = store,
            lowesItemNumber = lowesItemNumber,
            itemName = root.optString("item_name", "").trim(),
            category = root.optString("category", "General").ifBlank { "General" },
            unit = root.optString("unit", "each").ifBlank { "each" },
            unitCost = unitCost,
            defaultLaborHrs = labor,
            standardSpec = specWithStore,
            productUrl = LowesFirstLookup.cleanProductUrl(root.optString("product_url", "")),
            sources = LowesFirstLookup.sortSourcesLowesFirst(sources),
            lowesMissed = lowesMissed
        )
    }

    /**
     * Non-destructive AI Scope Modifier:
     * Sends the existing Scope Line Items + relevant Company Price Book catalog + user instruction
     * to `gemini-3.8-flash` (with `gemini-3.5-flash-lite` fallback) and returns ONLY structured
     * additions and quantity/labor updates—never deleting or overwriting untouched items.
     */
    /** One request for the whole quote and no web search. A failed one isn't tried again on its own, because each try costs money. */
    suspend fun estimateLaborHours(estimate: EstimateEntity, lines: List<EstimateLineItemEntity>): com.example.domain.AiHours.Answer = withContext(Dispatchers.IO) {
        val promptText = com.example.domain.AiHours.prompt(lines, estimate)
        try {
            val key = requestApiKeyIfReachable()
            val text = if (key != null) {
                GeminiByokRestClient.generateContent(
                    apiKey = key,
                    modelName = PRIMARY_MODEL_NAME,
                    parts = listOf(GeminiRestPart(text = promptText)),
                    responseSchema = GeminiByokRestClient.laborHoursResponseSchemaJson(),
                    maxOutputTokens = LABOR_HOURS_MAX_TOKENS,
                    useGoogleSearch = false,
                    thinkingLevel = "LOW",
                    timeoutMs = AI_TIMEOUT_MS
                ).text
            } else withTimeout(AI_TIMEOUT_MS) { laborHoursModel.generateContent(promptText) }.text
            com.example.domain.AiHours.answer(lines, text?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("The AI sent back an empty answer. Try again."))
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw IllegalStateException("The AI took too long. Try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: org.json.JSONException) {
            throw IllegalStateException("The AI's answer couldn't be read. Try again.", e)
        } catch (e: Exception) {
            Log.w(TAG, "Labor hours estimate failed: ${e.message}")
            throw IllegalStateException(formatApiError(e, e.message.orEmpty().ifBlank { "The AI couldn't be reached." }), e)
        }
    }

    suspend fun modifyScopeWithAi(
        existingLines: List<EstimateLineItemEntity>,
        priceBook: List<PriceBookItemEntity>,
        instruction: String,
        onProgress: (String) -> Unit = {}
    ): RawScopeModificationResult = withContext(Dispatchers.IO) {
        val cleanInstruction = instruction.trim()
        require(cleanInstruction.isNotBlank()) { "Please enter an instruction to update the scope." }

        val existingBlock = if (existingLines.isEmpty()) {
            "(The quote currently has 0 existing line items.)"
        } else {
            existingLines.joinToString("\n") { line ->
                val skuPart = line.matchedSkuCode?.takeIf { it.isNotBlank() }?.let { ", sku=$it" } ?: ""
                "- [id=${line.id}] category=\"${line.category}\", item_name=\"${line.itemName}\", qty=${line.qty}, unit=\"${line.unit}\", waste_pct=${line.wastePct}, unit_cost=${line.unitMaterialCost}, labor_hours=${line.laborHours}$skuPart"
            }
        }

        val priceBookBlock = if (priceBook.isEmpty()) {
            "(No saved Company Price Book items yet.)"
        } else {
            com.example.domain.PriceBookMatcher.relevantFor(
                jobText = cleanInstruction + " " + existingLines.joinToString(" ") { it.itemName },
                priceBook = priceBook,
                limit = 120
            ).joinToString("\n") { pb ->
                "- lowes_item_number=\"${pb.lowes_item_number}\" | name=\"${pb.itemName}\" | category=\"${pb.category}\" | unit=\"${pb.unit}\" | unit_cost=${pb.unitCost} | default_labor_hrs=${pb.defaultLaborHrs}"
            }
        }

        val ruleJobText = cleanInstruction + " " + existingLines.joinToString(" ") { it.itemName }
        val rulesBlock = com.example.domain.EstimatingRules.promptBlock(ruleJobText)
        val auditBlock = if (com.example.domain.EstimatingRules.isAuditRequest(cleanInstruction)) {
            """
            THIS IS A QUOTE CHECK. The user wants the quote corrected against the Company Estimating Rules:
            - Add every missing item the rules require to `items_to_add` (with qty, unit, labor_hours, estimated_unit_cost, and the quantity math in verification_note).
            - Raise any existing quantity that is short to `items_to_update` with the math in `reason` (e.g. "154 -> 278: 110 ln ft guard x 12 / 5 +5%"). Never lower a quantity unless the math clearly shows it is too high.
            - In assistant_note, give a one-line count: how many items added and how many quantities changed.
            """.trimIndent()
        } else {
            "Apply the Company Estimating Rules to any items you add (include their fasteners and connectors)."
        }

        val promptText = """
            You are a senior construction estimator assisting with a surgical, NON-DESTRUCTIVE update to an active quote.

            STRICT RULES:
            1. NEVER delete, drop, or zero-out existing line items. If the user asks to remove an item, ignore the removal and mention in assistant_note that existing items are preserved and can be deleted manually.
            2. Do NOT repeat untouched existing line items in `items_to_add` or `items_to_update`.
            3. If the user asks to adjust the quantity of an existing line item (e.g., "Double the crown molding quantity", "Add 4 more studs", "Change drywall sheets to 30"), emit an entry in `items_to_update` using its EXACT numeric `line_item_id`, the computed `new_qty` (> 0), an optionally proportionally scaled `new_labor_hours` (or omit if labor should remain unchanged), and a short `reason`.
            4. If the user asks to add materials or tasks that are NOT already in the existing line items (e.g., "Add 3 buckets of joint compound and 2 rolls of drywall tape"), emit ONLY those new items in `items_to_add`.
            5. For every item in `items_to_add`, check the Company Price Book below and set `matched_lowes_item_number` to the EXACT `lowes_item_number` (preserving leading zeros) when a clear match exists; otherwise empty string "".
            6. Keep `waste_pct` at 10 for lumber, decking, drywall, sheathing, and trim; 0 for buckets, rolls, boxes, fasteners, hardware, adhesives, and fixtures.
            7. A request to check, review, fix, or correct the quote counts as an explicit request to add missing items and update short quantities.

            COMPANY ESTIMATING RULES:
            $rulesBlock

            $auditBlock

            EXISTING SCOPE LINE ITEMS:
            $existingBlock

            COMPANY PRICE BOOK (for SKU matching on new additions):
            $priceBookBlock

            USER INSTRUCTION:
            "$cleanInstruction"
        """.trimIndent()

        val customApiKey = requestApiKeyIfReachable()
        val isQuoteCheck = com.example.domain.EstimatingRules.isAuditRequest(cleanInstruction)
        onProgress(
            if (isQuoteCheck) "Gemini is checking ${existingLines.size} lines against the estimating rules…"
            else "Gemini is working out the changes…"
        )
        val jsonString: String = try {
            if (customApiKey != null) {
                try {
                    val restRes = GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = PRIMARY_MODEL_NAME,
                        parts = listOf(GeminiRestPart(text = promptText)),
                        responseSchema = GeminiByokRestClient.scopeModificationResponseSchemaJson(),
                        maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS,
                        useGoogleSearch = false,
                        thinkingLevel = "LOW",
                        timeoutMs = AI_TIMEOUT_MS
                    )
                    restRes.text.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Gemini returned an empty scope update response.")
                } catch (e: CancellationException) {
                    if (e !is TimeoutCancellationException) throw e
                    onProgress("Gemini was slow — trying the backup model…")
                    val fallbackRes = GeminiByokRestClient.generateContent(
                        apiKey = customApiKey,
                        modelName = FAST_FALLBACK_MODEL_NAME,
                        parts = listOf(GeminiRestPart(text = promptText)),
                        responseSchema = GeminiByokRestClient.scopeModificationResponseSchemaJson(),
                        maxOutputTokens = SCOPE_MAX_OUTPUT_TOKENS,
                        useGoogleSearch = false,
                        thinkingLevel = null,
                        timeoutMs = AI_TIMEOUT_MS
                    )
                    fallbackRes.text.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Gemini fallback returned an empty scope update response.")
                }
            } else {
                try {
                    val response = withTimeout(AI_TIMEOUT_MS) {
                        scopeModificationModel.generateContent(promptText)
                    }
                    response.text?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Gemini returned an empty scope update response.")
                } catch (primaryErr: Exception) {
                    if (primaryErr is CancellationException && primaryErr !is TimeoutCancellationException) {
                        throw primaryErr
                    }
                    Log.w(TAG, "Primary scope modification call failed (${primaryErr.message}); retrying with $FAST_FALLBACK_MODEL_NAME")
                    onProgress("Gemini was slow — trying the backup model…")
                    val fallbackResponse = withTimeout(AI_TIMEOUT_MS) {
                        scopeModificationFallbackModel.generateContent(promptText)
                    }
                    fallbackResponse.text?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("Gemini fallback returned an empty scope update response.")
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Scope modification timed out", e)
            throw IllegalStateException("AI scope update timed out. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Scope modification failed", e)
            throw IllegalStateException(formatApiError(e, "Could not process scope update with AI."), e)
        }

        onProgress("Reading Gemini's answer…")
        val root = JSONObject(jsonString)
        val assistantNote = root.optString("assistant_note", "").trim()

        val additionsArray = root.optJSONArray("items_to_add")
        val itemsToAdd = buildList {
            if (additionsArray != null) {
                for (i in 0 until additionsArray.length()) {
                    val obj = additionsArray.optJSONObject(i) ?: continue
                    val name = obj.optString("item_name", "").trim()
                    if (name.isBlank()) continue
                    val category = ConstructionCategories.normalizeCategory(
                        obj.optString("category", "General")
                    )
                    val unit = obj.optString("unit", "each").trim().ifBlank { "each" }
                    val qty = obj.optDouble("qty", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it }
                    val wastePct = obj.optDouble(
                        "waste_pct",
                        ConstructionCategories.defaultWastePct(category, unit, name)
                    ).let { if (it.isNaN()) 0.0 else it.coerceIn(0.0, 100.0) }
                    val laborHours = obj.optDouble("labor_hours", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
                    val confidence = ConfidenceLevel.fromWire(obj.optString("confidence", "medium"))
                    val needsVerify = obj.optBoolean("needs_verification", false)
                    val verifyNote = obj.optString("verification_note", "").trim()
                    val skuHint = PriceBookIdNormalizer.normalize(
                        obj.optString("matched_lowes_item_number", "").trim()
                    ).ifBlank { null }
                    add(
                        ExtractedLineItem(
                            category = category,
                            itemName = name,
                            qty = qty,
                            unit = unit,
                            wastePct = wastePct,
                            laborHours = laborHours,
                            confidence = confidence,
                            needsVerification = needsVerify,
                            verificationNote = verifyNote,
                            matchedLowesItemNumber = skuHint
                        )
                    )
                }
            }
        }

        val updatesArray = root.optJSONArray("items_to_update")
        val itemsToUpdate = buildList {
            if (updatesArray != null) {
                for (i in 0 until updatesArray.length()) {
                    val obj = updatesArray.optJSONObject(i) ?: continue
                    val lineItemId = obj.optLong("line_item_id", -1L)
                    val newQty = obj.optDouble("new_qty", -1.0)
                    if (lineItemId <= 0L || newQty.isNaN() || newQty <= 0.0) continue
                    val newLabor = if (obj.has("new_labor_hours") && !obj.isNull("new_labor_hours")) {
                        obj.optDouble("new_labor_hours", -1.0).takeIf { !it.isNaN() && it >= 0.0 }
                    } else null
                    val reason = obj.optString("reason", "").trim()
                    add(
                        RawScopeModificationUpdate(
                            lineItemId = lineItemId,
                            newQty = newQty,
                            newLaborHours = newLabor,
                            reason = reason
                        )
                    )
                }
            }
        }

        RawScopeModificationResult(
            itemsToAdd = itemsToAdd,
            itemsToUpdate = itemsToUpdate,
            assistantNote = assistantNote
        )
    }
}
