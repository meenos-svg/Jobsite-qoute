package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.EstimateLineItemEntity
import com.example.data.LaborEntryEntity
import com.example.domain.LaborCheck
import com.example.domain.LaborReason
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ticks once a second while [running] so on-the-clock timers stay live. */
@Composable
internal fun rememberNow(running: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        while (running) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    return now
}

internal fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d:%02d", totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)
}

internal fun formatHours(h: Double): String = String.format(Locale.US, "%.2f", h)

/** How many time entries show before "Show all". */
private const val SHORT_LIST = 3

/**
 * Field tab card: start/stop the clock on this job, add forgotten hours, and see actual vs estimated hours.
 */
@Composable
fun LaborTimeCard(
    entries: List<LaborEntryEntity>,
    myUid: String,
    myRunningElsewhereTitle: String?,
    estimatedHours: Double,
    /** Extra hours the bid pays for past [estimatedHours]. */
    cushionHours: Double = 0.0,
    isAdmin: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAddManual: (hours: Double, note: String) -> Unit,
    onDelete: (LaborEntryEntity) -> Unit,
    onEditPunch: (LaborEntryEntity?) -> Unit = {},
    /** Set once the job is done: estimated next to clocked. */
    finished: LaborCheck.Result? = null,
    /** The quote's lines with labor, and how each one's hours were figured. */
    howFigured: List<Pair<EstimateLineItemEntity, LaborReason?>> = emptyList()
) {
    val myRunningHere = entries.firstOrNull { it.isRunning && it.workerUid == myUid }
    val anyRunning = entries.any { it.isRunning }
    val now = rememberNow(anyRunning)
    val actualHours = entries.sumOf { it.hours(now) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<LaborEntryEntity?>(null) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("labor_time_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Hours on this job",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.LaborTime)
            }

            if (myRunningHere != null) {
                Text(
                    text = formatClock(now - myRunningHere.startedAt),
                    style = MonoNumberLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("labor_running_timer")
                )
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("labor_stop_button")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Stop clock", fontWeight = FontWeight.Bold)
                }
            } else {
                if (myRunningElsewhereTitle != null) {
                    Text(
                        text = "You're on the clock at \"$myRunningElsewhereTitle\". Starting here stops that one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("labor_start_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (myRunningElsewhereTitle != null) "Switch clock to this job" else "Start clock",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Actual vs estimated hours
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Clocked", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${formatHours(actualHours)} hrs", style = MonoNumberMedium)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("In the quote", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (estimatedHours > 0.0) "${formatHours(estimatedHours)} hrs" else "—",
                        style = MonoNumberMedium
                    )
                }
            }
            if (estimatedHours > 0.0) {
                val ratio = (actualHours / estimatedHours).toFloat()
                LinearProgressIndicator(
                    progress = { ratio.coerceIn(0f, 1f) },
                    color = if (ratio > 1f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (ratio > 1f) {
                        "${formatHours(actualHours - estimatedHours)} hrs over the quote"
                    } else {
                        "${formatHours(estimatedHours - actualHours)} hrs left in the quote"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ratio > 1f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (cushionHours >= 0.005) Text(
                    "The bid pays for ${formatHours(estimatedHours + cushionHours)} hrs with your ${formatHours(cushionHours)} hr cushion.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (finished != null) FinishedLabor(finished, howFigured)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onEditPunch(null) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("labor_add_punch_button")
                ) { Text("Forgot to clock in", textAlign = TextAlign.Center) }
                OutlinedButton(
                    onClick = { showAddDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("labor_add_hours_button")
                ) { Text("Just add hours", textAlign = TextAlign.Center) }
            }

            if (entries.isNotEmpty()) {
                HorizontalDivider()
                val dateFmt = remember { SimpleDateFormat("MMM d", Locale.US) }
                (if (showAll) entries else entries.take(SHORT_LIST)).forEach { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = e.workerName.ifBlank { "Crew" },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = dateFmt.format(Date(e.startedAt)) +
                                    (if (e.isRunning) " • on the clock now" else "") +
                                    (if (e.breakMinutes > 0) " • ${e.breakMinutes} min lunch" else "") +
                                    (if (e.note.isNotBlank()) " • ${e.note}" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${formatHours(e.hours(now))} h", style = MonoNumberMedium)
                        if (isAdmin || e.workerUid == myUid) {
                            IconButton(onClick = { onEditPunch(e) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit punch times")
                            }
                        }
                        if (isAdmin && !e.isRunning) {
                            IconButton(onClick = { pendingDelete = e }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete time entry",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (entries.size > SHORT_LIST) {
                    TextButton(onClick = { showAll = !showAll }, modifier = Modifier.testTag("labor_show_all")) {
                        Text(if (showAll) "Show fewer" else "Show all ${entries.size}")
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var hoursText by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add hours") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hoursText,
                        onValueChange = { v -> hoursText = v.filter { it.isDigit() || it == '.' } },
                        label = { Text("Hours worked (e.g. 3.5)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.testTag("labor_add_hours_field")
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(200) },
                        label = { Text("Note (optional)") },
                        singleLine = true
                    )
                    Text(
                        "Logged as ending now, under your name.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        hoursText.toDoubleOrNull()?.let { onAddManual(it, note) }
                        showAddDialog = false
                    },
                    enabled = (hoursText.toDoubleOrNull() ?: 0.0) > 0.0
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    pendingDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete time entry?") },
            text = { Text("${e.workerName.ifBlank { "Crew" }} • ${formatHours(e.hours())} hrs. This removes it for the whole team.") },
            confirmButton = {
                TextButton(onClick = { onDelete(e); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

/** How a line's hours were figured, in small print. Nothing when it isn't known. For the contractor, never the client. */
@Composable
internal fun LaborReasonNote(reason: LaborReason?, lineHours: Double, lineQty: Double) {
    val shown = reason?.explain(lineHours, lineQty) ?: return
    Text(
        text = "Labor: ${shown.text}",
        style = MaterialTheme.typography.bodySmall,
        color = if (shown.check) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("labor_reason")
    )
}

/** A done job: estimated next to clocked by kind of work, and what the estimate was built from. It only shows, it changes nothing. */
@Composable
internal fun FinishedLabor(check: LaborCheck.Result, howFigured: List<Pair<EstimateLineItemEntity, LaborReason?>>) {
    var showHow by remember { mutableStateOf(false) }
    fun apart(d: Double) = if (d > 0.0) "+${formatHours(d)}" else formatHours(d)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().testTag("labor_finished")) {
        HorizontalDivider()
        Text("Job's done: estimated vs clocked", style = MaterialTheme.typography.titleSmall)
        if (check.hasKinds) {
            check.rows.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Estimated ${formatHours(r.estimated)} • clocked ${formatHours(r.clocked)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "${apart(r.difference)} h",
                        style = MonoNumberMedium,
                        color = if (r.difference > 0.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            when {
                !check.hasKinds -> "Nobody picked a kind of work when clocking in, so only the whole job can be compared."
                check.notPicked > 0.0 -> "${formatHours(check.notPicked)} hrs have no kind of work picked, so some of the others may look low. The clock doesn't go down to single items."
                else -> "This goes by the kind of work picked at clock in. The clock doesn't go down to single items."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (howFigured.any { it.second != null }) {
            TextButton(onClick = { showHow = !showHow }, modifier = Modifier.testTag("labor_how_figured")) {
                Text(if (showHow) "Hide how the hours were figured" else "How the hours were figured")
            }
            if (showHow) howFigured.forEach { (line, reason) ->
                Column {
                    Text("${line.itemName} • ${formatHours(line.laborHours)} hrs", style = MaterialTheme.typography.bodyMedium)
                    if (reason != null) LaborReasonNote(reason, line.laborHours, line.qty)
                }
            }
        }
    }
}

/** Slim bar shown on every screen while this person is on the clock. */
@Composable
fun RunningClockBanner(
    entry: LaborEntryEntity,
    jobTitle: String,
    onOpenJob: () -> Unit,
    onStop: () -> Unit
) {
    val now = rememberNow(true)
    Surface(
        onClick = onOpenJob,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("running_clock_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "On the clock: $jobTitle • ${formatClock(now - entry.startedAt)}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onStop) { Text("Stop") }
        }
    }
}

/** One job's estimated vs clocked hours, for the P&L card. */
data class LaborVarianceRow(
    val estimateId: Long,
    val title: String,
    val estimatedHours: Double,
    val actualHours: Double
) {
    val varianceHours: Double get() = actualHours - estimatedHours
}

/** P&L: per-job estimated vs actual labor hours, with the dollar effect at the company hourly rate. */
@Composable
fun LaborVsEstimateCard(
    rows: List<LaborVarianceRow>,
    hourlyRate: Double,
    onOpenJob: (Long) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pnl_labor_vs_estimate_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Labor: estimated vs actual",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.LaborVsEstimate)
            }
            if (rows.isEmpty()) {
                Text(
                    text = "No time logged yet. Crew start the clock from a job's Field tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            // Jobs with no estimated hours (billed by the hour) have nothing to run over
            val estimatedRows = rows.filter { it.estimatedHours > 0.0 }
            val totalEst = estimatedRows.sumOf { it.estimatedHours }
            val totalAct = estimatedRows.sumOf { it.actualHours }
            val totalVar = totalAct - totalEst
            if (estimatedRows.isNotEmpty()) Text(
                text = "${formatHours(totalAct)} hrs clocked vs ${formatHours(totalEst)} estimated • " +
                    (if (totalVar > 0) "${formatHours(totalVar)} over" else "${formatHours(-totalVar)} under") +
                    " (≈ ${String.format(Locale.US, "$%,.0f", kotlin.math.abs(totalVar) * hourlyRate)} at your rate)",
                style = MaterialTheme.typography.bodyMedium,
                color = if (totalVar > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            val maxHours = rows.maxOf { maxOf(it.estimatedHours, it.actualHours) }.coerceAtLeast(0.01)
            rows.forEach { r ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pnl_labor_row_${r.estimateId}")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onOpenJob(r.estimateId) }, modifier = Modifier.weight(1f)) {
                            Text(r.title, maxLines = 1, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = when {
                                r.estimatedHours <= 0.0 -> "no estimate"
                                r.varianceHours > 0.0 -> "+${formatHours(r.varianceHours)} h"
                                else -> "−${formatHours(-r.varianceHours)} h"
                            },
                            style = MonoNumberMedium,
                            color = if (r.varianceHours > 0.0 && r.estimatedHours > 0.0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("Estimated ${formatHours(r.estimatedHours)} h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(
                        progress = { (r.estimatedHours / maxHours).toFloat().coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Actual ${formatHours(r.actualHours)} h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(
                        progress = { (r.actualHours / maxHours).toFloat().coerceIn(0f, 1f) },
                        color = if (r.actualHours > r.estimatedHours && r.estimatedHours > 0.0) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
