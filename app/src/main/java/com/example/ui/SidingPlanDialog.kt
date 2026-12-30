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
import com.example.domain.SidingPlan

/** The wall faces the siding check works from. Save keeps the list for this quote on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SidingPlanDialog(
    start: SidingPlan?,
    onSave: (SidingPlan) -> Unit,
    onUseQuote: () -> Unit,
    onClose: () -> Unit
) {
    var plan by remember { mutableStateOf(start ?: SidingPlan(listOf(SidingPlan.Wall("Front", 40.0, 9.0)))) }
    fun set(i: Int, w: SidingPlan.Wall) { plan = plan.copy(walls = plan.walls.toMutableList().also { it[i] = w }) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Walls") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SidingPlan.Type.entries.forEach { t -> FilterChip(plan.type == t, { plan = plan.copy(type = t) }, label = { Text(t.label) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IntBox("Out corners", plan.outsideCorners) { plan = plan.copy(outsideCorners = it) }
                    IntBox("In corners", plan.insideCorners) { plan = plan.copy(insideCorners = it) }
                    Checkbox(plan.wrap, { plan = plan.copy(wrap = it) })
                    Text("House wrap", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FtBox("Flashing ft", plan.flashingFt) { plan = plan.copy(flashingFt = it) }
                    Checkbox(plan.tearOff, { plan = plan.copy(tearOff = it) })
                    Text("Old siding comes off", style = MaterialTheme.typography.bodySmall)
                }
                plan.walls.forEachIndexed { i, w ->
                    Text(w.name, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FtBox("Length ft", w.lengthFt) { set(i, w.copy(lengthFt = it)) }
                        FtBox("Height ft", w.heightFt) { set(i, w.copy(heightFt = it)) }
                        FtBox("Gable rise", w.gableRiseFt) { set(i, w.copy(gableRiseFt = it)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IntBox("Doors", w.doors) { set(i, w.copy(doors = it)) }
                        IntBox("Windows", w.windows) { set(i, w.copy(windows = it)) }
                        if (plan.walls.size > 1) TextButton(onClick = { plan = plan.copy(walls = plan.walls.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                    }
                }
                TextButton(onClick = { plan = plan.copy(walls = plan.walls + SidingPlan.Wall("Wall ${plan.walls.size + 1}", 20.0, plan.walls.last().heightFt)) }) { Text("+ Wall") }
                TextButton(onClick = onUseQuote) { Text("Use the list read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = plan.isUsable, onClick = { onSave(plan) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun FtBox(label: String, value: Double, onChange: (Double) -> Unit) {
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
