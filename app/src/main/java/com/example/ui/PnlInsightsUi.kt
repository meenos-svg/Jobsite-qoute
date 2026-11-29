package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.CategoryLaborInsight
import com.example.domain.EstimateCalculator
import com.example.domain.LaborInsightsSummary
import com.example.domain.WinRateSummary
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import kotlin.math.abs

/** P&L: monthly quotes sent / won / denied, close rate and average won job size. */
@Composable
fun WinRateCard(summary: WinRateSummary) {
    val sentColor = MaterialTheme.colorScheme.outline
    val wonColor = MaterialTheme.colorScheme.primary
    val deniedColor = MaterialTheme.colorScheme.error
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pnl_win_rate_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Win rate", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                InfoTip(HelpTopics.WinRate)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Close rate", summary.closeRatePct?.let { "$it%" } ?: "—", Modifier.weight(1f))
                Stat("Sent", summary.sentTotal.toString(), Modifier.weight(1f))
                Stat(
                    "Avg won job",
                    summary.averageWonJob?.let { EstimateCalculator.formatCurrency(it) } ?: "—",
                    Modifier.weight(1.4f)
                )
            }
            if (summary.sentTotal == 0) {
                Text(
                    "No sent quotes in the last 6 months yet. Mark quotes Sent, Won or Denied to fill this in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            val maxCount = summary.months.maxOf { it.sent }.coerceAtLeast(1)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .semantics {
                        contentDescription = summary.months.joinToString("; ") {
                            "${it.label}: ${it.sent} sent, ${it.won} won, ${it.denied} denied"
                        }
                    }
            ) {
                val groupW = size.width / summary.months.size
                val barW = (groupW / 4f).coerceAtMost(28f)
                summary.months.forEachIndexed { i, m ->
                    val x0 = i * groupW + (groupW - barW * 3 - 8f) / 2f
                    listOf(m.sent to sentColor, m.won to wonColor, m.denied to deniedColor)
                        .forEachIndexed { j, (count, color) ->
                            val h = size.height * count / maxCount
                            if (h > 0f) {
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(x0 + j * (barW + 4f), size.height - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }
                        }
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                summary.months.forEach { m ->
                    Text(
                        m.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Legend(sentColor, "Sent")
                Legend(wonColor, "Won")
                Legend(deniedColor, "Denied")
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoNumberLarge, maxLines = 1)
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .padding(0.dp)
        ) {
            Surface(color = color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
        }
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** P&L: which trades take longer (or shorter) than estimated, with a one-tap Price Book labor fix. */
@Composable
fun LaborInsightsCard(
    summary: LaborInsightsSummary,
    isAdmin: Boolean,
    onApply: (CategoryLaborInsight) -> Unit
) {
    var pending by remember { mutableStateOf<CategoryLaborInsight?>(null) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pnl_labor_insights_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Labor insights", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                InfoTip(HelpTopics.LaborInsights)
            }
            when {
                summary.completedJobsWithTime == 0 -> Text(
                    "Mark jobs Completed once their time is clocked. After a couple of jobs, this shows which trades run over your estimates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                summary.categories.isEmpty() -> Text(
                    "${summary.completedJobsWithTime} completed job(s): ${formatHours(summary.actualHours)} hrs actual vs " +
                        "${formatHours(summary.estimatedHours)} estimated. No trade is off by more than 10% yet. Nice bidding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    Text(
                        "From ${summary.completedJobsWithTime} completed job(s). Hours are clocked per job, so they're split across trades by estimate. Treat these as a guide.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    summary.categories.take(6).forEach { c ->
                        val over = c.ratio > 1.0
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("labor_insight_${c.category}")
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(c.category, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${if (over) "Takes" else "Runs"} ${abs(c.percentDiff)}% ${if (over) "longer" else "shorter"} than estimated • ${c.jobCount} job(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                (if (c.percentDiff > 0) "+" else "") + "${c.percentDiff}%",
                                style = MonoNumberMedium,
                                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            if (isAdmin) {
                                Spacer(Modifier.width(6.dp))
                                FilledTonalButton(
                                    onClick = { pending = c },
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) { Text("Adjust") }
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.let { c ->
        val pct = Math.round((com.example.domain.LaborInsightsCalculator.safeAdjustment(c.ratio) - 1.0) * 100.0)
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Adjust ${c.category} labor?") },
            text = {
                Text(
                    "Change the labor hours on every ${c.category} item in your Price Book by " +
                        "${if (pct >= 0) "+" else ""}$pct%. Future estimates use the new numbers; existing estimates don't change."
                )
            },
            confirmButton = { TextButton(onClick = { onApply(c); pending = null }) { Text("Adjust") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}
