package com.example.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CloudCompanyFinancialRecord
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.JobLabelSeed
import com.example.domain.JobPnlRow
import com.example.domain.MonthlyPnlPoint
import com.example.domain.PnlChartMode
import com.example.domain.PnlCostBasis
import com.example.domain.PnlDashboardSummary
import com.example.domain.ProfitLossCalculator
import com.example.ui.theme.ChartCostDarkRed
import com.example.ui.theme.ChartCostSlateRed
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
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private data class PnlChartBarPoint(
    val key: String,
    val axisLabel: String,
    val title: String,
    val subtitle: String,
    val revenue: BigDecimal,
    val cost: BigDecimal,
    val netProfit: BigDecimal,
    val isOverBudget: Boolean = false,
    val estimateId: Long? = null
)

@Composable
internal fun MonthlyOrByJobChartCard(
    monthlySeries: List<MonthlyPnlPoint>,
    jobRows: List<JobPnlRow>,
    costBasis: PnlCostBasis,
    darkTheme: Boolean,
    onOpenEstimate: (Long) -> Unit
) {
    val revenueBarColor = if (darkTheme) ProfitGreenBright else ProfitGreen
    val costBarColor = if (darkTheme) ChartCostDarkRed else ChartCostSlateRed
    val overBudgetBarColor = MaterialTheme.colorScheme.error
    val profitLineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    var chartMode by remember { mutableStateOf(PnlChartMode.MONTHLY) }

    val chartPoints = remember(chartMode, monthlySeries, jobRows, costBasis) {
        when (chartMode) {
            PnlChartMode.MONTHLY -> monthlySeries.map { pt ->
                PnlChartBarPoint(
                    key = pt.yearMonthKey,
                    axisLabel = pt.monthLabel,
                    title = pt.monthLabel,
                    subtitle = buildString {
                        append("${pt.jobCount} job(s)")
                        if (costBasis == PnlCostBasis.ACTUALS && pt.overBudgetJobCount > 0) {
                            append(" • ${pt.overBudgetJobCount} over budget")
                        }
                    },
                    revenue = pt.revenue,
                    cost = pt.cost,
                    netProfit = pt.netProfit,
                    isOverBudget = costBasis == PnlCostBasis.ACTUALS && pt.overBudgetJobCount > 0,
                    estimateId = null
                )
            }
            PnlChartMode.BY_JOB -> {
                val distinctLabels = ActiveMarginHealthCalculator.buildDistinctShortLabels(
                    jobRows.map { row ->
                        JobLabelSeed(
                            id = row.estimate.id,
                            title = row.estimate.projectTitle.trim().ifBlank { "Estimate #${row.estimate.id}" },
                            clientName = row.estimate.clientName.trim()
                        )
                    }
                )
                jobRows.map { row ->
                    val title = row.estimate.projectTitle.trim().ifBlank { "Estimate #${row.estimate.id}" }
                    val cost = row.costFor(costBasis)
                    val profit = row.netProfitFor(costBasis)
                    val margin = row.marginPctFor(costBasis)
                    PnlChartBarPoint(
                        key = "job_${row.estimate.id}",
                        axisLabel = distinctLabels[row.estimate.id] ?: title.take(10),
                        title = title,
                        subtitle = listOfNotNull(
                            row.estimate.clientName.trim().ifBlank { null },
                            String.format(Locale.US, "%.1f%% margin", margin),
                            if (costBasis == PnlCostBasis.ACTUALS && row.isOverBudget) "Over budget" else null
                        ).joinToString(" • "),
                        revenue = row.quotedRevenue,
                        cost = cost,
                        netProfit = profit,
                        isOverBudget = costBasis == PnlCostBasis.ACTUALS && row.isOverBudget,
                        estimateId = row.estimate.id
                    )
                }
            }
        }
    }

    var selectedIndex by remember(chartPoints) {
        mutableIntStateOf((chartPoints.size - 1).coerceAtLeast(0))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pnl_monthly_chart_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Monthly / By Job Toggle Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (chartMode == PnlChartMode.MONTHLY) {
                            stringResource(R.string.pnl_chart_title)
                        } else {
                            stringResource(R.string.pnl_chart_title_by_job)
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = if (chartMode == PnlChartMode.MONTHLY) {
                            if (monthlySeries.size == 1 && jobRows.size >= 2) {
                                "1 month in range • Switch to By Job to compare jobs"
                            } else {
                                "${costBasis.label} costs with Net Profit trend • Tap to inspect"
                            }
                        } else {
                            "Comparing ${jobRows.size} job(s) (${costBasis.label} costs) • Tap any bar"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                CompactPillToggle(
                    options = listOf(
                        PnlChartMode.MONTHLY to stringResource(R.string.pnl_chart_mode_monthly),
                        PnlChartMode.BY_JOB to stringResource(R.string.pnl_chart_mode_by_job)
                    ),
                    selected = chartMode,
                    onSelect = { chartMode = it },
                    tagPrefix = "pnl_chart_mode"
                )
            }

            // Legend Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PnlChartLegendItem(color = revenueBarColor, label = "Revenue", isLine = false)
                PnlChartLegendItem(
                    color = costBarColor,
                    label = if (costBasis == PnlCostBasis.ACTUALS) "Actual Costs" else "Quoted Costs",
                    isLine = false
                )
                PnlChartLegendItem(color = profitLineColor, label = "Net Profit", isLine = true)
            }

            if (chartPoints.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Create or match estimates in this timeframe to visualize Revenue vs. Costs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 28.dp, horizontal = 16.dp)
                    )
                }
            } else {
                val safeIndex = selectedIndex.coerceIn(0, chartPoints.lastIndex)
                val selectedPoint = chartPoints[safeIndex]

                // Selected Month / Job Callout Strip
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (selectedPoint.isOverBudget) {
                        BorderStroke(1.dp, overBudgetBarColor.copy(alpha = 0.55f))
                    } else null,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pnl_chart_selected_callout")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = selectedPoint.title,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (selectedPoint.isOverBudget) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "OVER BUDGET",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = selectedPoint.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selectedPoint.estimateId != null) {
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = { onOpenEstimate(selectedPoint.estimateId) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("pnl_chart_open_job_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.pnl_open_quote_cta),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Open job quote",
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PnlMiniReadout(
                                label = "Revenue",
                                value = formatPnlCompactCurrency(selectedPoint.revenue),
                                color = revenueBarColor
                            )
                            PnlMiniReadout(
                                label = if (costBasis == PnlCostBasis.ACTUALS) "Actual Cost" else "Quoted Cost",
                                value = formatPnlCompactCurrency(selectedPoint.cost),
                                color = if (selectedPoint.isOverBudget) overBudgetBarColor else costBarColor
                            )
                            PnlMiniReadout(
                                label = "Net Profit",
                                value = formatPnlCompactCurrency(selectedPoint.netProfit),
                                color = if (selectedPoint.netProfit < BigDecimal.ZERO) overBudgetBarColor else profitLineColor,
                                alignEnd = true
                            )
                        }
                    }
                }

                // Native Compose Canvas Grouped Bar + Trend Line Chart with capped widths & marker labels
                val density = LocalDensity.current
                val labelPaint = remember(axisTextColor, density) {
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
                        textSize = with(density) { 10.dp.toPx() }
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                }
                val profitMarkerTextPaint = remember(profitLineColor, density) {
                    Paint().apply {
                        color = profitLineColor.toArgb()
                        textSize = with(density) { 9.5.dp.toPx() }
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    }
                }
                val negativeProfitMarkerTextPaint = remember(overBudgetBarColor, density) {
                    Paint().apply {
                        color = overBudgetBarColor.toArgb()
                        textSize = with(density) { 9.5.dp.toPx() }
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    }
                }
                val surfaceColor = MaterialTheme.colorScheme.surface
                val markerBadgeFillPaint = remember(surfaceColor, density) {
                    Paint().apply {
                        color = surfaceColor.copy(alpha = 0.94f).toArgb()
                        isAntiAlias = true
                        style = Paint.Style.FILL
                    }
                }
                val markerBadgeStrokePaint = remember(profitLineColor, density) {
                    Paint().apply {
                        color = profitLineColor.copy(alpha = 0.55f).toArgb()
                        isAntiAlias = true
                        style = Paint.Style.STROKE
                        strokeWidth = with(density) { 1.dp.toPx() }
                    }
                }

                val highlightBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                val pointCenterBg = MaterialTheme.colorScheme.surface

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val minSlotWidth = 82.dp
                    val leftRightPadDp = 64.dp
                    val minRequiredWidth = leftRightPadDp + (minSlotWidth * chartPoints.size)
                    val isHorizontallyScrollable = chartPoints.size > 4 && minRequiredWidth > maxWidth
                    val canvasWidth = if (isHorizontallyScrollable) {
                        minRequiredWidth
                    } else {
                        maxWidth
                    }
                    val scrollState = rememberScrollState()

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(scrollState)
                    ) {
                        Canvas(
                            modifier = Modifier
                                .width(canvasWidth)
                                .height(238.dp)
                                .testTag("pnl_grouped_bar_canvas")
                                .pointerInput(chartPoints) {
                                    detectTapGestures { offset ->
                                        val leftPad = 52.dp.toPx()
                                        val rightPad = 14.dp.toPx()
                                        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                                        val relX = (offset.x - leftPad).coerceIn(0f, chartW - 1f)
                                        val idx = ((relX / chartW) * chartPoints.size).toInt()
                                            .coerceIn(0, chartPoints.lastIndex)
                                        selectedIndex = idx
                                    }
                                }
                        ) {
                            val leftPad = 52.dp.toPx()
                            val rightPad = 14.dp.toPx()
                            val topPad = 26.dp.toPx()
                            val bottomPad = 28.dp.toPx()

                            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                            val maxVal = chartPoints.maxOfOrNull { pt ->
                                max(
                                    pt.revenue.toDouble(),
                                    max(pt.cost.toDouble(), pt.netProfit.toDouble())
                                )
                            }?.coerceAtLeast(100.0) ?: 100.0
                            val minVal = chartPoints.minOfOrNull { pt ->
                                min(0.0, pt.netProfit.toDouble())
                            } ?: 0.0
                            val valueSpan = (maxVal - minVal).coerceAtLeast(1.0)

                            fun yFor(v: Double): Float {
                                val normalized = ((v - minVal) / valueSpan).toFloat()
                                return topPad + plotH * (1f - normalized)
                            }

                            val zeroY = yFor(0.0)

                            // Horizontal Gridlines & Y-Axis Labels (4 steps)
                            val gridSteps = 4
                            for (step in 0..gridSteps) {
                                val frac = step.toFloat() / gridSteps.toFloat()
                                val v = minVal + valueSpan * (1.0 - frac)
                                val y = topPad + plotH * frac
                                drawLine(
                                    color = gridColor.copy(alpha = 0.65f),
                                    start = Offset(leftPad, y),
                                    end = Offset(leftPad + plotW, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = if (step == gridSteps) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    formatPnlCompactAxis(v),
                                    4.dp.toPx(),
                                    y + 4.dp.toPx(),
                                    labelPaint
                                )
                            }

                            // Cap bar width & highlight column width cleanly when 1-2 items exist
                            val slotW = plotW / chartPoints.size.coerceAtLeast(1)
                            val maxGroupCap = if (chartPoints.size <= 2) 48.dp.toPx() else 44.dp.toPx()
                            val maxGroupW = min(slotW * 0.64f, maxGroupCap)
                            val barGap = 4.dp.toPx()
                            val barW = ((maxGroupW - barGap) / 2f).coerceIn(7.dp.toPx(), 22.dp.toPx())
                            val maxHighlightW = if (chartPoints.size <= 2) 96.dp.toPx() else 84.dp.toPx()
                            val highlightW = min((slotW - 6.dp.toPx()).coerceAtLeast(1f), maxHighlightW)
                            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                            val profitNodes = mutableListOf<Pair<Offset, PnlChartBarPoint>>()

                            chartPoints.forEachIndexed { idx, pt ->
                                val slotLeft = leftPad + idx * slotW
                                val centerX = slotLeft + slotW / 2f

                                // Centered selection column highlight (capped so 1-2 bars never stretch wide)
                                if (idx == safeIndex) {
                                    drawRoundRect(
                                        color = highlightBg,
                                        topLeft = Offset(centerX - highlightW / 2f, topPad - 4.dp.toPx()),
                                        size = Size(highlightW, plotH + 4.dp.toPx()),
                                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                                    )
                                }

                                // Revenue bar (green)
                                val revTop = yFor(pt.revenue.toDouble())
                                val revH = (zeroY - revTop).coerceAtLeast(2.dp.toPx())
                                drawRoundRect(
                                    color = revenueBarColor,
                                    topLeft = Offset(centerX - barW - barGap / 2f, revTop),
                                    size = Size(barW, revH),
                                    cornerRadius = corner
                                )

                                // Cost bar (slate-red, or bright error red when over budget in Actuals mode)
                                val costTop = yFor(pt.cost.toDouble())
                                val costH = (zeroY - costTop).coerceAtLeast(2.dp.toPx())
                                drawRoundRect(
                                    color = if (pt.isOverBudget) overBudgetBarColor else costBarColor,
                                    topLeft = Offset(centerX + barGap / 2f, costTop),
                                    size = Size(barW, costH),
                                    cornerRadius = corner
                                )

                                // Collect Net Profit trend marker node
                                profitNodes.add(Offset(centerX, yFor(pt.netProfit.toDouble())) to pt)

                                // X-Axis label
                                val labelStep = if (chartPoints.size > 7 && !isHorizontallyScrollable) 2 else 1
                                if (idx % labelStep == 0 || idx == chartPoints.lastIndex || idx == safeIndex) {
                                    drawContext.canvas.nativeCanvas.drawText(
                                        pt.axisLabel,
                                        centerX,
                                        size.height - 6.dp.toPx(),
                                        xLabelPaint
                                    )
                                }
                            }

                            // Overlay Net Profit Trend Line
                            if (profitNodes.size >= 2) {
                                val path = Path().apply {
                                    moveTo(profitNodes.first().first.x, profitNodes.first().first.y)
                                    for (i in 1 until profitNodes.size) {
                                        lineTo(profitNodes[i].first.x, profitNodes[i].first.y)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = profitLineColor,
                                    style = Stroke(
                                        width = 2.8.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }

                            // Draw Net Profit Orange Trend Markers + Direct Dollar Value Labels
                            val badgePadH = 5.dp.toPx()
                            val badgeH = 15.dp.toPx()
                            val badgeRadius = 4.dp.toPx()

                            profitNodes.forEachIndexed { idx, (node, pt) ->
                                val isSelected = idx == safeIndex
                                val markerColor = if (pt.netProfit < BigDecimal.ZERO) overBudgetBarColor else profitLineColor

                                drawCircle(
                                    color = markerColor,
                                    radius = if (isSelected) 6.dp.toPx() else 4.5.dp.toPx(),
                                    center = node
                                )
                                drawCircle(
                                    color = pointCenterBg,
                                    radius = if (isSelected) 2.5.dp.toPx() else 2.dp.toPx(),
                                    center = node
                                )

                                // Draw dollar value pill directly on/above the orange trend marker
                                val showLabel = chartPoints.size <= 6 || isSelected || idx == 0 || idx == chartPoints.lastIndex
                                if (showLabel) {
                                    val valueText = formatPnlCompactAxis(pt.netProfit.toDouble())
                                    val textPaint = if (pt.netProfit < BigDecimal.ZERO) {
                                        negativeProfitMarkerTextPaint
                                    } else {
                                        profitMarkerTextPaint
                                    }
                                    val textW = textPaint.measureText(valueText)
                                    val pillW = textW + badgePadH * 2f
                                    // Position above node unless too close to top edge, then flip below
                                    val placeAbove = node.y - 8.dp.toPx() - badgeH >= 4.dp.toPx()
                                    val pillTop = if (placeAbove) {
                                        node.y - 8.dp.toPx() - badgeH
                                    } else {
                                        (node.y + 8.dp.toPx()).coerceAtMost(size.height - bottomPad - badgeH)
                                    }
                                    val clampedCenterX = node.x.coerceIn(
                                        leftPad + pillW / 2f + 2.dp.toPx(),
                                        leftPad + plotW - pillW / 2f - 2.dp.toPx()
                                    )
                                    val rect = RectF(
                                        clampedCenterX - pillW / 2f,
                                        pillTop,
                                        clampedCenterX + pillW / 2f,
                                        pillTop + badgeH
                                    )
                                    val canvas = drawContext.canvas.nativeCanvas
                                    canvas.drawRoundRect(rect, badgeRadius, badgeRadius, markerBadgeFillPaint)
                                    canvas.drawRoundRect(rect, badgeRadius, badgeRadius, markerBadgeStrokePaint)
                                    canvas.drawText(
                                        valueText,
                                        clampedCenterX,
                                        rect.bottom - 4.dp.toPx(),
                                        textPaint
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> CompactPillToggle(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (option, label) ->
                val isSelected = option == selected
                Surface(
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelect(option) }
                        .testTag("${tagPrefix}_${label.lowercase().replace(" ", "_")}")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun AdminPrivateOverheadCard(
    summary: PnlDashboardSummary,
    savedMonthlyOverhead: Double,
    savedNotes: String,
    financialRecords: List<CloudCompanyFinancialRecord>,
    darkTheme: Boolean,
    onSaveOverhead: (Double, String) -> Unit
) {
    var overheadText by remember {
        mutableStateOf(
            if (savedMonthlyOverhead > 0.0) EstimateCalculator.formatDecimal(savedMonthlyOverhead) else ""
        )
    }
    var notesText by remember { mutableStateOf(savedNotes) }
    var showOverheadInfoSheet by remember { mutableStateOf(false) }

    LaunchedEffect(savedMonthlyOverhead) {
        val parsed = overheadText.toDoubleOrNull() ?: 0.0
        if (abs(parsed - savedMonthlyOverhead) > 0.005) {
            overheadText = if (savedMonthlyOverhead > 0.0) EstimateCalculator.formatDecimal(savedMonthlyOverhead) else ""
        }
    }
    LaunchedEffect(savedNotes) {
        if (savedNotes != notesText && notesText.isBlank()) {
            notesText = savedNotes
        }
    }

    val currentOverhead = (overheadText.toDoubleOrNull() ?: savedMonthlyOverhead).coerceAtLeast(0.0)
    // Overhead is a monthly bill, so it is measured against this month's profit whatever timeframe is picked above
    val activeNetProfit = summary.currentMonthNetProfit()
    val netAfterOverhead = activeNetProfit - BigDecimal.valueOf(currentOverhead)
    val netColor = if (netAfterOverhead < BigDecimal.ZERO) {
        MaterialTheme.colorScheme.error
    } else if (darkTheme) {
        ProfitGreenBright
    } else {
        ProfitGreen
    }

    val breakEven = remember(activeNetProfit, currentOverhead) {
        ProfitLossCalculator.computeOverheadBreakEven(activeNetProfit, currentOverhead)
    }
    val savedMonthlySnapshots = remember(financialRecords) {
        financialRecords
            .mapNotNull { it.toSavedMonthlyOverheadSnapshot() }
            .associateBy { it.yearMonthKey }
    }
    val monthlyTrendPoints = remember(
        summary.allTimeMonthlySeries,
        currentOverhead,
        savedMonthlySnapshots,
        summary.costBasis
    ) {
        ProfitLossCalculator.buildMonthlyOverheadTrend(
            monthlySeries = summary.allTimeMonthlySeries,
            currentMonthlyOverhead = currentOverhead,
            savedSnapshots = savedMonthlySnapshots,
            costBasis = summary.costBasis
        )
    }
    val animatedProgress by animateFloatAsState(
        targetValue = breakEven.progressFraction,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 350f),
        label = "overhead_breakeven_progress"
    )

    val progressBarColor = when {
        !breakEven.isConfigured -> MaterialTheme.colorScheme.outline
        breakEven.isBreakEvenReached -> if (darkTheme) ProfitGreenBright else ProfitGreen
        breakEven.coveragePct >= 50.0 -> if (darkTheme) SafetyAmberBright else SafetyAmber
        else -> MaterialTheme.colorScheme.error
    }
    val progressBadgeBg = when {
        !breakEven.isConfigured -> MaterialTheme.colorScheme.secondaryContainer
        breakEven.isBreakEvenReached -> if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
        breakEven.coveragePct >= 50.0 -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val progressBadgeFg = when {
        !breakEven.isConfigured -> MaterialTheme.colorScheme.onSecondaryContainer
        breakEven.isBreakEvenReached -> if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
        breakEven.coveragePct >= 50.0 -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_private_overhead_card")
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
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.pnl_admin_overhead_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.Overhead)
                        }
                        val infoCd = stringResource(R.string.pnl_overhead_info_cd)
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClick = { showOverheadInfoSheet = true }
                                )
                                .semantics { contentDescription = infoCd }
                                .testTag("overhead_info_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Stored in Admin-only Firestore financials — hidden from Crew Members",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Admin only",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Admin Only",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = overheadText,
                    onValueChange = { next ->
                        if (next.isEmpty() || next.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            overheadText = next
                        }
                    },
                    label = { Text("Monthly Overhead ($)") },
                    placeholder = { Text("0.00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_monthly_overhead_input")
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (summary.costBasis == PnlCostBasis.ACTUALS) {
                                "ACTUAL NET, THIS MONTH"
                            } else {
                                "NET AFTER OH, THIS MONTH"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = EstimateCalculator.formatCurrency(netAfterOverhead),
                            style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                            color = netColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("admin_net_after_overhead_value")
                        )
                    }
                }
            }

            // Live Break-Even Progress Bar comparing Net Profit vs Monthly Overhead ($)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, progressBarColor.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_overhead_breakeven_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = when {
                                    breakEven.isBreakEvenReached -> Icons.Default.CheckCircle
                                    !breakEven.isConfigured -> Icons.AutoMirrored.Filled.TrendingUp
                                    else -> Icons.Default.WarningAmber
                                },
                                contentDescription = null,
                                tint = progressBarColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.pnl_overhead_breakeven_title),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = progressBadgeBg,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("admin_overhead_breakeven_badge")
                        ) {
                            Text(
                                text = when {
                                    !breakEven.isConfigured -> "Set Overhead"
                                    activeNetProfit < BigDecimal.ZERO -> "0% • Loss"
                                    else -> String.format(Locale.US, "%.0f%% Covered", breakEven.coveragePct)
                                },
                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                color = progressBadgeFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Progress track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("admin_overhead_breakeven_bar")
                    ) {
                        if (animatedProgress > 0.005f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(animatedProgress)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(progressBarColor)
                            )
                        }
                    }

                    val basisLabel = if (summary.costBasis == PnlCostBasis.ACTUALS) "Actual Net Profit this month" else "Quoted Net Profit this month"
                    val statusCopy = when {
                        !breakEven.isConfigured ->
                            "Enter your Monthly Overhead ($) above to track how much $basisLabel is needed to break even."
                        breakEven.isBreakEvenReached ->
                            "Break-even reached • +${EstimateCalculator.formatCurrency(breakEven.surplusAboveOverhead)} surplus above ${EstimateCalculator.formatCurrency(breakEven.monthlyOverhead)} overhead"
                        else ->
                            "${EstimateCalculator.formatCurrency(breakEven.remainingToBreakEven)} more $basisLabel needed to cover ${EstimateCalculator.formatCurrency(breakEven.monthlyOverhead)} overhead"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusCopy,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Dark-Mode Overhead vs. Profit Tracking Graph (Break-Even Comparison + Monthly Trend)
            OverheadProfitTrackingChartCard(
                breakEven = breakEven,
                costBasis = summary.costBasis,
                monthlyTrendPoints = monthlyTrendPoints
            )

            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text("Private Overhead / Financial Notes") },
                placeholder = { Text("e.g. Trucks, insurance, shop lease, software…") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_financial_notes_input")
            )

            Button(
                onClick = {
                    val value = overheadText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    onSaveOverhead(value, notesText)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("save_admin_financials_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Save,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Save Private Financials to Cloud")
            }
        }
    }

    if (showOverheadInfoSheet) {
        OverheadExplanationBottomSheet(
            onDismiss = { showOverheadInfoSheet = false }
        )
    }
}

@Composable
private fun PnlChartLegendItem(
    color: Color,
    label: String,
    isLine: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isLine) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PnlMiniReadout(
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

internal fun formatPnlCompactCurrency(amount: BigDecimal): String {
    val v = amount.toDouble()
    val sign = if (v < 0) "-" else ""
    val a = abs(v)
    return when {
        a >= 1_000_000.0 -> String.format(Locale.US, "%s$%.1fM", sign, a / 1_000_000.0)
        a >= 10_000.0 -> String.format(Locale.US, "%s$%.1fk", sign, a / 1_000.0)
        else -> EstimateCalculator.formatCurrency(amount)
    }
}

internal fun formatPnlCompactAxis(value: Double): String {
    val sign = if (value < 0) "-" else ""
    val a = abs(value)
    return when {
        a >= 1_000_000.0 -> String.format(Locale.US, "%s$%.1fM", sign, a / 1_000_000.0)
        a >= 1_000.0 -> String.format(Locale.US, "%s$%.1fk", sign, a / 1_000.0)
        else -> String.format(Locale.US, "%s$%.0f", sign, a)
    }
}
