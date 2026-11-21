package com.example.domain

import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import java.util.Locale

enum class WeatherDelaySeverity(val label: String) {
    CLEAR("Clear"),
    CAUTION("Caution"),
    DELAY_LIKELY("Delay Likely")
}

data class ExteriorScopeDetection(
    val hasExteriorTasks: Boolean = false,
    val detectedTrades: List<String> = emptyList(),
    val matchedItemCount: Int = 0,
    val summaryReason: String = ""
)

data class DailyWeatherForecast(
    val dateIso: String,
    val dayLabel: String,
    val weatherCode: Int,
    val conditionLabel: String,
    val highTempF: Double,
    val lowTempF: Double,
    val precipProbabilityPct: Int,
    val precipInches: Double,
    val maxWindMph: Double
)

data class EvaluatedWeatherDay(
    val forecast: DailyWeatherForecast,
    val severity: WeatherDelaySeverity,
    val hasRainRisk: Boolean,
    val hasColdRisk: Boolean,
    val hasHeatRisk: Boolean,
    val hasWindRisk: Boolean,
    val reasons: List<String>
)

data class ProjectWeatherReport(
    val resolvedLocation: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAtMs: Long,
    val days: List<DailyWeatherForecast>
)

data class WeatherDelayAssessment(
    val overallRisk: WeatherDelaySeverity,
    val evaluatedDays: List<EvaluatedWeatherDay>,
    val delayedDaysCount: Int,
    val cautionDaysCount: Int,
    val clearDaysCount: Int,
    val hasRainAlerts: Boolean,
    val hasExtremeColdAlerts: Boolean,
    val hasExtremeHeatAlerts: Boolean,
    val hasHighWindAlerts: Boolean,
    val headlineWarning: String,
    val bestWorkWindowLabel: String,
    val tradeTips: List<String>
)

/**
 * Pure-Kotlin domain analyzer that detects exterior remodeling tasks on an estimate and evaluates
 * a 7-day weather forecast for rain, freezing temperatures, extreme heat, and high wind delays.
 */
object ExteriorWeatherRiskAnalyzer {

    // Construction trade thresholds (Fahrenheit, inches, mph)
    const val RAIN_DELAY_PROB_PCT = 60
    const val RAIN_DELAY_INCHES = 0.20
    const val RAIN_CAUTION_PROB_PCT = 35
    const val RAIN_CAUTION_INCHES = 0.05

    const val FREEZE_DELAY_LOW_F = 32.0
    const val COLD_DELAY_HIGH_F = 40.0
    const val COLD_CAUTION_LOW_F = 38.0

    const val EXTREME_HEAT_DELAY_F = 95.0
    const val HIGH_HEAT_CAUTION_F = 90.0

    const val HIGH_WIND_DELAY_MPH = 28.0
    const val WIND_CAUTION_MPH = 20.0

    private val DIRECT_EXTERIOR_CATEGORIES = setOf("decking", "roofing")

    private val EXTERIOR_KEYWORD_TO_TRADE = listOf(
        "deck" to "Decking",
        "decking" to "Decking",
        "railing" to "Decking",
        "pergola" to "Decking",
        "roof" to "Roofing",
        "roofing" to "Roofing",
        "shingle" to "Roofing",
        "flashing" to "Roofing",
        "gutter" to "Roofing & Gutters",
        "fascia" to "Exterior Trim",
        "soffit" to "Exterior Trim",
        "siding" to "Siding",
        "stucco" to "Exterior Finish",
        "exterior" to "Exterior Work",
        "outdoor" to "Exterior Work",
        "backyard" to "Exterior Work",
        "patio" to "Patio / Masonry",
        "porch" to "Porch & Stairs",
        "fence" to "Fencing",
        "fencing" to "Fencing",
        "concrete" to "Concrete & Footings",
        "footing" to "Concrete & Footings",
        "driveway" to "Concrete & Masonry",
        "masonry" to "Masonry",
        "pressure-treated" to "Exterior Framing",
        "pressure treated" to "Exterior Framing",
        "ledger" to "Exterior Framing",
        "joist" to "Exterior Framing",
        "post base" to "Exterior Framing",
        "4x4" to "Exterior Framing",
        "6x6" to "Exterior Framing",
        "weatherproof" to "Waterproofing",
        "waterproof" to "Waterproofing",
        "stain" to "Exterior Coatings"
    )

