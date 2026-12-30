package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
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
import com.example.domain.HouseCleaning
import com.example.domain.JobSupplies
import com.example.domain.QuoteLaborCheck

class SupplyActions(
    val onAdd: (List<JobSupplies.Need>) -> Unit,
    val onSkip: (String) -> Unit,
    /** The cleaning line, and whether he typed the hours himself. */
    val onAddCleaning: (EstimateLineItemEntity, Boolean) -> Unit
)

internal fun supplyActions(viewModel: JobSiteViewModel, estimateId: Long) = SupplyActions(
    onAdd = { viewModel.addSupplies(estimateId, it) },
    onSkip = { viewModel.keepAsIs(estimateId, it) },
    onAddCleaning = { line, typed -> viewModel.addCleaning(estimateId, line, typed) }
)

/** Blades and trash bags the quote is missing, and a cleaner if he wants one. [actions] is null when the quote can't be changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SuppliesPart(check: QuoteLaborCheck.Result, actions: SupplyActions?) {
    val missing = check.supplies.missing
    val offerCleaner = actions != null && !check.supplies.hasCleaner
    if (missing.isEmpty() && !offerCleaner) return
    val small = MaterialTheme.typography.bodySmall
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("supplies")) {
        if (missing.isNotEmpty()) Text("Not on this quote", style = MaterialTheme.typography.titleSmall)
        missing.forEach { need ->
            key(need.kind) {
                Text(need.kind.label, style = MaterialTheme.typography.bodyMedium)
                Text(need.why, style = small, color = MaterialTheme.colorScheme.error)
                if (actions != null) {
                    val l = need.line
                    Note("${l.itemName}: ${EstimateCalculator.formatDecimal(l.qty)} at ${EstimateCalculator.formatCurrency(l.unitMaterialCost)}" + if (l.needsVerification) ", a starting price" else ", from your Price Book")
                    FlowRow {
                        TextButton(onClick = { actions.onAdd(listOf(need)) }, modifier = Modifier.testTag("add_supply_${need.kind}")) { Text("Add") }
                        TextButton(onClick = { actions.onSkip(need.key) }, modifier = Modifier.testTag("skip_supply_${need.kind}")) { Text("Not on this job") }
                    }
                }
            }
        }
        if (actions != null && missing.size > 1) TextButton(onClick = { actions.onAdd(missing) }, modifier = Modifier.testTag("add_all_supplies")) { Text("Add all ${missing.size}") }
        if (actions != null && offerCleaner) CleanerOffer(check, actions.onAddCleaning)
    }
}

/** Closed until he taps it. The hours fill in from the size and the dust until he types his own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CleanerOffer(check: QuoteLaborCheck.Result, onAdd: (EstimateLineItemEntity, Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("offer_cleaner")) { Text("Add a house cleaner") }
        return
    }
    val start = check.supplies.cleaning
    val label = MaterialTheme.typography.bodyMedium
    var sqFt by rememberSaveable { mutableStateOf(start.sqFt.takeIf { it > 0.0 }?.let { Math.round(it).toString() }.orEmpty()) }
    var dust by rememberSaveable { mutableStateOf(start.dust) }
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var skipped by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val job = HouseCleaning.Job(sqFt.toDoubleOrNull() ?: 0.0, dust)

    Text("House cleaner after the job", style = MaterialTheme.typography.titleSmall)
    NumberField("Square feet to clean", sqFt, "clean_sqft") { sqFt = it }
    Text("How dirty?", style = label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HouseCleaning.Dust.entries.forEach { d -> FilterChip(selected = d == dust, onClick = { dust = d }, label = { Text(d.label) }, modifier = Modifier.testTag("dust_$d")) }
    }
    val text = typed ?: EstimateCalculator.formatDecimal(job.hours)
    NumberField("Cleaning hours", text, "clean_hours") { typed = it }
    if (typed == null) Note(
        (if (job.sqFt <= 0.0) "Put in the square feet for a better number. " else "") +
            "An estimate: ${dust.sqFtPerHour} sq ft an hour, ${HouseCleaning.LEAST_HOURS} hours at least, at your labor rate. Change it if it looks off."
    )

    Text("Supplies to charge for", style = label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HouseCleaning.Supply.entries.forEach { s ->
            val on = s.name !in skipped
            FilterChip(selected = on, onClick = { skipped = if (on) skipped + s.name else skipped - s.name },
                label = { Text("${s.label} \$${EstimateCalculator.formatDecimal(s.price)}") }, modifier = Modifier.testTag("clean_$s"))
        }
    }
    val picked = HouseCleaning.Supply.entries.filter { it.name !in skipped }
    Note(
        "${EstimateCalculator.formatCurrency(HouseCleaning.suppliesPrice(job, picked))} of supplies" + (if (job.sets > 1) ", ${job.sets} of each for this size" else "") +
            ". Rough prices. Tap one to leave it off. The cleaner buys them and turns in the receipt, so they stay off your material list."
    )
    if (HouseCleaning.Supply.BLEACH in picked) Text(HouseCleaning.BLEACH_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

    text.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { hours ->
        val line = HouseCleaning.line(0, job, hours, typed != null, picked)
        TextButton(onClick = { onAdd(line, typed != null) }, modifier = Modifier.testTag("add_cleaner")) { Text("Add the cleaner") }
        Note(totalChange(check, check.totalWithCleaning(line, hours.takeIf { typed != null })) + " It goes on as one line, so the customer sees one price for cleaning.")
    }
}
