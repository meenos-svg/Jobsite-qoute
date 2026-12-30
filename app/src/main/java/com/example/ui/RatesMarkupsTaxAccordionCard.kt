package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GlobalSettings
import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall

/**
 * Formats the live collapsed summary string shown on the "Rates, Markups & Tax" accordion header,
 * e.g. "$65/hr • Mat +20% • Lab +10% • Mat Tax 6%" or "$97.50/hr (1.5x) • Mat +20% • Lab +10% • Tax 6%".
 */
fun formatRatesMarkupsTaxSummary(
    settings: GlobalSettings,
    effectiveHourlyRate: Double
): String {
    val emergTag = if (settings.safeEmergencyMultiplier > 1.0) {
        " (${EstimateCalculator.formatDecimal(settings.safeEmergencyMultiplier)}x)"
    } else {
        ""
    }
    val taxLabel = if (settings.taxMaterialsOnly) "Mat Tax" else "Tax"
    val plumbing = settings.plumbingLaborRate
        ?.let { "Plumbing $${EstimateCalculator.formatDecimal(it * settings.safeEmergencyMultiplier)}/hr • " }.orEmpty()
    return "$${EstimateCalculator.formatDecimal(effectiveHourlyRate)}/hr$emergTag • " + plumbing +
        "Mat +${EstimateCalculator.formatDecimal(settings.materialMarkupPct)}% • " +
        "Lab +${EstimateCalculator.formatDecimal(settings.laborMarkupPct)}% • " +
        "$taxLabel ${EstimateCalculator.formatDecimal(settings.taxRatePct)}%"
}

/**
 * Collapsible Admin-only "Rates, Markups & Tax" accordion for the Estimate tab.
 *
 * Houses:
 * - Hourly Labor Rate ($/hr) with - / + buttons
 * - Emergency Rate Multiplier (1x Std, 1.25x, 1.5x, 2x presets + Custom Multiplier input)
 * - Material Markup (%), Labor Markup (%), and Tax (%) inputs
 * - "Tax Materials Only" toggle switch
 *
 * Updating any control persists through [onUpdateSettings], immediately recalculating the
 * active estimate's line items, pre-tax subtotal, tax, grand total, and P&L profit margins.
 */
