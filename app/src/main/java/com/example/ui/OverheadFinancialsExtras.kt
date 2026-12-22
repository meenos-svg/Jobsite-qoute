package com.example.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.EstimateCalculator
import com.example.domain.MonthlyOverheadTrendPoint
import com.example.domain.OverheadBreakEvenProgress
import com.example.domain.OverheadChartViewMode
import com.example.domain.PnlCostBasis
import com.example.ui.theme.AlertCrimsonDarkContainer
import com.example.ui.theme.AlertCrimsonLight
import com.example.ui.theme.JobsiteDarkBackground
import com.example.ui.theme.JobsiteDarkInk
import com.example.ui.theme.JobsiteDarkInkMuted
import com.example.ui.theme.JobsiteDarkOutline
import com.example.ui.theme.JobsiteDarkSurface
import com.example.ui.theme.JobsiteDarkSurfaceHigh
import com.example.ui.theme.JobsiteDarkSurfaceLow
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import com.example.ui.theme.SafetyAmberBright
import com.example.ui.theme.SafetyAmberDarkContainer
import com.example.ui.theme.SafetyAmberOnDarkContainer
import com.example.ui.theme.StructuralSlate
import com.example.ui.theme.VerifiedTealDarkContainer
import com.example.ui.theme.VerifiedTealLight
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dark-mode contractor financial guide explaining Monthly Overhead, Net After Overhead,
 * and the Break-Even tracker in plain jobsite terms. Zero external API calls.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OverheadExplanationBottomSheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = JobsiteDarkSurface,
        contentColor = JobsiteDarkInk,
        scrimColor = Color.Black.copy(alpha = 0.68f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(JobsiteDarkOutline)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("overhead_explanation_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Eyebrow + Title + Top Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pnl_overhead_info_eyebrow),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = SafetyAmberBright
                    )
                    Text(
                        text = stringResource(R.string.pnl_overhead_info_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = JobsiteDarkInk
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("overhead_info_top_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = JobsiteDarkInkMuted
                    )
                }
            }

            // 1. What Monthly Overhead Is
            OverheadGuideCard(
                icon = Icons.Default.AccountBalance,
                iconBg = SafetyAmberDarkContainer,
                iconTint = SafetyAmberBright,
                title = stringResource(R.string.pnl_overhead_info_what_title),
                body = stringResource(R.string.pnl_overhead_info_what_body)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "Truck & Equipment",
                        "GL & Workers' Comp",
                        "Licenses & Bonds",
                        "Fuel & Shop",
                        "Software"
                    ).forEach { tag ->
                        Surface(
                            color = JobsiteDarkSurfaceLow,
                            border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.75f)),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = JobsiteDarkInk,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // 2. How "Net After Overhead" Works
            OverheadGuideCard(
                icon = Icons.Default.Calculate,
                iconBg = ProfitGreenDarkContainer,
                iconTint = ProfitGreenBright,
                title = stringResource(R.string.pnl_overhead_info_net_title),
                body = stringResource(R.string.pnl_overhead_info_net_body)
            ) {
                Surface(
                    color = ProfitGreenDarkContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, ProfitGreenBright.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.pnl_overhead_info_net_formula),
                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                        color = ProfitGreenOnDarkContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // 3. How the Break-Even Tracker Works + Typical Construction Examples
            OverheadGuideCard(
                icon = Icons.AutoMirrored.Filled.TrendingUp,
                iconBg = VerifiedTealDarkContainer,
                iconTint = VerifiedTealLight,
                title = stringResource(R.string.pnl_overhead_info_breakeven_title),
                body = stringResource(R.string.pnl_overhead_info_breakeven_body)
            ) {
                Surface(
                    color = JobsiteDarkSurfaceLow,
                    border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                contentDescription = null,
                                tint = SafetyAmberBright,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.pnl_overhead_info_examples_title),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = SafetyAmberOnDarkContainer
                            )
                        }
                        OverheadExampleRow("Work Truck & Trailer Payments", "$650 – $1,200/mo")
                        OverheadExampleRow("GL & Workers' Comp Insurance", "$400 – $1,100/mo")
                        OverheadExampleRow("Fuel, Tools & Fleet Maintenance", "$350 – $700/mo")
                        OverheadExampleRow("Licenses, Bonds & Software", "$150 – $400/mo")
                    }
                }
            }

            HorizontalDivider(color = JobsiteDarkOutline.copy(alpha = 0.6f))

            // Footer Close Button
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SafetyAmberBright,
                    contentColor = StructuralSlate
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("overhead_info_close_button")
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun OverheadGuideCard(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    body: String,
    extraContent: @Composable () -> Unit
) {
    Surface(
        color = JobsiteDarkSurfaceHigh,
        border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(iconBg)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = JobsiteDarkInk
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = JobsiteDarkInkMuted
            )
            extraContent()
        }
    }
}

