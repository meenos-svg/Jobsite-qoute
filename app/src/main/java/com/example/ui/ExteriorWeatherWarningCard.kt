package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.EvaluatedWeatherDay
import com.example.domain.ExteriorScopeDetection
import com.example.domain.WeatherDelaySeverity
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberBright
import java.util.Locale

/**
 * Displays live 7-day weather delay warnings (rain, freezing cold, extreme heat, high wind)
 * based on the estimate's project address and detected exterior remodeling tasks.
 */
@Composable
fun ExteriorWeatherWarningCard(
    jobAddress: String,
    exteriorScope: ExteriorScopeDetection,
    weatherState: WeatherUiState,
    isOnline: Boolean,
    onCheckWeather: (forceRefresh: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val darkTheme = isSystemInDarkTheme()
    val clearColor = if (darkTheme) ProfitGreenBright else ProfitGreen
    val cautionColor = if (darkTheme) SafetyAmberBright else SafetyAmber
    val delayColor = MaterialTheme.colorScheme.error

    val loadedState = weatherState as? WeatherUiState.Loaded
    val cardBorderColor = when (loadedState?.assessment?.overallRisk) {
        WeatherDelaySeverity.DELAY_LIKELY -> delayColor.copy(alpha = 0.7f)
        WeatherDelaySeverity.CAUTION -> cautionColor.copy(alpha = 0.65f)
        WeatherDelaySeverity.CLEAR -> clearColor.copy(alpha = 0.55f)
        null -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (loadedState?.assessment?.overallRisk == WeatherDelaySeverity.DELAY_LIKELY) 1.5.dp else 1.dp,
            color = cardBorderColor
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("exterior_weather_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val headerIcon = when (loadedState?.assessment?.overallRisk) {
                        WeatherDelaySeverity.DELAY_LIKELY -> Icons.Default.Thunderstorm
                        WeatherDelaySeverity.CAUTION -> Icons.Default.WarningAmber
                        WeatherDelaySeverity.CLEAR -> Icons.Default.WbSunny
                        null -> Icons.Default.Cloud
                    }
                    val headerTint = when (loadedState?.assessment?.overallRisk) {
                        WeatherDelaySeverity.DELAY_LIKELY -> delayColor
                        WeatherDelaySeverity.CAUTION -> cautionColor
                        WeatherDelaySeverity.CLEAR -> clearColor
                        null -> MaterialTheme.colorScheme.primary
                    }
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = headerTint,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.weather_card_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.ExteriorWeather)
                        }
                        Text(
                            text = if (loadedState != null) {
                                loadedState.report.resolvedLocation
                            } else {
                                stringResource(R.string.weather_card_subtitle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (weatherState is WeatherUiState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp
                    )
                } else if (jobAddress.isNotBlank() && isOnline) {
                    IconButton(
                        onClick = { onCheckWeather(true) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("weather_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.weather_refresh),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Detected Exterior Trades Chips
            if (exteriorScope.hasExteriorTasks) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Text(
                            text = "Exterior scope:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(exteriorScope.detectedTrades.size) { idx ->
                        val trade = exteriorScope.detectedTrades[idx]
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = trade,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            // Body States
            when {
                jobAddress.isBlank() -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.weather_missing_address),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                !isOnline && weatherState !is WeatherUiState.Loaded -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.weather_offline_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                weatherState is WeatherUiState.Loading -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Checking 7-day forecast for \"${weatherState.address}\"…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                weatherState is WeatherUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Weather error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = weatherState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = { onCheckWeather(true) },
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                weatherState is WeatherUiState.Loaded -> {
                    val assessment = weatherState.assessment
                    val (bannerBg, bannerFg, bannerIcon) = when (assessment.overallRisk) {
                        WeatherDelaySeverity.DELAY_LIKELY -> Triple(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer,
                            Icons.Default.WarningAmber
                        )
                        WeatherDelaySeverity.CAUTION -> Triple(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            Icons.Default.Thermostat
                        )
                        WeatherDelaySeverity.CLEAR -> Triple(
                            if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer,
                            if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer,
                            Icons.Default.CheckCircleOutline
                        )
                    }

                    // Prominent Risk Banner
                    Surface(
                        color = bannerBg,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("weather_risk_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = bannerIcon,
                                contentDescription = assessment.overallRisk.label,
                                tint = bannerFg,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(20.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = assessment.headlineWarning,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = bannerFg
                                )
                                Text(
                                    text = assessment.bestWorkWindowLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = bannerFg.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }

                    // 7-Day Interactive Forecast Strip
                    val days = assessment.evaluatedDays
                    var selectedDayIdx by remember(weatherState.report.fetchedAtMs, days.size) {
                        val firstRisky = days.indexOfFirst { it.severity == WeatherDelaySeverity.DELAY_LIKELY }
                        val firstCaution = days.indexOfFirst { it.severity == WeatherDelaySeverity.CAUTION }
                        mutableIntStateOf(
                            when {
                                firstRisky >= 0 -> firstRisky
                                firstCaution >= 0 -> firstCaution
                                else -> 0
                            }
                        )
                    }

                    if (days.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("weather_7day_strip")
                        ) {
                            itemsIndexed(days, key = { _, d -> d.forecast.dateIso }) { idx, evalDay ->
                                WeatherDayPillCard(
                                    day = evalDay,
                                    selected = idx == selectedDayIdx,
                                    clearColor = clearColor,
                                    cautionColor = cautionColor,
                                    delayColor = delayColor,
                                    onClick = { selectedDayIdx = idx }
                                )
                            }
                        }

                        // Selected Day Inspection Callout
                        val activeDay = days[selectedDayIdx.coerceIn(0, days.lastIndex)]
                        SelectedWeatherDayDetail(
                            day = activeDay,
                            clearColor = clearColor,
                            cautionColor = cautionColor,
                            delayColor = delayColor
                        )
                    }

                    // Actionable Field Tips
                    if (assessment.tradeTips.isNotEmpty() && exteriorScope.hasExteriorTasks) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            assessment.tradeTips.take(2).forEach { tip ->
                                Text(
                                    text = "• $tip",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                else -> {
                    // Idle state with valid address: invite 1-tap check
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (exteriorScope.hasExteriorTasks) {
                                "Ready to check 7-day rain & temperature risks for $jobAddress"
                            } else {
                                "No exterior tasks detected yet — check site forecast for staging & deliveries."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { onCheckWeather(false) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("weather_check_now_button")
                        ) {
                            Text(stringResource(R.string.weather_check_now))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherDayPillCard(
    day: EvaluatedWeatherDay,
    selected: Boolean,
    clearColor: Color,
    cautionColor: Color,
    delayColor: Color,
    onClick: () -> Unit
) {
    val accent = when (day.severity) {
        WeatherDelaySeverity.DELAY_LIKELY -> delayColor
        WeatherDelaySeverity.CAUTION -> cautionColor
        WeatherDelaySeverity.CLEAR -> clearColor
    }
    val container = if (selected) {
        accent.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        color = container,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .width(82.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("weather_day_${day.forecast.dateIso}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = day.forecast.dayLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
            Icon(
                imageVector = weatherConditionIcon(day),
                contentDescription = day.forecast.conditionLabel,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "${day.forecast.highTempF.toInt()}° / ${day.forecast.lowTempF.toInt()}°",
                style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WaterDrop,
                    contentDescription = "Rain probability",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = "${day.forecast.precipProbabilityPct}%",
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SelectedWeatherDayDetail(
    day: EvaluatedWeatherDay,
    clearColor: Color,
    cautionColor: Color,
    delayColor: Color
) {
    val accent = when (day.severity) {
        WeatherDelaySeverity.DELAY_LIKELY -> delayColor
        WeatherDelaySeverity.CAUTION -> cautionColor
        WeatherDelaySeverity.CLEAR -> clearColor
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("weather_day_detail_callout")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${day.forecast.dayLabel} (${day.forecast.dateIso}) • ${day.forecast.conditionLabel}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = accent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = day.severity.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "High ${day.forecast.highTempF.toInt()}°F / Low ${day.forecast.lowTempF.toInt()}°F",
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = String.format(Locale.US, "Rain %d%% (%.2f in)", day.forecast.precipProbabilityPct, day.forecast.precipInches),
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Wind ${day.forecast.maxWindMph.toInt()} mph",
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (day.reasons.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    day.reasons.forEach { reason ->
                        Text(
                            text = "• $reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = accent
                        )
                    }
                }
            } else {
                Text(
                    text = "No rain, freeze, heat, or high-wind delays expected for exterior tasks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = clearColor
                )
            }
        }
    }
}

private fun weatherConditionIcon(day: EvaluatedWeatherDay): ImageVector = when {
    day.forecast.weatherCode in setOf(95, 96, 99) -> Icons.Default.Thunderstorm
    day.hasColdRisk || day.forecast.weatherCode in setOf(71, 73, 75, 77, 85, 86) -> Icons.Default.AcUnit
    day.hasRainRisk || day.forecast.weatherCode in setOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82) -> Icons.Default.WaterDrop
    day.hasWindRisk -> Icons.Default.Air
    day.hasHeatRisk -> Icons.Default.Thermostat
    day.forecast.weatherCode in setOf(0, 1) -> Icons.Default.WbSunny
    else -> Icons.Default.Cloud
}
