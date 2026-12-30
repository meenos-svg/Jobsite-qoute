package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.data.CloudClockPunch
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.LaborEntryEntity
import com.example.data.ProjectPhotoEntity
import com.example.domain.CalendarPlanner
import com.example.domain.WorkerHours
import com.example.domain.WorkerWeek
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Someone hours can be logged for: a teammate, or a name typed in before. */
data class HoursWorker(val uid: String, val name: String)

private fun EstimateEntity.hoursTitle() = projectTitle.ifBlank { jobAddress.ifBlank { "Job" } }

/** Everyone's hours, as a live chart of the day or a week by worker and job (crew see only their own). Admins can add hours for someone else. */
@Composable
fun WorkerHoursDialog(
    entries: List<LaborEntryEntity>,
    estimates: List<EstimateEntity>,
    team: List<HoursWorker>,
    myUid: String,
    isAdmin: Boolean,
    /** (job, worker id, worker name, day's midnight, hours, note) to what's wrong, or null when it saved. */
    onAddHours: (Long, String, String, Long, Double, String) -> String?,
    onEditPunch: (LaborEntryEntity) -> Unit,
    /** Where clock-in page punches were made; empty for crew. */
    clockPunches: List<CloudClockPunch>,
    /** Labor hours in each job's quote, approved change orders included. */
    quotedHours: Map<Long, Double>,
    isOnline: Boolean,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit,
    /** Everybody's job pictures; a person's own show with their hours. */
    photos: List<ProjectPhotoEntity> = emptyList()
) {
    val context = LocalContext.current
    var person by rememberSaveable { mutableStateOf<String?>(null) }
    var byWeek by rememberSaveable { mutableStateOf(false) }
    var weeksAway by rememberSaveable { mutableIntStateOf(0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val now = remember { System.currentTimeMillis() }
    val weekStart = WorkerHours.weekStart(now, weeksAway)
    val titles = remember(estimates) { (estimates + EstimateEntity.office()).associate { it.id to it.hoursTitle() } }
    val visible = remember(entries, isAdmin, myUid) { if (isAdmin) entries else entries.filter { it.workerUid == myUid } }
    val week = remember(visible, weekStart, titles) { WorkerHours.week(visible, weekStart, { titles[it] ?: "Job" }) }
    val dayFmt = remember { SimpleDateFormat("MMM d", Locale.US) }
    val label = "${dayFmt.format(Date(weekStart))} to ${dayFmt.format(Date(WorkerHours.dayStarts(weekStart)[6]))}"

    // Nothing is said about a punch older than the records on the phone
    val notesFor = { e: LaborEntryEntity ->
        val oldest = clockPunches.lastOrNull()?.atMs.takeIf { clockPunches.size >= CloudClockPunch.LIMIT } ?: 0L
        if (clockPunches.isEmpty() || e.startedAt < oldest) emptyList() else WorkerHours.punchNotes(e, clockPunches)
    }

    val worthSeeing = { e: LaborEntryEntity -> notesFor(e).filter { it.warn || it.checkJob } }

    if (adding) {
        AddWorkerHoursDialog(
            workers = remember(team, entries) {
                (team + entries.map { HoursWorker(it.workerUid, it.workerName) }.filter { it.uid.startsWith("name:") }).distinctBy { it.uid }
            },
            estimates = estimates,
            onAdd = { job, uid, name, day, hours, note ->
                onAddHours(job, uid, name, day, hours, note).also { if (it == null) adding = false }
            },
            onDismiss = { adding = false },
            startUid = person.orEmpty()
        )
        return
    }

    // Back goes from one person to everybody before it closes the window
    Dialog(onDismissRequest = { if (person != null) person = null else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog(680.dp)).testTag("worker_hours_dialog")
        ) {
            person?.let { uid ->
                // Whose hours these are, and Close, stay put while the times scroll
                Column(Modifier.padding(18.dp)) {
                    val days = WorkerHours.dayStarts(weekStart)
                    val theirs = visible.filter { it.workerUid == uid }
                    val name = theirs.maxByOrNull { it.startedAt }?.workerName?.ifBlank { null } ?: team.firstOrNull { it.uid == uid }?.name ?: "Crew"
                    fun inWeek(ms: Long) = ms >= days.first() && ms < days.last()
                    TextButton(onClick = { person = null }, modifier = Modifier.testTag("person_back")) { Text("Everybody") }
                    Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("person_name"))
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 10.dp).testTag("person_scroll"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WeekPicker(label, weeksAway) { weeksAway += it }
                        if (isAdmin) OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add_worker_hours")) {
                            Text("Add hours for $name")
                        }
                        PersonHours(
                            entries = theirs.filter { inWeek(it.startedAt) }, photos = photos.filter { it.uploadedByUid == uid && inWeek(it.takenAt) },
                            jobTitle = { titles[it] ?: "Job" }, canEdit = isAdmin || uid == myUid,
                            notesFor = worthSeeing, onEditPunch = onEditPunch
                        )
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close") }
                }
                return@Surface
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isAdmin) "Worker hours" else "My hours", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !byWeek, onClick = { byWeek = false }, label = { Text("Day") }, modifier = Modifier.testTag("hours_by_day"))
                    FilterChip(selected = byWeek, onClick = { byWeek = true }, label = { Text("Week") }, modifier = Modifier.testTag("hours_by_week"))
                }
                if (!byWeek) {
                    DayHours(visible, { titles[it] ?: "Job" }, isOnline, worthSeeing, onEditPunch, { w -> WorkerHours.lunchSince(w, clockPunches) }, onPerson = { weeksAway = 0; person = it })
                    if (isAdmin) {
                        OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add_worker_hours")) {
                            Text("Add hours for a worker")
                        }
                    }
                } else {
                    WeekPicker(label, weeksAway) { weeksAway += it }
                    if (isAdmin) {
                        Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add_worker_hours")) {
                            Text("Add hours for a worker")
                        }
                    }
                    if (week.isEmpty()) Text("No hours this week.", style = MaterialTheme.typography.bodyMedium)
                    week.forEach {
                        WorkerSection(
                            it, canEdit = { e -> isAdmin || e.workerUid == myUid }, onEditPunch = onEditPunch,
                            notesFor = notesFor, onPerson = { person = it.workerUid },
                            onMap = { lat, lng ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng"))) }
                                    .onFailure { onNotify("No app available to open the map.") }
                            }
                        )
                    }
                    if (week.any { it.jobs.isNotEmpty() }) {
                        HorizontalDivider()
                        HoursRow("All hours", week.sumOf { it.total }, bold = true)
                        if (isAdmin) {
                            Text("By job, against the quote", style = MaterialTheme.typography.titleSmall)
                            WorkerHours.byJob(week, entries, quotedHours, estimates.filter(WorkerHours::isTimeAndMaterial).map { it.id }.toSet()).forEach { j ->
                                HoursRow(j.jobTitle, j.thisWeek)
                                val over = j.soFar - j.quoted
                                Text(
                                    when {
                                        j.estimateId == EstimateEntity.OFFICE_ID -> "${formatHours(j.soFar)} h so far, never billed"
                                        j.timeAndMaterial -> "${formatHours(j.soFar)} h so far, time and material"
                                        j.quoted <= 0.0 -> "${formatHours(j.soFar)} h so far, no hours in the quote"
                                        over > 0.0 -> "${formatHours(j.soFar)} h so far, ${formatHours(over)} over the ${formatHours(j.quoted)} quoted"
                                        else -> "${formatHours(j.soFar)} h so far of ${formatHours(j.quoted)} quoted"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (j.quoted > 0.0 && over > 0.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                shareHours(context, WorkerHours.csv(week, weekStart), label, SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(weekStart)), onNotify)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("share_worker_hours")
                        ) { Text("Share as a spreadsheet") }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close") }
            }
        }
    }
}

