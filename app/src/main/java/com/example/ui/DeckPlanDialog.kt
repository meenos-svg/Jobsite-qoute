package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.example.domain.DeckFacts
import com.example.domain.DeckPlan

/**
 * The deck plan the takeoff works from: levels, stair flights, landings, joist spacing, decking and railing type.
 * Starts from the plan read from the quote (or a blank 12x8 deck). Save keeps it for this quote on this phone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckPlanDialog(
    start: DeckPlan?,
    onSave: (DeckPlan) -> Unit,
    onUseQuote: () -> Unit,
    onClose: () -> Unit
) {
    var plan by remember {
        mutableStateOf(start ?: DeckPlan(levels = listOf(DeckPlan.Level("Deck", 12.0, 8.0, 3.0))))
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Deck plan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Width runs along the house, depth out from it. Heights are grade to the top of the decking.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Decking", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DeckFacts.Decking.entries.forEach { d ->
                        FilterChip(selected = plan.decking == d, onClick = { plan = plan.copy(decking = d) }, label = { Text(d.label) })
                    }
                }
                Text("Railing", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DeckFacts.Railing.entries.forEach { r ->
                        FilterChip(selected = plan.railing == r, onClick = { plan = plan.copy(railing = r) }, label = { Text(r.label) })
                    }
                }
                Num("Joists on center (in)", plan.joistOcIn.toDouble()) { plan = plan.copy(joistOcIn = it.toInt().coerceIn(8, 24)) }

                plan.levels.forEachIndexed { i, l ->
                    fun set(n: DeckPlan.Level) { plan = plan.copy(levels = plan.levels.toMutableList().also { it[i] = n }) }
                    Text("Level: ${l.name}", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Num("Width ft", l.widthFt, Modifier.width(96.dp)) { set(l.copy(widthFt = it)) }
                        Num("Depth ft", l.depthFt, Modifier.width(96.dp)) { set(l.copy(depthFt = it)) }
                        Num("Height ft", l.heightFt, Modifier.width(96.dp)) { set(l.copy(heightFt = it)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Num("Joist 2x", l.joist.toDouble(), Modifier.width(96.dp)) { set(l.copy(joist = it.toInt().coerceIn(6, 12))) }
                        Num("Beam 2x", l.beam.toDouble(), Modifier.width(96.dp)) { set(l.copy(beam = it.toInt().coerceIn(6, 12))) }
                        Num("Beam plies", l.beamPlies.toDouble(), Modifier.width(96.dp)) { set(l.copy(beamPlies = it.toInt().coerceIn(1, 4))) }
                    }
                    // the designer's number from his span chart; blank = not set (the check won't touch beam posts)
                    var postsText by remember(i) { mutableStateOf(l.beamPosts?.toString() ?: "") }
                    OutlinedTextField(
                        value = postsText,
                        onValueChange = { t -> postsText = t; set(l.copy(beamPosts = t.toIntOrNull()?.takeIf { it in 2..20 })) },
                        label = { Text("Posts under each beam (your span chart)", style = MaterialTheme.typography.labelSmall) },
                        placeholder = { Text("rough guess ${com.example.domain.DeckTakeoff.guessPostsPerBeam(l)}") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = l.attached, onCheckedChange = { set(l.copy(attached = it)) })
                        Text("On a ledger (attached to the house)", style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.levels.size > 1) TextButton(onClick = { plan = plan.copy(levels = plan.levels.filterIndexed { j, _ -> j != i }) }) { Text("Remove ${l.name}") }
                }
                TextButton(onClick = {
                    val last = plan.levels.last()
                    plan = plan.copy(levels = plan.levels + last.copy(name = "Level ${plan.levels.size + 1}", heightFt = last.heightFt + 8))
                }) { Text("+ Level") }

                Text("Stair flights (from grade up)", style = MaterialTheme.typography.titleSmall)
                plan.flights.forEachIndexed { i, f ->
                    fun set(n: DeckPlan.Flight) { plan = plan.copy(flights = plan.flights.toMutableList().also { it[i] = n }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Num("Rise ft", f.riseFt, Modifier.width(88.dp)) { set(f.copy(riseFt = it)) }
                        Num("Width ft", f.widthFt, Modifier.width(88.dp)) { set(f.copy(widthFt = it)) }
                        TextButton(onClick = { plan = plan.copy(flights = plan.flights.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                    }
                    if (f.to.isNotBlank()) Text("Goes ${f.to}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    plan = plan.copy(flights = plan.flights + DeckPlan.Flight(plan.levels.first().heightFt, plan.flights.lastOrNull()?.widthFt ?: 3.0,
                        "to ${plan.levels.first().name.lowercase()} deck"))
                }) { Text("+ Flight") }

                Text("Landings", style = MaterialTheme.typography.titleSmall)
                plan.landings.forEachIndexed { i, g ->
                    fun set(n: DeckPlan.Landing) { plan = plan.copy(landings = plan.landings.toMutableList().also { it[i] = n }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Num("W ft", g.widthFt, Modifier.width(72.dp)) { set(g.copy(widthFt = it)) }
                        Num("D ft", g.depthFt, Modifier.width(72.dp)) { set(g.copy(depthFt = it)) }
                        Num("H ft", g.heightFt, Modifier.width(72.dp)) { set(g.copy(heightFt = it)) }
                        TextButton(onClick = { plan = plan.copy(landings = plan.landings.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
                    }
                }
                TextButton(onClick = { plan = plan.copy(landings = plan.landings + DeckPlan.Landing(4.0, 4.0, plan.levels.last().heightFt / 2)) }) { Text("+ Landing") }

                TextButton(onClick = onUseQuote) { Text("Use the plan read from the quote") }
            }
        },
        confirmButton = { TextButton(enabled = plan.isUsable, onClick = { onSave(plan) }) { Text("Save and check") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

/** A number box that keeps what's typed until it reads as a number. */
@Composable
private fun Num(label: String, value: Double, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(DeckPlan.n(value)) }
    val typed = text.toDoubleOrNull()
    val shown = if (typed == null || typed == value) text else DeckPlan.n(value)
    OutlinedTextField(
        value = shown,
        onValueChange = { t -> text = t; t.toDoubleOrNull()?.takeIf { it >= 0 }?.let(onChange) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}
