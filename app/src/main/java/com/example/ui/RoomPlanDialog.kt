package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import com.example.domain.DeckPlan
import com.example.domain.RoomPlan

/** The rooms the drywall and paint check works from. Save keeps the list for this quote on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomPlanDialog(
    start: RoomPlan?,
    onSave: (RoomPlan) -> Unit,
    onUseQuote: () -> Unit,
    onClose: () -> Unit
) {
    var plan by remember { mutableStateOf(start ?: RoomPlan(listOf(RoomPlan.Room("Room", 12.0, 12.0)))) }
    fun set(i: Int, r: RoomPlan.Room) { plan = plan.copy(rooms = plan.rooms.toMutableList().also { it[i] = r }) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Rooms") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("What the job covers", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(plan.drywallWalls, { plan = plan.copy(drywallWalls = !plan.drywallWalls, rooms = plan.rooms.map { it.copy(drywallWalls = null) }) }, label = { Text("Drywall walls") })
                    FilterChip(plan.drywallCeilings, { plan = plan.copy(drywallCeilings = !plan.drywallCeilings, rooms = plan.rooms.map { it.copy(drywallCeiling = null) }) }, label = { Text("Drywall ceilings") })
                    FilterChip(plan.paintWalls, { plan = plan.copy(paintWalls = !plan.paintWalls, rooms = plan.rooms.map { it.copy(paintWalls = null) }) }, label = { Text("Paint walls") })
                    FilterChip(plan.paintCeilings, { plan = plan.copy(paintCeilings = !plan.paintCeilings, rooms = plan.rooms.map { it.copy(paintCeiling = null) }) }, label = { Text("Paint ceilings") })
                    FilterChip(plan.paintTrim, { plan = plan.copy(paintTrim = !plan.paintTrim, rooms = plan.rooms.map { it.copy(paintTrim = null) }) }, label = { Text("Paint trim") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IntBox("Coats", plan.coats) { plan = plan.copy(coats = it.coerceIn(1, 4)) }
                }
                plan.rooms.forEachIndexed { i, r ->
                    var name by remember(i) { mutableStateOf(r.name) }
                    OutlinedTextField(name, { name = it; set(i, r.copy(name = it.ifBlank { "Room" })) }, label = { Text("Room") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DecBox("Length ft", r.lengthFt) { set(i, r.copy(lengthFt = it)) }
                        DecBox("Width ft", r.widthFt) { set(i, r.copy(widthFt = it)) }
                        DecBox("Wall ht ft", r.heightFt) { set(i, r.copy(heightFt = it)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IntBox("Doors", r.doors) { set(i, r.copy(doors = it)) }
                        IntBox("Windows", r.windows) { set(i, r.copy(windows = it)) }
                        Checkbox(checked = r.ceiling, onCheckedChange = { set(i, r.copy(ceiling = it)) })
                        Text("Ceiling", style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.rooms.size > 1) TextButton(onClick = { plan = plan.copy(rooms = plan.rooms.filterIndexed { j, _ -> j != i }) }) { Text("Remove ${r.name}") }
                }
                TextButton(onClick = { plan = plan.copy(rooms = plan.rooms + RoomPlan.Room("Room ${plan.rooms.size + 1}", 12.0, 12.0, plan.rooms.last().heightFt)) }) { Text("+ Room") }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = plan.isUsable, onClick = { onSave(plan) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun DecBox(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(DeckPlan.n(value)) }
    val typed = text.toDoubleOrNull()
    val shown = if (typed == null || typed == value) text else DeckPlan.n(value)
    OutlinedTextField(
        value = shown,
        onValueChange = { t -> text = t; t.toDoubleOrNull()?.takeIf { it > 0 }?.let(onChange) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
        modifier = Modifier.width(92.dp)
    )
}