@Composable
private fun WorkerSection(
    worker: WorkerWeek,
    canEdit: (LaborEntryEntity) -> Boolean,
    onEditPunch: (LaborEntryEntity) -> Unit,
    notesFor: (LaborEntryEntity) -> List<WorkerHours.PunchNote>,
    onPerson: (WorkerWeek) -> Unit,
    onMap: (Double, Double) -> Unit
) {
    val dayFmt = remember { SimpleDateFormat("EEE MMM d", Locale.US) }
    HorizontalDivider()
    PersonName(worker.name, worker.total, "week_person_${worker.workerUid}") { onPerson(worker) }
    if (worker.onTheClock) {
        Text("On the clock now. That time counts once they clock out.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    worker.jobs.forEach { job ->
        HoursRow(job.jobTitle, job.total)
        job.entries.forEach { e ->
            val note = e.note.takeIf { it.isNotBlank() && it != WorkerHours.ADDED_NOTE }?.let { " • $it" }.orEmpty()
            Text(
                "${dayFmt.format(Date(e.startedAt))} • ${formatHours(e.hours())} h$note",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                color = if (canEdit(e)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
                    .then(if (canEdit(e)) Modifier.clickable(onClickLabel = "Fix these hours") { onEditPunch(e) } else Modifier)
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
            )
            notesFor(e).forEach { n ->
                val lat = n.lat
                val lng = n.lng
                Text(
                    if (lat != null && lng != null) "${n.text} (map)" else n.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (n.warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                        .then(if (lat != null && lng != null) Modifier.clickable(onClickLabel = "Show on a map") { onMap(lat, lng) } else Modifier)
                        .padding(start = 24.dp, top = 4.dp, bottom = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun WeekPicker(label: String, weeksAway: Int, onMove: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMove(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Week before") }
        Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = { onMove(1) }, enabled = weeksAway < 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Week after") }
    }
}

/** A name and total that opens everything that person did. */
@Composable
internal fun PersonName(name: String, hours: Double, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Show all their times", onClick = onClick).testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("${formatHours(hours)} h", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun HoursRow(label: String, hours: Double, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row {
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = weight, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text("${formatHours(hours)} h", style = MaterialTheme.typography.bodyLarge, fontWeight = weight)
    }
}

private fun shareHours(context: Context, csv: String, label: String, fileDate: String, onNotify: (String) -> Unit) {
    runCatching {
        val dir = File(context.cacheDir, "shared_proposals").apply { mkdirs() }
        val file = File(dir, "worker-hours-$fileDate.csv").apply { writeText(csv) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "Worker hours, $label")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share worker hours"))
    }.onFailure { onNotify("Couldn't share the hours.") }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun AddWorkerHoursDialog(
    workers: List<HoursWorker>,
    estimates: List<EstimateEntity>,
    onAdd: (Long, String, String, Long, Double, String) -> String?,
    onDismiss: () -> Unit,
    startUid: String = ""
) {
    var pickedUid by rememberSaveable { mutableStateOf(startUid) }
    var newName by rememberSaveable { mutableStateOf("") }
    var jobId by rememberSaveable { mutableStateOf<Long?>(null) }
    var jobQuery by rememberSaveable { mutableStateOf("") }
    var hoursText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var dateUtc by rememberSaveable { mutableLongStateOf(utcDateOf(System.currentTimeMillis())) }
    var pickDate by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.US) }
    val dayStart = CalendarPlanner.jobStartLocalMs(dateUtc, 0)
    // Won jobs first. A finished job can still be missing somebody's hours, so those are here too
    val jobs = remember(estimates, jobQuery) {
        val q = jobQuery.trim().lowercase()
        estimates.filter { it.estimateStatus() != EstimateStatus.DENIED }
            .filter { q.isEmpty() || "${it.projectTitle} ${it.clientName} ${it.jobAddress}".lowercase().contains(q) }
            .sortedWith(
                compareBy<EstimateEntity> {
                    when { it.isArchived -> 3; it.estimateStatus() == EstimateStatus.WON_IN_PROGRESS -> 0; it.estimateStatus() == EstimateStatus.COMPLETED -> 1; else -> 2 }
                }.thenByDescending { it.updatedAt }
            )
    }
    val worker = workers.firstOrNull { it.uid == pickedUid }
        ?: newName.trim().takeIf { it.isNotEmpty() }?.let { typed ->
            workers.firstOrNull { it.name.trim().equals(typed, ignoreCase = true) } ?: HoursWorker(WorkerHours.workerIdForName(typed), typed)
        }
    val hours = WorkerHours.hoursTyped(hoursText) ?: 0.0

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog(680.dp)).testTag("add_worker_hours_dialog")
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Add hours for a worker", style = MaterialTheme.typography.titleLarge)
                Text("Who", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    workers.forEach { w ->
                        FilterChip(selected = w.uid == pickedUid, onClick = { pickedUid = if (pickedUid == w.uid) "" else w.uid; newName = "" }, label = { Text(w.name) })
                    }
                }
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it.take(100); pickedUid = "" },
                    label = { Text(if (workers.isEmpty()) "Name" else "Or type a name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("worker_hours_name")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) { Text(dateFmt.format(Date(dayStart)), maxLines = 1) }
                    OutlinedTextField(
                        value = hoursText, onValueChange = { v -> hoursText = v.filter { it.isDigit() || it == '.' || it == ':' }.take(5); problem = null },
                        label = { Text("Hours or 0:35") }, singleLine = true,
                        modifier = Modifier.weight(1f).testTag("worker_hours_amount")
                    )
                }
                Text("Job", style = MaterialTheme.typography.labelLarge)
                val picked = if (jobId == EstimateEntity.OFFICE_ID) EstimateEntity.office() else estimates.firstOrNull { it.id == jobId }
                if (picked != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(picked.hoursTitle(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { jobId = null }) { Text("Change") }
                    }
                } else {
                    if (estimates.size > 6) {
                        OutlinedTextField(
                            value = jobQuery, onValueChange = { jobQuery = it.take(60) }, label = { Text("Search jobs") },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if ("office meetings shop time".contains(jobQuery.trim().lowercase())) OfficeRow("worker_hours_office") { jobId = EstimateEntity.OFFICE_ID }
                    jobs.take(6).forEach { e ->
                        Column(Modifier.fillMaxWidth().clickable { jobId = e.id }.padding(vertical = 8.dp)) {
                            Text(e.hoursTitle(), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            Text(
                                listOf(e.estimateStatus().shortLabel, e.clientName).filter { it.isNotBlank() }.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
                            )
                        }
                    }
                    if (jobs.isEmpty()) Text("No jobs match.", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(200) }, label = { Text("What they did (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(
                        enabled = worker != null && picked != null && hours > 0.0,
                        onClick = { if (worker != null && picked != null) problem = onAdd(picked.id, worker.uid, worker.name, dayStart, hours, note) },
                        modifier = Modifier.testTag("save_worker_hours")
                    ) { Text("Add hours") }
                }
            }
        }
    }
    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = dateUtc)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = { st.selectedDateMillis?.let { dateUtc = it }; problem = null; pickDate = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }
        ) { DatePicker(state = st) }
    }
}
