package com.example.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.LaborEntryEntity
import com.example.ui.theme.MonoNumberLarge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Common kinds of work; the job's own line-item categories are offered first. */
val DEFAULT_LABOR_TASKS = listOf(
    "Demo", "Framing", "Drywall", "Plumbing", "Electrical", "Paint", "Flooring", "Tile",
    "Roofing", "Siding", "Cleanup", "Material pickup", "Travel", "Other"
)

private const val TASK_SEPARATOR = " — "

/** The task stored at the start of an entry's note ("Framing" or "Framing — detail"). */
fun laborTaskOf(entry: LaborEntryEntity): String {
    val note = entry.note.trim()
    if (note.isBlank() || note.equals("Added manually", ignoreCase = true)) return ""
    return note.substringBefore(TASK_SEPARATOR).trim()
}

/** Builds the note for an entry: the task, optionally followed by a detail. */
fun laborNote(task: String, detail: String = ""): String {
    val t = task.trim()
    val d = detail.trim()
    return when {
        t.isBlank() -> d
        d.isBlank() -> t
        else -> "$t$TASK_SEPARATOR$d"
    }.take(200)
}

/** Floating time-clock bubble shown on every tab; drag it up or down out of the way. */
@Composable
fun TimeClockBubble(running: LaborEntryEntity?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val now = rememberNow(running != null)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = if (running != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (running != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 6.dp,
        modifier = modifier
            .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    dragX += amount.x
                    dragY += amount.y
                }
            }
            .testTag("time_clock_bubble")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Timer, contentDescription = "Time clock", modifier = Modifier.size(20.dp))
            if (running != null) {
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(formatClock(now - running.startedAt), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    laborTaskOf(running).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            } else {
                Spacer(Modifier.width(6.dp))
                Text("Clock in", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Window opened from the bubble: clock in/out, pick what the hours are for, add missed hours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeClockDialog(
    jobTitle: String,
    jobEntries: List<LaborEntryEntity>,
    myUid: String,
    myRunning: LaborEntryEntity?,
    myRunningJobTitle: String?,
    taskOptions: List<String>,
    estimatedHours: Double,
    onClockIn: (task: String) -> Unit,
    onClockOut: () -> Unit,
    onSetTask: (LaborEntryEntity, String) -> Unit,
    onAddManual: (hours: Double, note: String) -> Unit,
    onOpenJob: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val runningHere = myRunning?.takeIf { r -> jobEntries.any { it.id == r.id } }
    val now = rememberNow(jobEntries.any { it.isRunning } || myRunning != null)
    var selectedTask by rememberSaveable { mutableStateOf(myRunning?.let { laborTaskOf(it) } ?: "") }
    var manualHours by rememberSaveable { mutableStateOf("") }
    var manualDetail by rememberSaveable { mutableStateOf("") }
    var showManual by rememberSaveable { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("EEE MMM d · h:mm a", Locale.US) }

    // Hours on this job by task (everyone's time)
    val byTask = jobEntries
        .groupBy { laborTaskOf(it).ifBlank { "Not specified" } }
        .mapValues { (_, list) -> list.sumOf { it.hours(now) } }
        .entries.sortedByDescending { it.value }
    val totalHours = byTask.sumOf { it.value }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Time clock", style = MaterialTheme.typography.titleLarge)
                        Text(jobTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    InfoTip(HelpTopics.LaborTime)
                }

                if (myRunning != null && runningHere == null) {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(
                            "You're on the clock at ${myRunningJobTitle ?: "another job"}. Clocking in here stops that one.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (runningHere != null) {
                    Text(formatClock(now - runningHere.startedAt), style = MonoNumberLarge, color = MaterialTheme.colorScheme.primary)
                    Text("Started ${timeFmt.format(Date(runningHere.startedAt))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Text(
                    if (runningHere != null) "Working on" else "What are the hours for?",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    taskOptions.forEach { task ->
                        FilterChip(
                            selected = selectedTask.equals(task, ignoreCase = true),
                            onClick = {
                                selectedTask = if (selectedTask.equals(task, ignoreCase = true)) "" else task
                                runningHere?.let { onSetTask(it, selectedTask) }
                            },
                            label = { Text(task) }
                        )
                    }
                }

                if (runningHere != null) {
                    Button(
                        onClick = { onClockOut(); onDismiss() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Clock out")
                    }
                } else {
                    Button(
                        onClick = { onClockIn(selectedTask); onDismiss() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("bubble_clock_in")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selectedTask.isBlank()) "Clock in" else "Clock in · $selectedTask")
                    }
                }

                if (!showManual) {
                    TextButton(onClick = { showManual = true }) { Text("Forgot to clock in? Add hours") }
                } else {
                    Text("Add missed hours${if (selectedTask.isNotBlank()) " for $selectedTask" else ""}", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualHours,
                            onValueChange = { manualHours = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                            label = { Text("Hours") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.width(110.dp)
                        )
                        OutlinedTextField(
                            value = manualDetail,
                            onValueChange = { manualDetail = it.take(120) },
                            label = { Text("Note (optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            manualHours.toDoubleOrNull()?.let { h ->
                                onAddManual(h, laborNote(selectedTask, manualDetail.ifBlank { if (selectedTask.isBlank()) "Added manually" else "" }))
                                manualHours = ""; manualDetail = ""; showManual = false
                            }
                        },
                        enabled = (manualHours.toDoubleOrNull() ?: 0.0) > 0.0,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Add hours") }
                }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hours on this job", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(
                        "${formatHours(totalHours)} h" + if (estimatedHours > 0.0) " of ${formatHours(estimatedHours)} est." else "",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (byTask.isEmpty()) {
                    Text("No time logged on this job yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    byTask.forEach { (task, hours) ->
                        Row {
                            Text(task, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text("${formatHours(hours)} h", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                val mine = jobEntries.filter { it.workerUid == myUid }.sortedByDescending { it.startedAt }.take(5)
                if (mine.isNotEmpty()) {
                    Text("My recent time", style = MaterialTheme.typography.labelLarge)
                    mine.forEach { e ->
                        Text(
                            "${timeFmt.format(Date(e.startedAt))} · ${formatHours(e.hours(now))} h" +
                                (laborTaskOf(e).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                                if (e.isRunning) " · running" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    onOpenJob?.let { TextButton(onClick = { it(); onDismiss() }) { Text("Open job") } }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}
