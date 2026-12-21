package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import com.example.domain.ConcretePlan
import com.example.domain.DeckPlan
import com.example.domain.FramePlan

/** The walls the framing check counts lumber for. */
@Composable
fun FramePlanDialog(start: FramePlan?, onSave: (FramePlan) -> Unit, onUseQuote: () -> Unit, onClose: () -> Unit) {
    var p by remember { mutableStateOf(start ?: FramePlan(listOf(FramePlan.Wall("Wall", 12.0)))) }
    fun set(i: Int, w: FramePlan.Wall) { p = p.copy(walls = p.walls.toMutableList().also { it[i] = w }) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Walls to frame") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IntBox("Studs 2x", p.stud) { p = p.copy(stud = if (it >= 6) 6 else 4) }
                    IntBox("On center in", p.ocIn) { p = p.copy(ocIn = it.coerceIn(12, 24)) }
                }
                p.walls.forEachIndexed { i, w ->
                    Text(w.name, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Ft("Length ft", w.lengthFt) { set(i, w.copy(lengthFt = it)) }
                        Ft("Height ft", w.heightFt) { set(i, w.copy(heightFt = it)) }
                        IntBox("Openings", w.openings) { set(i, w.copy(openings = it)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IntBox("Corners/tees", w.corners) { set(i, w.copy(corners = it)) }
                        Checkbox(w.exterior, { set(i, w.copy(exterior = it)) }); Text("Exterior (sheathed)", style = MaterialTheme.typography.bodySmall)
                    }
                    if (p.walls.size > 1) TextButton(onClick = { p = p.copy(walls = p.walls.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                }
                TextButton(onClick = { p = p.copy(walls = p.walls + FramePlan.Wall("Wall ${p.walls.size + 1}", 12.0, p.walls.last().heightFt)) }) { Text("+ Wall") }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = p.isUsable, onClick = { onSave(p) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

/** The slabs and footings the concrete check works from. */
@Composable
fun ConcretePlanDialog(start: ConcretePlan?, onSave: (ConcretePlan) -> Unit, onUseQuote: () -> Unit, onClose: () -> Unit) {
    var p by remember { mutableStateOf(start ?: ConcretePlan(listOf(ConcretePlan.Slab("Slab", 10.0, 10.0)))) }
    fun set(i: Int, s: ConcretePlan.Slab) { p = p.copy(slabs = p.slabs.toMutableList().also { it[i] = s }) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Pours") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.bagged, { p = p.copy(bagged = it) }); Text("Bagged (80 lb), not ready-mix", style = MaterialTheme.typography.bodySmall)
                }
                p.slabs.forEachIndexed { i, s ->
                    Text(s.name, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Ft("Length ft", s.lengthFt) { set(i, s.copy(lengthFt = it)) }
                        Ft("Width ft", s.widthFt) { set(i, s.copy(widthFt = it)) }
                        Ft("Thick in", s.thickIn) { set(i, s.copy(thickIn = it)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ft("Gravel in", s.gravelIn) { set(i, s.copy(gravelIn = it)) }
                        Checkbox(s.mesh, { set(i, s.copy(mesh = it)) }); Text("Mesh", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { p = p.copy(slabs = p.slabs.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                    }
                }
                TextButton(onClick = { p = p.copy(slabs = p.slabs + ConcretePlan.Slab("Slab ${p.slabs.size + 1}", 10.0, 10.0)) }) { Text("+ Slab") }
                Text("Round footings", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IntBox("How many", p.footings) { p = p.copy(footings = it) }
                    Ft("Dia in", p.footingDiaIn) { p = p.copy(footingDiaIn = it) }
                    Ft("Depth in", p.footingDepthIn) { p = p.copy(footingDepthIn = it) }
                }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = p.isUsable, onClick = { onSave(p) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun Ft(label: String, value: Double, onChange: (Double) -> Unit) {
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
