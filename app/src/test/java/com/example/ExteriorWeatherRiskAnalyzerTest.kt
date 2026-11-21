package com.example

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.domain.DailyWeatherForecast
import com.example.domain.ExteriorWeatherRiskAnalyzer
import com.example.domain.WeatherDelaySeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExteriorWeatherRiskAnalyzerTest {

    @Test
    fun `detectExteriorScope identifies decking, roofing, and exterior notes accurately`() {
        val deckEstimate = EstimateEntity(
            id = 1,
            projectTitle = "Backyard Deck Framing (12x16)",
            scopeNotes = "Pour concrete footings and frame pressure-treated joists."
        )
        val deckLines = listOf(
            EstimateLineItemEntity(
                id = 1,
                estimateId = 1,
                category = "Decking",
                itemName = "5/4x6x12 Pressure-Treated Deck Board",
                qty = 34.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 13.75,
                laborHours = 7.5
            ),
            EstimateLineItemEntity(
                id = 2,
                estimateId = 1,
                category = "Roofing",
                itemName = "Architectural Shingles",
                qty = 10.0,
                unit = "bundle",
                wastePct = 10.0,
                unitMaterialCost = 38.0,
                laborHours = 4.0
            )
        )

        val detection = ExteriorWeatherRiskAnalyzer.detectExteriorScope(deckEstimate, deckLines)
        assertTrue(detection.hasExteriorTasks)
        assertEquals(2, detection.matchedItemCount)
        assertTrue(detection.detectedTrades.contains("Decking"))
        assertTrue(detection.detectedTrades.contains("Roofing"))
        assertTrue(detection.detectedTrades.contains("Concrete & Footings"))

        val interiorEstimate = EstimateEntity(
            id = 2,
            projectTitle = "Guest Bathroom Vanity Refresh",
            scopeNotes = "Replace drywall and install interior colonial baseboard."
        )
        val interiorLines = listOf(
            EstimateLineItemEntity(
                id = 3,
                estimateId = 2,
                category = "Drywall",
                itemName = "1/2 in. x 4x8 Standard Gypsum Drywall",
                qty = 6.0,
                unit = "sheet",
                wastePct = 10.0,
                unitMaterialCost = 14.95,
                laborHours = 4.0
            )
        )
        val interiorDetection = ExteriorWeatherRiskAnalyzer.detectExteriorScope(interiorEstimate, interiorLines)
        assertFalse(interiorDetection.hasExteriorTasks)
        assertEquals(0, interiorDetection.matchedItemCount)
    }

    @Test
    fun `evaluateForecast flags rain, freezing temperatures, and extreme heat delays`() {
        val scope = ExteriorWeatherRiskAnalyzer.detectExteriorScope(
            EstimateEntity(id = 1, projectTitle = "Deck & Roof Repair"),
            emptyList()
        )
        val days = listOf(
            DailyWeatherForecast(
                dateIso = "2026-11-19",
                dayLabel = "Today",
                weatherCode = 65,
                conditionLabel = "Heavy Rain",
                highTempF = 68.0,
                lowTempF = 54.0,
                precipProbabilityPct = 85,
                precipInches = 0.75,
                maxWindMph = 14.0
            ),
            DailyWeatherForecast(
                dateIso = "2026-11-20",
                dayLabel = "Fri",
                weatherCode = 1,
                conditionLabel = "Mostly Clear",
                highTempF = 72.0,
                lowTempF = 55.0,
                precipProbabilityPct = 10,
                precipInches = 0.0,
                maxWindMph = 8.0
            ),
            DailyWeatherForecast(
                dateIso = "2026-11-21",
                dayLabel = "Sat",
                weatherCode = 0,
                conditionLabel = "Clear Sky",
                highTempF = 38.0,
                lowTempF = 27.0,
                precipProbabilityPct = 5,
                precipInches = 0.0,
                maxWindMph = 10.0
            ),
            DailyWeatherForecast(
                dateIso = "2026-11-22",
                dayLabel = "Sun",
                weatherCode = 0,
                conditionLabel = "Clear Sky",
                highTempF = 99.0,
                lowTempF = 74.0,
                precipProbabilityPct = 0,
                precipInches = 0.0,
                maxWindMph = 9.0
            )
        )

        val assessment = ExteriorWeatherRiskAnalyzer.evaluateForecast(days, scope)
        assertEquals(WeatherDelaySeverity.DELAY_LIKELY, assessment.overallRisk)
        assertEquals(3, assessment.delayedDaysCount)
        assertEquals(1, assessment.clearDaysCount)
        assertTrue(assessment.hasRainAlerts)
        assertTrue(assessment.hasExtremeColdAlerts)
        assertTrue(assessment.hasExtremeHeatAlerts)
        assertTrue(assessment.bestWorkWindowLabel.contains("Fri"))
        assertTrue(assessment.headlineWarning.contains("3 of the next 4 days"))
        assertTrue(assessment.tradeTips.size >= 3)
    }

    @Test
    fun `extractGeocodeFallbackQueries extracts zip and city-state cleanly from full street address`() {
        val queries = ExteriorWeatherRiskAnalyzer.extractGeocodeFallbackQueries(
            "742 Evergreen Terrace, Austin, TX 78701"
        )
        assertTrue(queries.contains("78701"))
        assertTrue(queries.contains("Austin, TX"))
        assertTrue(queries.contains("Austin"))
    }
}
