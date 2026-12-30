package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.EgressChecker
import com.example.domain.EgressPlan

/** "The egress window is missing 12 things", with a tap to see and add them. [onSee] is null where they're already showing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EgressGapPart(gap: EgressChecker.Gap, onSee: (() -> Unit)?, onKeep: ((String) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("egress_gap")) {
        Text("Egress window", style = MaterialTheme.typography.titleSmall)
        val n = gap.missing.size
        Text(
            if (n == 0) "The hours on it look short."
            else "$n ${if (n == 1) "thing isn't" else "things aren't"} on this quote: ${gap.missing.take(4).joinToString("; ")}${if (n > 4) "; and ${n - 4} more" else ""}." +
                if (gap.shortHours) " Some numbers on the quote look short too." else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
        )
        FlowRow {
            if (onSee != null) TextButton(onClick = onSee, modifier = Modifier.testTag("see_egress")) { Text("See and add them") }
            if (onKeep != null) TextButton(onClick = { onKeep(gap.key) }, modifier = Modifier.testTag("keep_egress")) { Text("It's right as is") }
        }
    }
}

/** What the egress check works from. The dig price is remembered for the next quote. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EgressPlanDialog(start: EgressPlan?, onSave: (EgressPlan) -> Unit, onUseQuote: () -> Unit, onClose: () -> Unit) {
    var p by remember { mutableStateOf((start ?: EgressPlan()).copy(fromQuote = false, guessed = emptyList())) }
    var dig by remember { mutableStateOf(plain(p.digPrice)) }

    @Composable
    fun pick(label: String, on: Boolean, tag: String, set: () -> Unit) = FilterChip(selected = on, onClick = set, label = { Text(label) }, modifier = Modifier.testTag(tag))

    @Composable
    fun ask(text: String, chips: @Composable () -> Unit) {
        Text(text, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Egress window") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ask("Foundation wall you cut through") {
                    pick("Block", p.block, "egress_block") { p = p.copy(block = true) }
                    pick("Solid concrete", !p.block, "egress_poured") { p = p.copy(block = false) }
                }
                ask("Opening") {
                    pick("My crew cuts it", p.newOpening && !p.cutterHired, "egress_crew_cuts") { p = p.copy(newOpening = true, cutterHired = false) }
                    pick("Hired cutter", p.newOpening && p.cutterHired, "egress_cutter") { p = p.copy(newOpening = true, cutterHired = true) }
                    pick("Already there", !p.newOpening, "egress_there") { p = p.copy(newOpening = false) }
                }
                ask("Way out of the well") {
                    pick("Steps built in", p.stepsBuiltIn, "egress_steps") { p = p.copy(stepsBuiltIn = true) }
                    pick("Needs a ladder", !p.stepsBuiltIn, "egress_ladder") { p = p.copy(stepsBuiltIn = false) }
                }
                ask("Well drains to") {
                    pick("Footing drain", p.footingDrain, "egress_footing") { p = p.copy(footingDrain = true) }
                    pick("Gravel", !p.footingDrain, "egress_gravel") { p = p.copy(footingDrain = false) }
                }
                ask("Excavator") {
                    listOf(0.5 to "½ day", 1.0 to "1 day", 1.5 to "1½ days", 2.0 to "2 days", 3.0 to "3 days").forEach { (d, label) ->
                        pick(label, p.digDays == d, "egress_days_${plain(d)}") { p = p.copy(digDays = d) }
                    }
                }
                NumberField("Excavator price a day \$", dig, "egress_dig") { dig = it }
                Note("With the operator and laborer. One day digs, the next backfills and tamps. A half-depth dig is a half day. If the line is already on the quote, change its Qty there.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IntBox("Windows", p.count) { p = p.copy(count = it) }
                    IntBox("Deep in", p.depthIn) { p = p.copy(depthIn = it) }
                    IntBox("Sill in", p.sillIn) { p = p.copy(sillIn = it) }
                }
                Note("Deep is from the yard to the bottom of the well. Sill is up from the finished floor, 0 if you don't know.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IntBox("Well wide", p.wellWidthIn) { p = p.copy(wellWidthIn = it) }
                    IntBox("Well out", p.wellOutIn) { p = p.copy(wellOutIn = it) }
                }
                TextButton(onClick = onUseQuote) { Text("Use what's read from the quote") }
            }
        },
        confirmButton = {
            val plan = p.copy(digPrice = dig.toDoubleOrNull() ?: -1.0)
            TextButton(enabled = plan.isUsable, onClick = { onSave(plan) }, modifier = Modifier.testTag("egress_save")) { Text("Save and check") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}
