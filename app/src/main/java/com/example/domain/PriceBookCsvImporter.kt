package com.example.domain

import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Pure Kotlin RFC-4180 CSV/TSV parser and schema mapper for importing material spreadsheets
 * directly into the local Room [PriceBookItemEntity] table keyed by `lowes_item_number`.
 */
object PriceBookCsvImporter {

    data class CsvTable(
        val fileName: String,
        val delimiter: Char,
        val headers: List<String>,
        val rows: List<List<String>>
    )

    /**
     * Zero-based column indices into [CsvTable.headers] mapped to [PriceBookItemEntity] fields.
     * Null means unmapped (a sensible fallback/inference is applied).
     *
     * - [lowesItemNumberCol] is the primary identifier (`lowes_item_number`), preserving leading zeros.
     * - [legacySkuCol] is an optional secondary fallback column when importing older spreadsheets
     *   that contain both `sku_code` and `lowes_item_number`.
     */
    data class CsvColumnMapping(
        val lowesItemNumberCol: Int? = null,
        val nameCol: Int? = null,
        val categoryCol: Int? = null,
        val unitCol: Int? = null,
        val unitCostCol: Int? = null,
        val laborHrsCol: Int? = null,
        val sourceNoteCol: Int? = null,
        val legacySkuCol: Int? = null
    )

    data class MappedPreviewRow(
        val rowNumber: Int,
        val entity: PriceBookItemEntity,
        val isUpdate: Boolean
    )

    data class CsvPreviewResult(
        val mappedRows: List<MappedPreviewRow>,
        val newCount: Int,
        val updateCount: Int,
        val skippedRowCount: Int,
        val warnings: List<String>
    ) {
        val validItems: List<PriceBookItemEntity>
            get() = mappedRows.map { it.entity }
    }

    /**
     * Parses raw CSV/TSV text (stripping UTF-8 BOM if present, auto-detecting comma/semicolon/tab
     * delimiter, and handling RFC-4180 quoted cells & escaped quotes).
     */
    fun parseCsv(rawText: String, fileName: String = "materials.csv"): CsvTable {
        val cleaned = rawText.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("The selected CSV file is empty.")
        }

        val delimiter = detectDelimiter(cleaned)
        val allRows = parseDelimitedRecords(cleaned, delimiter)
            .filter { row -> row.any { it.isNotBlank() } }

        if (allRows.isEmpty()) {
            throw IllegalArgumentException("No readable rows were found in the CSV file.")
        }

        val firstRow = allRows.first().map { it.trim() }
        val looksLikeHeader = firstRow.any { cell ->
            val low = cell.lowercase().replace(Regex("[^a-z0-9]"), "")
            low in KNOWN_HEADER_TOKENS
        }

        val headers: List<String>
        val dataRows: List<List<String>>
        if (looksLikeHeader) {
            headers = firstRow.mapIndexed { idx, h -> h.ifBlank { "Column ${idx + 1}" } }
            dataRows = allRows.drop(1)
        } else {
            val colCount = allRows.maxOf { it.size }
            headers = (0 until colCount).map { idx -> "Column ${idx + 1}" }
            dataRows = allRows
        }

        if (dataRows.isEmpty()) {
            throw IllegalArgumentException("The CSV file contains headers but no material rows.")
        }

