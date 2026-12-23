package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.data.StarterEstimateTemplates
import com.example.data.StarterPriceBook
import com.example.domain.EstimateTemplateApplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimateTemplateApplierTest {

    private val starterPriceBook = StarterPriceBook.defaultItems()

    @Test
    fun starterTemplatesHaveRealisticLineItemsAndPositiveTotals() {
        val seeds = StarterEstimateTemplates.defaultSeeds()
        assertTrue(seeds.size >= 3)

        val templates = seeds.mapIndexed { idx, seed -> seed.template.copy(id = (idx + 1).toLong()) }
        val items = seeds.flatMapIndexed { idx, seed ->
            seed.items.mapIndexed { itemIdx, item ->
                item.copy(id = (idx * 100 + itemIdx + 1).toLong(), templateId = (idx + 1).toLong())
            }
        }

        val summaries = EstimateTemplateApplier.summarizeTemplates(
            templates = templates,
            allTemplateItems = items,
            priceBook = starterPriceBook,
            settings = GlobalSettings()
        )

        assertEquals(seeds.size, summaries.size)
        val bath = summaries.first { it.template.name == "Standard Bathroom Remodel" }
        assertTrue(bath.itemCount >= 6)
        assertTrue(bath.totalLaborHours > 10.0)
        assertTrue(bath.estimatedGrandTotal.toDouble() > 1000.0)

        val deck = summaries.first { it.template.name.contains("Deck Framing") }
        assertTrue(deck.itemCount >= 6)
        assertTrue(deck.estimatedGrandTotal.toDouble() > 1500.0)
    }

    @Test
    fun applyingTemplateRefreshesPricesFromLatestPriceBookAndKeepsFallbackCosts() {
        val deckSeed = StarterEstimateTemplates.defaultSeeds().first { it.template.name.contains("Deck Framing") }
        // Update 5/4x6x12 PT Deck Board in Price Book from $13.75 to $18.25
        val updatedBook = starterPriceBook.map { pb ->
            if (pb.itemName.startsWith("5/4x6x12")) pb.copy(lowes_item_number = "00142891", unitCost = 18.25) else pb
        } + PriceBookItemEntity(
            lowes_item_number = "CUSTOM-9999",
            itemName = "Unused Item",
            category = "General",
            unit = "each",
            unitCost = 99.0,
            defaultLaborHrs = 0.0
        )

        val instantiated = EstimateTemplateApplier.buildLineItemsFromTemplate(
            targetEstimateId = 42L,
            templateItems = deckSeed.items,
            priceBook = updatedBook,
            startingSortOrder = 5
        )

        assertEquals(deckSeed.items.size, instantiated.size)
        assertTrue(instantiated.all { it.estimateId == 42L })
        assertEquals(5, instantiated.first().sortOrder)

        val deckBoardLine = instantiated.first { it.matchedSkuCode == "00142891" }
        assertEquals(18.25, deckBoardLine.unitMaterialCost, 0.001)
    }

    @Test
    fun savingEstimateAsTemplatePreservesAllLineItemStructureAndProposalVisibility() {
        val activeLines = listOf(
            EstimateLineItemEntity(
                id = 10,
                estimateId = 7,
                category = "Framing",
                itemName = "2x4x8 Kiln-Dried SPF Framing Stud",
                qty = 40.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 3.85,
                laborHours = 6.0,
                matchedSkuCode = "00006014",
                needsVerification = true,
                verificationNote = "Verify wall length",
                hiddenInClientProposal = true,
                sortOrder = 0
            )
        )

        val templateItems = EstimateTemplateApplier.createTemplateItemsFromEstimate(activeLines)
        assertEquals(1, templateItems.size)
        val saved = templateItems.single()
        assertEquals("Framing", saved.category)
        assertEquals("2x4x8 Kiln-Dried SPF Framing Stud", saved.itemName)
        assertEquals(40.0, saved.qty, 0.001)
        assertEquals(10.0, saved.wastePct, 0.001)
        assertEquals(3.85, saved.unitMaterialCost, 0.001)
        assertEquals(6.0, saved.laborHours, 0.001)
        assertEquals("00006014", saved.matchedSkuCode)
        assertTrue(saved.needsVerification)
        assertEquals("Verify wall length", saved.verificationNote)
        assertTrue(saved.hiddenInClientProposal)
    }
}