@Composable
fun RatesMarkupsTaxAccordionCard(
    settings: GlobalSettings,
    calculation: EstimateCalculation,
    onUpdateSettings: (GlobalSettings) -> Unit,
    modifier: Modifier = Modifier,
    /** True = changes here only touch the open quote; null = no quote to keep rates on, so no switch. */
    justThisQuote: Boolean? = null,
    /** False on sent and won quotes: they keep the rates they went out with. */
    canSwitchBack: Boolean = true,
    onJustThisQuoteChange: (Boolean) -> Unit = {},
    startOpen: Boolean = false
) {
    var expanded by remember { mutableStateOf(startOpen) }

    var laborRateText by remember { mutableStateOf(EstimateCalculator.formatDecimal(settings.hourlyLaborRate)) }
    var laborRateFocused by remember { mutableStateOf(false) }
    fun plumbingText() = settings.plumbingLaborRate?.let { EstimateCalculator.formatDecimal(it) }.orEmpty()
    var plumbingRateText by remember { mutableStateOf(plumbingText()) }
    var plumbingRateFocused by remember { mutableStateOf(false) }
    var emergencyMultText by remember { mutableStateOf(EstimateCalculator.formatDecimal(settings.safeEmergencyMultiplier)) }
    var emergencyMultFocused by remember { mutableStateOf(false) }
    var matMarkupText by remember { mutableStateOf(EstimateCalculator.formatDecimal(settings.materialMarkupPct)) }
    var matMarkupFocused by remember { mutableStateOf(false) }
    var labMarkupText by remember { mutableStateOf(EstimateCalculator.formatDecimal(settings.laborMarkupPct)) }
    var labMarkupFocused by remember { mutableStateOf(false) }
    var taxRateText by remember { mutableStateOf(EstimateCalculator.formatDecimal(settings.taxRatePct)) }
    var taxRateFocused by remember { mutableStateOf(false) }

    LaunchedEffect(settings.hourlyLaborRate, laborRateFocused) {
        if (!laborRateFocused && laborRateText.toDoubleOrNull() != settings.hourlyLaborRate) {
            laborRateText = EstimateCalculator.formatDecimal(settings.hourlyLaborRate)
        }
    }
    LaunchedEffect(settings.plumbingLaborRate, plumbingRateFocused) {
        if (!plumbingRateFocused && plumbingRateText.toDoubleOrNull() != settings.plumbingLaborRate) plumbingRateText = plumbingText()
    }
    LaunchedEffect(settings.safeEmergencyMultiplier, emergencyMultFocused) {
        if (!emergencyMultFocused && emergencyMultText.toDoubleOrNull() != settings.safeEmergencyMultiplier) {
            emergencyMultText = EstimateCalculator.formatDecimal(settings.safeEmergencyMultiplier)
        }
    }
    LaunchedEffect(settings.materialMarkupPct, matMarkupFocused) {
        if (!matMarkupFocused && matMarkupText.toDoubleOrNull() != settings.materialMarkupPct) {
            matMarkupText = EstimateCalculator.formatDecimal(settings.materialMarkupPct)
        }
    }
    LaunchedEffect(settings.laborMarkupPct, labMarkupFocused) {
        if (!labMarkupFocused && labMarkupText.toDoubleOrNull() != settings.laborMarkupPct) {
            labMarkupText = EstimateCalculator.formatDecimal(settings.laborMarkupPct)
        }
    }
    LaunchedEffect(settings.taxRatePct, taxRateFocused) {
        if (!taxRateFocused && taxRateText.toDoubleOrNull() != settings.taxRatePct) {
            taxRateText = EstimateCalculator.formatDecimal(settings.taxRatePct)
        }
    }

    val liveSummary = formatRatesMarkupsTaxSummary(
        settings = settings,
        effectiveHourlyRate = calculation.effectiveHourlyRate.toDouble()
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (settings.safeEmergencyMultiplier > 1.0) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("estimate_rates_markups_tax_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact collapsible header showing live active rates at a glance
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("estimate_rates_markups_tax_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Rates, markups, and tax settings",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.estimate_rates_markups_tax_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.RatesMarkupsTax)
                        }
                        Text(
                            text = liveSummary,
                            style = MonoNumberSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("estimate_rates_summary_subtitle")
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse rates, markups, and tax" else "Expand rates, markups, and tax"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (justThisQuote != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Just this quote", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (justThisQuote) {
                                        "Changes here only touch this quote."
                                    } else {
                                        "Off: changes here move your company rates and every other draft."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = justThisQuote,
                                onCheckedChange = onJustThisQuoteChange,
                                enabled = canSwitchBack,
                                modifier = Modifier.testTag("just_this_quote_switch")
                            )
                        }
                    }

                    // 1. Hourly Labor Rate ($/hr) with - / + buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                val nextRate = (settings.hourlyLaborRate - 5.0).coerceAtLeast(0.0)
                                laborRateText = EstimateCalculator.formatDecimal(nextRate)
                                onUpdateSettings(settings.copy(hourlyLaborRate = nextRate))
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("decrease_labor_rate_button")
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease hourly rate by 5 dollars")
                        }
                        EstimateRateField(
                            label = "Hourly Labor Rate ($/hr)",
                            value = laborRateText,
                            onValueChange = { next ->
                                laborRateText = next
                                next.toDoubleOrNull()?.let {
                                    onUpdateSettings(settings.copy(hourlyLaborRate = it))
                                }
                            },
                            onFocusChanged = { laborRateFocused = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hourly_labor_rate_input")
                        )
                        FilledTonalIconButton(
                            onClick = {
                                val nextRate = settings.hourlyLaborRate + 5.0
                                laborRateText = EstimateCalculator.formatDecimal(nextRate)
                                onUpdateSettings(settings.copy(hourlyLaborRate = nextRate))
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("increase_labor_rate_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Increase hourly rate by 5 dollars")
                        }
                    }

                    EstimateRateField(
                        label = "Plumbing Rate ($/hr)",
                        value = plumbingRateText,
                        onValueChange = { next ->
                            plumbingRateText = next
                            // Blank = no rate of its own
                            if (next.isBlank() || next.toDoubleOrNull() != null) onUpdateSettings(settings.copy(plumbingLaborRate = next.toDoubleOrNull()))
                        },
                        onFocusChanged = { plumbingRateFocused = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("plumbing_labor_rate_input")
                    )
                    Text(
                        text = if (settings.plumbingLaborRate == null) "Blank: plumbing is charged like everything else on this quote."
                        else "For lines under Plumbing, and toilets, faucets and pipes in a bathroom. " +
                            (if (justThisQuote == false) "Changing it changes this quote and new ones." else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 2. Emergency Rate Multiplier (1x Std, 1.25x, 1.5x, 2x + Custom Multiplier)
                    Surface(
                        color = if (settings.safeEmergencyMultiplier > 1.0) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (settings.safeEmergencyMultiplier > 1.0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Emergency Rate Multiplier",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        InfoTip(HelpTopics.EmergencyMultiplier)
                                    }
                                    Text(
                                        text = if (settings.safeEmergencyMultiplier > 1.0) {
                                            "Labor: $${EstimateCalculator.formatDecimal(settings.hourlyLaborRate)}/hr × ${EstimateCalculator.formatDecimal(settings.safeEmergencyMultiplier)}x = $${EstimateCalculator.formatDecimal(calculation.effectiveHourlyRate.toDouble())}/hr"
                                        } else {
                                            "Standard labor rate (1x) — tap a multiplier for rush/after-hours"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            val presets = listOf(
                                1.0 to "1x Std",
                                1.25 to "1.25x",
                                1.5 to "1.5x",
                                2.0 to "2x"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                presets.forEach { (presetVal, label) ->
                                    val selected = kotlin.math.abs(settings.safeEmergencyMultiplier - presetVal) < 0.001
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            emergencyMultText = EstimateCalculator.formatDecimal(presetVal)
                                            onUpdateSettings(settings.copy(emergencyRateMultiplier = presetVal))
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("emergency_multiplier_${EstimateCalculator.formatDecimal(presetVal)}x")
                                    )
                                }
                            }

                            EstimateRateField(
                                label = "Custom Multiplier (x, min 1.0)",
                                value = emergencyMultText,
                                onValueChange = { next ->
                                    emergencyMultText = next
                                    next.toDoubleOrNull()?.let { parsed ->
                                        if (parsed >= 1.0) {
                                            onUpdateSettings(settings.copy(emergencyRateMultiplier = parsed))
                                        }
                                    }
                                },
                                onFocusChanged = { focused ->
                                    emergencyMultFocused = focused
                                    if (!focused) {
                                        val parsed = emergencyMultText.toDoubleOrNull()
                                        if (parsed == null || parsed < 1.0) {
                                            emergencyMultText = EstimateCalculator.formatDecimal(settings.safeEmergencyMultiplier)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("emergency_multiplier_custom_input")
                            )
                        }
                    }

                    // 3. Material Markup (%), Labor Markup (%), and Tax (%)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EstimateRateField(
                            label = "Material Markup (%)",
                            value = matMarkupText,
                            onValueChange = { next ->
                                matMarkupText = next
                                next.toDoubleOrNull()?.let {
                                    onUpdateSettings(settings.copy(materialMarkupPct = it))
                                }
                            },
                            onFocusChanged = { matMarkupFocused = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("material_markup_input")
                        )
                        EstimateRateField(
                            label = "Labor Markup (%)",
                            value = labMarkupText,
                            onValueChange = { next ->
                                labMarkupText = next
                                next.toDoubleOrNull()?.let {
                                    onUpdateSettings(settings.copy(laborMarkupPct = it))
                                }
                            },
                            onFocusChanged = { labMarkupFocused = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("labor_markup_input")
                        )
                        EstimateRateField(
                            label = "Tax (%)",
                            value = taxRateText,
                            onValueChange = { next ->
                                taxRateText = next
                                next.toDoubleOrNull()?.let {
                                    onUpdateSettings(settings.copy(taxRatePct = it))
                                }
                            },
                            onFocusChanged = { taxRateFocused = it },
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("tax_rate_input")
                        )
                    }

                    // 4. "Tax Materials Only" toggle switch
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateSettings(
                                        settings.copy(taxMaterialsOnly = !settings.taxMaterialsOnly)
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Tax Materials Only",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.TaxMaterialsOnly)
                                }
                                Text(
                                    text = if (settings.taxMaterialsOnly) {
                                        "Tax applies to materials + material markup (labor excluded)"
                                    } else {
                                        "Tax applies to materials, labor, and all markups"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(
                                checked = settings.taxMaterialsOnly,
                                onCheckedChange = { checked ->
                                    onUpdateSettings(settings.copy(taxMaterialsOnly = checked))
                                },
                                modifier = Modifier.testTag("tax_materials_only_switch")
                            )
                        }
                    }

                    // Live Recalculated Quote Totals Strip (visible while editing rates)
                    if (calculation.lines.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                RateLiveTotalStat(
                                    label = "Pre-Tax",
                                    value = EstimateCalculator.formatCurrency(calculation.subtotalBeforeTax)
                                )
                                RateLiveTotalStat(
                                    label = if (settings.taxMaterialsOnly) "Mat Tax" else "Sales Tax",
                                    value = EstimateCalculator.formatCurrency(calculation.taxAmount)
                                )
                                RateLiveTotalStat(
                                    label = "Quote Total",
                                    value = EstimateCalculator.formatCurrency(calculation.grandTotal),
                                    alignEnd = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RateLiveTotalStat(
    label: String,
    value: String,
    alignEnd: Boolean = false
) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EstimateRateField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() || it == '.' }
            if (filtered.count { it == '.' } <= 1) {
                onValueChange(filtered)
            }
        },
        label = { Text(label) },
        textStyle = MonoNumberMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier.onFocusChanged { onFocusChanged(it.isFocused) }
    )
}