        return CsvTable(
            fileName = fileName.ifBlank { "materials.csv" },
            delimiter = delimiter,
            headers = headers,
            rows = dataRows
        )
    }

    /**
     * Automatically maps spreadsheet columns to the [PriceBookItemEntity] schema using
     * common header synonyms from Excel, Google Sheets, and building supply exports.
     */
    fun autoDetectMapping(headers: List<String>): CsvColumnMapping {
        val used = mutableSetOf<Int>()

        fun pick(vararg patterns: String): Int? {
            // Exact normalized match first
            for (pattern in patterns) {
                val idx = headers.indexOfFirst { idxHeader ->
                    val norm = normalizeHeader(idxHeader)
                    norm == pattern
                }
                if (idx >= 0 && idx !in used) {
                    used.add(idx)
                    return idx
                }
            }
            // Substring match fallback
            for (pattern in patterns) {
                val idx = headers.indexOfFirst { idxHeader ->
                    val norm = normalizeHeader(idxHeader)
                    norm.contains(pattern)
                }
                if (idx >= 0 && idx !in used) {
                    used.add(idx)
                    return idx
                }
            }
            return null
        }

        // Detect Lowe's item number column first (`lowes_item_number`, `lowesItemNumber`, `lowes_item_no`, etc.).
        val explicitLowesCol = pick(
            "lowesitemnumber", "lowesitemno", "lowesitem", "lowesnumber",
            "lowesno", "lowessku", "lowes"
        )
        // Detect legacy SKU / generic item code column (used as primary key if no explicit Lowe's column exists,
        // or as a per-row fallback when a legacy export has both `sku_code` and `lowes_item_number`).
        val genericIdCol = pick(
            "itemnumber", "itemno", "skucode", "sku", "partnumber", "partno",
            "modelnumber", "model", "productcode", "materialcode", "upc", "ean", "barcode", "code"
        )
        val primaryIdCol = explicitLowesCol ?: genericIdCol
        val legacySkuCol = if (explicitLowesCol != null) genericIdCol else null

        val nameCol = pick(
            "itemname", "materialname", "productname", "description", "material",
            "itemdescription", "item", "product", "name", "title"
        )
        val categoryCol = pick(
            "category", "trade", "department", "dept", "group", "section", "type", "class"
        )
        // Detect Unit Cost BEFORE Unit of Measure so `unit_cost` / `unit_price` are never
        // matched by `unitCol`'s `"unit"` substring fallback when no Unit column is present.
        val unitCostCol = pick(
            "unitcost", "unitprice", "materialcost", "costperunit", "priceperunit",
            "cost", "price", "rate", "retailprice", "retail", "amount"
        )
        val unitCol = pick(
            "unit", "uom", "unitofmeasure", "measure", "pricingunit", "sellunit", "per"
        )
        val laborHrsCol = pick(
            "defaultlaborhrs", "laborhrs", "laborhours", "installhrs", "installhours",
            "defaultlabor", "labor", "hours", "hrs"
        )
        val sourceNoteCol = pick(
            "sourcenote", "source", "supplier", "vendor", "store", "brand", "notes", "note"
        )

        // If no header matched nameCol (e.g., headerless CSV), default to column 1 if col 0 looks like ID, else col 0
        val resolvedNameCol = nameCol ?: when {
            primaryIdCol == 0 && headers.size > 1 && 1 !in used -> 1
            0 !in used -> 0
            else -> headers.indices.firstOrNull { it !in used }
        }

        return CsvColumnMapping(
            lowesItemNumberCol = primaryIdCol,
            nameCol = resolvedNameCol,
            categoryCol = categoryCol,
            unitCol = unitCol,
            unitCostCol = unitCostCol,
            laborHrsCol = laborHrsCol,
            sourceNoteCol = sourceNoteCol,
            legacySkuCol = legacySkuCol
        )
    }

    /**
     * Maps every row of [table] into [PriceBookItemEntity] items using [mapping],
     * deduplicating by `lowes_item_number` (last row wins, preserving leading zeros),
     * falling back to legacy SKU or auto-generated `CUSTOM-XXXX` when blank, and
     * computing new vs. update counts against [existingPriceBook].
     */
    fun mapToPriceBookPreview(
        table: CsvTable,
        mapping: CsvColumnMapping,
        existingPriceBook: List<PriceBookItemEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): CsvPreviewResult {
        val warnings = mutableListOf<String>()
        if (mapping.nameCol == null) {
            warnings.add("Select a column for Material Name to map spreadsheet rows.")
            return CsvPreviewResult(
                mappedRows = emptyList(),
                newCount = 0,
                updateCount = 0,
                skippedRowCount = table.rows.size,
                warnings = warnings
            )
        }

        val existingById = existingPriceBook.associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
        val dedupedById = LinkedHashMap<String, MappedPreviewRow>()
        val usedIds = existingById.keys.toMutableSet()
        var skipped = 0
        var unpricedCount = 0
        var autoCustomCount = 0
        var laborEstimatedCount = 0

        val defaultSource = "CSV Import (${table.fileName})"

        table.rows.forEachIndexed { rowIdx, cells ->
            val rawName = cellAt(cells, mapping.nameCol)
            if (rawName.isBlank()) {
                skipped++
                return@forEachIndexed
            }

            val rawCategory = cellAt(cells, mapping.categoryCol)
            val resolvedCategory = BarcodeMaterialParser.normalizeCategory(rawCategory, rawName)

            val rawUnit = cellAt(cells, mapping.unitCol)
            val resolvedUnit = BarcodeMaterialParser.normalizeUnit(rawUnit, rawName, resolvedCategory)

            val rawCost = cellAt(cells, mapping.unitCostCol)
            val parsedCost = parseCurrencyOrDouble(rawCost)
            if (mapping.unitCostCol != null && rawCost.isNotBlank() && parsedCost == null) {
                unpricedCount++
            }

            val rawLabor = cellAt(cells, mapping.laborHrsCol)
            // null = the file says nothing about labor for this row (no labor column, or an empty cell)
            val csvLabor = parseCurrencyOrDouble(rawLabor)?.coerceAtLeast(0.0)

            val rawPrimaryId = PriceBookIdNormalizer.normalize(cellAt(cells, mapping.lowesItemNumberCol))
            val rawLegacySku = PriceBookIdNormalizer.normalize(cellAt(cells, mapping.legacySkuCol))
            val finalItemId = when {
                rawPrimaryId.isNotBlank() -> rawPrimaryId
                rawLegacySku.isNotBlank() -> rawLegacySku
                else -> {
                    autoCustomCount++
                    PriceBookIdNormalizer.generateCustomId(
                        seed = "$resolvedCategory|${rawName.trim()}",
                        existingIds = usedIds
                    )
                }
            }
            usedIds.add(finalItemId)

            val rawSource = cellAt(cells, mapping.sourceNoteCol)
            val finalSource = rawSource.ifBlank { defaultSource }

            val existing = existingById[finalItemId]
            // Labor: the file's number wins; otherwise keep the labor you already set; otherwise fill a general
            // number (marked as an estimate) so a quote using this item doesn't silently show $0 labor.
            val keptLabor = existing?.defaultLaborHrs?.takeIf { it > 0.0 }
            val estimate = if (csvLabor == null && keptLabor == null) {
                LaborDefaults.suggest(resolvedCategory, resolvedUnit, rawName, existingPriceBook).takeIf { it.hours > 0.0 }
            } else null
            if (estimate != null) laborEstimatedCount++
            // A file with no price for an item you already have must not wipe your price out to $0
            val finalCost = (parsedCost ?: existing?.unitCost ?: 0.0).coerceAtLeast(0.0)
            val entity = PriceBookItemEntity(
                lowes_item_number = finalItemId,
                itemName = rawName.trim(),
                category = resolvedCategory,
                unit = resolvedUnit,
                unitCost = finalCost,
                defaultLaborHrs = csvLabor ?: keptLabor ?: estimate?.hours ?: 0.0,
                lastUpdated = if (parsedCost == null && existing != null) existing.lastUpdated else nowMs,
                sourceNote = when {
                    estimate != null -> LaborDefaults.tagNote(finalSource)
                    // the labor already on this item was an estimate and the file didn't replace it: keep it marked
                    csvLabor == null && existing != null && LaborDefaults.isEstimate(existing) -> LaborDefaults.tagNote(finalSource)
                    else -> finalSource
                }
            )

            dedupedById[finalItemId] = MappedPreviewRow(
                rowNumber = rowIdx + 2,
                entity = entity,
                isUpdate = existing != null
            )
        }

        val mappedRows = dedupedById.values.toList()
        val updateCount = mappedRows.count { it.isUpdate }
        val newCount = mappedRows.size - updateCount

        if (skipped > 0) {
            warnings.add("Skipped $skipped row(s) with an empty Material Name.")
        }
        if (autoCustomCount > 0) {
            warnings.add("$autoCustomCount item(s) had no Lowe's Item # and received auto-generated CUSTOM-XXXX IDs.")
        }
        if (unpricedCount > 0) {
            warnings.add("$unpricedCount row(s) had non-numeric unit costs. Items already in your Price Book keep their price; new ones start at $0.00.")
        }
        if (laborEstimatedCount > 0) {
            warnings.add("$laborEstimatedCount item(s) had no labor and got a general labor number, marked \"${LaborDefaults.ESTIMATE_TAG}\". Check them before you rely on them.")
        }
        if (mapping.unitCostCol == null) {
            warnings.add("Unit Cost column is unmapped — items already in your Price Book keep their price; new ones start at $0.00.")
        }

        return CsvPreviewResult(
            mappedRows = mappedRows,
            newCount = newCount,
            updateCount = updateCount,
            skippedRowCount = skipped,
            warnings = warnings
        )
    }

    /**
     * Generates a ready-to-edit CSV template aligned 1:1 with [PriceBookItemEntity]
     * using `lowes_item_number` as the primary key (preserving leading zeros).
     */
    fun buildSampleCsvTemplate(): String = buildString {
        appendLine("lowes_item_number,item_name,category,unit,unit_cost,default_labor_hrs,source_note")
        appendLine("00006014,\"2x4x10 Kiln-Dried SPF Framing Stud\",Framing,board,5.25,0.18,\"Local Lumberyard\"")
        appendLine("00142891,\"1x6x16 Grooved Composite Deck Board\",Decking,board,48.90,0.35,\"Pro Desk Quote\"")
        appendLine("00011730,\"5/8 in. x 4x12 Type X Fire-Rated Drywall\",Drywall,sheet,24.50,0.85,\"Supply House\"")
        appendLine("00045208,\"2x8 Galvanized Double-Shear Joist Hanger\",Fasteners,each,2.65,0.08,\"Hardware Catalog\"")
        appendLine("00216403,\"3-5/8 in. Primed MDF Crown Moulding\",Trim,ln ft,2.40,0.12,\"Millwork Sheet\"")
    }

    /**
     * Exports the current Price Book to RFC-4180 CSV with `lowes_item_number` as the primary key.
     */
    fun exportToCsv(items: List<PriceBookItemEntity>): String = buildString {
        appendLine("lowes_item_number,item_name,category,unit,unit_cost,default_labor_hrs,source_note")
        items.forEach { item ->
            append(csvEscape(item.lowes_item_number.trim()))
            append(',')
            append(csvEscape(item.itemName))
            append(',')
            append(csvEscape(item.category))
            append(',')
            append(csvEscape(item.unit))
            append(',')
            append(exportNumber(item.unitCost))
            append(',')
            append(exportNumber(item.defaultLaborHrs))
            append(',')
            appendLine(csvEscape(item.sourceNote))
        }
    }

    /** At least 2 decimals and up to 6, so small per-foot prices and labor come back the same when re-imported. */
    private fun exportNumber(value: Double): String =
        BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
            .let { if (it.scale() < 2) it.setScale(2) else it }.toPlainString()

    private fun csvEscape(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        return if (needsQuotes) {
            "\"${raw.replace("\"", "\"\"")}\""
        } else {
            raw
        }
    }

    internal fun parseCurrencyOrDouble(raw: String): Double? {
        val cleaned = raw.trim()
            .replace("$", "")
            .replace("€", "")
            .replace("£", "")
            .replace(",", "")
            .replace(Regex("\\s+"), "")
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    private fun cellAt(row: List<String>, colIndex: Int?): String {
        if (colIndex == null || colIndex < 0 || colIndex >= row.size) return ""
        return row[colIndex].trim()
    }

    private fun normalizeHeader(header: String): String =
        header.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        var inQuotes = false
        var commas = 0
        var semicolons = 0
        var tabs = 0
        for (ch in firstLine) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> commas++
                !inQuotes && ch == ';' -> semicolons++
                !inQuotes && ch == '\t' -> tabs++
            }
        }
        return when {
            tabs >= commas && tabs >= semicolons && tabs > 0 -> '\t'
            semicolons > commas && semicolons > 0 -> ';'
            else -> ','
        }
    }

    /**
     * Full RFC-4180 state-machine parser supporting quoted fields, embedded delimiters,
     * escaped double quotes (`""`), and multiline cell text.
     */
    private fun parseDelimitedRecords(text: String, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = text.length

        while (i < len) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> {
                        if (field.isEmpty()) {
                            inQuotes = true
                        } else {
                            field.append(ch)
                        }
                    }
                    delimiter -> {
                        currentRow.add(field.toString().trim())
                        field.clear()
                    }
                    '\r' -> {
                        currentRow.add(field.toString().trim())
                        field.clear()
                        records.add(currentRow.toList())
                        currentRow.clear()
                        if (i + 1 < len && text[i + 1] == '\n') {
                            i++
                        }
                    }
                    '\n' -> {
                        currentRow.add(field.toString().trim())
                        field.clear()
                        records.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString().trim())
            records.add(currentRow.toList())
        }

        return records
    }

    private val KNOWN_HEADER_TOKENS = setOf(
        "sku", "skucode", "itemnumber", "partnumber", "code", "upc", "ean", "barcode",
        "lowesitemnumber", "lowesitemno", "lowesitem", "lowesnumber", "lowesno", "lowessku", "lowes",
        "itemname", "materialname", "productname", "name", "description", "material", "item", "product",
        "category", "trade", "department", "dept", "type",
        "unit", "uom", "unitofmeasure", "measure",
        "unitcost", "unitprice", "cost", "price", "rate", "materialcost",
        "defaultlaborhrs", "laborhrs", "laborhours", "labor", "hours", "hrs",
        "sourcenote", "source", "supplier", "vendor", "notes"
    )
}
