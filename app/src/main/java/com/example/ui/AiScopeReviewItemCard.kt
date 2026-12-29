package com.example.ui

import com.example.domain.ScopePriceSource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ConfidenceLevel
import com.example.data.PriceBookItemEntity
import com.example.domain.CalculatedStagedScopeItem
import com.example.domain.EstimateCalculator
import com.example.domain.StagedScopeReviewItem

@Composable
internal fun AiScopeReviewItemCard(
    item: StagedScopeReviewItem,
    calculated: CalculatedStagedScopeItem?,
    onToggleIncluded: () -> Unit,
    onUpdateQty: (Double) -> Unit,
    onUpdateFields: (unitCost: Double?, wastePct: Double?, laborHours: Double?) -> Unit,
    onOpenPriceBookSwap: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLowesChoices: () -> Unit = {},
    duplicateWarning: String? = null
) {
    val billedQty = calculated?.billedQty ?: EstimateCalculator.computeBilledQty(item.qty, item.wastePct)
    val lineMatCost = calculated?.lineMaterialCost
        ?: java.math.BigDecimal.ZERO
    val isUnpriced = item.isIncluded && !item.isLaborOnly && item.unitMaterialCost <= 0.0 && billedQty > 0
    val isMatched = !item.matchedSkuCode.isNullOrBlank()

    var qtyText by remember(item.draftId) { mutableStateOf(EstimateCalculator.formatDecimal(item.qty)) }
    var costText by remember(item.draftId) { mutableStateOf(formatEditableNumber(item.unitMaterialCost)) }
    var wasteText by remember(item.draftId) { mutableStateOf(EstimateCalculator.formatDecimal(item.wastePct)) }
    var laborText by remember(item.draftId) { mutableStateOf(EstimateCalculator.formatDecimal(item.laborHours)) }
    var showPresetsAndNotes by remember(item.draftId) { mutableStateOf(item.needsVerification) }

    LaunchedEffect(item.qty) {
        val parsed = qtyText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.qty) > 0.0001) {
            qtyText = EstimateCalculator.formatDecimal(item.qty)
        }
    }
    LaunchedEffect(item.unitMaterialCost) {
        val parsed = costText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.unitMaterialCost) > 0.0001) {
            costText = formatEditableNumber(item.unitMaterialCost)
        }
    }
    LaunchedEffect(item.wastePct) {
        val parsed = wasteText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.wastePct) > 0.0001) {
            wasteText = EstimateCalculator.formatDecimal(item.wastePct)
        }
    }
    LaunchedEffect(item.laborHours) {
        val parsed = laborText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.laborHours) > 0.0001) {
            laborText = EstimateCalculator.formatDecimal(item.laborHours)
        }
    }

    val borderColor = when {
        !item.isIncluded -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        isUnpriced -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
        isMatched -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    val containerColor = if (item.isIncluded) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("scope_review_item_card_${item.draftId}")
    ) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .alpha(if (item.isIncluded) 1f else 0.62f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: checkbox + title/badges + live line material total
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(
                    checked = item.isIncluded,
                    onCheckedChange = { onToggleIncluded() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("scope_review_item_toggle_${item.draftId}")
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.itemName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    item.pricedAs?.let {
                        Text(
                            text = "Priced as: $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = item.category,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }

                        val (confBg, confFg) = when (item.confidence) {
                            ConfidenceLevel.HIGH -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                            ConfidenceLevel.MEDIUM -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                            ConfidenceLevel.LOW -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = confBg
                        ) {
                            Text(
                                text = item.confidence.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = confFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = EstimateCalculator.formatCurrency(lineMatCost),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = if (isUnpriced) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$billedQty ${item.unit.ifBlank { "ea" }} billed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (duplicateWarning != null) {
                Text(
                    text = "$duplicateWarning. Uncheck it if it's the same work.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("scope_review_duplicate_${item.draftId}")
                )
            }

            // Price Book Match / Swap Pill + Expand Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val matchBg = when {
                    isMatched -> MaterialTheme.colorScheme.tertiaryContainer
                    isUnpriced -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val matchFg = when {
                    isMatched -> MaterialTheme.colorScheme.onTertiaryContainer
                    isUnpriced -> MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = matchBg,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(enabled = item.isIncluded, onClick = onOpenPriceBookSwap)
                        .testTag("scope_review_swap_match_${item.draftId}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isMatched) Icons.Default.Verified else Icons.Default.SwapHoriz,
                            contentDescription = stringResource(R.string.scope_review_swap_match_cd),
                            tint = matchFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when {
                                isMatched -> "Price Book #${item.matchedSkuCode} • Swap"
                                item.isLaborOnly -> "Labor only • Match Price Book"
                                !item.lowesItemNumber.isNullOrBlank() && item.priceSource == ScopePriceSource.SUPPLIER_LIST ->
                                    "Lowe's #${item.lowesItemNumber} • supplier list"
                                !item.lowesItemNumber.isNullOrBlank() ->
                                    "Lowe's #${item.lowesItemNumber} • " + if (item.priceSource == ScopePriceSource.LOCAL_WEB) "local price" else "check price"
                                item.priceSource == ScopePriceSource.LOCAL_WEB -> "No Lowe's # • store price • Match"
                                item.priceSource == ScopePriceSource.AI_ESTIMATE -> "No Lowe's # • AI price • Match"
                                item.priceSource == ScopePriceSource.SUPPLIER_LIST -> "Supplier list price • Match Price Book"
                                else -> stringResource(R.string.scope_review_unmatched_pill)
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = matchFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                CopyItemNumber(item.matchedSkuCode ?: item.lowesItemNumber)

                IconButton(
                    onClick = { showPresetsAndNotes = !showPresetsAndNotes },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("scope_review_more_toggle_${item.draftId}")
                ) {
                    Icon(
                        imageVector = if (showPresetsAndNotes) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(R.string.scope_review_more_edits_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (item.otherLowesChoices.isNotEmpty()) {
                val needsPick = item.lowesItemNumber.isNullOrBlank() && !isMatched
                OutlinedButton(
                    onClick = onOpenLowesChoices,
                    enabled = item.isIncluded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("scope_review_pick_lowes_${item.draftId}")
                ) {
                    Text((if (needsPick) "Pick from Lowe's" else "Other Lowe's picks") + " (${item.otherLowesChoices.size})")
                }
            }

            // Quick-Edit Row 1: Qty steppers + Qty input + Unit Cost ($)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onUpdateQty((item.qty - 1.0).coerceAtLeast(0.0)) },
                            enabled = item.isIncluded && item.qty > 0.0,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scope_review_qty_minus_${item.draftId}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Remove,
                                contentDescription = stringResource(R.string.scope_review_qty_minus_cd),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onUpdateQty(item.qty + 1.0) },
                            enabled = item.isIncluded,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scope_review_qty_plus_${item.draftId}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.scope_review_qty_plus_cd),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw ->
                        qtyText = raw
                        raw.toDoubleOrNull()?.let { onUpdateQty(it) }
                    },
                    enabled = item.isIncluded,
                    singleLine = true,
                    label = { Text("${stringResource(R.string.scope_review_qty_label)} (${item.unit.ifBlank { "ea" }})", maxLines = 1) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scope_review_qty_input_${item.draftId}")
                )

                OutlinedTextField(
                    value = costText,
                    onValueChange = { raw ->
                        costText = raw
                        raw.toDoubleOrNull()?.let { onUpdateFields(it, null, null) }
                    },
                    enabled = item.isIncluded,
                    singleLine = true,
                    isError = isUnpriced,
                    label = { Text(stringResource(R.string.scope_review_unit_cost_label), maxLines = 1) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scope_review_cost_input_${item.draftId}")
                )
            }

            // Quick-Edit Row 2: Waste % + Labor Hours
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = wasteText,
                    onValueChange = { raw ->
                        wasteText = raw
                        raw.toDoubleOrNull()?.let { onUpdateFields(null, it, null) }
                    },
                    enabled = item.isIncluded,
                    singleLine = true,
                    label = { Text(stringResource(R.string.scope_review_waste_label), maxLines = 1) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scope_review_waste_input_${item.draftId}")
                )

                OutlinedTextField(
                    value = laborText,
                    onValueChange = { raw ->
                        laborText = raw
                        raw.toDoubleOrNull()?.let { onUpdateFields(null, null, it) }
                    },
                    enabled = item.isIncluded,
                    singleLine = true,
                    label = { Text(stringResource(R.string.scope_review_labor_label), maxLines = 1) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scope_review_labor_input_${item.draftId}")
                )
            }

            LaborReasonNote(item.laborReason, item.laborHours, item.qty)

            // Expandable Waste Presets & Field Verification Note
            AnimatedVisibility(
                visible = showPresetsAndNotes,
                enter = expandVertically(spring()) + fadeIn(),
                exit = shrinkVertically(spring()) + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Waste presets:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        listOf(0.0, 10.0, 15.0).forEach { preset ->
                            FilterChip(
                                selected = kotlin.math.abs(item.wastePct - preset) < 0.01,
                                onClick = {
                                    if (item.isIncluded) {
                                        wasteText = EstimateCalculator.formatDecimal(preset)
                                        onUpdateFields(null, preset, null)
                                    }
                                },
                                enabled = item.isIncluded,
                                label = { Text("${preset.toInt()}%") }
                            )
                        }
                    }

                    if (item.needsVerification && item.verificationNote.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    text = "Verify on site: ${item.verificationNote}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScopeReviewPriceBookSwapSheet(
    targetItemName: String,
    priceBook: List<PriceBookItemEntity>,
    onSelect: (PriceBookItemEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val filteredCatalog = remember(searchQuery, priceBook) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            priceBook.sortedBy { it.itemName.lowercase() }
        } else {
            priceBook.filter { pb ->
                pb.itemName.lowercase().contains(q) ||
                    pb.category.lowercase().contains(q) ||
                    pb.lowes_item_number.lowercase().contains(q)
            }.sortedBy { it.itemName.lowercase() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.scope_review_pricebook_sheet_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Matching: $targetItemName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.scope_review_pricebook_search_hint)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scope_review_pricebook_search")
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredCatalog, key = { it.lowes_item_number }) { pb ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable { onSelect(pb) }
                            .testTag("scope_review_pricebook_option_${pb.lowes_item_number}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = pb.itemName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "#${pb.lowes_item_number} • ${pb.category} • per ${pb.unit}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = EstimateCalculator.formatCurrency(pb.unitCost),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatEditableNumber(value: Double): String {
    if (value == 0.0) return "0"
    val formatted = String.format(java.util.Locale.US, "%.2f", value)
    return formatted.trimEnd('0').trimEnd('.')
}
