package com.example.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.ActiveEstimateMarginPoint
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.ActiveMarginHealthSummary
import com.example.domain.ActiveMarginSort
import com.example.domain.EstimateCalculator
import com.example.domain.MarginHealthBand
import com.example.domain.PnlCostBasis
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberBright
import com.example.ui.theme.VerifiedTeal
import com.example.ui.theme.VerifiedTealLight
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/**
 * Interactive Projected / Actual Profit Margin visualization dashboard for active (non-archived) estimates.
 *
 * Includes:
 * 1. Adjustable target profit margin benchmark line & sort controls.
 * 2. Interactive vertical Margin % bar chart per active job with distinct short X-axis labels,
 *    dashed target reference line, color-coded health bands, over-budget badges in Actuals mode,
 *    and an actionable Target Margin Dollar Adjustment Calculator + Open Quote jump button.
 * 3. Active pipeline margin health donut with clickable Healthy / Watch / At Risk rows that filter
 *    the Job Breakdown list below.
 */
@Composable
fun ActiveMarginHealthDashboard(
    summary: ActiveMarginHealthSummary,
    darkTheme: Boolean,
    selectedHealthBand: MarginHealthBand?,
    onToggleHealthBand: (MarginHealthBand?) -> Unit,
    onSelectTargetMargin: (Double) -> Unit,
    onSelectSort: (ActiveMarginSort) -> Unit,
    onOpenEstimate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val healthyColor = if (darkTheme) ProfitGreenBright else ProfitGreen
    val watchColor = if (darkTheme) SafetyAmberBright else SafetyAmber
    val atRiskColor = MaterialTheme.colorScheme.error
    val unpricedColor = MaterialTheme.colorScheme.outline
    val avgLineColor = if (darkTheme) VerifiedTealLight else VerifiedTeal

    val (healthBg, healthFg) = when {
        summary.pricedJobCount == 0 ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        summary.atRiskCount > 0 && summary.weightedAvgMarginPct < 15.0 ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        summary.weightedAvgMarginPct >= summary.targetMarginPct && summary.atRiskCount == 0 ->
            (if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer) to
                (if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer)
        else ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }

    var selectedEstimateId by remember(summary.points) {
        mutableLongStateOf(summary.points.firstOrNull()?.estimateId ?: -1L)
    }
    var remediationEstimateId by remember { mutableStateOf<Long?>(null) }
    val selectedPoint = summary.points.firstOrNull { it.estimateId == selectedEstimateId }
        ?: summary.points.firstOrNull()
    val remediationPoint = remediationEstimateId?.let { targetId ->
        summary.points.firstOrNull { it.estimateId == targetId }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_margin_health_dashboard_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + Overall Health Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (summary.costBasis == PnlCostBasis.ACTUALS) {
                                "Actual Profit Margins"
                            } else {
                                stringResource(R.string.margin_dash_title)
                            },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.MarginHealth)
                        }
                        Text(
                            text = stringResource(R.string.margin_dash_subtitle, summary.activeJobCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = healthBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("margin_dash_health_badge")
                ) {
                    Text(
                        text = summary.overallHealthLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = healthFg,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }

            // Interactive Target Benchmark Selector + Sort Row
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Target:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(ActiveMarginHealthCalculator.TARGET_PRESETS) { preset ->
                            val isSelected = kotlin.math.abs(summary.targetMarginPct - preset) < 0.1
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectTargetMargin(preset) },
                                label = { Text("${preset.toInt()}%") },
                                modifier = Modifier.testTag("margin_target_preset_${preset.toInt()}")
                            )
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(ActiveMarginSort.entries) { sort ->
                        FilterChip(
                            selected = summary.sortMode == sort,
                            onClick = { onSelectSort(sort) },
                            label = { Text(sort.label) },
                            modifier = Modifier.testTag("margin_sort_${sort.name.lowercase()}")
                        )
                    }
                }
            }

            if (summary.points.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No active estimates yet. Create an active estimate with line items to visualize projected profit margins.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 24.dp, horizontal = 16.dp)
                    )
                }
            } else {
                // Legend Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MarginLegendPill(color = healthyColor, label = "≥${summary.targetMarginPct.toInt()}%")
                    if (summary.targetMarginPct > 15.0) MarginLegendPill(color = watchColor, label = "15–${summary.targetMarginPct.toInt()}%")
                    MarginLegendPill(color = atRiskColor, label = "<15%")
                    MarginLegendLine(color = avgLineColor, label = "Target Line")
                }

                // Interactive Projected Profit Margin % Bar Chart
                ProjectedMarginBarChart(
                    points = summary.points,
                    costBasis = summary.costBasis,
                    targetMarginPct = summary.targetMarginPct,
                    weightedAvgMarginPct = summary.weightedAvgMarginPct,
                    selectedEstimateId = selectedPoint?.estimateId ?: -1L,
                    healthyColor = healthyColor,
                    watchColor = watchColor,
                    atRiskColor = atRiskColor,
                    unpricedColor = unpricedColor,
                    targetLineColor = avgLineColor,
                    onSelectEstimate = { selectedEstimateId = it }
                )

                // Interactive Actionable Target Calculator & Inspection Card for Selected Bar
                if (selectedPoint != null) {
                    SelectedEstimateMarginTooltip(
                        point = selectedPoint,
                        costBasis = summary.costBasis,
                        targetMarginPct = summary.targetMarginPct,
                        healthyColor = healthyColor,
                        watchColor = watchColor,
                        atRiskColor = atRiskColor,
                        unpricedColor = unpricedColor,
                        darkTheme = darkTheme,
                        onOpenEstimate = { onOpenEstimate(selectedPoint.estimateId) },
                        onShowRemediationInfo = { remediationEstimateId = selectedPoint.estimateId }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Financial Health Donut + Clickable Band Filters
                ActiveMarginDonutSection(
                    summary = summary,
                    selectedHealthBand = selectedHealthBand,
                    onToggleHealthBand = onToggleHealthBand,
                    healthyColor = healthyColor,
                    watchColor = watchColor,
                    atRiskColor = atRiskColor,
                    unpricedColor = unpricedColor,
                    onOpenEstimate = onOpenEstimate
                )
            }
        }
    }

    if (remediationPoint != null) {
        MarginRemediationBottomSheet(
            point = remediationPoint,
            costBasis = summary.costBasis,
            targetMarginPct = summary.targetMarginPct,
            onDismiss = { remediationEstimateId = null },
            onEditQuote = {
                val targetId = remediationPoint.estimateId
                remediationEstimateId = null
                onOpenEstimate(targetId)
            }
        )
    }
}