@Composable
private fun OverheadExampleRow(label: String, range: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = JobsiteDarkInkMuted,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = range,
            style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
            color = JobsiteDarkInk
        )
    }
}

/**
 * Dark-mode Overhead vs. Profit Tracking Graph rendered inside the Admin-only
 * Company Overhead & Private Financials card. Supports two compact views:
 *  - Break-Even: Side-by-side bar comparison (Monthly Overhead target vs. Gross Profit vs. Net After Overhead)
 *  - Monthly Trend: Multi-month Canvas bar + target/net line chart across saved job dates & Cloud snapshots
 */
@Composable
fun OverheadProfitTrackingChartCard(
    breakEven: OverheadBreakEvenProgress,
    costBasis: PnlCostBasis,
    monthlyTrendPoints: List<MonthlyOverheadTrendPoint>,
    modifier: Modifier = Modifier
) {
    var selectedMode by remember { mutableStateOf(OverheadChartViewMode.BREAK_EVEN) }

    Surface(
        color = JobsiteDarkBackground,
        border = BorderStroke(1.dp, JobsiteDarkOutline),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("overhead_profit_chart_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Row: Title + Compact 2-Mode Toggle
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
                        imageVector = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = null,
                        tint = SafetyAmberBright,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.pnl_overhead_chart_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = JobsiteDarkInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                DarkOverheadModeToggle(
                    selected = selectedMode,
                    onSelect = { selectedMode = it }
                )
            }

            when (selectedMode) {
                OverheadChartViewMode.BREAK_EVEN -> {
                    OverheadBreakEvenComparisonView(
                        breakEven = breakEven,
                        costBasis = costBasis
                    )
                }
                OverheadChartViewMode.MONTHLY_TREND -> {
                    OverheadMonthlyTrendChartView(
                        points = monthlyTrendPoints,
                        costBasis = costBasis
                    )
                }
            }
        }
    }
}

