package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.EstimateCalculator
import com.example.domain.TaxRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class TaxRulesTest {

    private fun line(id: Long, name: String, cost: Double) = EstimateLineItemEntity(
        id = id, estimateId = 1L, category = "General", itemName = name, qty = 1.0, unit = "each",
        wastePct = 0.0, unitMaterialCost = cost, laborHours = 0.0
    )

    private val settings = GlobalSettings(
        hourlyLaborRate = 100.0,
        materialMarkupPct = 0.0,
        laborMarkupPct = 0.0,
        taxRatePct = 6.0,
        taxMaterialsOnly = true
    )

    @Test
    fun feeLinesAreSpotted() {
        assertTrue(TaxRules.isNonTaxableName("Building permit, plan review, and local municipal inspection fees"))
        assertTrue(TaxRules.isNonTaxableName("Roll-off waste dumpster 15-yard rental including haul and landfill fees"))
        assertFalse(TaxRules.isNonTaxableName("Severe Weather 2-in x 8-in x 12-ft PT Lumber"))
        assertFalse(TaxRules.isNonTaxableName("Exterior door"))
    }

    @Test
    fun noTaxOnPermitAndDumpster() {
        val items = listOf(
            line(1, "2x8x12 PT lumber", 1000.0),
            line(2, "Building permit and inspection fees", 600.0),
            line(3, "Roll-off dumpster 15-yard", 533.50)
        )
        val calc = EstimateCalculator.calculate(items, settings)
        assertEquals(BigDecimal("60.00"), calc.taxAmount) // 6% of the $1,000 of lumber only
        assertEquals(BigDecimal("1133.50"), calc.nonTaxableTotal)
    }

    @Test
    fun ordinaryQuotesAreTaxedAsBefore() {
        val calc = EstimateCalculator.calculate(listOf(line(1, "Decking", 500.0)), settings)
        assertEquals(BigDecimal("30.00"), calc.taxAmount)
        assertEquals(BigDecimal("0.00"), calc.nonTaxableTotal.setScale(2))
    }
}