@Composable
private fun ProjectedMarginBarChart(
    points: List<ActiveEstimateMarginPoint>,
    costBasis: PnlCostBasis,
    targetMarginPct: Double,
    weightedAvgMarginPct: Double,
    selectedEstimateId: Long,
    healthyColor: Color,
    watchColor: Color,
    atRiskColor: Color,
    unpricedColor: Color,
    targetLineColor: Color,
    onSelectEstimate: (Long) -> Unit
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val highlightBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
    val density = LocalDensity.current

    val yAxisPaint = remember(axisTextColor, density) {
        Paint().apply {
            color = axisTextColor.toArgb()
            textSize = with(density) { 10.dp.toPx() }
            isAntiAlias = true
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
    }
    val xLabelPaint = remember(axisTextColor, density) {
        Paint().apply {
            color = axisTextColor.toArgb()
            textSize = with(density) { 9.5.dp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val valueLabelPaint = remember(axisTextColor, density) {
        Paint().apply {
            color = axisTextColor.toArgb()
            textSize = with(density) { 10.dp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    val targetLabelPaint = remember(targetLineColor, density) {
        Paint().apply {
            color = targetLineColor.toArgb()
            textSize = with(density) { 9.5.dp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }

    val maxBarPct = points.maxOfOrNull { it.projectedMarginPct } ?: 0.0
    val yMaxPct = (ceil(max(max(maxBarPct, targetMarginPct), weightedAvgMarginPct) / 10.0) * 10.0 + 10.0)
        .coerceIn(40.0, 100.0)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val minChartWidth = (points.size * 80).dp + 56.dp
        val chartWidth = if (points.size > 4 && minChartWidth > maxWidth) minChartWidth else maxWidth
        val scrollState = rememberScrollState()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
        ) {
            Canvas(
                modifier = Modifier
                    .width(chartWidth)
                    .height(228.dp)
                    .testTag("active_margin_bar_chart_canvas")
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            val leftPad = 42.dp.toPx()
                            val rightPad = 14.dp.toPx()
                            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                            val relX = (offset.x - leftPad).coerceIn(0f, plotW - 1f)
                            val idx = ((relX / plotW) * points.size).toInt()
                                .coerceIn(0, points.lastIndex)
                            onSelectEstimate(points[idx].estimateId)
                        }
                    }
            ) {
                val leftPad = 42.dp.toPx()
                val rightPad = 14.dp.toPx()
                val topPad = 26.dp.toPx()
                val bottomPad = 30.dp.toPx()

                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                fun yForPct(pct: Double): Float {
                    val clamped = pct.coerceIn(0.0, yMaxPct)
                    val norm = (clamped / yMaxPct).toFloat()
                    return topPad + plotH * (1f - norm)
                }

                val baselineY = yForPct(0.0)

                // Y-Axis Gridlines (0%, 25%, 50%, 75%, 100% of yMaxPct)
                val gridSteps = 4
                for (step in 0..gridSteps) {
                    val frac = step.toFloat() / gridSteps.toFloat()
                    val pctVal = yMaxPct * (1.0 - frac)
                    val y = topPad + plotH * frac
                    drawLine(
                        color = gridColor.copy(alpha = 0.65f),
                        start = Offset(leftPad, y),
                        end = Offset(leftPad + plotW, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = if (step == gridSteps) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        "${pctVal.toInt()}%",
                        4.dp.toPx(),
                        y + 4.dp.toPx(),
                        yAxisPaint
                    )
                }

                // Draw each active estimate's margin bar with capped width & distinct short X-axis label
                val slotW = plotW / points.size.coerceAtLeast(1)
                val barW = (slotW * 0.54f).coerceIn(18.dp.toPx(), 42.dp.toPx())
                val highlightW = kotlin.math.min((slotW - 6.dp.toPx()).coerceAtLeast(1f), 78.dp.toPx())
                val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                points.forEachIndexed { idx, pt ->
                    val slotLeft = leftPad + idx * slotW
                    val centerX = slotLeft + slotW / 2f
                    val isSelected = pt.estimateId == selectedEstimateId

                    if (isSelected) {
                        drawRoundRect(
                            color = highlightBg,
                            topLeft = Offset(centerX - highlightW / 2f, topPad - 6.dp.toPx()),
                            size = Size(highlightW, plotH + 8.dp.toPx()),
                            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                        )
                    }

                    val barColor = when (pt.healthBand) {
                        MarginHealthBand.HEALTHY -> healthyColor
                        MarginHealthBand.WATCH -> watchColor
                        MarginHealthBand.AT_RISK -> atRiskColor
                        MarginHealthBand.UNPRICED -> unpricedColor
                    }

                    val barTop = if (pt.healthBand == MarginHealthBand.UNPRICED) {
                        baselineY - 6.dp.toPx()
                    } else {
                        yForPct(pt.projectedMarginPct)
                    }
                    val barH = (baselineY - barTop).coerceAtLeast(4.dp.toPx())

                    drawRoundRect(
                        color = if (isSelected) barColor else barColor.copy(alpha = 0.85f),
                        topLeft = Offset(centerX - barW / 2f, barTop),
                        size = Size(barW, barH),
                        cornerRadius = corner
                    )

                    // Over-budget warning dot on top of bar in Actuals mode
                    if (costBasis == PnlCostBasis.ACTUALS && pt.isOverBudget) {
                        drawCircle(
                            color = atRiskColor,
                            radius = 3.5.dp.toPx(),
                            center = Offset(centerX + barW / 2f - 2.dp.toPx(), (barTop + 3.dp.toPx()).coerceAtMost(baselineY - 4.dp.toPx()))
                        )
                    }

                    // Data label above bar
                    val barText = if (pt.healthBand == MarginHealthBand.UNPRICED) {
                        "--"
                    } else {
                        String.format(Locale.US, "%.1f%%", pt.projectedMarginPct)
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        barText,
                        centerX,
                        (barTop - 6.dp.toPx()).coerceAtLeast(13.dp.toPx()),
                        valueLabelPaint
                    )

                    // Distinct short X-axis label (disambiguated so identical prefixes never collide)
                    drawContext.canvas.nativeCanvas.drawText(
                        pt.shortLabel,
                        centerX,
                        size.height - 8.dp.toPx(),
                        xLabelPaint
                    )
                }

                // Dashed Horizontal Target Benchmark Reference Line
                val targetY = yForPct(targetMarginPct)
                drawLine(
                    color = targetLineColor,
                    start = Offset(leftPad, targetY),
                    end = Offset(leftPad + plotW, targetY),
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "TARGET ${targetMarginPct.toInt()}%",
                    leftPad + plotW - 2.dp.toPx(),
                    (targetY - 5.dp.toPx()).coerceAtLeast(13.dp.toPx()),
                    targetLabelPaint
                )
            }
        }
    }
}

@Composable
private fun SelectedEstimateMarginTooltip(
    point: ActiveEstimateMarginPoint,
    costBasis: PnlCostBasis,
    targetMarginPct: Double,
    healthyColor: Color,
    watchColor: Color,
    atRiskColor: Color,
    unpricedColor: Color,
    darkTheme: Boolean,
    onOpenEstimate: () -> Unit,
    onShowRemediationInfo: () -> Unit
) {
    val accentColor = when (point.healthBand) {
        MarginHealthBand.HEALTHY -> healthyColor
        MarginHealthBand.WATCH -> watchColor
        MarginHealthBand.AT_RISK -> atRiskColor
        MarginHealthBand.UNPRICED -> unpricedColor
    }
    val deltaText = when {
        point.healthBand == MarginHealthBand.UNPRICED -> "No priced line items yet"
        point.varianceFromTargetPct >= 0.0 ->
            String.format(Locale.US, "+%.1f%% above %d%% target", point.varianceFromTargetPct, targetMarginPct.toInt())
        else ->
            String.format(Locale.US, "%.1f%% vs %d%% target", point.varianceFromTargetPct, targetMarginPct.toInt())
    }

    val totalRevD = point.quotedRevenue.toDouble().coerceAtLeast(0.0)
    val matShare = if (totalRevD > 0.0) (point.materialCost.toDouble() / totalRevD).toFloat().coerceIn(0f, 1f) else 0f
    val laborShare = if (totalRevD > 0.0) (point.laborCost.toDouble() / totalRevD).toFloat().coerceIn(0f, 1f - matShare) else 0f
    val profitShare = if (totalRevD > 0.0) (1f - matShare - laborShare).coerceIn(0f, 1f) else 0f

    val needsAdd = point.healthBand != MarginHealthBand.UNPRICED && point.revenueAdjustmentToHitTarget > BigDecimal.ZERO
    val showRemediationInfo = point.healthBand == MarginHealthBand.AT_RISK ||
        point.healthBand == MarginHealthBand.WATCH ||
        needsAdd
    val actionBannerBg = when {
        point.healthBand == MarginHealthBand.UNPRICED -> MaterialTheme.colorScheme.secondaryContainer
        needsAdd -> if (point.healthBand == MarginHealthBand.AT_RISK) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
        else -> if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    }
    val actionBannerFg = when {
        point.healthBand == MarginHealthBand.UNPRICED -> MaterialTheme.colorScheme.onSecondaryContainer
        needsAdd -> if (point.healthBand == MarginHealthBand.AT_RISK) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
        else -> if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    }

    val actionHeadline = when {
        point.healthBand == MarginHealthBand.UNPRICED ->
            "Add line items to calculate ${targetMarginPct.toInt()}% target"
        needsAdd ->
            "Add +${EstimateCalculator.formatCurrency(point.revenueAdjustmentToHitTarget)} to hit ${targetMarginPct.toInt()}% target"
        else -> {
            val cushion = point.revenueAdjustmentToHitTarget.abs()
            "Hits ${targetMarginPct.toInt()}% target (+${EstimateCalculator.formatCurrency(cushion)} cushion)"
        }
    }
    val actionSubtext = when {
        point.healthBand == MarginHealthBand.UNPRICED -> "Jump to Quote tab to price scope"
        needsAdd -> "Target pre-tax quote: ${EstimateCalculator.formatCurrency(point.requiredRevenueForTarget)}"
        else -> "Current pre-tax quote: ${EstimateCalculator.formatCurrency(point.quotedRevenue)}"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (costBasis == PnlCostBasis.ACTUALS && point.isOverBudget) 1.5.dp else 1.dp,
            color = if (costBasis == PnlCostBasis.ACTUALS && point.isOverBudget) atRiskColor else accentColor.copy(alpha = 0.55f)
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_margin_selected_tooltip")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top title + status + non-shifting info button + over-budget badge
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = point.jobTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = accentColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = if (showRemediationInfo) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.margin_remediation_info_cd),
                                    onClick = onShowRemediationInfo
                                )
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = point.healthBand.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (showRemediationInfo) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.14f))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.margin_remediation_info_cd),
                                    onClick = onShowRemediationInfo
                                )
                                .testTag("margin_health_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = stringResource(R.string.margin_remediation_info_cd),
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (costBasis == PnlCostBasis.ACTUALS && point.isOverBudget) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("margin_tooltip_over_budget_badge")
                        ) {
                            Text(
                                text = "Over +${EstimateCalculator.formatCurrency(point.overBudgetAmount)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = listOfNotNull(
                        point.clientName.ifBlank { null },
                        point.status.label,
                        deltaText
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Actionable Margin Target Calculator Banner + Direct Jump to Quote Tab Button
            Surface(
                color = actionBannerBg,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("margin_target_calculator_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (needsAdd) Icons.AutoMirrored.Filled.TrendingUp else Icons.Default.CheckCircleOutline,
                            contentDescription = null,
                            tint = actionBannerFg,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = actionHeadline,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = actionBannerFg,
                                modifier = Modifier.testTag("margin_target_adjustment_text")
                            )
                            Text(
                                text = actionSubtext,
                                style = MaterialTheme.typography.labelSmall,
                                color = actionBannerFg.copy(alpha = 0.85f)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenEstimate,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(38.dp)
                            .testTag("margin_tooltip_open_estimate_button")
                    ) {
                        Text(
                            text = stringResource(R.string.pnl_open_quote_cta),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Open job quote",
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // Proportional Revenue Composition Bar (Materials | Labor | Profit)
            if (totalRevD > 0.0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (matShare > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(matShare)
                                .height(10.dp)
                                .background(
                                    if (costBasis == PnlCostBasis.ACTUALS && point.isOverBudget) atRiskColor
                                    else MaterialTheme.colorScheme.secondary
                                )
                        )
                    }
                    if (laborShare > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(laborShare)
                                .height(10.dp)
                                .background(MaterialTheme.colorScheme.outline)
                        )
                    }
                    if (profitShare > 0.01f) {
                        Box(
                            modifier = Modifier
                                .weight(profitShare)
                                .height(10.dp)
                                .background(accentColor)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TooltipMetricCol(
                    label = if (costBasis == PnlCostBasis.ACTUALS && point.hasActualReceipts) "Receipts" else "Materials",
                    value = EstimateCalculator.formatCurrency(point.materialCost),
                    color = if (costBasis == PnlCostBasis.ACTUALS && point.isOverBudget) atRiskColor else MaterialTheme.colorScheme.onSurface
                )
                TooltipMetricCol(
                    label = "Labor",
                    value = EstimateCalculator.formatCurrency(point.laborCost),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TooltipMetricCol(
                    label = if (costBasis == PnlCostBasis.ACTUALS) "Actual Profit" else "Projected Profit",
                    value = EstimateCalculator.formatCurrency(point.projectedProfit),
                    color = accentColor
                )
                TooltipMetricCol(
                    label = "Margin",
                    value = if (point.healthBand == MarginHealthBand.UNPRICED) "--"
                    else String.format(Locale.US, "%.1f%%", point.projectedMarginPct),
                    color = accentColor,
                    alignEnd = true
                )
            }
        }
    }
}

@Composable
private fun ActiveMarginDonutSection(
    summary: ActiveMarginHealthSummary,
    selectedHealthBand: MarginHealthBand?,
    onToggleHealthBand: (MarginHealthBand?) -> Unit,
    healthyColor: Color,
    watchColor: Color,
    atRiskColor: Color,
    unpricedColor: Color,
    onOpenEstimate: (Long) -> Unit
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val total = summary.activeJobCount.coerceAtLeast(1).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.margin_dash_distribution_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = if (selectedHealthBand != null) {
                        "Filtering Job Breakdown by ${selectedHealthBand.label} • Tap again to reset"
                    } else {
                        "Tap Healthy, Watch, or At Risk to filter Job Breakdown below"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectedHealthBand != null) {
                TextButton(
                    onClick = { onToggleHealthBand(null) },
                    modifier = Modifier.testTag("donut_clear_band_filter_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear health filter",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text("All")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Native Canvas Financial Health Donut Chart
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(116.dp)
                    .testTag("active_margin_donut_chart")
            ) {
                Canvas(modifier = Modifier.size(116.dp)) {
                    val strokePx = 15.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(inset, inset)

                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx)
                    )

                    val segments = listOf(
                        Triple(MarginHealthBand.HEALTHY, summary.healthyCount, healthyColor),
                        Triple(MarginHealthBand.WATCH, summary.watchCount, watchColor),
                        Triple(MarginHealthBand.AT_RISK, summary.atRiskCount, atRiskColor),
                        Triple(MarginHealthBand.UNPRICED, summary.unpricedCount, unpricedColor)
                    ).filter { it.second > 0 }

                    var startAngle = -90f
                    val gapDegrees = if (segments.size > 1) 3f else 0f
                    segments.forEach { (band, count, color) ->
                        val rawSweep = (count.toFloat() / total) * 360f
                        val sweep = (rawSweep - gapDegrees).coerceAtLeast(2f)
                        val arcColor = if (selectedHealthBand == null || selectedHealthBand == band) {
                            color
                        } else {
                            color.copy(alpha = 0.25f)
                        }
                        drawArc(
                            color = arcColor,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                        )
                        startAngle += rawSweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = String.format(Locale.US, "%.1f%%", summary.weightedAvgMarginPct),
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "WEIGHTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Clickable Health Band Filter Rows
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HealthBandFilterRow(
                    icon = Icons.Default.CheckCircleOutline,
                    label = "Healthy (≥${summary.targetMarginPct.toInt()}%)",
                    count = summary.healthyCount,
                    total = summary.activeJobCount,
                    color = healthyColor,
                    isSelected = selectedHealthBand == MarginHealthBand.HEALTHY,
                    onClick = { onToggleHealthBand(MarginHealthBand.HEALTHY) },
                    testTag = "donut_filter_healthy"
                )
                if (summary.targetMarginPct > 15.0) HealthBandFilterRow(
                    icon = Icons.Default.WarningAmber,
                    label = "Watch (15–${summary.targetMarginPct.toInt()}%)",
                    count = summary.watchCount,
                    total = summary.activeJobCount,
                    color = watchColor,
                    isSelected = selectedHealthBand == MarginHealthBand.WATCH,
                    onClick = { onToggleHealthBand(MarginHealthBand.WATCH) },
                    testTag = "donut_filter_watch"
                )
                HealthBandFilterRow(
                    icon = Icons.Default.ErrorOutline,
                    label = "At Risk (<15%)",
                    count = summary.atRiskCount,
                    total = summary.activeJobCount,
                    color = atRiskColor,
                    isSelected = selectedHealthBand == MarginHealthBand.AT_RISK,
                    onClick = { onToggleHealthBand(MarginHealthBand.AT_RISK) },
                    testTag = "donut_filter_at_risk"
                )
                if (summary.unpricedCount > 0) {
                    HealthBandFilterRow(
                        icon = Icons.Default.Analytics,
                        label = "Needs Pricing",
                        count = summary.unpricedCount,
                        total = summary.activeJobCount,
                        color = unpricedColor,
                        isSelected = selectedHealthBand == MarginHealthBand.UNPRICED,
                        onClick = { onToggleHealthBand(MarginHealthBand.UNPRICED) },
                        testTag = "donut_filter_unpriced"
                    )
                }
            }
        }

        // Best vs. Lowest Active Job Quick Callouts
        if (summary.bestMarginJob != null && summary.lowestMarginJob != null && summary.pricedJobCount >= 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                JobExtremumChip(
                    heading = "TOP MARGIN",
                    point = summary.bestMarginJob,
                    accent = healthyColor,
                    onClick = { onOpenEstimate(summary.bestMarginJob.estimateId) },
                    modifier = Modifier.weight(1f)
                )
                val lowAccent = if (summary.lowestMarginJob.healthBand == MarginHealthBand.AT_RISK) {
                    atRiskColor
                } else {
                    watchColor
                }
                JobExtremumChip(
                    heading = "THINNEST MARGIN",
                    point = summary.lowestMarginJob,
                    accent = lowAccent,
                    onClick = { onOpenEstimate(summary.lowestMarginJob.estimateId) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun HealthBandFilterRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    count: Int,
    total: Int,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val pct = if (total > 0) (count * 100) / total else 0
    Surface(
        color = if (isSelected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) color else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Default.FilterList else icon,
                    contentDescription = "Filter by $label",
                    tint = color,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "$count ($pct%)",
                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                color = color
            )
        }
    }
}

@Composable
private fun JobExtremumChip(
    heading: String,
    point: ActiveEstimateMarginPoint,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = point.jobTitle,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${String.format(Locale.US, "%.1f%%", point.projectedMarginPct)} • ${EstimateCalculator.formatCurrency(point.projectedProfit)}",
                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TooltipMetricCol(
    label: String,
    value: String,
    color: Color,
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
            color = color
        )
    }
}

@Composable
private fun MarginLegendPill(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MarginLegendLine(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
