package com.example.ui

import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.data.EstimateLineItemEntity
import com.example.domain.DuplicateLineItemChecker
import com.example.domain.EstimateCalculator
import com.example.domain.LowesCandidate
import com.example.domain.PendingScopeReviewSession
import com.example.domain.ScopeCommitMode
import com.example.domain.ScopeReviewAggregator
import com.example.domain.ScopeReviewSummary
import com.example.domain.StagedScopeCategorySummary
import com.example.domain.StagedScopeReviewItem

private enum class ScopeReviewQuickFilter {
    ALL,
    UNPRICED,
    VERIFY
}

/**
 * Full-screen edge-to-edge pre-commit AI Scope Material Summary & Quick-Edit Review screen.
 * Aggregates total estimated material costs, waste-rounded quantities, labor hours, and per-trade
 * category subtotals with inline quick edits before compiling into the final project estimate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScopeSummaryReviewScreen(
    session: PendingScopeReviewSession,
    settings: GlobalSettings,
    priceBook: List<PriceBookItemEntity>,
    snackbarHostState: SnackbarHostState,
    onToggleItem: (String) -> Unit,
    onSetAllIncluded: (Boolean) -> Unit,
    onUpdateQty: (String, Double) -> Unit,
    onUpdateFields: (draftId: String, unitCost: Double?, wastePct: Double?, laborHours: Double?) -> Unit,
    onSwapPriceBookMatch: (String, PriceBookItemEntity) -> Unit,
    onSelectCommitMode: (ScopeCommitMode) -> Unit,
    onCompile: () -> Unit,
    onDismiss: () -> Unit,
    onAnswerQuestions: (List<Pair<String, String>>) -> Unit = {},
    onAddSuggestion: (Int) -> Unit = {},
    onToggleSaveToPriceBook: (Boolean) -> Unit = {},
    onPickLowes: (draftId: String, choice: LowesCandidate) -> Unit = { _, _ -> },
    existingLines: List<EstimateLineItemEntity> = emptyList()
) {
    BackHandler(onBack = onDismiss)

    val summary = remember(session.items, settings) {
        ScopeReviewAggregator.summarize(session.items, settings)
    }

    // Only what will really be added: unchecked items and ones that fill in a line already there can't be duplicates
    val duplicateWarnings = remember(session.items, session.commitMode, existingLines) {
        val adding = session.items.filter { it.isIncluded && it.fillsLineId == null }
        val keeps = if (session.commitMode == ScopeCommitMode.REPLACE) emptyList()
        else existingLines.filter { it.estimateId == session.targetEstimateId }
        DuplicateLineItemChecker.incomingWarnings(
            incoming = adding.map {
                DuplicateLineItemChecker.Candidate(it.itemName, it.unit, it.category, it.matchedSkuCode ?: it.lowesItemNumber)
            },
            existing = keeps.map { DuplicateLineItemChecker.Candidate(it) }
        ).mapKeys { (i, _) -> adding[i].draftId }
    }

    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var quickFilter by remember { mutableStateOf(ScopeReviewQuickFilter.ALL) }
    var swapTargetItem by remember { mutableStateOf<StagedScopeReviewItem?>(null) }
    var pickTargetItem by remember { mutableStateOf<StagedScopeReviewItem?>(null) }

    val filteredItems = remember(session.items, selectedCategory, quickFilter, summary.calculatedItemsById) {
        session.items.filter { item ->
            val matchesCat = selectedCategory == null ||
                item.category.trim().ifBlank { "General" }.equals(selectedCategory, ignoreCase = true)
            val calc = summary.calculatedItemsById[item.draftId]
            val matchesQuick = when (quickFilter) {
                ScopeReviewQuickFilter.ALL -> true
                ScopeReviewQuickFilter.UNPRICED -> item.unitMaterialCost <= 0.0 && (calc?.billedQty ?: 0) > 0
                ScopeReviewQuickFilter.VERIFY -> item.needsVerification
            }
            matchesCat && matchesQuick
        }
    }

    val allSelected = summary.includedItemCount == summary.totalItemCount && summary.totalItemCount > 0

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    titleContentColor = MaterialTheme.colorScheme.onSecondary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSecondary,
                    actionIconContentColor = MaterialTheme.colorScheme.onSecondary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("scope_review_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.scope_review_close_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.scope_review_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${session.targetEstimateTitle} • ${session.sourceLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )
        },
        bottomBar = {
            CompileBottomBar(
                session = session,
                summary = summary,
                onSelectCommitMode = onSelectCommitMode,
                onCompile = onCompile
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0. Questions from the AI about missing details (answer + re-run)
                if (session.clarifyingQuestions.isNotEmpty()) {
                    item(key = "ai_clarifying_questions") {
                        ClarifyingQuestionsCard(
                            questions = session.clarifyingQuestions,
                            onSubmit = onAnswerQuestions
                        )
                    }
                }

                // 0b. Optional upgrades the AI suggests
                if (session.addOnSuggestions.isNotEmpty()) {
                    item(key = "ai_add_on_suggestions") {
                        AddOnSuggestionsCard(
                            suggestions = session.addOnSuggestions,
                            onAdd = onAddSuggestion
                        )
                    }
                }

                // 0c. Save new priced items to the Price Book (keeps Lowe's #s for next time)
                item(key = "save_to_price_book_toggle") {
                    val newCount = session.items.count {
                        it.isIncluded && it.fillsLineId == null && it.matchedSkuCode.isNullOrBlank() && !it.isLaborOnly && it.unitMaterialCost > 0.0
                    }
                    if (newCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = session.saveNewItemsToPriceBook,
                                    role = Role.Switch,
                                    onValueChange = onToggleSaveToPriceBook
                                )
                                .heightIn(min = 56.dp)
                                .testTag("scope_review_save_to_price_book"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Save $newCount new item(s) and labor to my Price Book",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Keeps their Lowe's # and price so next estimate matches them automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = session.saveNewItemsToPriceBook, onCheckedChange = null)
                        }
                    }
                }

                // 1. Hero Aggregated Totals Banner
                item(key = "hero_totals") {
                    HeroTotalsBanner(
                        summary = summary,
                        onJumpToUnpriced = {
                            selectedCategory = null
                            quickFilter = ScopeReviewQuickFilter.UNPRICED
                        },
                        onJumpToVerify = {
                            selectedCategory = null
                            quickFilter = ScopeReviewQuickFilter.VERIFY
                        }
                    )
                }

                // 2. Category Subtotals Breakdown Strip
                if (summary.categorySummaries.isNotEmpty()) {
                    item(key = "category_subtotals") {
                        CategorySubtotalsSection(
                            categories = summary.categorySummaries,
                            selectedCategory = selectedCategory,
                            totalMaterialCost = summary.totalMaterialCost,
                            totalIncludedCount = summary.includedItemCount,
                            totalBilledUnits = summary.totalBilledUnits,
                            onSelectCategory = { cat ->
                                selectedCategory = if (selectedCategory == cat) null else cat
                            }
                        )
                    }
                }

                // 3. Quick Filters + Bulk Select Toggle
                item(key = "filter_bar") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = quickFilter == ScopeReviewQuickFilter.ALL,
                                onClick = { quickFilter = ScopeReviewQuickFilter.ALL },
                                label = { Text("${stringResource(R.string.scope_review_filter_all)} (${session.items.size})") },
                                modifier = Modifier.testTag("scope_review_filter_all")
                            )
                            FilterChip(
                                selected = quickFilter == ScopeReviewQuickFilter.UNPRICED,
                                onClick = { quickFilter = ScopeReviewQuickFilter.UNPRICED },
                                label = { Text("${stringResource(R.string.scope_review_filter_unpriced)} (${summary.unpricedIncludedCount})") },
                                modifier = Modifier.testTag("scope_review_filter_unpriced")
                            )
                            FilterChip(
                                selected = quickFilter == ScopeReviewQuickFilter.VERIFY,
                                onClick = { quickFilter = ScopeReviewQuickFilter.VERIFY },
                                label = { Text("${stringResource(R.string.scope_review_filter_verify)} (${summary.verificationIncludedCount})") },
                                modifier = Modifier.testTag("scope_review_filter_verify")
                            )
                        }

                        TextButton(
                            onClick = { onSetAllIncluded(!allSelected) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("scope_review_bulk_toggle")
                        ) {
                            Text(
                                text = stringResource(
                                    if (allSelected) R.string.scope_review_deselect_all
                                    else R.string.scope_review_select_all
                                ),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }

                // 4. Filtered Editable Item Cards (or empty filter state)
                if (filteredItems.isEmpty()) {
                    item(key = "empty_filter") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "No items match this filter.",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                OutlinedButton(
                                    onClick = {
                                        selectedCategory = null
                                        quickFilter = ScopeReviewQuickFilter.ALL
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Show All ${session.items.size} Items")
                                }
                            }
                        }
                    }
                } else {
                    items(filteredItems, key = { it.draftId }) { stagedItem ->
                        AiScopeReviewItemCard(
                            item = stagedItem,
                            calculated = summary.calculatedItemsById[stagedItem.draftId],
                            onToggleIncluded = { onToggleItem(stagedItem.draftId) },
                            onUpdateQty = { qty -> onUpdateQty(stagedItem.draftId, qty) },
                            onUpdateFields = { cost, waste, labor ->
                                onUpdateFields(stagedItem.draftId, cost, waste, labor)
                            },
                            onOpenPriceBookSwap = { swapTargetItem = stagedItem },
                            onOpenLowesChoices = { pickTargetItem = stagedItem },
                            duplicateWarning = duplicateWarnings[stagedItem.draftId]
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    pickTargetItem?.let { target ->
        LowesChoicesDialog(
            item = target,
            onUse = { choice ->
                onPickLowes(target.draftId, choice)
                pickTargetItem = null
            },
            onClose = { pickTargetItem = null }
        )
    }

    swapTargetItem?.let { target ->
        ScopeReviewPriceBookSwapSheet(
            targetItemName = target.itemName,
            priceBook = priceBook,
            onSelect = { selectedPb ->
                onSwapPriceBookMatch(target.draftId, selectedPb)
                swapTargetItem = null
            },
            onDismiss = { swapTargetItem = null }
        )
    }
}

@Composable
private fun HeroTotalsBanner(
    summary: ScopeReviewSummary,
    onJumpToUnpriced: () -> Unit,
    onJumpToVerify: () -> Unit
) {
    val gradient = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.90f)
        )
    )
    Surface(
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scope_review_hero_totals")
    ) {
        Column(
            modifier = Modifier
                .background(gradient)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.scope_review_total_material_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.82f)
                    )
                    Text(
                        text = EstimateCalculator.formatCurrency(summary.totalMaterialCost),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.testTag("scope_review_total_material_value")
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = "${summary.includedItemCount} / ${summary.totalItemCount} Included",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Aggregated Quantity & Labor Metrics Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.12f),
                    modifier = Modifier.weight(1.25f)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Inventory2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.scope_review_total_units_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${summary.totalBilledUnits} total units",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSecondary
                        )
                        if (summary.unitQuantityBreakdown.isNotBlank()) {
                            Text(
                                text = summary.unitQuantityBreakdown,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.12f),
                    modifier = Modifier.weight(0.85f)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.scope_review_total_labor_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.82f),
                                maxLines = 1
                            )
                        }
                        Text(
                            text = "${EstimateCalculator.formatDecimal(summary.totalLaborHours)} hrs",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSecondary
                        )
                        Text(
                            text = EstimateCalculator.formatCurrency(summary.estimatedLaborCost),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f)
                        )
                    }
                }
            }

            // Actionable warning pills if any included items need pricing or site verification
            if (summary.unpricedIncludedCount > 0 || summary.verificationIncludedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (summary.unpricedIncludedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clickable(onClick = onJumpToUnpriced)
                                .testTag("scope_review_unpriced_alert")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "${summary.unpricedIncludedCount} unpriced ($0.00)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    if (summary.verificationIncludedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clickable(onClick = onJumpToVerify)
                                .testTag("scope_review_verify_alert")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "${summary.verificationIncludedCount} to verify",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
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

@Composable
private fun CategorySubtotalsSection(
    categories: List<StagedScopeCategorySummary>,
    selectedCategory: String?,
    totalMaterialCost: java.math.BigDecimal,
    totalIncludedCount: Int,
    totalBilledUnits: Int,
    onSelectCategory: (String?) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.testTag("scope_review_category_strip")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.scope_review_category_breakdown_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (selectedCategory != null) {
                Text(
                    text = "Filtered: $selectedCategory",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "cat_all") {
                val isSelected = selectedCategory == null
                CategorySubtotalCard(
                    title = "All Trades",
                    itemCountLabel = "$totalIncludedCount items • $totalBilledUnits units",
                    amountText = EstimateCalculator.formatCurrency(totalMaterialCost),
                    isSelected = isSelected,
                    hasUnpriced = false,
                    onClick = { onSelectCategory(null) }
                )
            }
            items(categories, key = { it.category }) { cat ->
                CategorySubtotalCard(
                    title = cat.category,
                    itemCountLabel = "${cat.includedCount} items • ${cat.unitSummary}",
                    amountText = EstimateCalculator.formatCurrency(cat.materialSubtotal),
                    isSelected = selectedCategory.equals(cat.category, ignoreCase = true),
                    hasUnpriced = cat.unpricedCount > 0,
                    onClick = { onSelectCategory(cat.category) }
                )
            }
        }
    }
}

@Composable
private fun CategorySubtotalCard(
    title: String,
    itemCountLabel: String,
    amountText: String,
    isSelected: Boolean,
    hasUnpriced: Boolean,
    onClick: () -> Unit
) {
    val bg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        isSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        hasUnpriced -> BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = border,
        modifier = Modifier
            .widthIn(min = 136.dp, max = 210.dp)
            .defaultMinSize(minHeight = 68.dp)
            .clickable(onClick = onClick)
            .testTag("scope_review_cat_${title.lowercase().replace(" ", "_")}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                ),
                color = fg
            )
            Text(
                text = itemCountLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompileBottomBar(
    session: PendingScopeReviewSession,
    summary: ScopeReviewSummary,
    onSelectCommitMode: (ScopeCommitMode) -> Unit,
    onCompile: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scope_review_compile_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            if (session.existingLineCount > 0 && !session.addOnly) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isAppend = session.commitMode == ScopeCommitMode.APPEND
                    val isReplace = session.commitMode == ScopeCommitMode.REPLACE

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isAppend) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (isAppend) 1.5.dp else 1.dp,
                            color = if (isAppend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onSelectCommitMode(ScopeCommitMode.APPEND) }
                            .testTag("scope_review_mode_append")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = "${stringResource(R.string.scope_review_commit_append)} (+${summary.includedItemCount})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isAppend) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isReplace) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (isReplace) 1.5.dp else 1.dp,
                            color = if (isReplace) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onSelectCommitMode(ScopeCommitMode.REPLACE) }
                            .testTag("scope_review_mode_replace")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = "${stringResource(R.string.scope_review_commit_replace)} (${session.existingLineCount})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isReplace) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            val isReplaceActive = session.existingLineCount > 0 && session.commitMode == ScopeCommitMode.REPLACE
            val formattedTotal = EstimateCalculator.formatCurrency(summary.totalMaterialCost)
            Button(
                onClick = onCompile,
                enabled = summary.includedItemCount > 0,
                shape = RoundedCornerShape(14.dp),
                colors = if (isReplaceActive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("scope_review_compile_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        summary.includedItemCount <= 0 -> stringResource(R.string.scope_review_compile_empty_cta)
                        isReplaceActive -> "Replace With ${summary.includedItemCount} Items ($formattedTotal)"
                        else -> stringResource(R.string.scope_review_compile_cta, summary.includedItemCount, formattedTotal)
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ClarifyingQuestionsCard(
    questions: List<String>,
    onSubmit: (List<Pair<String, String>>) -> Unit
) {
    val answers = remember(questions) { mutableStateListOf(*Array(questions.size) { "" }) }
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_clarifying_questions_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "A few questions to sharpen this list",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "Answer what you know and the AI will redo the takeoff. Your answers are saved to the job's scope notes. Skip any you don't know.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            questions.forEachIndexed { index, question ->
                OutlinedTextField(
                    value = answers[index],
                    onValueChange = { answers[index] = it },
                    label = { Text(question) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_question_answer_$index")
                )
            }
            Button(
                onClick = { onSubmit(questions.zip(answers.toList())) },
                enabled = answers.any { it.isNotBlank() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("ai_questions_rerun_button")
            ) {
                Text("Answer & redo takeoff")
            }
        }
    }
}

@Composable
private fun AddOnSuggestionsCard(
    suggestions: List<com.example.data.AddOnSuggestion>,
    onAdd: (Int) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_add_on_suggestions_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Suggested add-ons",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.AddOns)
            }
            suggestions.forEachIndexed { index, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.itemName,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        val priceText = if (s.estimatedUnitCost > 0.0) {
                            " • about " + EstimateCalculator.formatCurrency(s.estimatedUnitCost * s.qty)
                        } else ""
                        Text(
                            text = s.reason.ifBlank { "Optional upgrade" } + priceText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = { onAdd(index) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ai_add_on_add_$index")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
        }
    }
}
