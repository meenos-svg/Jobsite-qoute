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
import com.example.data.EstimateLineItemEntity
import com.example.domain.EstimateCalculator
import com.example.domain.FitCheck

class FitActions(
    val onRemove: (EstimateLineItemEntity) -> Unit,
    val onKeep: (String) -> Unit,
    val onNotDuplicate: (EstimateLineItemEntity, EstimateLineItemEntity) -> Unit
)

internal fun fitActions(viewModel: JobSiteViewModel, estimateId: Long) = FitActions(
    onRemove = { viewModel.removeOddLine(it) },
    onKeep = { viewModel.keepAsIs(estimateId, it) },
    onNotDuplicate = { a, b -> viewModel.markNotDuplicate(a, listOf(b)); viewModel.lookOver(estimateId) }
)

/** Lines that may not belong on this quote. [actions] is null when the quote can't be changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FitCheckPart(fit: FitCheck.Result, actions: FitActions?) {
    if (fit.isEmpty) return
    val small = MaterialTheme.typography.bodySmall
    val red = MaterialTheme.colorScheme.error
    fun named(l: EstimateLineItemEntity) = "${l.itemName} (${EstimateCalculator.formatDecimal(l.qty)} ${l.unit})"
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("fit_check")) {
        Text("Does this belong?", style = MaterialTheme.typography.titleSmall)
        fit.title?.let {
            Text("$it If the title is wrong, fix it and run the check again.", style = small, color = red)
            if (actions != null) TextButton(onClick = { actions.onKeep(fit.titleKey) }, modifier = Modifier.testTag("keep_title")) { Text("It's right") }
        }
        fit.odd.forEach { odd ->
            key(odd.line.id) {
                Text(named(odd.line), style = MaterialTheme.typography.bodyMedium)
                Text(odd.why, style = small, color = red)
                if (actions != null) FlowRow {
                    Remove("Remove", "remove_${odd.line.id}") { actions.onRemove(odd.line) }
                    TextButton(onClick = { actions.onKeep(FitCheck.keepKey(odd.line)) }, modifier = Modifier.testTag("keep_${odd.line.id}")) { Text("Keep it") }
                }
            }
        }
        fit.duplicates.forEach { (a, b) ->
            key(a.id, b.id) {
                Text("These may be the same thing:", style = small, color = red)
                Text("1. ${named(a)}\n2. ${named(b)}", style = MaterialTheme.typography.bodyMedium)
                if (actions != null) FlowRow {
                    Remove("Remove 1", "remove_first_${a.id}_${b.id}") { actions.onRemove(a) }
                    Remove("Remove 2", "remove_second_${a.id}_${b.id}") { actions.onRemove(b) }
                    TextButton(onClick = { actions.onNotDuplicate(a, b) }, modifier = Modifier.testTag("keep_both_${a.id}_${b.id}")) { Text("Keep both") }
                }
            }
        }
    }
}

/** Two taps, because the Undo that follows a delete is hidden behind this window. */
@Composable
private fun Remove(label: String, tag: String, onRemove: () -> Unit) {
    var sure by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { if (sure) onRemove() else sure = true }, modifier = Modifier.testTag(tag)) {
        Text(if (sure) "Tap again to remove" else label, color = if (sure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}
