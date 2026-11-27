package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.domain.ActiveEstimateMarginPoint
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.EstimateCalculator
import com.example.domain.MarginHealthBand
import com.example.domain.PnlCostBasis
import com.example.ui.theme.AlertCrimsonDarkContainer
import com.example.ui.theme.AlertCrimsonLight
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
import com.example.ui.theme.SafetyAmberBright
import com.example.ui.theme.SafetyAmberDarkContainer
import com.example.ui.theme.SafetyAmberOnDarkContainer
import com.example.ui.theme.StructuralSlate
import com.example.ui.theme.VerifiedTealDarkContainer
import com.example.ui.theme.VerifiedTealLight
import java.math.BigDecimal
import java.util.Locale

/**
 * Clean dark-mode mobile bottom sheet calculating pure-local, zero-API remediation options
 * to bring an At Risk / Watch job up to the selected target profit margin.
 *
 * Dismissible by tapping the dimmed backdrop outside the sheet, swiping down, or tapping Close.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarginRemediationBottomSheet(
    point: ActiveEstimateMarginPoint,
    costBasis: PnlCostBasis,
    targetMarginPct: Double,
    onDismiss: () -> Unit,
    onEditQuote: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val plan = remember(point, targetMarginPct) {
        ActiveMarginHealthCalculator.computeMarginRemediationPlan(point, targetMarginPct)
    }

    val isAtRisk = point.healthBand == MarginHealthBand.AT_RISK
    val badgeBg = if (isAtRisk) AlertCrimsonDarkContainer else SafetyAmberDarkContainer
    val badgeFg = if (isAtRisk) AlertCrimsonLight else SafetyAmberBright
    val targetInt = plan.targetMarginPct.toInt()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = JobsiteDarkSurface,
        contentColor = JobsiteDarkInk,
        scrimColor = Color.Black.copy(alpha = 0.65f),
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
                .testTag("margin_remediation_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Eyebrow + Job Title + Margin Status Pill + Dismiss Icon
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
                        text = stringResource(R.string.margin_remediation_eyebrow, targetInt),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = SafetyAmberBright
                    )
                    Text(
                        text = point.jobTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = JobsiteDarkInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = badgeBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = point.healthBand.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f%% → %d%% target",
                                plan.currentMarginPct,
                                targetInt
                            ),
                            style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = JobsiteDarkInkMuted
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("margin_remediation_top_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = JobsiteDarkInkMuted
                    )
                }
            }

            // Current Job Baseline Strip
            Surface(
                color = JobsiteDarkSurfaceLow,
                border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BaselineMiniStat(
                        label = "Pre-Tax Quote",
                        value = EstimateCalculator.formatCurrency(plan.currentRevenue),
                        valueColor = JobsiteDarkInk
                    )
                    BaselineMiniStat(
                        label = if (costBasis == PnlCostBasis.ACTUALS && point.hasActualReceipts) "Receipts" else "Materials",
                        value = EstimateCalculator.formatCurrency(plan.currentMaterialCost),
                        valueColor = VerifiedTealLight
                    )
                    BaselineMiniStat(
                        label = if (plan.currentLaborHours > 0.0) {
                            "Labor (${formatCompactHours(plan.currentLaborHours)}h)"
                        } else {
                            "Labor"
                        },
                        value = EstimateCalculator.formatCurrency(plan.currentLaborCost),
                        valueColor = SafetyAmberBright,
                        alignEnd = true
                    )
                }
            }

            // 1. Price Increase Option
            RemediationOptionCard(
                icon = Icons.AutoMirrored.Filled.TrendingUp,
                iconBg = ProfitGreenDarkContainer,
                iconTint = ProfitGreenBright,
                title = stringResource(R.string.margin_remediation_option_price_title),
                primaryMetric = "+${EstimateCalculator.formatCurrency(plan.priceIncreaseNeeded)}",
                primaryMetricColor = ProfitGreenBright,
                metricTestTag = "remediation_price_increase_value",
                subtitle = "Raise pre-tax quote total to ${EstimateCalculator.formatCurrency(plan.targetPreTaxQuoteTotal)} while keeping current material and labor costs unchanged.",
                secondaryNote = null
            )

            // 2. Labor Cost Reduction Option (dollars + approx labor hours)
            val laborDetail = buildString {
                append("Cut labor cost without raising the client's ${EstimateCalculator.formatCurrency(plan.currentRevenue)} quote")
                if (plan.impliedHourlyLaborRate > BigDecimal.ZERO && plan.laborHoursReductionNeeded > 0.0) {
                    append(" — approx. ${formatCompactHours(plan.laborHoursReductionNeeded)} hrs at ${EstimateCalculator.formatCurrency(plan.impliedHourlyLaborRate)}/hr")
                    if (plan.currentLaborHours > 0.0) {
                        append(" (of ${formatCompactHours(plan.currentLaborHours)} hrs quoted)")
                    }
                    append(".")
                } else {
                    append(".")
                }
            }
            val laborFeasibilityNote = if (!plan.canAchieveByLaborAlone && plan.laborCostReductionNeeded > BigDecimal.ZERO) {
                "Exceeds current labor (${EstimateCalculator.formatCurrency(plan.currentLaborCost)}) — combine with a price increase or material savings."
            } else {
                null
            }
            RemediationOptionCard(
                icon = Icons.Default.Build,
                iconBg = SafetyAmberDarkContainer,
                iconTint = SafetyAmberBright,
                title = stringResource(R.string.margin_remediation_option_labor_title),
                primaryMetric = "-${EstimateCalculator.formatCurrency(plan.laborCostReductionNeeded)}",
                primaryMetricColor = SafetyAmberBright,
                metricTestTag = "remediation_labor_reduction_value",
                secondaryBadge = if (plan.impliedHourlyLaborRate > BigDecimal.ZERO && plan.laborHoursReductionNeeded > 0.0) {
                    "≈ -${formatCompactHours(plan.laborHoursReductionNeeded)} hrs"
                } else {
                    null
                },
                subtitle = laborDetail,
                secondaryNote = laborFeasibilityNote
            )

            // 3. Material Cost Reduction Option
            val materialLabel = if (costBasis == PnlCostBasis.ACTUALS && point.hasActualReceipts) {
                "logged material spend"
            } else {
                "material cost"
            }
            val materialFeasibilityNote = if (!plan.canAchieveByMaterialAlone && plan.materialCostReductionNeeded > BigDecimal.ZERO) {
                "Exceeds current materials (${EstimateCalculator.formatCurrency(plan.currentMaterialCost)}) — combine with a price increase or labor savings."
            } else {
                null
            }
            RemediationOptionCard(
                icon = Icons.Default.Inventory2,
                iconBg = VerifiedTealDarkContainer,
                iconTint = VerifiedTealLight,
                title = stringResource(R.string.margin_remediation_option_material_title),
                primaryMetric = "-${EstimateCalculator.formatCurrency(plan.materialCostReductionNeeded)}",
                primaryMetricColor = VerifiedTealLight,
                metricTestTag = "remediation_material_reduction_value",
                subtitle = "Reduce $materialLabel to hit $targetInt% margin without raising the client's ${EstimateCalculator.formatCurrency(plan.currentRevenue)} quote.",
                secondaryNote = materialFeasibilityNote
            )

            // Brief Estimator Tip
            Surface(
                color = SafetyAmberDarkContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, SafetyAmberBright.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = SafetyAmberBright,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.margin_remediation_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = SafetyAmberOnDarkContainer
                    )
                }
            }

            HorizontalDivider(color = JobsiteDarkOutline.copy(alpha = 0.6f))

            // Footer Buttons: Close + Edit Quote ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, JobsiteDarkOutline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = JobsiteDarkInk),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("margin_remediation_close_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                Button(
                    onClick = onEditQuote,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafetyAmberBright,
                        contentColor = StructuralSlate
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1.35f)
                        .heightIn(min = 48.dp)
                        .testTag("margin_remediation_edit_quote_button")
                ) {
                    Text(
                        text = stringResource(R.string.margin_remediation_edit_quote_cta),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RemediationOptionCard(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    primaryMetric: String,
    primaryMetricColor: Color,
    metricTestTag: String,
    subtitle: String,
    secondaryNote: String?,
    secondaryBadge: String? = null
) {
    Surface(
        color = JobsiteDarkSurfaceHigh,
        border = BorderStroke(1.dp, JobsiteDarkOutline.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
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
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = JobsiteDarkInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = primaryMetric,
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = primaryMetricColor,
                        modifier = Modifier.testTag(metricTestTag)
                    )
                    if (!secondaryBadge.isNullOrBlank()) {
                        Text(
                            text = secondaryBadge,
                            style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = primaryMetricColor.copy(alpha = 0.88f)
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JobsiteDarkInkMuted
            )
            if (!secondaryNote.isNullOrBlank()) {
                Text(
                    text = secondaryNote,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = AlertCrimsonLight
                )
            }
        }
    }
}

@Composable
private fun BaselineMiniStat(
    label: String,
    value: String,
    valueColor: Color,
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
            color = valueColor
        )
    }
}

private fun formatCompactHours(hours: Double): String {
    val rounded = kotlin.math.round(hours * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) {
        String.format(Locale.US, "%.0f", rounded)
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}
