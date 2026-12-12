package com.example.domain

import com.example.data.BarcodeScanDestination
import com.example.data.BarcodeScanDraft
import com.example.data.ConstructionCategories
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import java.net.URI
import java.net.URLDecoder

/**
 * Pure Kotlin parser and local Price Book matcher for physical product barcodes & QR labels.
 * Supports:
 * 1. Structured JSON QR payloads (e.g. supplier/warehouse inventory tags)
 * 2. Key-value QR payloads (e.g. "LOWES:00142891;NAME:5/4x6x12 Deck Board;PRICE:13.75;UNIT:board")
 * 3. Retail product URLs (e.g. Lowe's, Home Depot, Menards QR shelf tags)
 * 4. Standard 1D UPC-A, UPC-E, EAN-13, EAN-8, Code 128, Code 39, and Lowe's Item # barcodes
 */
object BarcodeMaterialParser {

    data class ParsedLabelHints(
        val lowesItemNumberCandidate: String,
        val nameHint: String = "",
        val categoryHint: String = "",
        val unitHint: String = "",
        val unitCostHint: Double? = null,
        val laborHrsHint: Double? = null,
        val qtyHint: Double? = null,
        val sourceHint: String = ""
    )

    fun parseRawCode(rawValue: String, formatLabel: String): ParsedLabelHints {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) {
            return ParsedLabelHints(
                lowesItemNumberCandidate = PriceBookIdNormalizer.generateCustomId("scan-empty"),
                sourceHint = "Scanned ($formatLabel)"
            )
        }

