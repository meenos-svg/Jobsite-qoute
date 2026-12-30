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
import com.example.domain.DeckPlan
import com.example.domain.FloorPlan
import com.example.domain.RoofPlan
import com.example.domain.RoomPlan

/** The roof the roof check works from: footprint, pitch, shape, or squares stated outright. */
@Composable
fun RoofPlanDialog(start: RoofPlan?, onSave: (RoofPlan) -> Unit, onUseQuote: () -> Unit, onClose: () -> Unit) {
    var p by remember { mutableStateOf(start ?: RoofPlan(40.0, 30.0)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Roof") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Footprint of the building (walls), or leave it at 0 and give squares.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dec("Length ft", p.lengthFt) { p = p.copy(lengthFt = it) }
                    Dec("Width ft", p.widthFt) { p = p.copy(widthFt = it) }
                    Dec("Pitch /12", p.pitch) { p = p.copy(pitch = it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dec("Overhang ft", p.overhangFt) { p = p.copy(overhangFt = it) }
                    Dec("Squares", p.statedSquares) { p = p.copy(statedSquares = it) }
                    Dec("Valleys ft", p.valleysFt) { p = p.copy(valleysFt = it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IntBox("Pipe boots", p.pipeBoots) { p = p.copy(pipeBoots = it) }
                    IntBox("Layers off", p.layersOff) { p = p.copy(layersOff = it.coerceIn(0, 3)) }
                    IntBox("Stories up", p.stories) { p = p.copy(stories = it.coerceIn(1, 4)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dec("Along a wall ft", p.wallFlashingFt) { p = p.copy(wallFlashingFt = it) }
                    IntBox("Chimneys", p.chimneys) { p = p.copy(chimneys = it.coerceIn(0, 6)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.hip, { p = p.copy(hip = it) }); Text("Hip roof", style = MaterialTheme.typography.bodySmall)
                    Checkbox(p.ridgeVent, { p = p.copy(ridgeVent = it) }); Text("Ridge vent", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onUseQuote) { Text("Use the roof read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = p.isUsable, onClick = { onSave(p) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

/** The rooms and floor type the flooring check works from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloorPlanDialog(start: FloorPlan?, onSave: (FloorPlan) -> Unit, onUseQuote: () -> Unit, onClose: () -> Unit) {
    var p by remember { mutableStateOf(start ?: FloorPlan(listOf(RoomPlan.Room("Room", 12.0, 12.0, windows = 0)))) }
    fun set(i: Int, r: RoomPlan.Room) { p = p.copy(rooms = p.rooms.toMutableList().also { it[i] = r }) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Floors") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FloorPlan.Type.entries.forEach { t -> FilterChip(p.type == t, { p = p.copy(type = t) }, label = { Text(t.label) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.trim, { p = p.copy(trim = it) }); Text("New baseboard / quarter round", style = MaterialTheme.typography.bodySmall)
                }
                p.rooms.forEachIndexed { i, r ->
                    Text(r.name, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dec("Length ft", r.lengthFt) { set(i, r.copy(lengthFt = it)) }
                        Dec("Width ft", r.widthFt) { set(i, r.copy(widthFt = it)) }
                        IntBox("Doorways", r.doors) { set(i, r.copy(doors = it)) }
                    }
                    if (p.rooms.size > 1) TextButton(onClick = { p = p.copy(rooms = p.rooms.filterIndexed { j, _ -> j != i }) }) { Text("Remove ${r.name}") }
                }
                TextButton(onClick = { p = p.copy(rooms = p.rooms + RoomPlan.Room("Room ${p.rooms.size + 1}", 12.0, 12.0, windows = 0)) }) { Text("+ Room") }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = p.isUsable, onClick = { onSave(p) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun Dec(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(DeckPlan.n(value)) }
    val typed = text.toDoubleOrNull()
    val shown = if (typed == null || typed == value) text else DeckPlan.n(value)
    OutlinedTextField(
        value = shown,
        onValueChange = { t -> text = t; t.toDoubleOrNull()?.takeIf { it >= 0 }?.let(onChange) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(92.dp)
    )
}
