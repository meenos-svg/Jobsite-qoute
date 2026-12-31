package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.ClientEntity
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import com.example.data.ProjectPhotoCategory
import com.example.domain.CalendarPlanner
import com.example.domain.ChangeOrderClock
import com.example.domain.WorkerHours
import java.io.File
import java.util.UUID
import com.example.ui.theme.MonoNumberLarge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Common kinds of work; the job's own line-item categories are offered first. */
val DEFAULT_LABOR_TASKS = listOf(
    "Demo", "Framing", "Drywall", "Plumbing", "Electrical", "Paint", "Flooring", "Tile",
    "Roofing", "Siding", "Cleanup", "Material pickup", "Loading", "Travel", "Meeting", "Shop", "Other"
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
    }.take(500)
}

/** Window opened from the clock button: clock in/out, pick what the hours are for, add missed hours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeClockDialog(
    jobTitle: String,
    /** True while the clock target is a new T&M job that will be created on Clock in. */
    isNewTmTarget: Boolean,
    onChangeTarget: () -> Unit,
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
    onEditPunch: (LaborEntryEntity) -> Unit,
    onAddPunch: (() -> Unit)?,
    onOpenJob: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** Opens the weekly hours; [seesEveryone] is false for crew, who only see their own. */
    onShowHours: () -> Unit,
    seesEveryone: Boolean,
    /** Filed change orders on this job, as clock tasks. */
    changeOrderTasks: List<String> = emptyList(),
    /** Files a change order form and clocks into it; null when the job can't have one. */
    onFileChangeOrder: ((title: String, reason: String) -> Unit)? = null,
    /** The punch they went to lunch from, while they're at lunch. */
    lunch: LaborEntryEntity? = null,
    lunchJobTitle: String = "",
    onStartLunch: () -> Unit = {},
    onBackFromLunch: () -> Unit = {},
    /** Opens the quick box for office or yard time. */
    onAddOffJobTime: (Long) -> Unit = {},
    /** Puts pictures on the job they're on the clock at. The file is the camera's own copy, to delete once it's saved. */
    onAddPictures: ((List<Uri>, File?) -> Unit)? = null,
    /** How many they've added to this job since clocking in. */
    pictureCount: Int = 0,
    onNotify: (String) -> Unit = {}
) {
    var filingChangeOrder by rememberSaveable { mutableStateOf(false) }
    val runningHere = myRunning?.takeIf { r -> jobEntries.any { it.id == r.id } }
    val now = rememberNow(jobEntries.any { it.isRunning } || myRunning != null)
    var selectedTask by rememberSaveable(jobTitle) { mutableStateOf(myRunning?.let { laborTaskOf(it) } ?: "") }
    var manualHours by rememberSaveable { mutableStateOf("") }
    var manualDetail by rememberSaveable { mutableStateOf("") }
    var showManual by rememberSaveable { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("EEE MMM d · h:mm a", Locale.US) }

    if (filingChangeOrder && onFileChangeOrder != null) {
        FileChangeOrderDialog(
            onFile = { title, reason -> filingChangeOrder = false; onFileChangeOrder(title, reason) },
            onDismiss = { filingChangeOrder = false }
        )
        return
    }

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
                .heightIn(max = tallestDialog(680.dp))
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
                    Text("Time clock", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    InfoTip(HelpTopics.LaborTime)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EstimateEntity.offJobs().forEach { place ->
                        OutlinedButton(
                            onClick = { onAddOffJobTime(place.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("clock_add_${place.projectTitle.lowercase()}_time")
                        ) { Text("Add ${place.projectTitle.lowercase()} time", textAlign = TextAlign.Center) }
                    }
                }
                if (lunch != null) {
                    val left = lunch.endedAt ?: now
                    Text("At lunch since ${SimpleDateFormat("h:mm a", Locale.US).format(Date(left))}", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onBackFromLunch, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("clock_back_from_lunch")) {
                        Text("Back from lunch")
                    }
                    Text(
                        "Puts you back on the clock at $lunchJobTitle. For a different job, tap the job below.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    onClick = onChangeTarget,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().testTag("clock_target")
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (runningHere != null) "On the clock at" else "Clocking into", style = MaterialTheme.typography.labelSmall)
                            Text(jobTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            if (isNewTmTarget) {
                                Text("New time and material job, added when you clock in", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(if (runningHere != null) "Switch" else "Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                if (myRunning != null && runningHere == null) {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(
                            "You're on the clock at ${myRunningJobTitle ?: "another job"}. Switching stops that one and starts this one at the same time.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (runningHere != null) {
                    Text(formatClock(now - runningHere.startedAt), style = MonoNumberLarge, color = MaterialTheme.colorScheme.primary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Started ${timeFmt.format(Date(runningHere.startedAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onEditPunch(runningHere) }) { Text("Fix start time") }
                    }
                    // Office and yard time have no job for a picture to go on
                    if (onAddPictures != null && !EstimateEntity.isOffJob(runningHere.estimateId)) {
                        JobPictureButtons(onShot = { uri, file -> onAddPictures(listOf(uri), file) }, onPicked = { onAddPictures(it, null) }, onNotify = onNotify)
                        if (pictureCount > 0) Text(
                            if (pictureCount == 1) "1 picture added to this job since you clocked in." else "$pictureCount pictures added to this job since you clocked in.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("clock_picture_count")
                        )
                    }
                }

                Text(
                    if (runningHere != null) "Working on" else "What are the hours for?",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    (changeOrderTasks + taskOptions).forEach { task ->
                        FilterChip(
                            selected = selectedTask.equals(task, ignoreCase = true),
                            onClick = {
                                val before = selectedTask
                                selectedTask = if (before.equals(task, ignoreCase = true)) "" else task
                                runningHere?.let {
                                    // Going on or off a change order starts a new punch, so each one keeps its own hours
                                    val changesOrder = ChangeOrderClock.coNumberOf(before) != ChangeOrderClock.coNumberOf(selectedTask)
                                    if (changesOrder) onClockIn(selectedTask) else onSetTask(it, selectedTask)
                                }
                            },
                            label = { Text(task) }
                        )
                    }
                }

                if (onFileChangeOrder != null) {
                    TextButton(onClick = { filingChangeOrder = true }, modifier = Modifier.testTag("clock_new_change_order")) {
                        Text("Extra work? File a change order first")
                    }
                }

                if (runningHere != null) {
                    OutlinedButton(onClick = onStartLunch, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("clock_start_lunch")) {
                        Text("Start lunch")
                    }
                    Button(
                        onClick = { onClockOut() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Clock out")
                    }
                } else if (lunch == null || jobEntries.none { it.id == lunch.id }) {
                    Button(
                        onClick = { onClockIn(selectedTask); onDismiss() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("bubble_clock_in")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        val start = if (myRunning != null) "Switch to this job" else "Clock in"
                        Text(if (selectedTask.isBlank()) start else "$start · $selectedTask")
                    }
                }

                if (isNewTmTarget) {
                    // Missed hours need an existing job; clock in once to create it.
                } else if (onAddPunch != null && !showManual) {
                    Row {
                        TextButton(onClick = onAddPunch) { Text("Forgot to clock in? Add a punch") }
                        TextButton(onClick = { showManual = true }) { Text("Just hours") }
                    }
                } else if (!showManual) {
                    TextButton(onClick = { showManual = true }) { Text("Forgot to clock in? Add hours") }
                } else {
                    Text("Add missed hours${if (selectedTask.isNotBlank()) " for $selectedTask" else ""}", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualHours,
                            onValueChange = { manualHours = it.filter { c -> c.isDigit() || c == '.' || c == ':' }.take(5) },
                            label = { Text("Hours or 0:35") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.width(140.dp)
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
                            WorkerHours.hoursTyped(manualHours)?.let { h ->
                                onAddManual(h, laborNote(selectedTask, manualDetail.ifBlank { if (selectedTask.isBlank()) "Added manually" else "" }))
                                manualHours = ""; manualDetail = ""; showManual = false
                            }
                        },
                        enabled = (WorkerHours.hoursTyped(manualHours) ?: 0.0) > 0.0,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Add hours") }
                }

                OutlinedButton(onClick = onShowHours, modifier = Modifier.fillMaxWidth().testTag("clock_worker_hours")) {
                    Text(if (seesEveryone) "Who's on the clock, and hours" else "My hours")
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
                    Text("My recent time (tap to fix)", style = MaterialTheme.typography.labelLarge)
                    mine.forEach { e ->
                        Text(
                            "${timeFmt.format(Date(e.startedAt))} · ${formatHours(e.hours(now))} h" +
                                (if (e.breakMinutes > 0) " · ${e.breakMinutes} min lunch" else "") +
                                (laborTaskOf(e).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                                if (e.isRunning) " · running" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { onEditPunch(e) }.padding(vertical = 6.dp)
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

// ---------------- Clock target picker (job or client) ----------------

/** What the clock goes onto: an existing job, or a new T&M job for a client. */
sealed class ClockTarget {
    data class Job(val estimateId: Long) : ClockTarget()
    data class NewTm(val job: NewTmJob) : ClockTarget()
}

data class ClockJobOption(val id: Long, val title: String, val subtitle: String, val clientId: Long?, val clientName: String)
data class ClockClientOption(val id: Long, val name: String, val address: String)

@Composable
fun ClockTargetPickerDialog(
    jobs: List<ClockJobOption>,
    clients: List<ClockClientOption>,
    savedClients: List<ClientEntity>,
    onPick: (ClockTarget) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var newJob by rememberSaveable { mutableStateOf(false) }
    var clientForChoice by remember { mutableStateOf<ClockClientOption?>(null) }
    val q = query.trim().lowercase()
    // Every word typed, in any order: "deck mechanic" finds the deck on Mechanic St
    fun found(text: String) = q.split(Regex("\\s+")).all { text.lowercase().contains(it) }
    val shownJobs = jobs.filter { found("${it.title} ${it.subtitle}") }
    val shownClients = clients.filter { found("${it.name} ${it.address}") }
    fun jobsFor(c: ClockClientOption) = jobs.filter {
        it.clientId == c.id || (it.clientName.isNotBlank() && it.clientName.trim().equals(c.name.trim(), ignoreCase = true))
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog(680.dp))
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val chosen = clientForChoice
                if (chosen != null) {
                    Text(chosen.name, style = MaterialTheme.typography.titleLarge)
                    Text("Pick one of their jobs, or start a new Time & Materials job.", style = MaterialTheme.typography.bodySmall)
                    Column(Modifier.verticalScroll(rememberScrollState()).weight(1f, fill = false)) {
                        jobsFor(chosen).forEach { j -> PickRow(j.title, j.subtitle) { onPick(ClockTarget.Job(j.id)) } }
                        PickRow("+ New T&M job for ${chosen.name}", chosen.address.ifBlank { "Billed by the hour + materials" }) {
                            onPick(ClockTarget.NewTm(NewTmJob("", chosen.id, chosen.name, chosen.address)))
                        }
                    }
                    TextButton(onClick = { clientForChoice = null }) { Text("Back") }
                } else {
                    Text("Clock into…", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = query, onValueChange = { query = it.take(60) },
                        label = { Text("Search by name or address") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("clock_search")
                    )
                    Column(Modifier.verticalScroll(rememberScrollState()).weight(1f, fill = false)) {
                        OffJobRows(q, "clock") { onPick(ClockTarget.Job(it)) }
                        NewTmJobRow("clock_new_tm") { newJob = true }
                        if (shownJobs.isNotEmpty()) {
                            Text("Jobs", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            shownJobs.take(40).forEach { j -> PickRow(j.title, j.subtitle) { onPick(ClockTarget.Job(j.id)) } }
                        }
                        if (shownClients.isNotEmpty()) {
                            Text("Clients", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
                            shownClients.take(60).forEach { c ->
                                val theirJobs = jobsFor(c)
                                PickRow(
                                    c.name,
                                    if (theirJobs.isEmpty()) "No job yet — clocks in as a new Time & Materials job"
                                    else "${theirJobs.size} open job(s)"
                                ) {
                                    if (theirJobs.isEmpty()) onPick(ClockTarget.NewTm(NewTmJob("", c.id, c.name, c.address))) else clientForChoice = c
                                }
                            }
                        }
                        if (shownJobs.isEmpty() && shownClients.isEmpty()) {
                            Text("Nothing matches.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
                }
            }
        }
    }
    if (newJob) NewTmJobDialog(
        clients = savedClients, startName = query.trim(),
        onAdd = { job -> newJob = false; onPick(ClockTarget.NewTm(job)) },
        onDismiss = { newJob = false }
    )
}

/** Office or yard time in one box: how many minutes, and you're done. It's always for whoever's phone this is, today. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OffJobTimeDialog(place: Long, onAdd: (minutes: Int, note: String) -> Unit, onDismiss: () -> Unit) {
    val kinds = if (place == EstimateEntity.YARD_ID) listOf("Loading tools", "Loading materials") else listOf("Meeting", "Shop")
    var typed by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf(kinds.first()) }
    var detail by rememberSaveable { mutableStateOf("") }
    val minutes = typed.toIntOrNull() ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ${EstimateEntity.offJob(place)?.projectTitle.orEmpty().lowercase()} time") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = typed, onValueChange = { v -> typed = v.filter { it.isDigit() }.take(3) }, label = { Text("Minutes") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().testTag("off_job_minutes")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60).forEach { m -> FilterChip(selected = minutes == m, onClick = { typed = "$m" }, label = { Text("$m") }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    kinds.forEach { w -> FilterChip(selected = what == w, onClick = { what = w }, label = { Text(w) }) }
                }
                OutlinedTextField(
                    value = detail, onValueChange = { detail = it.take(200) }, label = { Text("What for? (optional)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("off_job_detail")
                )
                Text("Counts as your hours today, and shows in the daily log. Never billed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = minutes in 1..720, onClick = { onAdd(minutes, laborNote(what, detail)) }, modifier = Modifier.testTag("off_job_add")) {
                Text(if (minutes > 0) "Add $minutes min" else "Add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Office and Yard, in every list hours can go on. [query] is what's typed in the list's search box. */
@Composable
internal fun OffJobRows(query: String, tag: String, onPick: (Long) -> Unit) = listOf(
    EstimateEntity.office() to "Meetings and shop time",
    EstimateEntity.yard() to "Loading tools and materials"
).filter { (job, what) -> "${job.projectTitle} $what".contains(query.trim(), ignoreCase = true) }.forEach { (job, what) ->
    Column(
        Modifier.fillMaxWidth().clickable { onPick(job.id) }.heightIn(min = 52.dp).padding(vertical = 8.dp).testTag("${tag}_${job.projectTitle.lowercase()}"),
        verticalArrangement = Arrangement.Center
    ) {
        Text(job.projectTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text("$what. Never billed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PickRow(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 10.dp, horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
    HorizontalDivider()
}

// ---------------- Clock-out wrap-up: what was done, what was used, photos ----------------

/** The short change order form for extra work. From the clock, it has to be filed before anyone clocks into it. */
@Composable
internal fun FileChangeOrderDialog(
    onFile: (title: String, reason: String) -> Unit,
    onDismiss: () -> Unit,
    note: String = "It goes in as pending. Your hours fill in the labor, and you can add photos and items on the job.",
    confirm: String = "File it and clock in"
) {
    var title by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change order form") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it.take(120) }, label = { Text("What's the extra work?") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("clock_co_title")
                )
                OutlinedTextField(
                    value = reason, onValueChange = { reason = it.take(1000) }, label = { Text("Why, or who asked for it?") },
                    minLines = 2, modifier = Modifier.fillMaxWidth().testTag("clock_co_reason")
                )
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank() && reason.isNotBlank(), onClick = { onFile(title, reason) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Take a photo or pick some from the phone. Used while on the clock and when clocking out. */
@Composable
private fun JobPictureButtons(onShot: (Uri, File) -> Unit, onPicked: (List<Uri>) -> Unit, onNotify: (String) -> Unit) {
    val context = LocalContext.current
    // Saved by path, so the picture isn't lost if Android closes the app while the camera is open
    var shotPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun uriOf(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = shotPath?.let(::File)
        shotPath = null
        if (ok && file != null) onShot(uriOf(file), file) else runCatching { file?.delete() }
    }
    fun launchCamera() {
        runCatching {
            val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val file = File(dir, "clock_${UUID.randomUUID()}.jpg")
            shotPath = file.absolutePath
            takePicture.launch(uriOf(file))
        }.onFailure { onNotify("Unable to open the camera right now.") }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else onNotify("Camera permission is needed to take job photos.")
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("clock_take_photo")
        ) {
            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("Take photo")
        }
        OutlinedButton(
            onClick = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("clock_pick_photos")
        ) {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("From gallery")
        }
    }
}

/**
 * Shown when someone clocks out: asks what they did, what they used, and for photos. Saving stops
 * the clock, keeps the notes on the time entry, and adds the photos to the job's gallery.
 */
@Composable
fun ClockOutWrapUpDialog(
    entry: LaborEntryEntity,
    jobTitle: String,
    viewModel: JobSiteViewModel,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    var work by rememberSaveable { mutableStateOf("") }
    var used by rememberSaveable { mutableStateOf("") }
    var cameraShots by remember { mutableStateOf(listOf<Pair<Uri, File>>()) }
    var galleryPicks by remember { mutableStateOf(listOf<Uri>()) }
    var askSkip by remember { mutableStateOf(false) }
    val now = rememberNow(true)
    var breakMin by remember { mutableStateOf(entry.breakMinutes) }
    var editStart by remember { mutableStateOf(false) }

    fun finish(save: Boolean) {
        val detail = if (save) {
            listOfNotNull(
                work.trim().takeIf { it.isNotEmpty() },
                used.trim().takeIf { it.isNotEmpty() }?.let { "Used: $it" }
            ).joinToString("; ")
        } else ""
        viewModel.clockOut(detail, breakMin)
        if (save) {
            val caption = buildString {
                append("Work log")
                laborTaskOf(entry).takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                work.trim().takeIf { it.isNotEmpty() }?.let { append(": ").append(it.take(120)) }
            }
            cameraShots.forEach { (uri, file) ->
                viewModel.addProjectGalleryPhotos(
                    uris = listOf(uri), category = ProjectPhotoCategory.DURING, caption = caption,
                    tempFileToDelete = file, targetEstimateId = entry.estimateId
                )
            }
            if (galleryPicks.isNotEmpty()) {
                viewModel.addProjectGalleryPhotos(
                    uris = galleryPicks, category = ProjectPhotoCategory.DURING, caption = caption,
                    targetEstimateId = entry.estimateId
                )
            }
        } else {
            cameraShots.forEach { runCatching { it.second.delete() } }
        }
        onFinished()
    }

    val photoCount = cameraShots.size + galleryPicks.size
    Dialog(onDismissRequest = onFinished, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog(700.dp))
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Before you clock out", style = MaterialTheme.typography.titleLarge)
                Text(
                    "$jobTitle · ${formatClock(now - entry.startedAt)}" +
                        (laborTaskOf(entry).takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val shiftHours = (now - entry.startedAt).coerceAtLeast(0L) / 3_600_000.0
                if (breakMin > 0) Text("$breakMin min lunch comes out of this.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Paid time: ${formatHours((shiftHours - breakMin / 60.0).coerceAtLeast(0.0))} hrs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { editStart = true }) { Text("Fix time or lunch") }
                }
                OutlinedTextField(
                    value = work, onValueChange = { work = it.take(300) },
                    label = { Text("What did you get done?") }, minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("wrapup_work")
                )
                // Office and yard time have no job for materials and photos to go on
                if (!EstimateEntity.isOffJob(entry.estimateId)) {
                    OutlinedTextField(
                        value = used, onValueChange = { used = it.take(180) },
                        label = { Text("Materials / things used") },
                        placeholder = { Text("e.g. 3 sheets drywall, 1 box screws, mud") },
                        minLines = 2, modifier = Modifier.fillMaxWidth()
                    )
                    Text("Photos of the work", style = MaterialTheme.typography.labelLarge)
                    JobPictureButtons(
                        onShot = { uri, file -> cameraShots = cameraShots + (uri to file) },
                        onPicked = { uris -> galleryPicks = (galleryPicks + uris).distinct() },
                        onNotify = { viewModel.notifyMessage(it) }
                    )
                    Text(
                        if (photoCount == 0) "No photos added yet." else "$photoCount photo(s) ready — they'll be added to this job's gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (photoCount == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { if (work.isBlank() && used.isBlank() && photoCount == 0) askSkip = true else finish(save = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("wrapup_save_clock_out")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save & clock out")
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onFinished) { Text("Keep working") }
                    TextButton(onClick = { askSkip = true }) { Text("Skip & clock out") }
                }
            }
        }
    }
    if (editStart) {
        PunchEditDialog(
            entry = entry,
            jobTitle = jobTitle,
            onSave = { start, _, brk, note, jobId ->
                viewModel.editLaborEntry(entry, start, null, brk, note, jobId)
                breakMin = brk
                editStart = false
            },
            onDelete = null,
            onDismiss = { editStart = false },
            canClockOut = false
        )
    }
    if (askSkip) {
        AlertDialog(
            onDismissRequest = { askSkip = false },
            title = { Text("Clock out without details?") },
            text = { Text("The office uses these notes and photos for invoices and the daily report. You can still add photos later on the job's Field tab.") },
            confirmButton = { TextButton(onClick = { askSkip = false; finish(save = false) }) { Text("Clock out anyway") } },
            dismissButton = { TextButton(onClick = { askSkip = false }) { Text("Add details") } }
        )
    }
}

// ---------------- Edit / add a punch ----------------

private val BREAK_CHOICES = listOf(15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hr")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LunchCheckbox(selected: Int, onSelect: (Int) -> Unit) {
    val toggle = { onSelect(if (selected > 0) 0 else LaborEntryEntity.LUNCH_MINUTES) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { toggle() }) {
        Checkbox(checked = selected > 0, onCheckedChange = { toggle() }, modifier = Modifier.testTag("took_lunch"))
        Text("Took lunch without punching it (unpaid)", style = MaterialTheme.typography.labelLarge)
    }
    if (selected > 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BREAK_CHOICES.forEach { (min, label) ->
            FilterChip(selected = selected == min, onClick = { onSelect(min) }, label = { Text(label) })
        }
    }
}

/**
 * Fix a punch (wrong clock-in/out, lunch) or add a whole missed one. [entry] null = new punch.
 * A running punch keeps running unless [canClockOut] and a clock-out time is put in, for somebody who forgot.
 */
@Composable
fun PunchEditDialog(
    entry: LaborEntryEntity?,
    jobTitle: String,
    onSave: (startMs: Long, endMs: Long?, breakMinutes: Int, note: String, jobId: Long) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    canClockOut: Boolean = true
) {
    val now = remember { System.currentTimeMillis() }
    val initialStart = entry?.startedAt ?: (now - 8L * 3_600_000L)
    val initialEnd = entry?.endedAt ?: now
    var startDate by remember { mutableStateOf(utcDateOf(initialStart)) }
    var startMin by remember { mutableStateOf(minutesOfDay(initialStart)) }
    var endDate by remember { mutableStateOf(utcDateOf(initialEnd)) }
    var endMin by remember { mutableStateOf(minutesOfDay(initialEnd)) }
    var breakMin by remember {
        mutableStateOf(entry?.breakMinutes ?: 0)
    }
    var note by remember { mutableStateOf(entry?.note ?: "") }
    var jobId by remember { mutableStateOf(entry?.estimateId ?: 0L) }
    var confirmDelete by remember { mutableStateOf(false) }
    var clockingOut by remember { mutableStateOf(false) }
    val running = entry?.isRunning == true && !clockingOut

    val startMs = CalendarPlanner.jobStartLocalMs(startDate, startMin / 60, startMin % 60)
    val endMs = if (running) null else CalendarPlanner.jobStartLocalMs(endDate, endMin / 60, endMin % 60)
    val paidHours = (((endMs ?: now) - startMs).coerceAtLeast(0L) / 3_600_000.0 - breakMin / 60.0).coerceAtLeast(0.0)
    val problem = when {
        startMs > now + 60_000L -> "Clock-in can't be in the future."
        endMs != null && endMs <= startMs -> "Clock-out has to be after clock-in."
        endMs != null && endMs > now + 60_000L -> "Clock-out can't be in the future."
        endMs != null && endMs - startMs > 24L * 3_600_000L -> "Longer than 24 hours — split it into two punches."
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "Add a missed punch" else "Edit punch") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Office and yard time are easy to mix up, so one can be made the other
                if (EstimateEntity.isOffJob(jobId)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EstimateEntity.offJobs().forEach { place ->
                        FilterChip(selected = jobId == place.id, onClick = { jobId = place.id }, label = { Text(place.projectTitle) }, modifier = Modifier.testTag("punch_place_${place.id}"))
                    }
                } else Text(jobTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (entry != null && entry.workerName.isNotBlank()) {
                    Text(entry.workerName, style = MaterialTheme.typography.labelLarge)
                }
                Text("Clocked in", style = MaterialTheme.typography.labelLarge)
                DateTimeButtons(startDate, startMin, { startDate = it }, { startMin = it })
                Text("Clocked out", style = MaterialTheme.typography.labelLarge)
                if (running) {
                    Text("Still on the clock.", style = MaterialTheme.typography.bodySmall)
                    if (canClockOut) {
                        OutlinedButton(onClick = { clockingOut = true }, modifier = Modifier.testTag("punch_clock_out")) { Text("Forgot to clock out? Set the time") }
                    }
                } else {
                    DateTimeButtons(endDate, endMin, { endDate = it }, { endMin = it })
                }
                LunchCheckbox(breakMin) { breakMin = it }
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(500) },
                    label = { Text("Task / what you did") }, minLines = 2, modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (running) "So far: ${formatHours(paidHours)} paid hrs" else "Paid time: ${formatHours(paidHours)} hrs",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete punch", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = problem == null, onClick = { onSave(startMs, endMs, breakMin, note, jobId) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this punch?") },
            text = { Text("It's removed for the whole team.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}