    fun detectExteriorScope(
        estimate: EstimateEntity?,
        lineItems: List<EstimateLineItemEntity>
    ): ExteriorScopeDetection {
        if (estimate == null && lineItems.isEmpty()) {
            return ExteriorScopeDetection()
        }

        val detectedTrades = linkedSetOf<String>()
        var matchedItems = 0

        lineItems.forEach { item ->
            val catLower = item.category.trim().lowercase()
            val nameLower = item.itemName.trim().lowercase()
            var itemMatched = false

            if (catLower in DIRECT_EXTERIOR_CATEGORIES) {
                detectedTrades.add(item.category.trim().ifBlank { "Exterior Work" })
                itemMatched = true
            }

            EXTERIOR_KEYWORD_TO_TRADE.forEach { (keyword, trade) ->
                if (nameLower.contains(keyword) || catLower.contains(keyword)) {
                    detectedTrades.add(trade)
                    itemMatched = true
                }
            }

            if (itemMatched) matchedItems++
        }

        val headerText = listOfNotNull(estimate?.projectTitle, estimate?.scopeNotes)
            .joinToString(" ")
            .lowercase()

        EXTERIOR_KEYWORD_TO_TRADE.forEach { (keyword, trade) ->
            if (headerText.contains(keyword)) {
                detectedTrades.add(trade)
            }
        }

        val hasExterior = detectedTrades.isNotEmpty()
        val tradesList = detectedTrades.toList()
        val summary = when {
            !hasExterior -> "No exterior remodeling tasks detected yet."
            matchedItems > 0 -> "Detected ${tradesList.take(3).joinToString(", ")} ($matchedItems line item${if (matchedItems == 1) "" else "s"})."
            else -> "Detected ${tradesList.take(3).joinToString(", ")} in project scope."
        }

        return ExteriorScopeDetection(
            hasExteriorTasks = hasExterior,
            detectedTrades = tradesList,
            matchedItemCount = matchedItems,
            summaryReason = summary
        )
    }

    fun evaluateForecast(
        days: List<DailyWeatherForecast>,
        exteriorScope: ExteriorScopeDetection
    ): WeatherDelayAssessment {
        val evaluated = days.map { day -> evaluateDay(day) }

        val delayedCount = evaluated.count { it.severity == WeatherDelaySeverity.DELAY_LIKELY }
        val cautionCount = evaluated.count { it.severity == WeatherDelaySeverity.CAUTION }
        val clearCount = evaluated.count { it.severity == WeatherDelaySeverity.CLEAR }

        val hasRain = evaluated.any { it.hasRainRisk }
        val hasCold = evaluated.any { it.hasColdRisk }
        val hasHeat = evaluated.any { it.hasHeatRisk }
        val hasWind = evaluated.any { it.hasWindRisk }

        val overallRisk = when {
            delayedCount > 0 -> WeatherDelaySeverity.DELAY_LIKELY
            cautionCount > 0 -> WeatherDelaySeverity.CAUTION
            else -> WeatherDelaySeverity.CLEAR
        }

        val riskFactors = buildList {
            if (hasRain) add("rain")
            if (hasCold) add("freezing/cold temps")
            if (hasHeat) add("extreme heat")
            if (hasWind) add("high winds")
        }
        val tradesPhrase = exteriorScope.detectedTrades.take(2).joinToString(" & ")
            .ifBlank { "exterior work" }

        val headline = when {
            days.isEmpty() -> "No forecast data available."
            overallRisk == WeatherDelaySeverity.DELAY_LIKELY && exteriorScope.hasExteriorTasks -> {
                val factorText = riskFactors.joinToString(" & ").replaceFirstChar { it.uppercase() }
                "$factorText likely to delay $tradesPhrase on $delayedCount of the next ${days.size} days."
            }
            overallRisk == WeatherDelaySeverity.DELAY_LIKELY -> {
                val factorText = riskFactors.joinToString(" & ").replaceFirstChar { it.uppercase() }
                "$factorText expected on $delayedCount of the next ${days.size} days — plan staging & deliveries accordingly."
            }
            overallRisk == WeatherDelaySeverity.CAUTION && exteriorScope.hasExteriorTasks -> {
                val factorText = riskFactors.joinToString(" & ").replaceFirstChar { it.uppercase() }
                "Watch $factorText on $cautionCount day(s) for $tradesPhrase."
            }
            overallRisk == WeatherDelaySeverity.CAUTION -> {
                "Mild weather cautions on $cautionCount day(s); monitor deliveries and site access."
            }
            exteriorScope.hasExteriorTasks -> {
                "Clear 7-day forecast for $tradesPhrase — no rain or extreme temperature delays expected."
            }
            else -> {
                "Clear 7-day site forecast — favorable conditions for deliveries and staging."
            }
        }

        val clearDays = evaluated.filter { it.severity == WeatherDelaySeverity.CLEAR }
        val bestWindow = when {
            clearDays.size == evaluated.size && evaluated.isNotEmpty() ->
                "All ${evaluated.size} days look favorable for exterior work."
            clearDays.isNotEmpty() ->
                "Best work days: ${clearDays.take(4).joinToString(", ") { it.forecast.dayLabel }}"
            else ->
                "No completely clear exterior days in the next ${evaluated.size} days — build weather buffer into schedule."
        }

        val tips = buildList {
            if (hasRain) {
                add("Tarp lumber stacks, subfloor sheathing, and open roof/wall assemblies before rain arrives.")
            }
            if (hasCold) {
                add("Avoid pouring concrete or applying exterior caulk/coatings below 40°F without thermal protection.")
            }
            if (hasHeat) {
                add("Schedule roofing, concrete pours, and heavy framing early morning; keep hydration & shade onsite.")
            }
            if (hasWind) {
                add("Postpone roof tear-offs, ridge work, and lifting 4x8 sheathing during gusts ≥28 mph.")
            }
        }

        return WeatherDelayAssessment(
            overallRisk = overallRisk,
            evaluatedDays = evaluated,
            delayedDaysCount = delayedCount,
            cautionDaysCount = cautionCount,
            clearDaysCount = clearCount,
            hasRainAlerts = hasRain,
            hasExtremeColdAlerts = hasCold,
            hasExtremeHeatAlerts = hasHeat,
            hasHighWindAlerts = hasWind,
            headlineWarning = headline,
            bestWorkWindowLabel = bestWindow,
            tradeTips = tips
        )
    }

