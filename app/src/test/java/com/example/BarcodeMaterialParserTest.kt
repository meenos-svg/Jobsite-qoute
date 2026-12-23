package com.example

import com.example.data.BarcodeScanDestination
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import com.example.domain.BarcodeMaterialParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeMaterialParserTest {

    private val starterBook = StarterPriceBook.defaultItems()
        .map { if (it.itemName.startsWith("2x4x8")) it.copy(lowes_item_number = "00006014") else it }

    @Test
    fun matchesExactAndLeadingZeroTolerantLowesItemNumberFrom1DBarcode() {
        val exactDraft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = "00006014",
            formatLabel = "Code 128",
            priceBook = starterBook,
            destinationHint = BarcodeScanDestination.ESTIMATE_PREFERRED
        )
        assertEquals("00006014", exactDraft.matchedExistingItemId)
        assertEquals("00006014", exactDraft.lowesItemNumber)
        assertEquals("2x4x8 Kiln-Dried SPF Framing Stud", exactDraft.itemName)
        assertEquals(3.85, exactDraft.unitCost, 0.001)

        // Stripped leading zeros from a shelf barcode should still match and preserve the canonical leading-zero ID
        val trimmedDraft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = "6014",
            formatLabel = "Code 128",
            priceBook = starterBook
        )
        assertEquals("00006014", trimmedDraft.matchedExistingItemId)
        assertEquals("00006014", trimmedDraft.lowesItemNumber)
        assertEquals("Framing", trimmedDraft.category)
    }

    @Test
    fun matchesPreviouslyScannedUpcRememberedInSourceNote() {
        val customBook = starterBook + PriceBookItemEntity(
            lowes_item_number = "00065099",
            itemName = "Simpson Strong-Tie LUS28 2x8 Joist Hanger",
            category = "Fasteners",
            unit = "each",
            unitCost = 2.68,
            defaultLaborHrs = 0.08,
            sourceNote = "Simpson Strong-Tie • Scan (UPC-A): 044315101105"
        )

        val draft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = "044315101105",
            formatLabel = "UPC-A",
            priceBook = customBook,
            destinationHint = BarcodeScanDestination.PRICE_BOOK_PREFERRED
        )
        assertEquals("00065099", draft.matchedExistingItemId)
        assertEquals("00065099", draft.lowesItemNumber)
        assertEquals("Simpson Strong-Tie LUS28 2x8 Joist Hanger", draft.itemName)
        assertEquals(2.68, draft.unitCost, 0.001)
        assertEquals(BarcodeScanDestination.PRICE_BOOK_PREFERRED, draft.destinationHint)
    }

    @Test
    fun parsesStructuredJsonQrPayloadForNewMaterial() {
        val qrJson = """
            {"lowes_item_number":"00412098","name":"1/2 in. x 100 ft. Red PEX-A Pipe Roll","category":"Plumbing","unit":"roll","price":42.50,"labor_hrs":0.5,"qty":2}
        """.trimIndent()

        val draft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = qrJson,
            formatLabel = "QR Code",
            priceBook = starterBook
        )
        assertNull(draft.matchedExistingItemId)
        assertEquals("00412098", draft.lowesItemNumber)
        assertEquals("1/2 in. x 100 ft. Red PEX-A Pipe Roll", draft.itemName)
        assertEquals("Plumbing", draft.category)
        assertEquals("roll", draft.unit)
        assertEquals(42.50, draft.unitCost, 0.001)
        assertEquals(0.5, draft.defaultLaborHrs, 0.001)
        assertEquals(2.0, draft.qty, 0.001)

        // Legacy QR payloads using "sku" continue to parse gracefully
        val legacyQrJson = """{"sku":"CUSTOM-PEX9","name":"PEX Crimp Ring Pack","unit":"bag","price":12.25}"""
        val legacyDraft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = legacyQrJson,
            formatLabel = "QR Code",
            priceBook = starterBook
        )
        assertNull(legacyDraft.matchedExistingItemId)
        assertEquals("CUSTOM-PEX9", legacyDraft.lowesItemNumber)
    }

    @Test
    fun parsesKeyValueQrPayloadAndInfersCategoryAndUnit() {
        val qrKv = "LOWES:00774120;NAME:12/2 NM-B Romex Copper Wire 250 ft Roll;PRICE:118.00;QTY:3"

        val draft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = qrKv,
            formatLabel = "QR Code",
            priceBook = starterBook
        )
        assertNull(draft.matchedExistingItemId)
        assertEquals("00774120", draft.lowesItemNumber)
        assertEquals("Electrical", draft.category)
        assertEquals("roll", draft.unit)
        assertEquals(118.00, draft.unitCost, 0.001)
        assertEquals(3.0, draft.qty, 0.001)
    }

    @Test
    fun parsesRetailProductUrlFromQrShelfLabel() {
        val url = "https://www.homedepot.com/p/2-in-x-4-in-x-8-ft-Prime-Kiln-Dried-SPF-Stud/100002875"

        val hints = BarcodeMaterialParser.parseRawCode(url, "QR Code")
        assertEquals("100002875", hints.lowesItemNumberCandidate)
        assertTrue(hints.nameHint.contains("2x4x8", ignoreCase = true))
        assertTrue(hints.sourceHint.contains("Homedepot", ignoreCase = true))

        // Should also fuzzy-match the existing 2x4x8 stud in the starter Price Book
        val draft = BarcodeMaterialParser.buildDraftFromScan(url, "QR Code", starterBook)
        assertNotNull(draft.matchedExistingItemId)
        assertEquals("00006014", draft.matchedExistingItemId)
    }

    @Test
    fun unknownUpcBuildsCleanDraftPreservingLeadingZerosForManualOrAiLookup() {
        val draft = BarcodeMaterialParser.buildDraftFromScan(
            rawValue = "008236987123",
            formatLabel = "UPC-A",
            priceBook = starterBook
        )
        assertNull(draft.matchedExistingItemId)
        assertEquals("008236987123", draft.lowesItemNumber)
        assertEquals("", draft.itemName)
        assertEquals("General", draft.category)
        assertEquals("each", draft.unit)
        assertEquals(0.0, draft.unitCost, 0.001)
        assertEquals(1.0, draft.qty, 0.001)
    }
}
