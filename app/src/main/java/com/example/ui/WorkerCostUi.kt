package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.EstimateCalculator
import com.example.domain.JobActuals
import com.example.domain.QuoteMargin
import java.util.Locale

/** P&L: what the margins count for a man-hour, with the box to set or change it. Admins only. */
@Composable
fun WorkerCostCard(crewCostPerHour: Double, onSave: (Double) -> Unit) {
    val known = JobActuals.knowsCrewCost(crewCostPerHour)
    var changing by rememberSaveable { mutableStateOf(false) }
    Surface(
        color = if (known) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("pnl_worker_cost_card")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (known) "Labor counts at ${EstimateCalculator.formatCurrency(crewCostPerHour)} an hour, what a worker costs you."
                else "These margins aren't right yet. Labor is counted at the rate you charge, so it shows no profit on labor. Put in what a worker costs you.",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold
            )
            Text("Margin is the share of the price left after materials and labor. Your overhead still comes out of it.", style = MaterialTheme.typography.bodySmall)
            if (!known || changing) CrewCostField(crewCostPerHour) { onSave(it); changing = false }
            else TextButton(onClick = { changing = true }, modifier = Modifier.testTag("pnl_worker_cost_change")) { Text("Change") }
        }
    }
}

/** The quote bar's margin; tapping it always opens the worker cost. Until a worker's cost is saved it asks for that instead of showing a wrong number. Admins only. */
@Composable
fun QuoteMarginChip(margin: QuoteMargin, targetPct: Double, workerCost: Double = 0.0, onSaveWorkerCost: (Double) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val under = margin.knowsCost && margin.pct < targetPct
    fun pct(v: Double) = String.format(Locale.US, "%.1f%%", v)
    Surface(
        color = if (under) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
        contentColor = when {
            under -> MaterialTheme.colorScheme.onErrorContainer
            margin.knowsCost -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.primary
        },
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .clickable { asking = true }
            .testTag("admin_estimate_margin_badge")
    ) {
        Text(
            when {
                !margin.knowsCost -> "Margin: tap to set worker cost"
                under -> "Margin ${pct(margin.pct)} (${EstimateCalculator.formatCurrency(margin.profit)}), under your ${EstimateCalculator.formatDecimal(targetPct)}%"
                else -> "Margin ${pct(margin.pct)} (${EstimateCalculator.formatCurrency(margin.profit)})"
            },
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = if (under) 6.dp else 0.dp, vertical = 2.dp)
        )
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("What does a worker cost you?") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { CrewCostField(workerCost) { onSaveWorkerCost(it); asking = false } } },
        confirmButton = { TextButton(onClick = { asking = false }) { Text("Close") } }
    )
}
