package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.EstimateLineItemEntity
import com.example.domain.EstimateCalculator
import com.example.domain.PastJobs
import com.example.domain.QuoteLaborCheck

/** Shown before a draft is sent, printed or shared: the man-hours it pays for, to say yes to or go fix. */
@Composable
fun LaborCheckDialog(
    quoteTitle: String,
    check: QuoteLaborCheck.Result,
    showMoney: Boolean,
    onSetCrewCost: (Double) -> Unit,
    onSend: () -> Unit,
    onGoBack: () -> Unit,
    onUseHours: ((EstimateLineItemEntity, Double) -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onGoBack,
        title = { Text(if (check.needsALook) "Labor needs a look" else "Is the labor right?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On $quoteTitle:", style = MaterialTheme.typography.bodyMedium)
                LaborCheckSection(check, showMoney, onSetCrewCost, onUseHours.takeIf { showMoney })
            }
        },
        confirmButton = {
            if (check.needsALook) Button(onClick = onGoBack, modifier = Modifier.testTag("labor_check_go_back")) { Text("Go back and fix") }
            else Button(onClick = onSend, modifier = Modifier.testTag("labor_check_send")) { Text("Labor's right") }
        },
        dismissButton = {
            if (check.needsALook) TextButton(onClick = onSend, modifier = Modifier.testTag("labor_check_send")) { Text("Send anyway") }
            else TextButton(onClick = onGoBack, modifier = Modifier.testTag("labor_check_go_back")) { Text("Go back") }
        }
    )
}

/**
 * The labor part of Check quote and of [LaborCheckDialog]. [showMoney] is off for crew, who don't see what a worker costs.
 * [onUseHours] puts past jobs' hours on a line; null when the quote can't be changed.
 */
@Composable
fun LaborCheckSection(
    check: QuoteLaborCheck.Result,
    showMoney: Boolean,
    onSetCrewCost: (Double) -> Unit,
    onUseHours: ((EstimateLineItemEntity, Double) -> Unit)? = null
) {
    val small = MaterialTheme.typography.bodySmall
    val red = MaterialTheme.colorScheme.error
    fun money(v: java.math.BigDecimal) = EstimateCalculator.formatCurrency(v)
    fun hrs(v: Double) = EstimateCalculator.formatDecimal(v)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${hrs(check.hours)} man-hours on the whole job", style = MaterialTheme.typography.titleSmall)
        if (check.hours > 0.0) Text(
            "That's ${days(check.hours, 1)} for 1 person, or ${days(check.hours, 2)} for 2, at 8 hours a day.", style = small
        )
        if (showMoney) {
            if (check.rate > 0.0) Text(
                "You're charging ${money(check.chargedPerHour.toBigDecimal())} a man-hour" +
                    (if (check.markupPct > 0.0) ": your ${money(check.rate.toBigDecimal())} rate plus ${hrs(check.markupPct)}% markup." else "."),
                style = small
            )
            if (check.knowsCost) {
                Text("Labor price ${money(check.laborPrice)}, your crew costs ${money(check.cost)}.", style = small)
                Text(
                    if (check.losesMoney) "You lose ${money(check.left.abs())} on labor even if the hours are right."
                    else "That leaves ${money(check.left)} for overhead and profit. The price pays for ${hrs(check.paysFor(check.laborPrice) ?: 0.0)} man-hours before labor loses money.",
                    style = small, fontWeight = FontWeight.SemiBold, color = if (check.losesMoney) red else MaterialTheme.colorScheme.onSurface
                )
            } else {
                Text("Labor price ${money(check.laborPrice)}. Put in what a worker costs you to see if that covers it.", style = small)
                CrewCostField(onSetCrewCost)
            }
        }
        check.past?.let { PastJobsSection(it, check.hours, showMoney) }
        check.dump?.let { Text("• $it", style = small, color = red) }
        if (check.lines.isNotEmpty()) Text("Man-hours on each line", style = MaterialTheme.typography.titleSmall)
        check.lines.sortedWith(compareBy<QuoteLaborCheck.Line> { it.flags.isEmpty() && !check.ranLong(it) }.thenByDescending { it.hours }).forEach { line ->
            Column {
                Text(line.item.itemName, style = small, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        "${hrs(line.hours)} hrs for ${hrs(line.item.qty)} ${line.item.unit}",
                        line.pace,
                        if (showMoney && line.hours > 0.0) check.paysFor(line.price)?.let { "${money(line.price)} pays for ${hrs(it)} hrs" } else null
                    ).joinToString(" • "),
                    style = small, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                line.flags.forEach { Text("• $it", style = small, color = red) }
                check.past?.lines?.get(line.item.id)?.let { PastPace(line, it, check.ranLong(line), onUseHours) }
            }
        }
    }
}

