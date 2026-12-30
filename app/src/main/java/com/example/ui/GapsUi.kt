package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.EstimateCalculator
import com.example.domain.JobGaps
import com.example.domain.QuoteLaborCheck

class GapActions(val onAdd: (List<JobGaps.Need>) -> Unit, val onSkip: (List<String>) -> Unit)

internal fun gapActions(viewModel: JobSiteViewModel, estimateId: Long) =
    GapActions(onAdd = { viewModel.addGaps(estimateId, it) }, onSkip = { viewModel.keepAllAsIs(estimateId, it) })

/** Parts and work the quote may be missing, one short block per trade that opens up. [actions] is null when the quote can't be changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GapsPart(check: QuoteLaborCheck.Result, actions: GapActions?) {
    if (check.gaps.isEmpty()) return
    val small = MaterialTheme.typography.bodySmall
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("gaps")) {
        Text("Parts and work that may be missing", style = MaterialTheme.typography.titleSmall)
        check.gaps.groupBy { it.trade }.forEach { (trade, needs) ->
            key(trade) {
                var open by rememberSaveable { mutableStateOf(false) }
                Text("${trade.label}: ${needs.size}", style = MaterialTheme.typography.bodyMedium)
                if (!open) Text(needs.joinToString("; ") { it.label.substringBefore(":") } + ".", style = small, color = MaterialTheme.colorScheme.error)
                else needs.forEach { need ->
                    key(need.key) {
                        Text(need.label, style = small, color = MaterialTheme.colorScheme.error)
                        Note(need.why)
                        need.line?.let { l ->
                            Note(listOfNotNull(
                                EstimateCalculator.formatDecimal(l.qty) + (if (l.unit == "each") "" else " ${l.unit}") +
                                    if (l.unitMaterialCost > 0.0) " at ${EstimateCalculator.formatCurrency(l.unitMaterialCost)}" else "",
                                "${EstimateCalculator.formatDecimal(l.laborHours)} man-hours".takeIf { l.laborHours > 0.0 }
                            ).joinToString(", ") + if (l.needsVerification) ". Starting numbers." else ". From your Price Book.")
                        }
                        if (actions != null) FlowRow {
                            if (need.line != null) TextButton(onClick = { actions.onAdd(listOf(need)) }, modifier = Modifier.testTag("add_${need.key}")) { Text("Add") }
                            TextButton(onClick = { actions.onSkip(listOf(need.key)) }, modifier = Modifier.testTag("skip_${need.key}")) { Text("Not on this job") }
                        }
                    }
                }
                val lines = needs.mapNotNull { it.line }
                if (open && actions != null && lines.size > 1) Note("All ${lines.size}: " + totalChange(check, check.totalWithLines(lines)))
                FlowRow {
                    if (!open) TextButton(onClick = { open = true }, modifier = Modifier.testTag("see_gaps_$trade")) { Text(if (actions != null) "See and add" else "See") }
                    else {
                        if (actions != null && lines.size > 1) TextButton(onClick = { actions.onAdd(needs.filter { it.line != null }) }, modifier = Modifier.testTag("add_gaps_$trade")) { Text("Add all ${lines.size}") }
                        TextButton(onClick = { open = false }) { Text("Close") }
                    }
                    if (actions != null) TextButton(onClick = { actions.onSkip(needs.map { it.key }) }, modifier = Modifier.testTag("skip_gaps_$trade")) { Text(if (needs.size == 1) "Not on this job" else "None on this job") }
                }
            }
        }
    }
}
