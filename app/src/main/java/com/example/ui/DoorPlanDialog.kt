package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.DoorPlan

/** The door and window openings the door check works from. Save keeps the list for this quote on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DoorPlanDialog(
    start: DoorPlan?,
    onSave: (DoorPlan) -> Unit,
    onUseQuote: () -> Unit,
    onClose: () -> Unit
) {
    var plan by remember { mutableStateOf(start ?: DoorPlan(listOf(DoorPlan.Opening(DoorPlan.Kind.INTERIOR, 1, 32)))) }
    fun set(i: Int, o: DoorPlan.Opening) { plan = plan.copy(openings = plan.openings.toMutableList().also { it[i] = o }) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Openings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "One row per kind and size. Widened = the rough opening is cut wider (new header, studs, patch).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                plan.openings.forEachIndexed { i, o ->
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DoorPlan.Kind.entries.forEach { k ->
                            FilterChip(selected = o.kind == k, onClick = { set(i, o.copy(kind = k)) }, label = { Text(k.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IntBox("How many", o.count) { set(i, o.copy(count = it.coerceIn(1, 99))) }
                        IntBox("Width in", o.widthIn) { set(i, o.copy(widthIn = it)) }
                        IntBox("Height in", o.heightIn) { set(i, o.copy(heightIn = it)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = o.widen, onCheckedChange = { set(i, o.copy(widen = it)) })
                        Text("Widened", style = MaterialTheme.typography.bodySmall)
                        Checkbox(checked = o.bearing, onCheckedChange = { set(i, o.copy(bearing = it)) })
                        Text("Bearing wall", style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.openings.size > 1) TextButton(onClick = { plan = plan.copy(openings = plan.openings.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                }
                TextButton(onClick = { plan = plan.copy(openings = plan.openings + DoorPlan.Opening(DoorPlan.Kind.INTERIOR, 1, 32)) }) { Text("+ Opening") }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = plan.isUsable, onClick = { onSave(plan) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
internal fun IntBox(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    val typed = text.toIntOrNull()
    val shown = if (typed == null || typed == value) text else value.toString()
    OutlinedTextField(
        value = shown,
        onValueChange = { t -> text = t; t.toIntOrNull()?.takeIf { it >= 0 }?.let(onChange) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(92.dp)
    )
}
