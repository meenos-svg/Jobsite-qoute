package com.example.ui

import com.example.domain.WinRateCalculator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EstimateStatus
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.JobPnlRow
import com.example.domain.MarginHealthBand
import com.example.domain.OverheadReceipts
import com.example.domain.PnlCostBasis
import com.example.domain.PnlDashboardSummary
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfitLossTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val summary = state.pnlSummary
    val costBasis = state.pnlCostBasis
    val selectedHealthBand = state.pnlHealthBandFilter
    val targetMarginPct = state.activeMarginHealth.targetMarginPct
    val darkTheme = isSystemInDarkTheme()

    val filteredJobRows = remember(summary.jobRows, selectedHealthBand, targetMarginPct, costBasis) {
        if (selectedHealthBand == null) {
            summary.jobRows
        } else {
            summary.jobRows.filter { row ->
                val band = ActiveMarginHealthCalculator.classifyHealthBand(
                    revenue = row.quotedRevenue,
                    marginPct = row.marginPctFor(costBasis),
                    targetMarginPct = targetMarginPct
                )
                band == selectedHealthBand
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("pnl_dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Status Filter + Timeframe Filters with Quoted/Actuals Toggle Pill
        item(key = "pnl_header_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.pnl_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.ProfitLoss)
                        }
                        Text(
                            text = stringResource(R.string.pnl_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${summary.jobRows.size} job(s)",
                            style = MonoNumberSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Status Filter Toggle
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val shortLabels = mapOf(
                        PnlStatusFilter.ALL to "All Estimates",
                        PnlStatusFilter.APPROVED_WON to "Approved / Won",
                        PnlStatusFilter.PENDING to "Pending"
                    )
                    PnlStatusFilter.entries.forEachIndexed { idx, filter ->
                        SegmentedButton(
                            selected = state.pnlStatusFilter == filter,
                            onClick = { viewModel.setPnlStatusFilter(filter) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = PnlStatusFilter.entries.size
                            ),
                            modifier = Modifier.testTag("pnl_status_filter_${filter.name.lowercase()}")
                        ) {
                            Text(
                                text = shortLabels[filter] ?: filter.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                // Quoted vs. Actuals Toggle Pill right alongside the Timeframe Filter Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPillToggle(
                        options = listOf(
                            PnlCostBasis.QUOTED to stringResource(R.string.pnl_cost_basis_quoted),
                            PnlCostBasis.ACTUALS to stringResource(R.string.pnl_cost_basis_actuals)
                        ),
                        selected = costBasis,
                        onSelect = { viewModel.setPnlCostBasis(it) },
                        tagPrefix = "pnl_cost_basis",
                        modifier = Modifier.testTag("pnl_cost_basis_toggle")
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(PnlTimeframeFilter.entries) { tf ->
                            FilterChip(
                                selected = state.pnlTimeframeFilter == tf,
                                onClick = { viewModel.setPnlTimeframeFilter(tf) },
                                label = { Text(tf.label, maxLines = 1) },
                                modifier = Modifier.testTag("pnl_timeframe_${tf.name.lowercase()}")
                            )
                        }
                    }
                }

                // Context Banner when viewing Actuals
                if (costBasis == PnlCostBasis.ACTUALS) {
                    val overCount = summary.overBudgetJobCount
                    val bannerBg = if (overCount > 0) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                    val bannerFg = if (overCount > 0) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    Surface(
                        color = bannerBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pnl_actuals_mode_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (overCount > 0) Icons.Default.WarningAmber else Icons.AutoMirrored.Filled.ReceiptLong,
                                contentDescription = null,
                                tint = bannerFg,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = when {
                                    overCount > 0 ->
                                        "Actuals: $overCount job(s) over budget."
                                    summary.jobRows.any { it.hasActuals } ->
                                        "Actuals: open jobs start at the budget, and receipts and clocked hours come out of it. Finished jobs count what was really spent."
                                    else ->
                                        "Actuals: no receipts or clocked hours in this range yet, so this shows the quoted costs."
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = bannerFg
                            )
                        }
                    }
                }
            }
        }

        // What the margins below count for labor, and where to set it
        if (state.cloudSyncState.isAdmin) {
            item(key = "pnl_worker_cost") {
                val crewCost by viewModel.crewCostPerHour.collectAsState()
                WorkerCostCard(crewCost, onSave = { viewModel.setCrewCostPerHour(it) })
            }
        }

        // 1. Top KPI Summary Row (dynamically reflects Quoted vs. Actuals)
        item(key = "pnl_kpi_row") {
            PnlKpiSummarySection(
                summary = summary,
                darkTheme = darkTheme
            )
        }

        // 0.9 Time & Materials billing: invoiced / collected / owed
        if (summary.timeAndMaterialsJobCount > 0) {
            item(key = "pnl_tm_billing") {
                TmBillingSummaryCard(summary = summary)
            }
        }

        // 1.0 Actual Receipts vs. Estimated Material Budget Summary (shown when any job has logged receipts)
        if (summary.hasActualReceipts) {
            item(key = "pnl_actual_receipts_card") {
                ActualReceiptsVsBudgetCard(
                    summary = summary,
                    darkTheme = darkTheme
                )
            }
        }

        // Labor: estimated vs actual clocked hours per job
        item(key = "pnl_labor_vs_estimate") {
            val labor by viewModel.laborEntries.collectAsState()
            val estHours by viewModel.estimatedLaborHoursByEstimate.collectAsState()
            val rows = remember(labor, estHours, state.allEstimateSummaries) {
                val now = System.currentTimeMillis()
                labor.groupBy { it.estimateId }.mapNotNull { (estId, entries) ->
                    val est = state.allEstimateSummaries.firstOrNull { it.estimate.id == estId }?.estimate ?: return@mapNotNull null
                    LaborVarianceRow(
                        estimateId = estId,
                        title = est.projectTitle.ifBlank { est.jobAddress.ifBlank { "Untitled job" } },
                        estimatedHours = estHours[estId] ?: 0.0,
                        actualHours = entries.sumOf { it.hours(now) }
                    )
                }.sortedByDescending { it.varianceHours }
            }
            LaborVsEstimateCard(
                rows = rows,
                hourlyRate = state.settings.hourlyLaborRate,
                onOpenJob = onOpenEstimate
            )
        }

        // Labor insights by trade (from completed jobs with clocked time)
        item(key = "pnl_labor_insights") {
            val insights by viewModel.laborInsights.collectAsState()
            LaborInsightsCard(
                summary = insights,
                isAdmin = state.cloudSyncState.isAdmin,
                onApply = { viewModel.applyLaborInsight(it.category, it.ratio) }
            )
        }

        // Win rate: quotes sent / won / denied by month
        item(key = "pnl_win_rate") {
            val winRate = remember(state.allEstimateSummaries) {
                WinRateCalculator.calculate(
                    // Time & Materials jobs started from the clock were never quoted
                    state.allEstimateSummaries.filterNot { it.estimate.isTimeAndMaterials && it.itemCount == 0 }.map {
                        WinRateCalculator.Quote(it.estimate.estimateStatus(), it.estimate.createdAt, it.grandTotal)
                    }
                )
            }
            WinRateCard(summary = winRate)
        }

        // 1a. Admin-Only Private Overhead & Financials Card with Live Break-Even Progress Bar & Tracking Graph
        if (state.cloudSyncState.isAdmin) {
            item(key = "pnl_admin_overhead_card") {
                AdminPrivateOverheadCard(
                    summary = summary,
                    savedMonthlyOverhead = state.cloudSyncState.monthlyOverheadCost,
                    savedNotes = state.cloudSyncState.overheadNotes,
                    financialRecords = state.cloudSyncState.financialRecords,
                    darkTheme = darkTheme,
                    onSaveOverhead = { overhead, notes ->
                        viewModel.saveCompanyFinancialOverhead(overhead, notes)
                    }
                )
            }
        }

        if (state.cloudSyncState.isAdmin) {
            item(key = "pnl_overhead_receipts") {
                OverheadReceiptsCard(
                    receipts = remember(state.cloudSyncState.financialRecords) { OverheadReceipts.list(state.cloudSyncState.financialRecords) },
                    monthlyOverhead = state.cloudSyncState.monthlyOverheadCost,
                    onAdd = { vendor, date, amount, notes -> viewModel.logOverheadReceipt(vendor, date, amount, notes) },
                    onDelete = { viewModel.deleteOverheadReceipt(it) }
                )
            }
        }

        // 1b. Active Estimates Projected/Actual Profit Margin Health Dashboard + Actionable Target Calculator + Clickable Donut Filter
        item(key = "pnl_active_margin_health") {
            ActiveMarginHealthDashboard(
                summary = state.activeMarginHealth,
                darkTheme = darkTheme,
                selectedHealthBand = selectedHealthBand,
                onToggleHealthBand = { viewModel.togglePnlHealthBandFilter(it) },
                onSelectTargetMargin = { viewModel.setActiveMarginTargetPct(it) },
                onSelectSort = { viewModel.setActiveMarginSort(it) },
                onOpenEstimate = onOpenEstimate
            )
        }

        // 2. Monthly / By Job Revenue vs. Costs Grouped Bar Chart + Net Profit Trend Line with Marker Labels
        item(key = "pnl_monthly_chart") {
            MonthlyOrByJobChartCard(
                monthlySeries = summary.monthlySeries,
                jobRows = summary.jobRows,
                costBasis = costBasis,
                darkTheme = darkTheme,
                onOpenEstimate = onOpenEstimate
            )
        }

        // 3. Job Breakdown Table Header + Active Donut Filter Pill
        item(key = "pnl_breakdown_header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${stringResource(R.string.pnl_breakdown_title)} (${filteredJobRows.size})",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Tap any job to open • Tap status chip to update",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (costBasis == PnlCostBasis.ACTUALS && summary.overBudgetJobCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("pnl_over_budget_alert_badge")
                            ) {
                                Text(
                                    text = "${summary.overBudgetJobCount} Over",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                        if (summary.displayLowMarginCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("pnl_low_margin_alert_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = "Low margin warning",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "${summary.displayLowMarginCount} <${summary.targetMarginPct.toInt()}%",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedHealthBand != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        InputChip(
                            selected = true,
                            onClick = { viewModel.togglePnlHealthBandFilter(null) },
                            label = {
                                Text(
                                    text = "Margin Health: ${selectedHealthBand.label}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear margin filter",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("pnl_active_band_filter_chip")
                        )
                    }
                }
            }
        }

        // 4. Job Breakdown Rows or Empty State
        if (filteredJobRows.isEmpty()) {
            item(key = "pnl_empty_jobs") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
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
                            imageVector = Icons.Default.BarChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = if (selectedHealthBand != null) {
                                "No ${selectedHealthBand.label} Jobs in This View"
                            } else {
                                "No Matching Estimates"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (selectedHealthBand != null) {
                                "Clear the ${selectedHealthBand.label} margin filter or switch status/timeframe filters above."
                            } else {
                                "Try switching the status or timeframe filter above, or mark an estimate as Accepted or Finished."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (selectedHealthBand != null) {
                            TextButton(
                                onClick = { viewModel.togglePnlHealthBandFilter(null) },
                                modifier = Modifier.testTag("pnl_empty_clear_band_filter")
                            ) {
                                Text("Show All Jobs")
                            }
                        }
                    }
                }
            }
        } else {
            items(filteredJobRows, key = { it.estimate.id }) { row ->
                JobPnlBreakdownCard(
                    row = row,
                    costBasis = costBasis,
                    darkTheme = darkTheme,
                    onOpenEstimate = { onOpenEstimate(row.estimate.id) },
                    onUpdateStatus = { newStatus ->
                        viewModel.updateEstimateStatus(row.estimate.id, newStatus)
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun PnlKpiSummarySection(
    summary: PnlDashboardSummary,
    darkTheme: Boolean
) {
    val activeCosts = summary.displayTotalCosts
    val activeNetProfit = summary.displayNetProfit
    val activeMarginPct = summary.displayProfitMarginPct
    val isActuals = summary.costBasis == PnlCostBasis.ACTUALS

    val profitBg = when {
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < 10.0 ->
            MaterialTheme.colorScheme.errorContainer
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < summary.targetMarginPct ->
            MaterialTheme.colorScheme.primaryContainer
        else -> if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    }
    val profitFg = when {
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < 10.0 ->
            MaterialTheme.colorScheme.onErrorContainer
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < summary.targetMarginPct ->
            MaterialTheme.colorScheme.onPrimaryContainer
        else -> if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    }
    val profitAccent = when {
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < 10.0 ->
            MaterialTheme.colorScheme.error
        summary.totalRevenue > BigDecimal.ZERO && activeMarginPct < summary.targetMarginPct ->
            MaterialTheme.colorScheme.primary
        else -> if (darkTheme) ProfitGreenBright else ProfitGreen
    }

    val costsTitle = if (isActuals) "Actual Costs" else stringResource(R.string.pnl_kpi_costs)
    val costsSubtitle = if (isActuals) {
        if (summary.overBudgetJobCount > 0) "${summary.overBudgetJobCount} job(s) over budget"
        else "Receipts + labor"
    } else {
        "Materials + labor"
    }
    val costsValueColor = if (isActuals && summary.overBudgetJobCount > 0) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val costsBorderColor = if (isActuals && summary.overBudgetJobCount > 0) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val isCompactPhone = maxWidth < 460.dp

        if (isCompactPhone) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiMetricCard(
                        title = stringResource(R.string.pnl_kpi_revenue),
                        value = EstimateCalculator.formatCurrency(summary.totalRevenue),
                        subtitle = "Pre-tax quoted",
                        containerColor = MaterialTheme.colorScheme.surface,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        testTag = "pnl_kpi_revenue_card",
                        modifier = Modifier.weight(1f)
                    )
                    KpiMetricCard(
                        title = costsTitle,
                        value = EstimateCalculator.formatCurrency(activeCosts),
                        subtitle = costsSubtitle,
                        containerColor = MaterialTheme.colorScheme.surface,
                        borderColor = costsBorderColor,
                        valueColor = costsValueColor,
                        testTag = "pnl_kpi_costs_card",
                        modifier = Modifier.weight(1f)
                    )
                }
                NetProfitHighlightCard(
                    label = if (isActuals) "ACTUAL NET PROFIT" else stringResource(R.string.pnl_kpi_net_profit).uppercase(),
                    netProfit = activeNetProfit,
                    marginPct = activeMarginPct,
                    containerColor = profitBg,
                    contentColor = profitFg,
                    accentColor = profitAccent,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    title = stringResource(R.string.pnl_kpi_revenue),
                    value = EstimateCalculator.formatCurrency(summary.totalRevenue),
                    subtitle = "Pre-tax quoted",
                    containerColor = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    testTag = "pnl_kpi_revenue_card",
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = costsTitle,
                    value = EstimateCalculator.formatCurrency(activeCosts),
                    subtitle = costsSubtitle,
                    containerColor = MaterialTheme.colorScheme.surface,
                    borderColor = costsBorderColor,
                    valueColor = costsValueColor,
                    testTag = "pnl_kpi_costs_card",
                    modifier = Modifier.weight(1f)
                )
                NetProfitHighlightCard(
                    label = if (isActuals) "ACTUAL NET PROFIT" else stringResource(R.string.pnl_kpi_net_profit).uppercase(),
                    netProfit = activeNetProfit,
                    marginPct = activeMarginPct,
                    containerColor = profitBg,
                    contentColor = profitFg,
                    accentColor = profitAccent,
                    modifier = Modifier.weight(1.15f)
                )
            }
        }
    }
}

@Composable
private fun KpiMetricCard(
    title: String,
    value: String,
    subtitle: String,
    containerColor: Color,
    borderColor: Color,
    valueColor: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NetProfitHighlightCard(
    label: String,
    netProfit: BigDecimal,
    marginPct: Double,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.55f)),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.testTag("pnl_kpi_profit_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = contentColor
                    )
                }
                Text(
                    text = EstimateCalculator.formatCurrency(netProfit),
                    style = MonoNumberLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                color = accentColor,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("pnl_avg_margin_badge")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f%%", marginPct),
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = "AVG MARGIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }
        }
    }
}

@Composable
private fun JobPnlBreakdownCard(
    row: JobPnlRow,
    costBasis: PnlCostBasis,
    darkTheme: Boolean,
    onOpenEstimate: () -> Unit,
    onUpdateStatus: (EstimateStatus) -> Unit
) {
    val isActuals = costBasis == PnlCostBasis.ACTUALS
    val displayCost = row.costFor(costBasis)
    val displayProfit = row.netProfitFor(costBasis)
    val displayMarginPct = row.marginPctFor(costBasis)
    val isLow = row.isLowMarginFor(costBasis)
    val isCritical = row.isCriticalMarginFor(costBasis)
    val highlightOverBudget = isActuals && row.isOverBudget

    val (marginBg, marginFg, borderColor) = when {
        highlightOverBudget || isCritical -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
        )
        isLow -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        )
        else -> Triple(
            if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer,
            if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer,
            MaterialTheme.colorScheme.outlineVariant
        )
    }

    val dateLabel = remember(row.estimate.createdAt) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(row.estimate.createdAt))
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlightOverBudget) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (highlightOverBudget || isLow) 1.5.dp else 1.dp,
            color = borderColor
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenEstimate)
            .testTag("pnl_job_row_${row.estimate.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Job Name + Client/Date + Interactive Status Chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = row.estimate.projectTitle.ifBlank { "Untitled Estimate #${row.estimate.id}" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (highlightOverBudget) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.testTag("pnl_job_over_budget_badge_${row.estimate.id}")
                            ) {
                                Text(
                                    text = "OVER BUDGET",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (row.isTimeAndMaterials) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = if (row.outstanding.signum() > 0) {
                                        "T&M · owed ${EstimateCalculator.formatCurrency(row.outstanding)}"
                                    } else if (row.invoiceCount == 0) "T&M · not invoiced" else "T&M · paid",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (row.estimate.isArchived) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Archive,
                                        contentDescription = "Archived",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "Archived",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = listOf(
                            row.estimate.clientName.ifBlank { "No client" },
                            "${row.itemCount} item(s)",
                            dateLabel
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (row.approvedChangeOrderCount > 0) {
                        val coBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
                        val coFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
                        Surface(
                            color = coBg,
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.testTag("pnl_job_co_badge_${row.estimate.id}")
                        ) {
                            Text(
                                text = "+${row.approvedChangeOrderCount} Approved CO (${EstimateCalculator.formatCurrency(row.approvedChangeOrderRevenue)} rev)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = coFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                EstimateStatusDropdownChip(
                    status = row.status,
                    onSelectStatus = onUpdateStatus,
                    testTag = "pnl_status_chip_${row.estimate.id}"
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // Bottom 4-Column Financial Breakdown Strip (switches dynamically between Quoted and Actuals)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetricCell(
                    label = "Quoted",
                    value = EstimateCalculator.formatCurrency(row.quotedRevenue),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = if (isActuals && row.hasActuals) "Actual Cost" else "Est. Cost",
                    value = EstimateCalculator.formatCurrency(displayCost),
                    valueColor = if (highlightOverBudget) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = if (isActuals && row.hasActuals) "Actual Profit" else "Net Profit",
                    value = EstimateCalculator.formatCurrency(displayProfit),
                    valueColor = when {
                        displayProfit < BigDecimal.ZERO -> MaterialTheme.colorScheme.error
                        isLow -> MaterialTheme.colorScheme.primary
                        else -> if (darkTheme) ProfitGreenBright else ProfitGreen
                    },
                    modifier = Modifier.weight(1f)
                )
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.weight(0.85f)
                ) {
                    Text(
                        text = "Margin",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = marginBg,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .testTag("pnl_margin_badge_${row.estimate.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (isLow || highlightOverBudget) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = if (highlightOverBudget) "Over budget warning" else "Margin under your target",
                                    tint = marginFg,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = String.format(Locale.US, "%.1f%%", displayMarginPct),
                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                color = marginFg
                            )
                        }
                    }
                }
            }

            if (row.hasReceipts) {
                val actualProfitColor = when {
                    row.actualNetProfit < BigDecimal.ZERO -> MaterialTheme.colorScheme.error
                    row.actualMarginPct < row.targetMarginPct -> MaterialTheme.colorScheme.primary
                    else -> if (darkTheme) ProfitGreenBright else ProfitGreen
                }
                val varianceBg = if (row.isOverMaterialBudget) {
                    MaterialTheme.colorScheme.errorContainer
                } else if (darkTheme) {
                    ProfitGreenDarkContainer
                } else {
                    ProfitGreenContainer
                }
                val varianceFg = if (row.isOverMaterialBudget) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else if (darkTheme) {
                    ProfitGreenOnDarkContainer
                } else {
                    ProfitGreenOnContainer
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pnl_job_actual_receipts_${row.estimate.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Logged Receipts (${row.receiptCount})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = EstimateCalculator.formatCurrency(row.actualReceiptSpend),
                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = varianceBg,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = if (row.isOverMaterialBudget) {
                                            "Over mat. by ${EstimateCalculator.formatCurrency(row.materialVariance.abs())}"
                                        } else {
                                            "${EstimateCalculator.formatCurrency(row.materialVariance)} of materials left"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = varianceFg,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (isActuals) "Quoted Profit" else "Actual Profit",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isActuals) {
                                    "${EstimateCalculator.formatCurrency(row.netProfit)} (${String.format(Locale.US, "%.1f%%", row.marginPct)})"
                                } else {
                                    "${EstimateCalculator.formatCurrency(row.actualNetProfit)} (${String.format(Locale.US, "%.1f%%", row.actualMarginPct)})"
                                },
                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isActuals) MaterialTheme.colorScheme.onSurfaceVariant else actualProfitColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActualReceiptsVsBudgetCard(
    summary: PnlDashboardSummary,
    darkTheme: Boolean
) {
    val matVariance = summary.totalEstimatedMaterialCost - summary.totalReceiptSpend
    val isOverMatBudget = matVariance < BigDecimal.ZERO
    val actualProfitColor = when {
        summary.actualNetProfit < BigDecimal.ZERO -> MaterialTheme.colorScheme.error
        summary.actualProfitMarginPct < summary.targetMarginPct -> MaterialTheme.colorScheme.primary
        else -> if (darkTheme) ProfitGreenBright else ProfitGreen
    }
    val varianceBg = if (isOverMatBudget) {
        MaterialTheme.colorScheme.errorContainer
    } else if (darkTheme) {
        ProfitGreenDarkContainer
    } else {
        ProfitGreenContainer
    }
    val varianceFg = if (isOverMatBudget) {
        MaterialTheme.colorScheme.onErrorContainer
    } else if (darkTheme) {
        ProfitGreenOnDarkContainer
    } else {
        ProfitGreenOnContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pnl_actual_receipts_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Actual Receipts vs. Material Budget",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.ReceiptsVsBudget)
                        }
                        Text(
                            text = "${summary.totalReceiptsCount} receipt(s) tracked across matching jobs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = varianceBg,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (isOverMatBudget) {
                            "Over ${EstimateCalculator.formatCurrency(matVariance.abs())}"
                        } else {
                            "Saved ${EstimateCalculator.formatCurrency(matVariance.abs())}"
                        },
                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                        color = varianceFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricCell(
                    label = "Logged Receipts",
                    value = EstimateCalculator.formatCurrency(summary.totalReceiptSpend),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "Budgeted Mat.",
                    value = EstimateCalculator.formatCurrency(summary.totalEstimatedMaterialCost),
                    valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "Actual Profit",
                    value = "${EstimateCalculator.formatCurrency(summary.actualNetProfit)} (${String.format(Locale.US, "%.1f%%", summary.actualProfitMarginPct)})",
                    valueColor = actualProfitColor,
                    modifier = Modifier.weight(1.25f)
                )
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TmBillingSummaryCard(summary: PnlDashboardSummary) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Time & Materials billing (${summary.timeAndMaterialsJobCount} job${if (summary.timeAndMaterialsJobCount == 1) "" else "s"})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.TmBilling)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    "Invoiced" to summary.totalInvoiced,
                    "Collected" to summary.totalCollected,
                    "Owed" to summary.totalOutstanding
                ).forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            EstimateCalculator.formatCurrency(value),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (label == "Owed" && value.signum() > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            Text(
                "For T&M jobs, revenue is what you invoiced (before tax) plus approved change orders. Cost is receipts plus clocked hours × crew cost.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
