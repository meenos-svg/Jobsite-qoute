package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateTemplateEntity
import com.example.data.EstimateTemplateItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import java.math.BigDecimal

enum class TemplateApplyMode {
    APPEND_TO_CURRENT,
    REPLACE_CURRENT,
    CREATE_NEW_ESTIMATE
}

data class EstimateTemplateSummary(
    val template: EstimateTemplateEntity,
    val items: List<EstimateTemplateItemEntity>,
    val categories: List<String>,
    val totalLaborHours: Double,
    val estimatedGrandTotal: BigDecimal
) {
    val itemCount: Int get() = items.size
}

/**
 * Pure Kotlin helper for creating reusable estimate templates from active projects,
 * computing live cost previews against current rates/Price Book, and instantiating
 * template line items into an estimate with up-to-date local Price Book pricing.
 */
object EstimateTemplateApplier {

    /**
     * Converts active estimate line items into storable [EstimateTemplateItemEntity] snapshots.
     */
    fun createTemplateItemsFromEstimate(
        lineItems: List<EstimateLineItemEntity>
    ): List<EstimateTemplateItemEntity> = lineItems.mapIndexed { idx, line ->
        EstimateTemplateItemEntity(
            templateId = 0L,
            category = line.category.trim().ifBlank { "General" },
            itemName = line.itemName.trim(),
            qty = line.qty.coerceAtLeast(0.0),
            unit = line.unit.trim().ifBlank { "each" },
            wastePct = line.wastePct.coerceIn(0.0, 100.0),
            unitMaterialCost = line.unitMaterialCost.coerceAtLeast(0.0),
            laborHours = line.laborHours.coerceAtLeast(0.0),
            matchedSkuCode = line.matchedSkuCode?.trim()?.takeIf { it.isNotBlank() },
            needsVerification = line.needsVerification,
            verificationNote = line.verificationNote.trim(),
            hiddenInClientProposal = line.hiddenInClientProposal,
            sortOrder = idx
        )
    }

    /**
     * Instantiates [EstimateLineItemEntity] rows for [targetEstimateId] from a template,
     * refreshing material unit costs from the contractor's current [priceBook] when a matching
     * priced SKU exists, while preserving template fallback costs for custom items.
     */
    fun buildLineItemsFromTemplate(
        targetEstimateId: Long,
        templateItems: List<EstimateTemplateItemEntity>,
        priceBook: List<PriceBookItemEntity>,
        startingSortOrder: Int = 0
    ): List<EstimateLineItemEntity> {
        var nextOrder = startingSortOrder
        return templateItems.map { tpl ->
            // Starter templates used to carry item numbers nobody checked: those are found by name instead
            val number = tpl.matchedSkuCode?.takeUnless { StarterPriceBook.isShippedNumber(it, tpl.itemName) }
            val pbMatch = PriceBookMatcher.findBestMatch(
                itemName = tpl.itemName,
                category = tpl.category,
                skuHint = number,
                priceBook = priceBook
            )
            val resolvedCost = when {
                pbMatch != null && pbMatch.unitCost > 0.0 && !UnitPrice.clash(tpl.unit.ifBlank { "each" }, pbMatch.unit) -> pbMatch.unitCost
                else -> tpl.unitMaterialCost.coerceAtLeast(0.0)
            }
            val resolvedId = pbMatch?.lowes_item_number ?: number

            EstimateLineItemEntity(
                estimateId = targetEstimateId,
                category = tpl.category.trim().ifBlank { "General" },
                itemName = tpl.itemName.trim(),
                qty = tpl.qty.coerceAtLeast(0.0),
                unit = tpl.unit.trim().ifBlank { "each" },
                wastePct = tpl.wastePct.coerceIn(0.0, 100.0),
                unitMaterialCost = resolvedCost,
                laborHours = tpl.laborHours.coerceAtLeast(0.0),
                confidence = ConfidenceLevel.HIGH.wireValue,
                needsVerification = tpl.needsVerification,
                verificationNote = tpl.verificationNote,
                matchedSkuCode = resolvedId,
                hiddenInClientProposal = tpl.hiddenInClientProposal,
                sortOrder = nextOrder++
            )
        }
    }

    /**
     * Builds live preview summaries for all templates using the contractor's latest
     * [priceBook] and [settings] (hourly labor rate, markups, tax).
     */
    fun summarizeTemplates(
        templates: List<EstimateTemplateEntity>,
        allTemplateItems: List<EstimateTemplateItemEntity>,
        priceBook: List<PriceBookItemEntity>,
        settings: GlobalSettings
    ): List<EstimateTemplateSummary> {
        val itemsByTemplate = allTemplateItems.groupBy { it.templateId }
        return templates.map { tpl ->
            val items = itemsByTemplate[tpl.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id }))
            val virtualLines = buildLineItemsFromTemplate(
                targetEstimateId = 0L,
                templateItems = items,
                priceBook = priceBook
            )
            val calc = EstimateCalculator.calculate(virtualLines, settings)
            val distinctCategories = items.map { it.category }.distinct().take(4)
            EstimateTemplateSummary(
                template = tpl,
                items = items,
                categories = distinctCategories,
                totalLaborHours = calc.totalLaborHours,
                estimatedGrandTotal = calc.grandTotal
            )
        }
    }
}