        // 1. Structured JSON QR payload
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            parseJsonPayload(trimmed, formatLabel)?.let { return it }
        }

        // 2. Retail / supplier product URL in QR code
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            parseProductUrl(trimmed, formatLabel)?.let { return it }
        }

        // 3. Semicolon / pipe / newline delimited key-value pairs (e.g. LOWES:00142891;NAME:Deck Board;PRICE:13.75)
        if ((trimmed.contains(":") || trimmed.contains("=")) &&
            (trimmed.contains(";") || trimmed.contains("|") || trimmed.contains("\n"))
        ) {
            parseKeyValuePayload(trimmed, formatLabel)?.let { return it }
        }

        // 4. Plain 1D barcode / UPC / EAN / Lowe's Item # string (preserves leading zeros)
        val cleanId = sanitizeItemNumber(trimmed)
        return ParsedLabelHints(
            lowesItemNumberCandidate = cleanId,
            sourceHint = "Barcode ($formatLabel): $trimmed"
        )
    }

    /**
     * Resolves a scanned raw barcode/QR payload into an editable [BarcodeScanDraft],
     * matching against the local Price Book first (exact `lowes_item_number`, leading-zero-tolerant
     * numeric match, barcode embedded in `sourceNote`, or fuzzy name/spec match).
     */
    fun buildDraftFromScan(
        rawValue: String,
        formatLabel: String,
        priceBook: List<PriceBookItemEntity>,
        destinationHint: BarcodeScanDestination = BarcodeScanDestination.ESTIMATE_PREFERRED
    ): BarcodeScanDraft {
        val trimmed = rawValue.trim()
        val hints = parseRawCode(trimmed, formatLabel)

        val localMatch = findPriceBookMatchForBarcode(
            rawValue = trimmed,
            hints = hints,
            priceBook = priceBook
        )

        if (localMatch != null) {
            return BarcodeScanDraft(
                rawCode = trimmed,
                formatLabel = formatLabel,
                lowesItemNumber = localMatch.lowes_item_number,
                itemName = localMatch.itemName,
                category = localMatch.category,
                unit = localMatch.unit,
                unitCost = hints.unitCostHint?.takeIf { it > 0.0 } ?: localMatch.unitCost,
                defaultLaborHrs = hints.laborHrsHint?.takeIf { it >= 0.0 } ?: localMatch.defaultLaborHrs,
                qty = (hints.qtyHint ?: 1.0).coerceAtLeast(1.0),
                matchedExistingItemId = localMatch.lowes_item_number,
                sourceHint = hints.sourceHint.ifBlank { "Barcode ($formatLabel): $trimmed" },
                destinationHint = destinationHint
            )
        }

        val inferredCategory = normalizeCategory(hints.categoryHint, hints.nameHint)
        val inferredUnit = normalizeUnit(hints.unitHint, hints.nameHint, inferredCategory)

        return BarcodeScanDraft(
            rawCode = trimmed,
            formatLabel = formatLabel,
            lowesItemNumber = hints.lowesItemNumberCandidate,
            itemName = hints.nameHint,
            category = inferredCategory,
            unit = inferredUnit,
            unitCost = (hints.unitCostHint ?: 0.0).coerceAtLeast(0.0),
            defaultLaborHrs = (hints.laborHrsHint ?: 0.0).coerceAtLeast(0.0),
            qty = (hints.qtyHint ?: 1.0).coerceAtLeast(1.0),
            matchedExistingItemId = null,
            sourceHint = hints.sourceHint.ifBlank { "Barcode ($formatLabel): $trimmed" },
            destinationHint = destinationHint
        )
    }

    fun findPriceBookMatchForBarcode(
        rawValue: String,
        hints: ParsedLabelHints,
        priceBook: List<PriceBookItemEntity>
    ): PriceBookItemEntity? {
        if (priceBook.isEmpty()) return null

        val normCandidate = PriceBookIdNormalizer.normalize(hints.lowesItemNumberCandidate)
        val normRaw = PriceBookIdNormalizer.normalize(rawValue)
        val normRawCompact = compactAlnum(rawValue)
        val normCandidateCompact = compactAlnum(hints.lowesItemNumberCandidate)

        // 1. Exact lowes_item_number match (preserves leading zeros)
        priceBook.firstOrNull { pb ->
            val pbId = PriceBookIdNormalizer.normalize(pb.lowes_item_number)
            pbId.isNotEmpty() && (pbId == normCandidate || pbId == normRaw)
        }?.let { return it }

        // 2. Case-insensitive / leading-zero-tolerant numeric match
        priceBook.firstOrNull { pb ->
            val pbId = PriceBookIdNormalizer.normalize(pb.lowes_item_number)
            pbId.equals(normCandidate, ignoreCase = true) ||
                pbId.equals(normRaw, ignoreCase = true) ||
                (pbId.all { it.isDigit() } && normCandidate.isNotEmpty() && normCandidate.all { it.isDigit() } &&
                    pbId.trimStart('0').ifEmpty { "0" } == normCandidate.trimStart('0').ifEmpty { "0" })
        }?.let { return it }

        // 3. Normalized alphanumeric match (ignoring hyphens/spaces)
        if (normCandidateCompact.length >= 4 || normRawCompact.length >= 4) {
            priceBook.firstOrNull { pb ->
                val pbCompact = compactAlnum(pb.lowes_item_number)
                pbCompact.isNotEmpty() && (pbCompact == normCandidateCompact || pbCompact == normRawCompact)
            }?.let { return it }
        }

        // 4. Previously scanned barcode stored inside PriceBookItemEntity.sourceNote
        if (normRawCompact.length >= 6) {
            priceBook.firstOrNull { pb ->
                val noteCompact = compactAlnum(pb.sourceNote)
                noteCompact.contains(normRawCompact)
            }?.let { return it }
        }

        // 5. Name/spec match when QR code supplied a product title
        if (hints.nameHint.isNotBlank()) {
            PriceBookMatcher.findBestMatch(
                itemName = hints.nameHint,
                category = hints.categoryHint,
                skuHint = hints.lowesItemNumberCandidate,
                priceBook = priceBook
            )?.let { return it }
        }

        return null
    }

    /**
     * Produces a concise sourceNote that remembers the scanned barcode so future scans
     * of the same physical product label resolve immediately offline.
     */
    fun buildSourceNote(rawCode: String, formatLabel: String, aiSpec: String = ""): String {
        val compactCode = rawCode.trim().take(48)
        return buildString {
            if (aiSpec.isNotBlank()) {
                append(aiSpec.trim())
                append(" • ")
            }
            append("Scan ($formatLabel): $compactCode")
        }
    }

    private fun parseJsonPayload(rawJson: String, formatLabel: String): ParsedLabelHints? {
        val fields = extractFlatJsonFields(rawJson)
        if (fields.isEmpty()) return null

        val itemId = firstNonBlank(
            fields,
            "lowes_item_number", "lowesitemnumber", "lowes_item_no", "item_number",
            "sku", "sku_code", "skucode", "code", "upc", "ean", "gtin", "id"
        )
        val name = firstNonBlank(fields, "name", "item_name", "itemname", "title", "description", "product")
        val category = firstNonBlank(fields, "category", "trade", "dept", "department")
        val unit = firstNonBlank(fields, "unit", "uom")
        val price = firstPositiveDouble(fields, "price", "unit_cost", "unitcost", "cost")
        val labor = firstNonNegativeDouble(fields, "labor_hrs", "default_labor_hrs", "laborhours", "labor")
        val qty = firstPositiveDouble(fields, "qty", "quantity", "count")

        if (itemId.isBlank() && name.isBlank()) return null

        val resolvedId = PriceBookIdNormalizer.resolveOrGenerate(raw = itemId, seed = name)
        return ParsedLabelHints(
            lowesItemNumberCandidate = resolvedId,
            nameHint = name,
            categoryHint = category,
            unitHint = unit,
            unitCostHint = price,
            laborHrsHint = labor,
            qtyHint = qty,
            sourceHint = "QR Label ($formatLabel)"
        )
    }

    private fun extractFlatJsonFields(rawJson: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val pairRegex = Regex(""""([^"]+)"\s*:\s*(?:"((?:\\.|[^"\\])*)"|(-?\d+(?:\.\d+)?))""")
        pairRegex.findAll(rawJson).forEach { match ->
            val key = match.groupValues[1].trim().lowercase()
            val strVal = match.groupValues[2]
            val numVal = match.groupValues[3]
            val value = if (numVal.isNotEmpty()) {
                numVal
            } else {
                strVal.replace("\\\"", "\"").replace("\\\\", "\\").trim()
            }
            if (key.isNotEmpty() && value.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    private fun parseKeyValuePayload(raw: String, formatLabel: String): ParsedLabelHints? {
        val pairs = raw.split(';', '|', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { segment ->
                val sepIdx = segment.indexOfFirst { it == ':' || it == '=' }
                if (sepIdx <= 0) return@mapNotNull null
                val key = segment.substring(0, sepIdx).trim().lowercase()
                val value = segment.substring(sepIdx + 1).trim()
                if (value.isEmpty()) null else key to value
            }
            .toMap()

        if (pairs.isEmpty()) return null

        val itemId = listOf(
            "lowes_item_number", "lowes", "lowes_item_no", "item_number", "item",
            "sku", "sku_code", "code", "upc", "ean", "model"
        ).firstNotNullOfOrNull { pairs[it] }.orEmpty()
        val name = listOf("name", "item_name", "title", "desc", "description", "product", "material").firstNotNullOfOrNull { pairs[it] }.orEmpty()
        val category = listOf("cat", "category", "trade", "dept").firstNotNullOfOrNull { pairs[it] }.orEmpty()
        val unit = listOf("unit", "uom").firstNotNullOfOrNull { pairs[it] }.orEmpty()
        val price = listOf("price", "cost", "unit_cost").firstNotNullOfOrNull { pairs[it]?.replace("$", "")?.toDoubleOrNull() }
        val labor = listOf("labor", "labor_hrs").firstNotNullOfOrNull { pairs[it]?.toDoubleOrNull() }
        val qty = listOf("qty", "quantity").firstNotNullOfOrNull { pairs[it]?.toDoubleOrNull() }

        if (itemId.isBlank() && name.isBlank()) return null

        val resolvedId = PriceBookIdNormalizer.resolveOrGenerate(raw = itemId, seed = name)
        return ParsedLabelHints(
            lowesItemNumberCandidate = resolvedId,
            nameHint = name,
            categoryHint = category,
            unitHint = unit,
            unitCostHint = price?.takeIf { it > 0.0 },
            laborHrsHint = labor?.takeIf { it >= 0.0 },
            qtyHint = qty?.takeIf { it > 0.0 },
            sourceHint = "QR Label ($formatLabel)"
        )
    }

    private fun parseProductUrl(rawUrl: String, formatLabel: String): ParsedLabelHints? = runCatching {
        val uri = URI(rawUrl)
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val segments = uri.path.orEmpty()
            .split('/')
            .map { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it).trim() }
            .filter { it.isNotEmpty() }

        // Pick trailing numeric/alphanumeric product ID if present (e.g. /p/2x4-Stud/100002875)
        val idSegment = segments.lastOrNull { seg ->
            seg.length in 4..20 && seg.any { it.isDigit() } && !seg.contains(" ")
        }

        // Pick the longest descriptive hyphenated slug as a human-readable material hint
        val slugSegment = segments.firstOrNull { seg ->
            seg != idSegment && seg.contains('-') && seg.count { it.isLetter() } >= 4
        }

        val readableName = slugSegment
            ?.replace('-', ' ')
            ?.replace('_', ' ')
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.let { normalizeSpelledDimensions(it) }
            .orEmpty()

        val itemId = when {
            !idSegment.isNullOrBlank() -> sanitizeItemNumber(idSegment)
            readableName.isNotBlank() -> PriceBookIdNormalizer.generateCustomId(seed = readableName)
            else -> PriceBookIdNormalizer.generateCustomId(seed = rawUrl)
        }

        val vendorHint = host.substringBefore('.').replaceFirstChar { it.uppercase() }
        ParsedLabelHints(
            lowesItemNumberCandidate = itemId,
            nameHint = readableName,
            sourceHint = if (vendorHint.isNotBlank()) "QR URL ($vendorHint)" else "QR URL ($formatLabel)"
        )
    }.getOrNull()

    /**
     * Converts verbose retail URL dimension slugs like "2 in x 4 in x 8 ft" into compact "2x4x8"
     * so local Price Book matching recognizes lumber and sheet dimensions accurately.
     */
    private fun normalizeSpelledDimensions(text: String): String {
        val threeDim = Regex("""\b(\d+)\s*(?:in|ft)?\s*x\s*(\d+)\s*(?:in|ft)?\s*x\s*(\d+)\s*(?:in|ft)?\b""", RegexOption.IGNORE_CASE)
        val twoDim = Regex("""\b(\d+)\s*(?:in|ft)?\s*x\s*(\d+)\s*(?:in|ft)?\b""", RegexOption.IGNORE_CASE)
        return text
            .replace(threeDim, "$1x$2x$3")
            .replace(twoDim, "$1x$2")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun firstNonBlank(fields: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val v = fields[key]?.trim().orEmpty()
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun firstPositiveDouble(fields: Map<String, String>, vararg keys: String): Double? {
        for (key in keys) {
            val raw = fields[key] ?: continue
            val parsed = raw.replace("$", "").replace(",", "").trim().toDoubleOrNull()
            if (parsed != null && !parsed.isNaN() && parsed > 0.0) return parsed
        }
        return null
    }

    private fun firstNonNegativeDouble(fields: Map<String, String>, vararg keys: String): Double? {
        for (key in keys) {
            val raw = fields[key] ?: continue
            val parsed = raw.replace("$", "").replace(",", "").trim().toDoubleOrNull()
            if (parsed != null && !parsed.isNaN() && parsed >= 0.0) return parsed
        }
        return null
    }

    fun sanitizeItemNumber(raw: String): String {
        val normalized = PriceBookIdNormalizer.normalize(raw)
        return normalized.ifBlank { PriceBookIdNormalizer.generateCustomId(seed = raw) }
    }

    private fun compactAlnum(value: String): String =
        value.uppercase().replace(Regex("[^A-Z0-9]"), "")

    fun normalizeCategory(categoryHint: String, itemName: String): String {
        if (categoryHint.isNotBlank()) {
            ConstructionCategories.ALL.firstOrNull {
                it.equals(categoryHint.trim(), ignoreCase = true)
            }?.let { return it }
        }
        // The first rule that fits wins, so the more specific trades come before the broad ones
        // (a "2x4 fence rail" is Fencing, not Framing; "cement board" is Tile, not Concrete).
        val hay = "$categoryHint $itemName".lowercase()
        fun has(pattern: String) = Regex(pattern).containsMatchIn(hay)
        return when {
            has("\\bfenc(e|es|ing)\\b|\\bpickets?\\b|\\bchain[- ]link\\b|\\bgates?\\b(?! valve)") -> "Fencing"
            has("\\btiles?\\b|\\bgrout\\b|\\bthinset\\b|\\b(backer|cement) board\\b") -> "Tile"
            hay.contains("stud") || hay.contains("joist") || hay.contains("plywood") || hay.contains("osb") || hay.contains("lumber") || hay.contains("2x4") || hay.contains("2x6") -> "Framing"
            has("\\b(concrete|cement|mortar|masonry|quikrete|sakrete|rebar)\\b") -> "Concrete"
            hay.contains("deck") || hay.contains("trex") || hay.contains("baluster") || hay.contains("railing") -> "Decking"
            hay.contains("drywall") || hay.contains("gypsum") || hay.contains("sheetrock") || hay.contains("joint compound") || hay.contains("mud") -> "Drywall"
            has("\\b(hinges?|latch(es)?|deadbolts?|locksets?|door ?knobs?|padlocks?)\\b") -> "Hardware"
            hay.contains("screw") || hay.contains("nail") || hay.contains("hanger") || hay.contains("bolt") || hay.contains("anchor") || hay.contains("simpson") || hay.contains("fastener") -> "Fasteners"
            hay.contains("trim") || hay.contains("baseboard") || hay.contains("casing") || hay.contains("moulding") || hay.contains("molding") || hay.contains("caulk") -> "Trim"
            has("\\bfloor(s|ing)?\\b|\\blaminate\\b|\\bvinyl plank\\b|\\bcarpet\\b") -> "Flooring"
            hay.contains("shingle") || hay.contains("roof") || hay.contains("flashing") || hay.contains("underlayment") -> "Roofing"
            has("\\b(siding|soffit|fascia|house ?wrap)\\b") -> "Siding"
            hay.contains("wire") || hay.contains("romex") || hay.contains("breaker") || hay.contains("outlet") || hay.contains("switch") || hay.contains("conduit") -> "Electrical"
            has("\\b(showers?|bathtubs?|tubs?|vanit(y|ies)|toilets?|bath(room)?)\\b") -> "Bath & Shower"
            hay.contains("pvc") || hay.contains("pex") || hay.contains("copper") || hay.contains("valve") || hay.contains("pipe") || hay.contains("faucet") -> "Plumbing"
            has("\\b(paint(s|ing)?|primer|stain|polyurethane)\\b") -> "Painting"
            has("\\b(cabinets?|countertops?)\\b") -> "Cabinets"
            has("\\b(doors?|windows?)\\b") -> "Doors & Windows"
            has("\\b(insulation|batts?)\\b") -> "Insulation"
            has("\\b(mulch|sod|topsoil|gravel|pavers?|edging|landscap(e|ing))\\b") -> "Landscaping"
            else -> "General"
        }
    }

    fun normalizeUnit(unitHint: String, itemName: String, category: String): String {
        if (unitHint.isNotBlank()) {
            ConstructionCategories.UNITS.firstOrNull {
                it.equals(unitHint.trim(), ignoreCase = true)
            }?.let { return it }
        }
        val hay = "$unitHint $itemName".lowercase()
        return when {
            hay.contains("sheet") || hay.contains("4x8") || hay.contains("plywood") || hay.contains("osb") || hay.contains("drywall") -> "sheet"
            hay.contains("board") || hay.contains("stud") || hay.contains("joist") || hay.contains("2x4") || hay.contains("2x6") || hay.contains("2x8") -> "board"
            hay.contains("box") || hay.contains("screw") || hay.contains("nail") -> "box"
            hay.contains("bag") || hay.contains("concrete") || hay.contains("mortar") -> "bag"
            hay.contains("bucket") || hay.contains("pail") -> "bucket"
            hay.contains("roll") || hay.contains("tape") -> "roll"
            hay.contains("gal") || hay.contains("paint") || hay.contains("primer") -> "gal"
            hay.contains("tube") || hay.contains("caulk") || hay.contains("adhesive") -> "tube"
            hay.contains("bundle") || hay.contains("shingle") -> "bundle"
            category == "Trim" -> "ln ft"
            else -> "each"
        }
    }
}