    fun evaluateDay(day: DailyWeatherForecast): EvaluatedWeatherDay {
        val reasons = mutableListOf<String>()
        var severity = WeatherDelaySeverity.CLEAR
        var rainRisk = false
        var coldRisk = false
        var heatRisk = false
        var windRisk = false

        fun escalate(newSeverity: WeatherDelaySeverity) {
            if (newSeverity.ordinal > severity.ordinal) {
                severity = newSeverity
            }
        }

        val isHeavyPrecipCode = day.weatherCode in setOf(63, 65, 66, 67, 73, 75, 81, 82, 85, 86, 95, 96, 99)
        val isLightPrecipCode = day.weatherCode in setOf(51, 53, 55, 56, 57, 61, 71, 77, 80)

        // 1. Rain / Wet weather check
        if (day.precipProbabilityPct >= RAIN_DELAY_PROB_PCT ||
            day.precipInches >= RAIN_DELAY_INCHES ||
            isHeavyPrecipCode
        ) {
            rainRisk = true
            escalate(WeatherDelaySeverity.DELAY_LIKELY)
            reasons.add(
                String.format(
                    Locale.US,
                    "Rain delay risk (%d%% chance, %.2f in) — %s",
                    day.precipProbabilityPct,
                    day.precipInches,
                    day.conditionLabel
                )
            )
        } else if (day.precipProbabilityPct >= RAIN_CAUTION_PROB_PCT ||
            day.precipInches >= RAIN_CAUTION_INCHES ||
            isLightPrecipCode
        ) {
            rainRisk = true
            escalate(WeatherDelaySeverity.CAUTION)
            reasons.add(
                String.format(
                    Locale.US,
                    "Showers possible (%d%% chance) — protect open framing & coatings",
                    day.precipProbabilityPct
                )
            )
        }

        // 2. Freezing / Extreme Cold check
        if (day.lowTempF <= FREEZE_DELAY_LOW_F || day.highTempF <= COLD_DELAY_HIGH_F) {
            coldRisk = true
            escalate(WeatherDelaySeverity.DELAY_LIKELY)
            reasons.add(
                String.format(
                    Locale.US,
                    "Freezing / extreme cold (low %d°F, high %d°F) — delays concrete, caulk & shingle sealing",
                    day.lowTempF.toInt(),
                    day.highTempF.toInt()
                )
            )
        } else if (day.lowTempF <= COLD_CAUTION_LOW_F) {
            coldRisk = true
            escalate(WeatherDelaySeverity.CAUTION)
            reasons.add(
                String.format(
                    Locale.US,
                    "Cold overnight low (%d°F) — verify cure temperatures for adhesives & paint",
                    day.lowTempF.toInt()
                )
            )
        }

        // 3. Extreme Heat check
        if (day.highTempF >= EXTREME_HEAT_DELAY_F) {
            heatRisk = true
            escalate(WeatherDelaySeverity.DELAY_LIKELY)
            reasons.add(
                String.format(
                    Locale.US,
                    "Extreme heat (high %d°F) — rapid concrete set, soft shingles & heat safety delays",
                    day.highTempF.toInt()
                )
            )
        } else if (day.highTempF >= HIGH_HEAT_CAUTION_F) {
            heatRisk = true
            escalate(WeatherDelaySeverity.CAUTION)
            reasons.add(
                String.format(
                    Locale.US,
                    "High heat (%d°F) — schedule heavy exterior labor early morning",
                    day.highTempF.toInt()
                )
            )
        }

        // 4. High Wind safety check
        if (day.maxWindMph >= HIGH_WIND_DELAY_MPH) {
            windRisk = true
            escalate(WeatherDelaySeverity.DELAY_LIKELY)
            reasons.add(
                String.format(
                    Locale.US,
                    "High winds (%d mph) — unsafe for roofing, ladders & sheathing panels",
                    day.maxWindMph.toInt()
                )
            )
        } else if (day.maxWindMph >= WIND_CAUTION_MPH) {
            windRisk = true
            escalate(WeatherDelaySeverity.CAUTION)
            reasons.add(
                String.format(
                    Locale.US,
                    "Breezy (%d mph) — secure tarps and lightweight materials",
                    day.maxWindMph.toInt()
                )
            )
        }

        return EvaluatedWeatherDay(
            forecast = day,
            severity = severity,
            hasRainRisk = rainRisk,
            hasColdRisk = coldRisk,
            hasHeatRisk = heatRisk,
            hasWindRisk = windRisk,
            reasons = reasons
        )
    }

