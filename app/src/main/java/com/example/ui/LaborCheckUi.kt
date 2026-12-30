package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.EstimateLineItemEntity
import com.example.data.HoursCushion
import com.example.domain.AiHours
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
    onUseHours: ((EstimateLineItemEntity, Double) -> Unit)? = null,
    onAddDump: ((QuoteLaborCheck.Dump, Double, Double) -> Unit)? = null,
    onSetRate: ((Double, Double) -> Unit)? = null,
    onOkayHours: ((EstimateLineItemEntity) -> Unit)? = null,
    onTypeHours: ((EstimateLineItemEntity, Double) -> Unit)? = null,
    onSetCushion: ((Double, Boolean) -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
    rooms: RoomActions? = null,
    fit: FitActions? = null,
    onSeeEgress: (() -> Unit)? = null,
    supplies: SupplyActions? = null,
    gaps: GapActions? = null
) {
    AlertDialog(
        onDismissRequest = onGoBack,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog()),
        title = { Text(if (check.onlyMissing) "Something's missing" else if (check.needsALook) "Labor needs a look" else "Is the labor right?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On $quoteTitle:", style = MaterialTheme.typography.bodyMedium)
                FitCheckPart(check.fit, fit.takeIf { showMoney })
                check.egress?.let { EgressGapPart(it, onSeeEgress.takeIf { showMoney }, fit?.onKeep.takeIf { showMoney }) }
                GapsPart(check, gaps.takeIf { showMoney })
                SuppliesPart(check, supplies.takeIf { showMoney })
                if (rooms != null && showMoney) RoomQuestions(check, check.questions, rooms)
                LaborCheckSection(check, showMoney, onSetCrewCost, onUseHours.takeIf { showMoney }, onAddDump.takeIf { showMoney }, onSetRate.takeIf { showMoney }, onOkayHours.takeIf { showMoney }, onTypeHours.takeIf { showMoney }, onSetCushion.takeIf { showMoney }, onAskAi.takeIf { showMoney }, rooms.takeIf { showMoney })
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
 * [onUseHours], [onAddDump] and [onSetRate] fix what it found, one tap each, and [onOkayHours] keeps a line's hours as they are; null when the quote can't be changed.
 * [onTypeHours] takes hours the contractor typed. [onSetCushion] takes a percent and whether new quotes start with it too.
 */
@Composable
fun LaborCheckSection(
    check: QuoteLaborCheck.Result,
    showMoney: Boolean,
    onSetCrewCost: (Double) -> Unit,
    onUseHours: ((EstimateLineItemEntity, Double) -> Unit)? = null,
    onAddDump: ((QuoteLaborCheck.Dump, Double, Double) -> Unit)? = null,
    onSetRate: ((Double, Double) -> Unit)? = null,
    onOkayHours: ((EstimateLineItemEntity) -> Unit)? = null,
    onTypeHours: ((EstimateLineItemEntity, Double) -> Unit)? = null,
    onSetCushion: ((Double, Boolean) -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
    rooms: RoomActions? = null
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
        if (showMoney && check.usualCushionPct != null) CushionPart(check, check.usualCushionPct, onSetCushion)
        if (showMoney) {
            if (check.knowsCost) WorkerCostPart(check, onSetCrewCost)
            if (check.rate > 0.0) Text(
                "You're charging ${money(check.chargedPerHour.toBigDecimal())} a man-hour" +
                    (if (check.markupPct > 0.0) ": your ${money(check.rate.toBigDecimal())} rate plus ${hrs(check.markupPct)}% markup." else "."),
                style = small
            )
            val calc = EstimateCalculator.calculate(check.items, check.rates)
            calc.plumbingHourlyRate?.takeIf { calc.plumbingHours > 0.0 }?.let { rate ->
                val charged = rate.toDouble() * (1.0 + check.markupPct / 100.0)
                Text(
                    "Plumbing is ${money(charged.toBigDecimal())} a man-hour, on ${hrs(calc.plumbingHours)} hrs of this job.",
                    style = small, modifier = Modifier.testTag("plumbing_rate_note")
                )
            }
            if (onSetRate != null) RateFix(check, onSetRate)
            if (check.knowsCost) {
                Text("Labor price ${money(check.laborPrice)}, your crew costs ${money(check.cost)}.", style = small)
                Text(
                    if (check.losesMoney) "You lose ${money(check.left.abs())} on labor even if the hours are right."
                    else "That leaves ${money(check.left)} for overhead and profit. The price pays for ${hrs(check.paysFor(check.laborPrice) ?: 0.0)} man-hours before labor loses money.",
                    style = small, fontWeight = FontWeight.SemiBold, color = if (check.losesMoney) red else MaterialTheme.colorScheme.onSurface
                )
            } else {
                Text("Labor price ${money(check.laborPrice)}. If you know what a worker costs you, put it in to see if that covers it.", style = small)
                CrewCostField(onSave = onSetCrewCost)
            }
        }
        check.past?.let { PastJobsSection(it, check.hours, showMoney) }
        if (onAskAi != null || check.aiTotal != null) AiHoursPart(check, onAskAi)
        check.dump?.let {
            Text("• ${it.why}", style = small, color = red)
            if (onAddDump != null) key(it.line?.id) { DumpFix(check, it, onAddDump, onOkayHours) }
        }
        if (check.lines.isNotEmpty()) Text("Man-hours on each line", style = MaterialTheme.typography.titleSmall)
        if (rooms != null && check.lines.any { it.spot != null }) RoomNumbers(check.pace, rooms)
        check.lines.sortedWith(compareBy<QuoteLaborCheck.Line> { !check.asksAbout(it) }.thenByDescending { it.hours }).forEach { line ->
            key(line.item.id) { Column {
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
                if (line.okayed) Note("You said these hours are right.")
                line.spot?.let { RoomOfLine(line.item, it, rooms) }
                check.bookHours(line)?.let {
                    Note(
                        if (line.bookWhy == null) "Second look: your Price Book baseline is ${hrs(it)} hrs for ${hrs(line.item.qty)}."
                        else "Second look: about ${hrs(it)} hrs. That's ${line.bookWhy}. A rough number until finished jobs back it up."
                    )
                    if (line.bookUnsure) Note("Those Price Book hours may be an old AI guess. If they're off, change them in the Price Book.")
                }
                if (onOkayHours != null && check.asksAbout(line)) {
                    TextButton(onClick = { onOkayHours(line.item) }, modifier = Modifier.testTag("okay_hours_${line.item.id}")) { Text("Hours are right") }
                }
                if (onUseHours != null) check.bookHours(line)?.let { UseHours(check, line.item, it, "use_book_hours_${line.item.id}", onUseHours) }
                check.past?.lines?.get(line.item.id)?.let { PastPace(check, line, it, onUseHours) }
                check.aiGuess(line)?.let { AiLine(check, line, it, onUseHours) }
                if (onTypeHours != null && check.asksAbout(line)) TypeHours(check, line.item, onTypeHours)
            } }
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
private fun PastPace(check: QuoteLaborCheck.Result, line: QuoteLaborCheck.Line, past: PastJobs.LineHistory, onUseHours: ((EstimateLineItemEntity, Double) -> Unit)?) {
    val hours = EstimateCalculator.formatDecimal(past.hours)
    val pace = line.copy(item = line.item.copy(laborHours = past.hours)).pace
    val from = if (past.jobs.size == 1) "on ${past.jobs.first()}" else "over ${past.jobs.size} past jobs"
    Text(
        "Past pace: $hours hrs for this much" + (pace?.let { " ($it)" } ?: "") + ", $from" +
            (if (past.measured) "." else ". Figured from the whole job's hours."),
        style = MaterialTheme.typography.bodySmall, color = if (check.ranLong(line)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
    // Only ever offered upward: hours nobody clocked make past work look faster than it was
    if (onUseHours != null && past.isSlowerThan(line.hours)) {
        UseHours(check, line.item, past.hours, "use_past_hours_${line.item.id}", onUseHours)
    }
}

/** "Total goes from $100.00 to $120.00." */
internal fun totalChange(check: QuoteLaborCheck.Result, after: java.math.BigDecimal): String =
    if (after.compareTo(check.total) == 0) "The total stays ${EstimateCalculator.formatCurrency(after)}."
    else "Total goes from ${EstimateCalculator.formatCurrency(check.total)} to ${EstimateCalculator.formatCurrency(after)}."

@Composable
internal fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun UseHours(check: QuoteLaborCheck.Result, item: EstimateLineItemEntity, hours: Double, tag: String, onUseHours: (EstimateLineItemEntity, Double) -> Unit, typed: Boolean = false) {
    TextButton(onClick = { onUseHours(item, hours) }, modifier = Modifier.testTag(tag)) { Text("Use ${EstimateCalculator.formatDecimal(hours)} hrs") }
    Note(totalChange(check, if (typed) check.totalWithTypedHours(item.id, hours) else check.totalWithHours(item.id, hours)))
}

/** For a flagged line when none of the offered hours are right. */
@Composable
private fun TypeHours(check: QuoteLaborCheck.Result, item: EstimateLineItemEntity, onUseHours: (EstimateLineItemEntity, Double) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("type_hours_${item.id}")) { Text("Type the hours") }
        return
    }
    var text by rememberSaveable { mutableStateOf("") }
    val hours = text.toDoubleOrNull()?.takeIf { it > 0.0 }
    NumberField("Man-hours for this line", text, "hours_${item.id}") { text = it }
    if (hours != null) UseHours(check, item, hours, "use_typed_hours_${item.id}", { line, h -> open = false; text = ""; onUseHours(line, h) }, typed = true)
}

@Composable
private fun DumpFix(
    check: QuoteLaborCheck.Result,
    dump: QuoteLaborCheck.Dump,
    onAddDump: (QuoteLaborCheck.Dump, Double, Double) -> Unit,
    onOkayHours: ((EstimateLineItemEntity) -> Unit)?
) {
    var feeText by rememberSaveable { mutableStateOf("") }
    var hoursText by rememberSaveable { mutableStateOf("") }
    if (dump.needsFee) NumberField("What the dump charges you \$", feeText, "dump_fee") { feeText = it }
    if (dump.needsHours) {
        NumberField("Man-hours to load, haul and unload", hoursText, "dump_hours") { hoursText = it }
        if (dump.tearOutHours > 0.0) Note(
            "Your tear-out lines already have ${EstimateCalculator.formatDecimal(dump.tearOutHours)} hrs. If the hauling is in there, don't count it twice" +
                (if (dump.line == null) ": put 0." else ".")
        )
    }
    val fee = if (dump.needsFee) feeText.toDoubleOrNull()?.takeIf { it > 0.0 } else 0.0
    val hours = if (dump.needsHours) hoursText.toDoubleOrNull() else 0.0
    if (fee != null && hours != null) {
        TextButton(onClick = { onAddDump(dump, fee, hours) }, modifier = Modifier.testTag("add_dump")) { Text(if (dump.line == null) "Add dump line" else "Put it on the dump line") }
        Note(
            (if (dump.needsFee && check.rates.materialMarkupPct > 0.0) "Your ${EstimateCalculator.formatDecimal(check.rates.materialMarkupPct)}% material markup goes on the charge. " else "") +
                totalChange(check, check.totalWithDump(dump, fee, hours))
        )
    }
    if (dump.line != null && !dump.needsFee && onOkayHours != null) {
        TextButton(onClick = { onOkayHours(dump.line) }, modifier = Modifier.testTag("dump_hours_included")) { Text("Hauling is in the tear-out hours") }
    }
}

/** What a worker costs, ahead of what the client pays, so the two aren't mixed up. */
@Composable
private fun WorkerCostPart(check: QuoteLaborCheck.Result, onSetCrewCost: (Double) -> Unit) {
    fun money(v: Double) = EstimateCalculator.formatCurrency(v)
    val cost = check.crewCostPerHour
    val over = check.chargedPerHour - cost
    val small = MaterialTheme.typography.bodySmall
    var changing by rememberSaveable { mutableStateOf(false) }
    Text("A worker costs you ${money(cost)} an hour.", style = small, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("worker_cost"))
    if (check.rate > 0.0) {
        if (over < 0.005) Text(
            "That's ${if (over < -0.005) "more than" else "the same as"} the ${money(check.chargedPerHour)} you charge, so labor makes nothing. Make sure it's wages plus taxes and insurance, not what you bill.",
            style = small, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("worker_cost_too_high")
        ) else Note("You charge ${money(over)} on top of that, which is ${EstimateCalculator.formatDecimal(over / cost * 100, 1)}%.")
    }
    if (changing) {
        CrewCostField(cost) { onSetCrewCost(it); changing = false }
        TextButton(onClick = { changing = false }) { Text("Cancel") }
    } else TextButton(onClick = { changing = true }, modifier = Modifier.testTag("change_worker_cost")) { Text("Change worker cost") }
}

@Composable
private fun RateFix(check: QuoteLaborCheck.Result, onSetRate: (Double, Double) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("change_rate")) { Text("Change rate or markup") }
        return
    }
    var rateText by rememberSaveable { mutableStateOf(plain(check.rates.hourlyLaborRate)) }
    var markupText by rememberSaveable { mutableStateOf(plain(check.rates.laborMarkupPct)) }
    NumberField("Labor rate \$/hr", rateText, "check_rate") { rateText = it }
    NumberField("Labor markup %", markupText, "check_markup") { markupText = it }
    val rate = rateText.toDoubleOrNull()?.takeIf { it > 0.0 }
    val markup = if (markupText.isBlank()) 0.0 else markupText.toDoubleOrNull()
    if (rate != null && markup != null && (rate != check.rates.hourlyLaborRate || markup != check.rates.laborMarkupPct)) {
        val perHour = rate * check.rates.safeEmergencyMultiplier * (1.0 + markup / 100.0)
        Note(
            "That charges ${EstimateCalculator.formatCurrency(perHour.toBigDecimal())} a man-hour. ${totalChange(check, check.totalWithRate(rate, markup))} " +
                if (check.rateIsThisQuotes) "Changes this quote only." else "Changes every draft on your company rate, not just this one."
        )
        TextButton(onClick = { open = false; onSetRate(rate, markup) }, modifier = Modifier.testTag("save_rate")) { Text("Save rate") }
    }
    TextButton(onClick = { open = false }) { Text("Cancel") }
}

/** The AI's man-hours for the job next to the quote's, and the button that asks for them. */
@Composable
private fun AiHoursPart(check: QuoteLaborCheck.Result, onAskAi: (() -> Unit)?) {
    fun hrs(v: Double) = EstimateCalculator.formatDecimal(v, 1)
    val small = MaterialTheme.typography.bodySmall
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("ai_hours")) {
        Text("What an AI would guess", style = MaterialTheme.typography.titleSmall)
        check.aiTotal?.let { ai ->
            val missed = check.aiMissed
            val yours = check.hours - missed.sumOf { it.hours }
            Text(
                "About ${hrs(ai.hours)} man-hours, somewhere from ${hrs(ai.low)} to ${hrs(ai.high)}. You have ${hrs(yours)}" +
                    (if (check.cushionHours > 0.0) " before the cushion." else "."),
                style = small, fontWeight = FontWeight.SemiBold, color = if (yours < ai.low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            if (missed.isNotEmpty()) Note("Not counting ${if (missed.size == 1) "1 line" else "${missed.size} lines"} it gave no hours for.")
            Note("This is a guess. Go by your own past jobs first, then your Price Book.")
        }
        check.ai.problem?.let { Text(it, style = small, color = MaterialTheme.colorScheme.error) }
        if (onAskAi != null) {
            TextButton(onClick = onAskAi, enabled = !check.ai.asking, modifier = Modifier.testTag("ask_ai_hours")) {
                Text(if (check.ai.asking) "Asking the AI…" else if (check.ai.answer != null) "Ask again" else "Ask AI about the hours")
            }
            if (check.ai.answer == null) Note("Sends the work on this quote, without the client's name, address or your prices. Nothing on the quote changes.")
        }
    }
}

@Composable
private fun AiLine(check: QuoteLaborCheck.Result, line: QuoteLaborCheck.Line, guess: AiHours.Guess, onUseHours: ((EstimateLineItemEntity, Double) -> Unit)?) {
    fun hrs(v: Double) = EstimateCalculator.formatDecimal(v)
    Text(
        (if (guess.hours <= 0.0) "AI guess: no hours of its own" else "AI guess: ${hrs(guess.hours)} hrs, from ${hrs(guess.low)} to ${hrs(guess.high)}") +
            (if (guess.why.isBlank()) "." else ". ${guess.why}"),
        style = MaterialTheme.typography.bodySmall, color = if (check.underAi(line)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
    // Only ever offered upward: coming up short costs more than a guess is worth
    if (onUseHours != null && !line.okayed && guess.hours > line.hours + 0.005) UseHours(check, line.item, guess.hours, "use_ai_hours_${line.item.id}", onUseHours)
}

/** The hours on the lines, the cushion on top, and what the client pays for. */
@Composable
private fun CushionPart(check: QuoteLaborCheck.Result, usualPct: Double, onSetCushion: ((Double, Boolean) -> Unit)?) {
    fun hrs(v: Double) = EstimateCalculator.formatDecimal(v)
    val pct = check.rates.hoursCushion.pct
    if (pct > 0.0) {
        Text(
            "Plus ${hrs(check.cushionHours)} hrs of cushion (${hrs(pct)}%), so the client pays for ${hrs(check.hours + check.cushionHours)}.",
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("cushion")
        )
        if (check.withoutCushion > 0) Note("${if (check.withoutCushion == 1) "1 line gets" else "${check.withoutCushion} lines get"} no cushion because you set the hours yourself.")
    } else Note("No hours cushion on this quote.")
    if (onSetCushion == null) return
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("change_cushion")) { Text(if (pct > 0.0) "Change cushion" else "Add an hours cushion") }
        return
    }
    var text by rememberSaveable { mutableStateOf(plain(if (pct > 0.0) pct else usualPct)) }
    NumberField("Extra hours %", text, "cushion_pct") { text = it }
    val typed = (if (text.isBlank()) 0.0 else text.toDoubleOrNull())?.takeIf { it <= HoursCushion.MAX_PCT }
    if (typed == null) Note("Put in a number from 0 to 100.")
    else {
        if (typed != pct) {
            Note(totalChange(check, check.totalWithCushion(typed)))
            TextButton(onClick = { open = false; onSetCushion(typed, false) }, modifier = Modifier.testTag("save_cushion")) { Text("Use on this quote") }
        }
        if (typed != usualPct) {
            TextButton(onClick = { open = false; onSetCushion(typed, true) }, modifier = Modifier.testTag("save_cushion_new")) { Text("Use on this and all new quotes") }
        }
    }
    TextButton(onClick = { open = false }) { Text("Cancel") }
}

internal fun plain(v: Double): String = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

@Composable
internal fun NumberField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw -> onChange(raw.filter { it.isDigit() || it == '.' }.take(8)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

private fun days(hours: Double, people: Int): String {
    val d = Math.round(hours / 8.0 / people * 10) / 10.0
    return if (d < 0.1) "under an hour" else if (d == 1.0) "1 day" else "${EstimateCalculator.formatDecimal(d)} days"
}

@Composable
internal fun CrewCostField(current: Double = 0.0, onSave: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf(if (current > 0.0) plain(current) else "") }
    val cost = text.toDoubleOrNull()?.takeIf { it > 0.0 && it != current }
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
