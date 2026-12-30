package com.example.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ClientEntity
import com.example.data.HubCurrentWeather
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Jobs shown on Home before "Show all". */
private const val HOME_JOBS = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    onOpenDailyLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hubWeatherState by viewModel.hubWeatherState.collectAsStateWithLifecycle()
    val isAdmin = state.cloudSyncState.isAdmin
    val acceptedJobs = state.acceptedScheduledJobs
    val allSelectableJobs = state.activeEstimateSummaries
    // Crew see this on the job itself; the whole list is for whoever runs the jobs
    val hoursAlerts = rememberHoursAlerts(
        remember(state.allEstimateSummaries, isAdmin) { if (isAdmin) state.allEstimateSummaries.map { it.estimate } else emptyList() }, viewModel
    )

    var showManualLocationDialog by remember { mutableStateOf(false) }
    var schedulingJob by remember { mutableStateOf<EstimateListSummary?>(null) }
    var showNote by rememberSaveable { mutableStateOf(false) }
    var newPhotoJob by rememberSaveable { mutableStateOf(false) }
    val clients by viewModel.clientsList.collectAsStateWithLifecycle()
    var showPhotoJobs by rememberSaveable { mutableStateOf(false) }
    var photoJobId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAllJobs by rememberSaveable { mutableStateOf(false) }
    // Going jobs first, then everything else that's open
    val pickableJobs = remember(acceptedJobs, allSelectableJobs) { (acceptedJobs + allSelectableJobs).distinctBy { it.estimate.id } }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.refreshHubWeatherFromDeviceLocation(forceRefresh = true)
        } else {
            viewModel.onHubLocationPermissionDenied()
        }
    }

    LaunchedEffect(state.priceBookSync.isOnline, state.settings.cleanZipCode) {
        if (hubWeatherState is HubWeatherUiState.Idle ||
            (state.priceBookSync.isOnline && hubWeatherState is HubWeatherUiState.Offline) ||
            (state.priceBookSync.isOnline && state.settings.cleanZipCode.isNotBlank() && hubWeatherState is HubWeatherUiState.NeedsLocationPermission)
        ) {
            viewModel.refreshHubWeatherFromDeviceLocation(forceRefresh = false)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("hub_tab_screen")
    ) {
        item(key = "hub_weather") { WeatherLine(hubWeatherState) { showManualLocationDialog = true } }

        item(key = "hub_jobs_title") {
            Text("Jobs going now", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        }
        if (acceptedJobs.isEmpty()) item(key = "hub_no_jobs") {
            Text(
                "None yet. Quotes show up here once they're marked won. Time and material jobs show up right away.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("hub_no_jobs")
            )
        }
        items(if (showAllJobs) acceptedJobs else acceptedJobs.take(HOME_JOBS), key = { "hub_job_${it.estimate.id}" }) { job ->
            HomeJobRow(job, isAdmin, onOpenJob = { onOpenEstimate(job.estimate.id) }, onSetDate = { schedulingJob = job })
        }
        if (acceptedJobs.size > HOME_JOBS) item(key = "hub_show_all") {
            TextButton(onClick = { showAllJobs = !showAllJobs }, modifier = Modifier.testTag("hub_show_all_jobs")) {
                Text(if (showAllJobs) "Show fewer" else "Show all ${acceptedJobs.size} jobs")
            }
        }

        item(key = "hub_buttons") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenDailyLog, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("hub_daily_log")) {
                    Text("Daily log for today's jobs", fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showNote = true }, modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("hub_note_button")) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add a note")
                    }
                    OutlinedButton(
                        onClick = { showPhotoJobs = true }, modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("hub_photo_button")
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add a photo")
                    }
                }
            }
        }

        val requests = if (isAdmin) state.pendingChangeOrderRequests else emptyList()
        if (requests.isNotEmpty() || hoursAlerts.isNotEmpty()) item(key = "hub_waiting_title") {
            Text("Needs an answer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        }
        items(requests, key = { "hub_request_${it.changeOrder.id}" }) { request ->
            NoticeRow(
                "Change order on ${request.jobName.ifBlank { "a job" }}: ${request.changeOrder.title.ifBlank { "no title" }}",
                "hub_request_${request.changeOrder.id}"
            ) { viewModel.openChangeOrderForReview(request.estimateId, request.changeOrder.id) }
        }
        // Jobs close to their bid's hours or past them
        items(hoursAlerts, key = { "hub_hours_alert_${it.estimateId}" }) { alert ->
            HoursAlertCard(
                alert,
                onExtraWork = { title, reason -> viewModel.createChangeOrder(alert.estimateId, title, reason, items = emptyList()) },
                onNoExtraWork = { viewModel.saveNoExtraWork(alert) },
                onOpenJob = { onOpenEstimate(alert.estimateId) }
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (showNote) HomeNoteDialog(
        jobs = pickableJobs,
        openJobId = state.activeEstimate?.id,
        clients = clients,
        onNewTmJob = { job, onAdded -> viewModel.addTmJob(job, onAdded) },
        isAdmin = isAdmin,
        busy = state.scopeAiState is AiTaskState.Loading,
        onSave = { jobId, note, makeItems -> viewModel.saveHubQuickNote(targetEstimateId = jobId, rawNote = note, sendToEstimateScope = makeItems) },
        onNotify = { viewModel.notifyMessage(it) },
        onDismiss = { showNote = false }
    )

    if (showPhotoJobs) AlertDialog(
        onDismissRequest = { showPhotoJobs = false },
        title = { Text("Which job is it for?") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { NewTmJobRow("hub_photo_new_tm") { showPhotoJobs = false; newPhotoJob = true } }
                items(pickableJobs, key = { it.estimate.id }) { job ->
                    JobPickRow(job, "hub_photo_job_${job.estimate.id}") { showPhotoJobs = false; photoJobId = job.estimate.id }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showPhotoJobs = false }) { Text("Cancel") } }
    )

    if (newPhotoJob) NewTmJobDialog(
        clients = clients,
        onAdd = { job -> newPhotoJob = false; viewModel.addTmJob(job) { photoJobId = it } },
        onDismiss = { newPhotoJob = false; showPhotoJobs = true }
    )

    if (showManualLocationDialog) {
        HubManualLocationDialog(
            initialHint = (hubWeatherState as? HubWeatherUiState.Loaded)?.weather?.takeIf { !it.isFromDeviceLocation }?.resolvedLocation
                ?: state.activeEstimate?.jobAddress?.trim().orEmpty(),
            about = when (val w = hubWeatherState) {
                is HubWeatherUiState.Error -> w.message
                is HubWeatherUiState.Offline -> "There's no signal right now, so it can't check."
                else -> "Use where you are, or type a town or ZIP."
            },
            onUseMyLocation = {
                showManualLocationDialog = false
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            onConfirm = { query ->
                showManualLocationDialog = false
                viewModel.refreshHubWeatherForManualLocation(query, forceRefresh = true)
            },
            onDismiss = { showManualLocationDialog = false }
        )
    }

    // Material 3 DatePickerDialog for setting/updating scheduled_date on an active job
    schedulingJob?.let { summary ->
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = summary.estimate.scheduledDateMs
        )
        DatePickerDialog(
            onDismissRequest = { schedulingJob = null },
            confirmButton = {
                Button(
                    onClick = {
                        val pickedMs = datePickerState.selectedDateMillis
                        viewModel.updateJobScheduledDate(summary.estimate.id, pickedMs)
                        schedulingJob = null
                    },
                    enabled = datePickerState.selectedDateMillis != null,
                    modifier = Modifier.testTag("hub_schedule_date_confirm")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (summary.estimate.scheduledDateMs != null) {
                        TextButton(
                            onClick = {
                                viewModel.updateJobScheduledDate(summary.estimate.id, null)
                                schedulingJob = null
                            },
                            modifier = Modifier.testTag("hub_schedule_date_clear")
                        ) {
                            Text(
                                text = stringResource(R.string.hub_schedule_clear),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    TextButton(onClick = { schedulingJob = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = stringResource(R.string.hub_schedule_picker_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp)
                    )
                },
                headline = {
                    Text(
                        text = summary.estimate.projectTitle.ifBlank { "Active Job" },
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                    )
                }
            )
        }
    }

    photoJobId?.let { jobId ->
        val title = pickableJobs.firstOrNull { it.estimate.id == jobId }?.estimate?.projectTitle?.ifBlank { "Untitled job" } ?: "this job"
        AddJobPhotoDialog(
            target = PhotoAttachmentTarget(),
            estimateTitle = title,
            onConfirmPhoto = { uri, category, caption, _, tempFile ->
                photoJobId = null
                viewModel.addProjectGalleryPhotos(
                    uris = listOf(uri), category = category, caption = caption,
                    lineItemId = null, lineItemName = "", tempFileToDelete = tempFile, targetEstimateId = jobId
                )
            },
            onNotify = { viewModel.notifyMessage(it) },
            onDismiss = { photoJobId = null }
        )
    }
}

/** The weather in one line. Tap it to change the place or check again. */
@Composable
private fun WeatherLine(state: HubWeatherUiState, onClick: () -> Unit) {
    val (first, second) = when (state) {
        is HubWeatherUiState.Loaded -> state.weather.let {
            "${it.currentTempF.roundToInt()}° ${it.conditionLabel}, ${it.precipProbabilityPct}% rain" to
                "High ${it.highTempF.roundToInt()}, low ${it.lowTempF.roundToInt()}, wind ${it.windSpeedMph.roundToInt()} mph. ${it.resolvedLocation}"
        }
        is HubWeatherUiState.Loading -> "Checking the weather…" to null
        is HubWeatherUiState.Offline -> "No weather without a signal" to null
        is HubWeatherUiState.Error -> "Couldn't get the weather" to "Tap to fix it"
        else -> "Weather" to "Tap to set your town"
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).heightIn(min = 48.dp).testTag("hub_weather_line"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            when (state) {
                is HubWeatherUiState.Loaded -> hubWeatherIcon(state.weather)
                is HubWeatherUiState.Offline -> Icons.Default.CloudOff
                else -> Icons.Default.WbSunny
            },
            contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(first, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            second?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** One going job: what, where, and the day it starts. */
@Composable
private fun HomeJobRow(job: EstimateListSummary, isAdmin: Boolean, onOpenJob: () -> Unit, onSetDate: () -> Unit) {
    val est = job.estimate
    val done = remember(est.checklistJson) { est.checklistProgress() }
    Surface(
        onClick = onOpenJob, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("hub_active_job_card_${est.id}")
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(est.projectTitle.ifBlank { "Untitled job" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(est.clientName.trim(), est.jobAddress.trim()).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "No client yet" },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (done.applicableCount > 0) Text(
                    "Checklist: ${done.completedCount} of ${done.applicableCount} done",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onSetDate, enabled = isAdmin, modifier = Modifier.heightIn(min = 48.dp).testTag("hub_schedule_date_button_${est.id}")) {
                Text(est.scheduledDateMs?.let { formatUtcScheduleDate(it) } ?: if (isAdmin) "Set date" else "No date")
            }
        }
    }
}

@Composable
private fun JobPickRow(job: EstimateListSummary, tag: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp).testTag(tag), verticalArrangement = Arrangement.Center) {
        Text(job.estimate.projectTitle.ifBlank { "Untitled job" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(job.estimate.estimateStatus().shortLabel, job.estimate.clientName.trim()).filter { it.isNotBlank() }.joinToString(", "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Type or say a note, pick the job, save. No job picked starts a new one with the note on it. */
@Composable
private fun HomeNoteDialog(
    jobs: List<EstimateListSummary>,
    openJobId: Long?,
    clients: List<ClientEntity>,
    onNewTmJob: (NewTmJob, (Long) -> Unit) -> Unit,
    isAdmin: Boolean,
    busy: Boolean,
    onSave: (jobId: Long?, note: String, makeItems: Boolean) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var note by rememberSaveable { mutableStateOf("") }
    var jobId by rememberSaveable { mutableStateOf(jobs.firstOrNull { it.estimate.id == openJobId }?.estimate?.id ?: jobs.firstOrNull()?.estimate?.id) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var newTmJob by rememberSaveable { mutableStateOf(false) }
    val listen = rememberVoiceTyping("Say your note", onNotify)
    val ready = note.isNotBlank() && !busy && (isAdmin || jobId != null)
    // A tap outside doesn't throw away what was typed
    Dialog(onDismissRequest = { if (note.isBlank()) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).heightIn(max = tallestDialog()), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (picking) "Which job is it for?" else "Add a note", style = MaterialTheme.typography.titleLarge)
            if (picking) LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp)) {
                item { NewTmJobRow("hub_note_new_tm") { newTmJob = true } }
                if (isAdmin) item {
                    Text(
                        "Start a new quote with this note", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { jobId = null; picking = false }.padding(vertical = 14.dp).testTag("hub_note_new_job")
                    )
                }
                items(jobs, key = { it.estimate.id }) { job -> JobPickRow(job, "hub_note_job_${job.estimate.id}") { jobId = job.estimate.id; picking = false } }
            } else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { picking = true }.heightIn(min = 48.dp).testTag("hub_note_job"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        jobs.firstOrNull { it.estimate.id == jobId }?.estimate?.projectTitle?.ifBlank { "Untitled job" } ?: if (jobId != null) "Your new job" else if (isAdmin) "A new quote" else "Pick a job",
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                OutlinedTextField(
                    value = note, onValueChange = { note = it }, label = { Text("Note") }, minLines = 3, maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("hub_quick_note_input")
                )
                OutlinedButton(
                    onClick = { listen { said -> note = listOf(note.trimEnd(), said.trim()).filter { it.isNotBlank() }.joinToString(" ") } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("hub_quick_note_mic_button")
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Talk")
                }
                if (isAdmin) TextButton(
                    onClick = { onSave(jobId, note.trim(), true); onDismiss() }, enabled = ready,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("hub_send_to_scope_button")
                ) { Text("Turn it into quote items with AI") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { if (picking) picking = false else onDismiss() }) { Text(if (picking) "Back" else "Cancel") }
                Spacer(Modifier.width(8.dp))
                if (!picking) Button(onClick = { onSave(jobId, note.trim(), false); onDismiss() }, enabled = ready, modifier = Modifier.testTag("hub_save_note_button")) { Text("Save") }
            }
        }
        }
    }
    if (newTmJob) NewTmJobDialog(
        clients = clients,
        onAdd = { job -> newTmJob = false; onNewTmJob(job) { jobId = it; picking = false } },
        onDismiss = { newTmJob = false }
    )
}

private fun hubWeatherIcon(weather: HubCurrentWeather): ImageVector {
    val code = weather.weatherCode
    return when {
        code >= 95 -> Icons.Default.Thunderstorm
        code in 71..77 || code in 85..86 -> Icons.Default.AcUnit
        code in 51..67 || code in 80..82 -> Icons.Default.WaterDrop
        code in 1..3 || code in 45..48 -> Icons.Default.Cloud
        !weather.isDay -> Icons.Default.NightsStay
        else -> Icons.Default.WbSunny
    }
}

@Composable
private fun HubManualLocationDialog(
    initialHint: String,
    about: String,
    onUseMyLocation: () -> Unit,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf(initialHint) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weather") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = about,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onUseMyLocation, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("hub_weather_enable_location_button")) {
                    Text("Use where I am")
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Town or ZIP") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hub_manual_location_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(query) },
                enabled = query.isNotBlank(),
                modifier = Modifier.testTag("hub_manual_location_confirm")
            ) {
                Text(stringResource(R.string.weather_check_now))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun formatUtcScheduleDate(epochMs: Long): String {
    val fmt = SimpleDateFormat("MMM d", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return fmt.format(Date(epochMs))
}
