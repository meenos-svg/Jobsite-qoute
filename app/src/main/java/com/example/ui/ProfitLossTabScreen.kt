package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.JobActuals
import com.example.domain.JobPnlRow
import com.example.domain.OverheadReceipts
import com.example.domain.PnlCostBasis
import com.example.domain.PnlDashboardSummary
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.WinRateCalculator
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
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    val jobs = remember(filteredJobRows, costBasis) { lowestMarginFirst(filteredJobRows, costBasis) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val isAdmin = state.cloudSyncState.isAdmin
    val crewCost by viewModel.crewCostPerHour.collectAsState()
    val labor by viewModel.laborEntries.collectAsState()
    val quotedHours by viewModel.estimatedLaborHoursByEstimate.collectAsState()
    val insights by viewModel.laborInsights.collectAsState()
    val laborRows = remember(labor, quotedHours, state.allEstimateSummaries) {
        val now = System.currentTimeMillis()
        labor.groupBy { it.estimateId }.mapNotNull { (estId, entries) ->
            val est = state.allEstimateSummaries.firstOrNull { it.estimate.id == estId }?.estimate ?: return@mapNotNull null
            LaborVarianceRow(
                estimateId = estId,
                title = est.projectTitle.ifBlank { est.jobAddress.ifBlank { "Untitled job" } },
                estimatedHours = quotedHours[estId] ?: 0.0,
                actualHours = entries.sumOf { it.hours(now) }
            )
        }.sortedByDescending { it.varianceHours }
    }
    val winRate = remember(state.allEstimateSummaries) {
        WinRateCalculator.calculate(
            // Time & Materials jobs started from the clock were never quoted
            state.allEstimateSummaries.filterNot { it.estimate.isTimeAndMaterials && it.itemCount == 0 }.map {
                WinRateCalculator.Quote(it.estimate.estimateStatus(), it.estimate.createdAt, it.grandTotal)
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("pnl_dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "pnl_filters") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PickButton(PnlStatusFilter.entries, state.pnlStatusFilter, ::jobsLabel, "pnl_status_filter") { viewModel.setPnlStatusFilter(it) }
                PickButton(PnlTimeframeFilter.entries, state.pnlTimeframeFilter, ::whenLabel, "pnl_timeframe") { viewModel.setPnlTimeframeFilter(it) }
                PickButton(PnlCostBasis.entries, costBasis, ::costLabel, "pnl_cost_basis") { viewModel.setPnlCostBasis(it) }
            }
        }

        item(key = "pnl_totals") { PnlTotals(summary, won = state.pnlStatusFilter == PnlStatusFilter.APPROVED_WON, darkTheme = darkTheme) }

        item(key = "pnl_jobs_header") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Jobs, lowest margin first (${jobs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("pnl_jobs_header"))
                if (selectedHealthBand != null) InputChip(
                    selected = true,
                    onClick = { viewModel.togglePnlHealthBandFilter(null) },
                    label = { Text("Only ${selectedHealthBand.label}") },
                    trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Show every job", modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("pnl_active_band_filter_chip")
                )
            }
        }
        if (jobs.isEmpty()) item(key = "pnl_empty_jobs") {
            Text(
                if (selectedHealthBand != null) "No ${selectedHealthBand.label} jobs here." else "No jobs here. Pick other jobs or a longer time at the top.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(if (showAll) jobs else jobs.take(JOBS_SHOWN), key = { it.estimate.id }) { row ->
            JobPnlCard(row, costBasis, darkTheme) { onOpenEstimate(row.estimate.id) }
        }
        if (jobs.size > JOBS_SHOWN) item(key = "pnl_show_all") {
            TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pnl_show_all_jobs")) {
                Text(if (showAll) "Show fewer" else "Show all ${jobs.size} jobs")
            }
        }

        item(key = "pnl_more") { HorizontalDivider(Modifier.padding(top = 4.dp)) }

        if (summary.timeAndMaterialsJobCount > 0) item(key = "pnl_row_tm") {
            FoldRow(
                Icons.Default.RequestQuote, "Time and material jobs",
                if (summary.totalOutstanding.signum() > 0) "${EstimateCalculator.formatCurrency(summary.totalOutstanding)} still owed" else "Nothing owed", "pnl_row_tm"
            ) { TmBillingSummaryCard(summary) }
        }
        item(key = "pnl_row_labor") {
            val over = laborRows.count { it.estimatedHours > 0.0 && it.varianceHours > 0.0 }
            FoldRow(
                Icons.Default.Schedule, "Labor hours",
                when {
                    laborRows.isEmpty() -> "No clocked hours yet"
                    over > 0 -> "$over ${if (over == 1) "job" else "jobs"} over the quoted hours"
                    else -> "No job is over its quoted hours"
                }, "pnl_row_labor"
            ) {
                LaborVsEstimateCard(rows = laborRows, hourlyRate = state.settings.hourlyLaborRate, onOpenJob = onOpenEstimate)
                LaborInsightsCard(summary = insights, isAdmin = isAdmin, onApply = { viewModel.applyLaborInsight(it.category, it.ratio) })
            }
        }
        if (summary.hasActualReceipts) item(key = "pnl_row_receipts") {
            val left = summary.totalEstimatedMaterialCost - summary.totalReceiptSpend
            FoldRow(
                Icons.AutoMirrored.Filled.ReceiptLong, "Receipts and materials",
                if (left.signum() < 0) "${EstimateCalculator.formatCurrency(left.abs())} over what was quoted" else "${EstimateCalculator.formatCurrency(left)} of materials left",
                "pnl_row_receipts"
            ) { ActualReceiptsVsBudgetCard(summary = summary, darkTheme = darkTheme) }
        }
        item(key = "pnl_row_charts") {
            FoldRow(Icons.Default.BarChart, "Charts", "By month or by job", "pnl_row_charts") {
                MonthlyOrByJobChartCard(
                    monthlySeries = summary.monthlySeries, jobRows = summary.jobRows, costBasis = costBasis, darkTheme = darkTheme, onOpenEstimate = onOpenEstimate
                )
            }
        }
        item(key = "pnl_row_win_rate") {
            FoldRow(
                Icons.Default.EmojiEvents, "Win rate",
                winRate.closeRatePct?.let { "You win $it% of the quotes that get an answer" } ?: "No quotes won or lost yet", "pnl_row_win_rate"
            ) { WinRateCard(summary = winRate) }
        }
        val clients = state.clientsSummary
        if (clients.totalClients > 0) item(key = "pnl_row_clients") {
            FoldRow(
                Icons.Default.Groups, "Clients",
                "${clients.totalClients} saved, ${clients.recurringClientsCount} with more than one job", "pnl_row_clients"
            ) {
                Text("Won from saved clients, all time: ${EstimateCalculator.formatCurrency(clients.totalLifetimeValue)}", style = MaterialTheme.typography.titleSmall)
                clients.profiles.filter { it.lifetimeValue.signum() > 0 }.sortedByDescending { it.lifetimeValue }.take(5).forEach {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(it.client.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(EstimateCalculator.formatCurrency(it.lifetimeValue), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item(key = "pnl_row_target") {
            val under = summary.displayLowMarginCount
            FoldRow(
                Icons.AutoMirrored.Filled.TrendingUp, "Target margin",
                "${EstimateCalculator.formatDecimal(targetMarginPct)}%. " + if (under == 0) "No job here is under it" else "$under ${if (under == 1) "job is" else "jobs are"} under it",
                "pnl_row_target"
            ) {
                ActiveMarginHealthDashboard(
                    summary = state.activeMarginHealth, darkTheme = darkTheme, selectedHealthBand = selectedHealthBand,
                    onToggleHealthBand = { viewModel.togglePnlHealthBandFilter(it) },
                    onSelectTargetMargin = { viewModel.setActiveMarginTargetPct(it) },
                    onSelectSort = { viewModel.setActiveMarginSort(it) },
                    onOpenEstimate = onOpenEstimate
                )
            }
        }
        if (isAdmin) {
            item(key = "pnl_row_overhead") {
                val monthly = state.cloudSyncState.monthlyOverheadCost
                FoldRow(
                    Icons.Default.Storefront, "Overhead", if (monthly > 0.0) "${EstimateCalculator.formatCurrency(monthly)} a month" else "Monthly bills and shop receipts", "pnl_row_overhead"
                ) {
                    AdminPrivateOverheadCard(
                        summary = summary, savedMonthlyOverhead = monthly, savedNotes = state.cloudSyncState.overheadNotes,
                        financialRecords = state.cloudSyncState.financialRecords, darkTheme = darkTheme,
                        onSaveOverhead = { overhead, notes -> viewModel.saveCompanyFinancialOverhead(overhead, notes) }
                    )
                    OverheadReceiptsCard(
                        receipts = remember(state.cloudSyncState.financialRecords) { OverheadReceipts.list(state.cloudSyncState.financialRecords) },
                        monthlyOverhead = monthly,
                        onAdd = { vendor, date, amount, notes -> viewModel.logOverheadReceipt(vendor, date, amount, notes) },
                        onDelete = { viewModel.deleteOverheadReceipt(it) }
                    )
                }
            }
            item(key = "pnl_row_worker_cost") {
                FoldRow(
                    Icons.Default.Engineering, "What a worker costs you",
                    if (JobActuals.knowsCrewCost(crewCost)) "${EstimateCalculator.formatCurrency(crewCost)} an hour" else "Not set", "pnl_row_worker_cost"
                ) { WorkerCostCard(crewCost, onSave = { viewModel.setCrewCostPerHour(it) }) }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

private const val JOBS_SHOWN = 5

/** The jobs making the least come first. Ones with no price yet have no margin to go by, so they're last. */
internal fun lowestMarginFirst(rows: List<JobPnlRow>, basis: PnlCostBasis): List<JobPnlRow> =
    rows.sortedWith(compareBy({ it.quotedRevenue.signum() <= 0 }, { it.marginPctFor(basis) }))

private fun jobsLabel(f: PnlStatusFilter) = when (f) {
    PnlStatusFilter.ALL -> "All jobs"
    PnlStatusFilter.APPROVED_WON -> "Won jobs"
    PnlStatusFilter.PENDING -> "Waiting on an answer"
}

private fun whenLabel(f: PnlTimeframeFilter) = when (f) {
    PnlTimeframeFilter.THIS_MONTH -> "This month"
    PnlTimeframeFilter.LAST_90_DAYS -> "Last 90 days"
    PnlTimeframeFilter.YEAR_TO_DATE -> "This year"
    PnlTimeframeFilter.ALL_TIME -> "All time"
}

private fun costLabel(b: PnlCostBasis) = if (b == PnlCostBasis.ACTUALS) "What was spent" else "As quoted"

/** Shows what's picked. Tapping it lists the choices. */
@Composable
private fun <T> PickButton(options: List<T>, selected: T, label: (T) -> String, tag: String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true }, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(start = 12.dp, end = 6.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag(tag)
        ) {
            Text(label(selected), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Change")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o ->
                DropdownMenuItem(
                    text = { Text(label(o), fontWeight = if (o == selected) FontWeight.Bold else null) },
                    onClick = { open = false; onPick(o) }, modifier = Modifier.testTag("${tag}_$i")
                )
            }
        }
    }
}

@Composable
private fun keptColor(kept: BigDecimal, isLow: Boolean, darkTheme: Boolean): Color = when {
    kept.signum() < 0 -> MaterialTheme.colorScheme.error
    isLow -> MaterialTheme.colorScheme.primary
    darkTheme -> ProfitGreenBright
    else -> ProfitGreen
}

/** Made, spent and kept. Going by the quote it's only what should happen, and the words say so. */
@Composable
private fun PnlTotals(summary: PnlDashboardSummary, won: Boolean, darkTheme: Boolean) {
    val spent = summary.costBasis == PnlCostBasis.ACTUALS
    val margin = summary.displayProfitMarginPct
    val hasRevenue = summary.totalRevenue.signum() > 0
    val color = keptColor(summary.displayNetProfit, hasRevenue && margin < summary.targetMarginPct, darkTheme)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("pnl_totals")
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TotalLine(if (spent && won) "Made" else "Quoted", summary.totalRevenue, "pnl_made")
            TotalLine(if (spent) "Spent" else "Should cost", summary.displayTotalCosts, "pnl_spent")
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (spent) "Kept" else "Should keep", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (hasRevenue) Text(String.format(Locale.US, "%.1f%% margin", margin), style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.testTag("pnl_margin"))
                }
                Text(EstimateCalculator.formatCurrency(summary.displayNetProfit), style = MonoNumberLarge, color = color, modifier = Modifier.testTag("pnl_kept"))
            }
            Text(
                listOfNotNull(
                    "Before overhead. Sales tax isn't counted.",
                    if (spent) "Jobs still going count what was quoted until they go past it." else null,
                    if (summary.missingCrewCost) (if (spent) "Clocked hours count as $0 because a worker's cost isn't set." else "Labor counts at what you charge because a worker's cost isn't set.") else null
                ).joinToString(" "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (spent && summary.overBudgetJobCount > 0) Text(
                "${summary.overBudgetJobCount} ${if (summary.overBudgetJobCount == 1) "job has" else "jobs have"} cost more than quoted.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun TotalLine(label: String, amount: BigDecimal, tag: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(EstimateCalculator.formatCurrency(amount), style = MonoNumberMedium, modifier = Modifier.testTag(tag))
    }
}

/** One job: its margin, what it was quoted at, what it costs and what's kept. Anything wrong is said in words under it. */
@Composable
private fun JobPnlCard(row: JobPnlRow, basis: PnlCostBasis, darkTheme: Boolean, onOpen: () -> Unit) {
    val spent = basis == PnlCostBasis.ACTUALS
    val priced = row.quotedRevenue.signum() > 0
    val kept = row.netProfitFor(basis)
    val color = keptColor(kept, row.isLowMarginFor(basis), darkTheme)
    val notes = listOfNotNull(
        if (row.isOverBudget) "Cost more than quoted" else null,
        if (row.isOverMaterialBudget) "Materials over by ${EstimateCalculator.formatCurrency(row.materialVariance.abs())}" else null,
        if (row.outstanding.signum() > 0) "${EstimateCalculator.formatCurrency(row.outstanding)} still owed" else null
    )
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("pnl_job_row_${row.estimate.id}")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        row.estimate.projectTitle.ifBlank { row.estimate.jobAddress.ifBlank { "Untitled job" } },
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            row.estimate.clientName.ifBlank { null }, row.status.shortLabel, if (row.isTimeAndMaterials) "Time and material" else null,
                            if (row.approvedChangeOrderCount > 0) "${row.approvedChangeOrderCount} change order${if (row.approvedChangeOrderCount == 1) "" else "s"}" else null,
                            if (row.estimate.isArchived) "Archived" else null
                        ).joinToString(", "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    if (priced) String.format(Locale.US, "%.1f%%", row.marginPctFor(basis)) else "No price",
                    style = MonoNumberMedium, color = if (priced) color else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("pnl_job_margin_${row.estimate.id}")
                )
            }
            Row {
                MetricCell(if (row.isTimeAndMaterials) "Billed" else "Quoted", EstimateCalculator.formatCurrency(row.quotedRevenue), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                MetricCell(if (spent) "Spent" else "Should cost", EstimateCalculator.formatCurrency(row.costFor(basis)), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                MetricCell(if (spent) "Kept" else "Should keep", EstimateCalculator.formatCurrency(kept), color, Modifier.weight(1f))
            }
            if (notes.isNotEmpty()) Text(notes.joinToString(". "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