@Composable
private fun DarkOverheadModeToggle(
    selected: OverheadChartViewMode,
    onSelect: (OverheadChartViewMode) -> Unit
) {
    Surface(
        color = JobsiteDarkSurface,
        border = BorderStroke(1.dp, JobsiteDarkOutline),
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.testTag("overhead_chart_mode_toggle")
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OverheadChartViewMode.entries.forEach { mode ->
                val isSelected = mode == selected
                val label = when (mode) {
                    OverheadChartViewMode.BREAK_EVEN -> stringResource(R.string.pnl_overhead_chart_mode_breakeven)
                    OverheadChartViewMode.MONTHLY_TREND -> stringResource(R.string.pnl_overhead_chart_mode_trend)
                }
                Surface(
                    color = if (isSelected) SafetyAmberBright else Color.Transparent,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelect(mode) }
                        .testTag("overhead_chart_mode_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) StructuralSlate else JobsiteDarkInkMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OverheadBreakEvenComparisonView(
    breakEven: OverheadBreakEvenProgress,
    costBasis: PnlCostBasis
) {
    val overheadVal = breakEven.monthlyOverhead.toDouble().coerceAtLeast(0.0)
    val grossProfitVal = breakEven.currentNetProfit.toDouble()
    val netAfterOverhead = breakEven.currentNetProfit.subtract(breakEven.monthlyOverhead)
    val netAfterVal = netAfterOverhead.toDouble()

    val profitStatusColor = when {
        !breakEven.isConfigured -> if (grossProfitVal >= 0.0) ProfitGreenBright else AlertCrimsonLight
        breakEven.isBreakEvenReached -> ProfitGreenBright
        breakEven.coveragePct >= 50.0 -> SafetyAmberBright
        else -> AlertCrimsonLight
    }
    val statusBg = when {
        !breakEven.isConfigured -> JobsiteDarkSurfaceHigh
        breakEven.isBreakEvenReached -> ProfitGreenDarkContainer
        breakEven.coveragePct >= 50.0 -> SafetyAmberDarkContainer
        else -> AlertCrimsonDarkContainer
    }
    val statusFg = when {
        !breakEven.isConfigured -> JobsiteDarkInkMuted
        breakEven.isBreakEvenReached -> ProfitGreenOnDarkContainer
        breakEven.coveragePct >= 50.0 -> SafetyAmberOnDarkContainer
        else -> AlertCrimsonLight
    }

    val netBarColor = when {
        netAfterVal > 0.005 -> ProfitGreenBright
        netAfterVal < -0.005 -> AlertCrimsonLight
        else -> SafetyAmberBright
    }

    val axisMax = max(
        max(overheadVal, abs(grossProfitVal)),
        max(abs(netAfterVal), 1.0)
    )
    val overheadFraction by animateFloatAsState(
        targetValue = (overheadVal / axisMax).toFloat().coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
        label = "oh_target_bar"
    )
    val profitFraction by animateFloatAsState(
        targetValue = (abs(grossProfitVal) / axisMax).toFloat().coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
        label = "oh_profit_bar"
    )
    val netFraction by animateFloatAsState(
        targetValue = (abs(netAfterVal) / axisMax).toFloat().coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
        label = "oh_net_bar"
    )

    val grossLabel = if (costBasis == PnlCostBasis.ACTUALS) "Actual Gross Profit This Month" else "Quoted Gross Profit This Month"

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag("overhead_breakeven_comparison_view")
    ) {
        // Status Summary Strip
        Surface(
            color = statusBg,
            border = BorderStroke(1.dp, profitStatusColor.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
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
                        tint = profitStatusColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = when {
                            !breakEven.isConfigured -> "Enter Monthly Overhead above to benchmark break-even"
                            breakEven.isBreakEvenReached ->
                                "Profitable • +${EstimateCalculator.formatCurrency(breakEven.surplusAboveOverhead)} above break-even"
                            breakEven.coveragePct >= 50.0 ->
                                "Approaching break-even • ${EstimateCalculator.formatCurrency(breakEven.remainingToBreakEven)} to go"
                            else ->
                                "Below break-even • ${EstimateCalculator.formatCurrency(breakEven.remainingToBreakEven)} shortfall"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = statusFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (breakEven.isConfigured) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (grossProfitVal < 0.0) {
                            "0% covered"
                        } else {
                            String.format(Locale.US, "%.0f%% covered", breakEven.coveragePct)
                        },
                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                        color = profitStatusColor
                    )
                }
            }
        }

        // Bar 1: Monthly Overhead Target
        OverheadComparisonBarRow(
            label = "Monthly Overhead Target",
            valueText = EstimateCalculator.formatCurrency(breakEven.monthlyOverhead),
            valueColor = SafetyAmberBright,
            barColor = SafetyAmberBright,
            fraction = overheadFraction,
            markerFraction = null
        )

        // Bar 2: Quoted / Actual Gross Profit (with Break-Even target tick marker)
        OverheadComparisonBarRow(
            label = grossLabel,
            valueText = EstimateCalculator.formatCurrency(breakEven.currentNetProfit),
            valueColor = profitStatusColor,
            barColor = profitStatusColor,
            fraction = profitFraction,
            markerFraction = if (breakEven.isConfigured) overheadFraction else null,
            badgeText = if (breakEven.isConfigured) {
                String.format(Locale.US, "%.0f%%", if (grossProfitVal < 0.0) 0.0 else breakEven.coveragePct)
            } else null
        )

        // Bar 3: Net After Overhead (Surplus / Shortfall)
        val formattedNet = if (netAfterVal > 0.0) {
            "+${EstimateCalculator.formatCurrency(netAfterOverhead)}"
        } else {
            EstimateCalculator.formatCurrency(netAfterOverhead)
        }
        OverheadComparisonBarRow(
            label = "Net After Overhead",
            valueText = formattedNet,
            valueColor = netBarColor,
            barColor = netBarColor,
            fraction = netFraction,
            markerFraction = null,
            badgeText = when {
                !breakEven.isConfigured -> null
                netAfterVal > 0.005 -> "Surplus"
                netAfterVal < -0.005 -> "Shortfall"
                else -> "Even"
            }
        )
    }
}

@Composable
private fun OverheadComparisonBarRow(
    label: String,
    valueText: String,
    valueColor: Color,
    barColor: Color,
    fraction: Float,
    markerFraction: Float?,
    badgeText: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = JobsiteDarkInkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        color = barColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = valueColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = valueText,
                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                    color = valueColor
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            // Track
            drawRoundRect(
                color = JobsiteDarkSurfaceHigh,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = radius
            )
            // Value bar
            if (fraction > 0.005f) {
                val barW = max(size.height, size.width * fraction.coerceIn(0f, 1f))
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset.Zero,
                    size = Size(barW.coerceAtMost(size.width), size.height),
                    cornerRadius = radius
                )
            }
            // Optional vertical break-even target line
            if (markerFraction != null && markerFraction > 0.01f && markerFraction <= 1f) {
                val mx = (size.width * markerFraction).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
                drawLine(
                    color = JobsiteDarkInk.copy(alpha = 0.85f),
                    start = Offset(mx, 0f),
                    end = Offset(mx, size.height),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun OverheadMonthlyTrendChartView(
    points: List<MonthlyOverheadTrendPoint>,
    costBasis: PnlCostBasis
) {
    if (points.isEmpty()) {
        Surface(
            color = JobsiteDarkSurfaceLow,
            border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("overhead_monthly_trend_empty")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "No Monthly History Yet",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = JobsiteDarkInk
                )
                Text(
                    text = "Create jobs or tap \"Save Private Financials to Cloud\" to record monthly overhead snapshots over time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JobsiteDarkInkMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    var selectedMonthKey by remember(points) {
        mutableStateOf(points.last().yearMonthKey)
    }
    LaunchedEffect(points) {
        if (points.none { it.yearMonthKey == selectedMonthKey }) {
            selectedMonthKey = points.last().yearMonthKey
        }
    }
    val activePoint = points.firstOrNull { it.yearMonthKey == selectedMonthKey } ?: points.last()

    val density = LocalDensity.current
    val yAxisPaint = remember(density) {
        Paint().apply {
            color = JobsiteDarkInkMuted.toArgb()
            textSize = with(density) { 9.5.dp.toPx() }
            isAntiAlias = true
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
    }
    val xAxisPaint = remember(density) {
        Paint().apply {
            color = JobsiteDarkInkMuted.toArgb()
            textSize = with(density) { 9.5.dp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val selectedXAxisPaint = remember(density) {
        Paint().apply {
            color = SafetyAmberBright.toArgb()
            textSize = with(density) { 9.5.dp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    val profitLegendLabel = if (costBasis == PnlCostBasis.ACTUALS) "Actual Profit" else "Quoted Profit"

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.testTag("overhead_monthly_trend_view")
    ) {
        // Legend Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DarkTrendLegendItem(color = ProfitGreenBright, label = profitLegendLabel, isLine = false)
            DarkTrendLegendItem(color = SafetyAmberBright, label = "Overhead", isLine = true)
            DarkTrendLegendItem(color = VerifiedTealLight, label = "Net After OH", isLine = true)
        }

        // Interactive Multi-Month Canvas Chart
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(186.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(JobsiteDarkSurfaceLow)
                .pointerInput(points) {
                    detectTapGestures { tapOffset ->
                        val leftPadPx = 48.dp.toPx()
                        val rightPadPx = 10.dp.toPx()
                        val plotW = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                        val relX = (tapOffset.x - leftPadPx).coerceIn(0f, plotW)
                        val idx = ((relX / plotW) * points.size).toInt().coerceIn(0, points.lastIndex)
                        selectedMonthKey = points[idx].yearMonthKey
                    }
                }
                .testTag("overhead_monthly_trend_canvas")
        ) {
            val leftPad = 48.dp.toPx()
            val rightPad = 10.dp.toPx()
            val topPad = 14.dp.toPx()
            val bottomPad = 26.dp.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

            val allValues = buildList {
                add(0.0)
                points.forEach { pt ->
                    add(pt.quotedProfit.toDouble())
                    add(pt.monthlyOverhead.toDouble())
                    add(pt.netAfterOverhead.toDouble())
                }
            }
            val rawMax = (allValues.maxOrNull() ?: 1000.0).coerceAtLeast(100.0)
            val rawMin = (allValues.minOrNull() ?: 0.0).coerceAtMost(0.0)
            val paddedMax = rawMax * 1.15
            val paddedMin = if (rawMin < 0.0) rawMin * 1.15 else 0.0
            val range = (paddedMax - paddedMin).coerceAtLeast(1.0)

            fun yFor(value: Double): Float {
                val frac = ((value - paddedMin) / range).toFloat().coerceIn(0f, 1f)
                return topPad + plotH * (1f - frac)
            }

            val zeroY = yFor(0.0)

            // Horizontal Gridlines + Y-axis labels
            val tickValues = if (paddedMin < 0.0) {
                listOf(paddedMax, paddedMax / 2.0, 0.0, paddedMin)
            } else {
                listOf(paddedMax, paddedMax * 0.66, paddedMax * 0.33, 0.0)
            }
            tickValues.forEach { tick ->
                val y = yFor(tick)
                val isZero = abs(tick) < 0.01
                drawLine(
                    color = if (isZero) JobsiteDarkOutline else JobsiteDarkOutline.copy(alpha = 0.45f),
                    start = Offset(leftPad, y),
                    end = Offset(size.width - rightPad, y),
                    strokeWidth = if (isZero) 1.2.dp.toPx() else 0.8.dp.toPx()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    formatPnlCompactAxis(tick),
                    4.dp.toPx(),
                    y + 3.dp.toPx(),
                    yAxisPaint
                )
            }

            val groupW = plotW / points.size.toFloat()
            val barW = min(groupW * 0.44f, 26.dp.toPx())
            val overheadPath = Path()
            val netPath = Path()
            val overheadDots = mutableListOf<Offset>()
            val netDots = mutableListOf<Pair<Offset, Boolean>>()

            points.forEachIndexed { idx, pt ->
                val centerX = leftPad + groupW * idx + groupW / 2f
                val isSelected = pt.yearMonthKey == activePoint.yearMonthKey

                // Selected column highlight
                if (isSelected) {
                    drawRoundRect(
                        color = SafetyAmberBright.copy(alpha = 0.11f),
                        topLeft = Offset(leftPad + groupW * idx + 2.dp.toPx(), topPad),
                        size = Size((groupW - 4.dp.toPx()).coerceAtLeast(2f), plotH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }

                // Quoted/Actual Profit Bar
                val profitVal = pt.quotedProfit.toDouble()
                val profitY = yFor(profitVal)
                val barTop = min(profitY, zeroY)
                val barBottom = max(profitY, zeroY)
                val barH = (barBottom - barTop).coerceAtLeast(2.dp.toPx())
                val barColor = when {
                    pt.monthlyOverhead <= BigDecimal.ZERO -> if (profitVal >= 0.0) ProfitGreenBright else AlertCrimsonLight
                    pt.isBreakEvenReached -> ProfitGreenBright
                    pt.coveragePct >= 50.0 -> SafetyAmberBright
                    else -> AlertCrimsonLight
                }
                drawRoundRect(
                    color = if (isSelected) barColor else barColor.copy(alpha = 0.78f),
                    topLeft = Offset(centerX - barW / 2f, barTop),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )

                // Overhead line coordinates
                val ohOffset = Offset(centerX, yFor(pt.monthlyOverhead.toDouble()))
                overheadDots.add(ohOffset)
                if (idx == 0) overheadPath.moveTo(ohOffset.x, ohOffset.y)
                else overheadPath.lineTo(ohOffset.x, ohOffset.y)

                // Net After Overhead line coordinates
                val netOffset = Offset(centerX, yFor(pt.netAfterOverhead.toDouble()))
                netDots.add(netOffset to (pt.netAfterOverhead >= BigDecimal.ZERO))
                if (idx == 0) netPath.moveTo(netOffset.x, netOffset.y)
                else netPath.lineTo(netOffset.x, netOffset.y)

                // X-axis label
                drawContext.canvas.nativeCanvas.drawText(
                    pt.monthLabel,
                    centerX,
                    size.height - 8.dp.toPx(),
                    if (isSelected) selectedXAxisPaint else xAxisPaint
                )

                // Subtle saved Cloud Snapshot indicator dot beneath bar
                if (pt.isFromSavedSnapshot) {
                    drawCircle(
                        color = VerifiedTealLight,
                        radius = 2.4.dp.toPx(),
                        center = Offset(centerX, size.height - 2.8.dp.toPx())
                    )
                }
            }

            // Draw dashed Monthly Overhead target line
            if (points.size >= 2) {
                drawPath(
                    path = overheadPath,
                    color = SafetyAmberBright,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                )
            } else if (overheadDots.size == 1) {
                val y = overheadDots.first().y
                drawLine(
                    color = SafetyAmberBright,
                    start = Offset(leftPad + 8.dp.toPx(), y),
                    end = Offset(size.width - rightPad - 8.dp.toPx(), y),
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            }

            // Draw Net After Overhead trend line
            if (points.size >= 2) {
                drawPath(
                    path = netPath,
                    color = VerifiedTealLight,
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // Overhead markers
            overheadDots.forEach { pt ->
                drawCircle(color = JobsiteDarkSurfaceLow, radius = 4.dp.toPx(), center = pt)
                drawCircle(color = SafetyAmberBright, radius = 2.8.dp.toPx(), center = pt)
            }

            // Net After Overhead markers
            netDots.forEach { (pt, isPositive) ->
                drawCircle(color = JobsiteDarkSurfaceLow, radius = 4.5.dp.toPx(), center = pt)
                drawCircle(
                    color = if (isPositive) ProfitGreenBright else AlertCrimsonLight,
                    radius = 3.2.dp.toPx(),
                    center = pt
                )
            }
        }

        // Selected Month Readout Strip
        Surface(
            color = JobsiteDarkSurface,
            border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.8f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("overhead_trend_selected_detail")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${activePoint.monthLabel} • ${activePoint.jobCount} job(s)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = JobsiteDarkInk
                        )
                        if (activePoint.isFromSavedSnapshot) {
                            Surface(
                                color = VerifiedTealDarkContainer,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("overhead_trend_snapshot_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDone,
                                        contentDescription = null,
                                        tint = VerifiedTealLight,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.pnl_overhead_snapshot_saved_badge),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = VerifiedTealLight
                                    )
                                }
                            }
                        }
                    }
                    if (activePoint.monthlyOverhead > BigDecimal.ZERO) {
                        Text(
                            text = String.format(Locale.US, "%.0f%% cov.", activePoint.coveragePct),
                            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                activePoint.isBreakEvenReached -> ProfitGreenBright
                                activePoint.coveragePct >= 50.0 -> SafetyAmberBright
                                else -> AlertCrimsonLight
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DarkTrendStatCell(
                        label = profitLegendLabel,
                        value = formatPnlCompactCurrency(activePoint.quotedProfit),
                        color = if (activePoint.quotedProfit >= BigDecimal.ZERO) ProfitGreenBright else AlertCrimsonLight
                    )
                    DarkTrendStatCell(
                        label = "Overhead",
                        value = formatPnlCompactCurrency(activePoint.monthlyOverhead),
                        color = SafetyAmberBright
                    )
                    DarkTrendStatCell(
                        label = "Net After OH",
                        value = formatPnlCompactCurrency(activePoint.netAfterOverhead),
                        color = if (activePoint.netAfterOverhead >= BigDecimal.ZERO) ProfitGreenBright else AlertCrimsonLight,
                        alignEnd = true
                    )
                }
            }
        }
    }
}

@Composable
private fun DarkTrendLegendItem(
    color: Color,
    label: String,
    isLine: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (isLine) {
            Box(
                modifier = Modifier
                    .width(12.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = JobsiteDarkInkMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun DarkTrendStatCell(
    label: String,
    value: String,
    color: Color,
    alignEnd: Boolean = false
) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = JobsiteDarkInkMuted
        )
        Text(
            text = value,
            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
            color = color
        )
    }
}
