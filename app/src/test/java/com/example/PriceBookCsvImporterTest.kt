package com.example

import com.example.data.CloudCompanyPriceBookItem
import com.example.data.CloudDocIds
import com.example.data.StarterPriceBook
import com.example.domain.PriceBookCsvImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceBookCsvImporterTest {

    private val starterBook = StarterPriceBook.defaultItems()
        .map { if (it.itemName.startsWith("2x4x8")) it.copy(lowes_item_number = "00006014") else it }

    @Test
    fun sampleCsvTemplateRoundTripsCleanlyWithLeadingZerosAndZeroSkippedRows() {
        val template = PriceBookCsvImporter.buildSampleCsvTemplate()
        val table = PriceBookCsvImporter.parseCsv(template, fileName = "template.csv")
        val mapping = PriceBookCsvImporter.autoDetectMapping(table.headers)
        val preview = PriceBookCsvImporter.mapToPriceBookPreview(table, mapping, starterBook)

        assertEquals(5, preview.validItems.size)
        assertEquals(0, preview.skippedRowCount)
        assertEquals("00006014", preview.validItems[0].lowes_item_number)
        assertEquals("2x4x10 Kiln-Dried SPF Framing Stud", preview.validItems[0].itemName)
        assertEquals("Framing", preview.validItems[0].category)
        assertEquals("board", preview.validItems[0].unit)
        assertEquals(5.25, preview.validItems[0].unitCost, 0.001)
        assertEquals(0.18, preview.validItems[0].defaultLaborHrs, 0.001)
        assertEquals("Local Lumberyard", preview.validItems[0].sourceNote)
    }

    @Test
    fun parsesBomQuotedCommasEscapedQuotesAndCurrencyFormatting() {
        val csv = "\uFEFF" + """
            Lowe's Item #,Material Description,Trade,UOM,Unit Price,Install Hours,Supplier
            00006014,"2x4x8 Kiln-Dried Stud, Prime #2",Framing,board,"$4.15",0.15,"Lowe's Pro"
            00994321,"3/4"" x 4x8 CDX Plywood Sheathing",Framing,sheet,"$1,245.50",0.60,"ABC Lumber"
            ,"",General,each,$0.00,0,""
        """.trimIndent()

        val table = PriceBookCsvImporter.parseCsv(csv, fileName = "supplier_export.csv")
        val mapping = PriceBookCsvImporter.autoDetectMapping(table.headers)
        val preview = PriceBookCsvImporter.mapToPriceBookPreview(table, mapping, starterBook)

        // 00006014 exists in starterBook -> 1 update; 00994321 is new -> 1 new; blank row skipped
        assertEquals(2, preview.validItems.size)
        assertEquals(1, preview.updateCount)
        assertEquals(1, preview.newCount)
        assertEquals(1, preview.skippedRowCount)

        val updatedStud = preview.validItems.first { it.lowes_item_number == "00006014" }
        assertEquals("2x4x8 Kiln-Dried Stud, Prime #2", updatedStud.itemName)
        assertEquals(4.15, updatedStud.unitCost, 0.001)

        val plywood = preview.validItems.first { it.lowes_item_number == "00994321" }
        assertEquals("""3/4" x 4x8 CDX Plywood Sheathing""", plywood.itemName)
        assertEquals(1245.50, plywood.unitCost, 0.001)
        assertEquals("ABC Lumber", plywood.sourceNote)
    }

    @Test
    fun autoDetectsSemicolonDelimitersAndGeneratesCustomFallbackIdsWhenMissing() {
        val semicolonCsv = """
            Product;Price
            12/2 NM-B Romex Copper Wire 250 ft Roll;$114.95
            1/2 in. x 4x8 Standard Gypsum Drywall;$15.25
        """.trimIndent()

        val table = PriceBookCsvImporter.parseCsv(semicolonCsv, fileName = "euro_export.csv")
        assertEquals(';', table.delimiter)
        val mapping = PriceBookCsvImporter.autoDetectMapping(table.headers)
        val preview = PriceBookCsvImporter.mapToPriceBookPreview(table, mapping, emptyList())

        assertEquals(2, preview.validItems.size)
        val wire = preview.validItems[0]
        assertEquals("Electrical", wire.category)
        assertEquals("roll", wire.unit)
        assertEquals(114.95, wire.unitCost, 0.001)
        assertTrue(wire.lowes_item_number.startsWith("CUSTOM-"))
        assertTrue(wire.isCustomItemId)
        assertEquals("CSV Import (euro_export.csv)", wire.sourceNote)

        val drywall = preview.validItems[1]
        assertEquals("Drywall", drywall.category)
        assertEquals("sheet", drywall.unit)
        assertEquals(15.25, drywall.unitCost, 0.001)
        assertTrue(drywall.lowes_item_number.startsWith("CUSTOM-"))
    }

    @Test
    fun supportsManualColumnRemappingForCustomHeaderlessSpreadsheets() {
        val tsv = "00881234\tArchitectural Roof Shingles Bundle\tRoofing\tbundle\t38.50\t0.40"
        val table = PriceBookCsvImporter.parseCsv(tsv, fileName = "roofing.tsv")
        assertEquals('\t', table.delimiter)

        val manualMapping = PriceBookCsvImporter.CsvColumnMapping(
            lowesItemNumberCol = 0,
            nameCol = 1,
            categoryCol = 2,
            unitCol = 3,
            unitCostCol = 4,
            laborHrsCol = 5,
            sourceNoteCol = null
        )
        val preview = PriceBookCsvImporter.mapToPriceBookPreview(table, manualMapping, starterBook)
        assertEquals(1, preview.validItems.size)
        val item = preview.validItems.single()
        assertEquals("00881234", item.lowes_item_number)
        assertEquals("Architectural Roof Shingles Bundle", item.itemName)
        assertEquals("Roofing", item.category)
        assertEquals("bundle", item.unit)
        assertEquals(38.50, item.unitCost, 0.001)
        assertEquals(0.40, item.defaultLaborHrs, 0.001)
    }

    @Test
    fun parsesLowesItemNumberLegacySkuFallbacksAndExportsCanonicalHeader() {
        // 1. Legacy export containing both sku_code and lowes_item_number -> lowes_item_number wins & preserves leading zeros
        val csvCanonical = """
            sku_code,item_name,category,unit,unit_cost,lowes_item_number
            dck-54x6-12pt,"5/4x6x12 PT Deck Board",Decking,board,13.75,#00142891
        """.trimIndent()
        val table1 = PriceBookCsvImporter.parseCsv(csvCanonical, fileName = "pasted.csv")
        val map1 = PriceBookCsvImporter.autoDetectMapping(table1.headers)
        val prev1 = PriceBookCsvImporter.mapToPriceBookPreview(table1, map1, emptyList())
        assertEquals(1, prev1.validItems.size)
        assertEquals("00142891", prev1.validItems.single().lowes_item_number)

        // 2. lowesItemNumber camelCase alias wins over sku
        val csvCamelAlias = """
            sku,name,unit_price,lowesItemNumber
            FRM-2X4-10,2x4x10 Framing Stud,5.45,00006014
        """.trimIndent()
        val table2 = PriceBookCsvImporter.parseCsv(csvCamelAlias, fileName = "pasted.csv")
        val prev2 = PriceBookCsvImporter.mapToPriceBookPreview(
            table2,
            PriceBookCsvImporter.autoDetectMapping(table2.headers),
            emptyList()
        )
        assertEquals("00006014", prev2.validItems.single().lowes_item_number)

        // 3. lowes_item_no alias wins over SKU
        val csvShortAlias = """
            SKU,Description,Price,lowes_item_no
            DRY-58-4X12,5/8 Type X Drywall,24.50,00011730
        """.trimIndent()
        val table3 = PriceBookCsvImporter.parseCsv(csvShortAlias, fileName = "pasted.csv")
        val prev3 = PriceBookCsvImporter.mapToPriceBookPreview(
            table3,
            PriceBookCsvImporter.autoDetectMapping(table3.headers),
            emptyList()
        )
        assertEquals("00011730", prev3.validItems.single().lowes_item_number)

        // 4. Legacy CSV with only sku_code (no lowes column) gracefully uses sku_code as primary ID
        val legacySkuOnlyCsv = "sku_code,item_name,unit_cost\nLEGACY-TRIM-01,Custom Crown Moulding,4.85"
        val table4 = PriceBookCsvImporter.parseCsv(legacySkuOnlyCsv, fileName = "legacy_export.csv")
        val prev4 = PriceBookCsvImporter.mapToPriceBookPreview(
            table4,
            PriceBookCsvImporter.autoDetectMapping(table4.headers),
            emptyList()
        )
        assertEquals("LEGACY-TRIM-01", prev4.validItems.single().lowes_item_number)
        assertEquals(4.85, prev4.validItems.single().unitCost, 0.001)

        // 5. Export CSV outputs canonical `lowes_item_number` header (no sku_code) and round-trips leading zeros
        val exported = PriceBookCsvImporter.exportToCsv(prev1.validItems)
        val headerLine = exported.lines().first()
        assertTrue(headerLine.startsWith("lowes_item_number,"))
        assertFalse(headerLine.contains("sku_code"))
        val roundTripTable = PriceBookCsvImporter.parseCsv(exported, fileName = "export.csv")
        val roundTripPreview = PriceBookCsvImporter.mapToPriceBookPreview(
            roundTripTable,
            PriceBookCsvImporter.autoDetectMapping(roundTripTable.headers),
            emptyList()
        )
        assertEquals("00142891", roundTripPreview.validItems.single().lowes_item_number)
    }

    @Test
    fun cloudDocIdPreservesLeadingZerosAndCloudModelNormalizesLegacyAliases() {
        assertEquals("00142891", CloudDocIds.priceBookDocId(" 00142891 "))
        assertEquals("00006014", CloudDocIds.priceBookDocId("#00006014"))
        assertEquals("CUSTOM-4F2A", CloudDocIds.priceBookDocId("CUSTOM-4F2A"))

        val legacyCamel = CloudCompanyPriceBookItem(
            id = "00006014",
            skuCode = "FRM-2X4-10",
            itemName = "2x4x10 Stud",
            unit_price = 5.25,
            lowesItemNumber = "00006014"
        )
        assertEquals("00006014", legacyCamel.resolvedLowesItemNumber())
        assertEquals("00006014", legacyCamel.toLocalEntity().lowes_item_number)

        val legacyShort = CloudCompanyPriceBookItem(
            id = "00011730",
            skuCode = "DRY-58-4X12",
            itemName = "Drywall",
            unit_price = 24.5,
            lowes_item_no = "00011730"
        )
        assertEquals("00011730", legacyShort.resolvedLowesItemNumber())
        assertEquals("00011730", legacyShort.toLocalEntity().lowes_item_number)

        val legacySkuOnly = CloudCompanyPriceBookItem(
            id = "LEGACY-SKU-1",
            skuCode = "LEGACY-SKU-1",
            itemName = "Custom Timber Beam",
            unit_price = 68.0
        )
        assertEquals("LEGACY-SKU-1", legacySkuOnly.resolvedLowesItemNumber())
        assertEquals("LEGACY-SKU-1", legacySkuOnly.toLocalEntity().lowes_item_number)

        val mergedPayload = CloudCompanyPriceBookItem.mergeMap(
            companyId = "cmp_1",
            updatedByUid = "uid_1",
            entity = legacyCamel.toLocalEntity(),
            includeCreatedAt = false
        )
        assertEquals("00006014", mergedPayload["lowes_item_number"])
        assertFalse(mergedPayload.containsKey("skuCode"))
        assertFalse(mergedPayload.containsKey("lowesItemNumber"))
        assertFalse(mergedPayload.containsKey("lowes_item_no"))
        assertFalse(mergedPayload.containsKey("createdAt"))
    }
}