/** Finished jobs with the same kind of work: what they were quoted at and what they took. */
@Composable
private fun PastJobsSection(past: PastJobs.Result, quotedHours: Double, showMoney: Boolean) {
    val small = MaterialTheme.typography.bodySmall
    fun hrs(v: Double) = EstimateCalculator.formatDecimal(v, 1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("past_jobs")) {
        Text("What jobs like this really took", style = MaterialTheme.typography.titleSmall)
        val ratio = past.ratio
        if (ratio == null) {
            Text(
                if (past.similar.isEmpty()) "Nothing to go by yet. Once a job like this is marked Completed with its hours clocked, what it took shows up here."
                else "Too few hours were clocked on these to go by.",
                style = small, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val pct = PastJobs.percent(ratio)
            val pace = when {
                pct > 0 -> "took $pct% more man-hours than quoted. At that pace this job takes ${hrs(quotedHours * ratio)}, not ${hrs(quotedHours)}."
                pct < 0 -> "took ${-pct}% fewer man-hours than quoted, if everybody clocked in."
                else -> "took the man-hours they were quoted at."
            }
            Text(
                if (past.jobCount == 1) "1 job like this ${pace.replace("they were", "it was")} It's only one job, so take it as a hint."
                else "${past.jobCount} jobs like this $pace",
                style = small, fontWeight = FontWeight.SemiBold, color = if (pct > 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
        past.similar.forEach { job ->
            Text(
                "${job.title}: quoted ${hrs(job.quotedHours)} hrs, took ${hrs(job.clockedHours)}" +
                    (if (job.clockLooksShort) " on the clock. Left out, some of it probably wasn't clocked" else "") +
                    (job.receipts?.takeIf { showMoney }?.let {
                        ". Materials quoted ${EstimateCalculator.formatCurrency(job.quotedMaterials)}, receipts ${EstimateCalculator.formatCurrency(it)}"
                    } ?: "") + ".",
                style = small, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PastPace(line: QuoteLaborCheck.Line, past: PastJobs.LineHistory, flagged: Boolean, onUseHours: ((EstimateLineItemEntity, Double) -> Unit)?) {
    val hours = EstimateCalculator.formatDecimal(past.hours)
    val pace = line.copy(item = line.item.copy(laborHours = past.hours)).pace
    val from = if (past.jobs.size == 1) "on ${past.jobs.first()}" else "over ${past.jobs.size} past jobs"
    Text(
        "Past pace: $hours hrs for this much" + (pace?.let { " ($it)" } ?: "") + ", $from" +
            (if (past.measured) "." else ". Figured from the whole job's hours."),
        style = MaterialTheme.typography.bodySmall, color = if (flagged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
    // Only ever offered upward: hours nobody clocked make past work look faster than it was
    if (onUseHours != null && past.isSlowerThan(line.hours)) {
        TextButton(onClick = { onUseHours(line.item, past.hours) }, modifier = Modifier.testTag("use_past_hours_${line.item.id}")) { Text("Use $hours hrs") }
    }
}

private fun days(hours: Double, people: Int): String {
    val d = Math.round(hours / 8.0 / people * 10) / 10.0
    return if (d < 0.1) "under an hour" else if (d == 1.0) "1 day" else "${EstimateCalculator.formatDecimal(d)} days"
}

@Composable
private fun CrewCostField(onSave: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val cost = text.toDoubleOrNull()?.takeIf { it > 0.0 }
    OutlinedTextField(
        value = text,
        onValueChange = { raw -> text = raw.filter { it.isDigit() || it == '.' }.take(8) },
        label = { Text("One worker's cost \$/hr") },
        supportingText = { Text("Wages plus taxes and insurance, not what you bill. Saved for every job.") },
        trailingIcon = { if (cost != null) TextButton(onClick = { onSave(cost) }, modifier = Modifier.testTag("labor_check_save_cost")) { Text("Save") } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("labor_check_cost")
    )
}