    fun wmoConditionLabel(code: Int): String = when (code) {
        0 -> "Clear Sky"
        1 -> "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing Drizzle"
        61 -> "Light Rain"
        63 -> "Moderate Rain"
        65 -> "Heavy Rain"
        66, 67 -> "Freezing Rain"
        71, 73, 75, 77 -> "Snow"
        80 -> "Light Showers"
        81, 82 -> "Heavy Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"
        96, 99 -> "Severe Thunderstorm"
        else -> "Mixed Weather"
    }

    /**
     * Extracts clean fallback search candidates from a full street address
     * (e.g. "742 Evergreen Terrace, Austin, TX 78701" -> ["78701", "Austin, TX", "Austin"])
     * so geocoding APIs can still resolve approximate project coordinates when street-level search misses.
     */
    fun extractGeocodeFallbackQueries(rawAddress: String): List<String> {
        val trimmed = rawAddress.trim()
        if (trimmed.isEmpty()) return emptyList()

        val candidates = linkedSetOf<String>()

        // US 5-digit ZIP code if present
        Regex("\\b(\\d{5})(?:-\\d{4})?\\b").find(trimmed)?.groupValues?.getOrNull(1)?.let { zip ->
            candidates.add(zip)
        }

        val commaParts = trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (commaParts.size >= 3) {
            // e.g. ["742 Main St", "Austin", "TX 78701"] -> "Austin, TX" and "Austin"
            val city = commaParts[commaParts.size - 2]
            val stateRaw = commaParts.last().replace(Regex("\\d{5}(-\\d{4})?"), "").trim()
            if (stateRaw.isNotEmpty()) {
                candidates.add("$city, $stateRaw")
            }
            candidates.add(city)
        } else if (commaParts.size == 2) {
            // e.g. ["Austin", "TX"] or ["742 Main St", "Austin"]
            val first = commaParts[0]
            val second = commaParts[1].replace(Regex("\\d{5}(-\\d{4})?"), "").trim()
            if (!first.first().isDigit()) {
                if (second.isNotEmpty()) candidates.add("$first, $second")
                candidates.add(first)
            } else if (second.isNotEmpty()) {
                candidates.add(second)
            }
        } else {
            candidates.add(trimmed)
        }

        return candidates.filter { it.isNotBlank() }
    }
}
