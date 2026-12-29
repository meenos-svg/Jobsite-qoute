package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.HubCurrentWeather
import com.example.data.ProjectPhotoCategory
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

private const val NEW_WALKTHROUGH_SENTINEL_ID = -1L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    onJumpToEstimateTab: () -> Unit,
    onOpenDailyLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hubWeatherState by viewModel.hubWeatherState.collectAsStateWithLifecycle()
    val crewCostPerHour by viewModel.crewCostPerHour.collectAsStateWithLifecycle()
    val focusedChangeOrderTarget by viewModel.focusedChangeOrderTarget.collectAsStateWithLifecycle()
    val isAdmin = state.cloudSyncState.isAdmin
    val acceptedJobs = state.acceptedScheduledJobs
    val allSelectableJobs = state.activeEstimateSummaries
    val listState = rememberLazyListState()
    // Crew see this on the job itself; the whole list is for whoever runs the jobs
    val hoursAlerts = rememberHoursAlerts(
        remember(state.allEstimateSummaries, isAdmin) { if (isAdmin) state.allEstimateSummaries.map { it.estimate } else emptyList() }, viewModel
    )

    var showManualLocationDialog by remember { mutableStateOf(false) }
    var schedulingJob by remember { mutableStateOf<EstimateListSummary?>(null) }
    var addPhotoTarget by remember { mutableStateOf<PhotoAttachmentTarget?>(null) }
    var zoomViewerPhotoId by remember { mutableStateOf<Long?>(null) }

    // Quick Job Photo dialog state (reuses existing AddJobPhotoDialog with Before/During/After/Issue tagging)
    var quickPhotoJobId by remember(state.activeEstimate?.id, allSelectableJobs.size) {
        mutableStateOf(
            state.activeEstimate?.id
                ?: acceptedJobs.firstOrNull()?.estimate?.id
                ?: allSelectableJobs.firstOrNull()?.estimate?.id
        )
    }
    var quickPhotoCategory by remember { mutableStateOf(ProjectPhotoCategory.BEFORE) }
    var showQuickPhotoDialog by remember { mutableStateOf(false) }

    LaunchedEffect(focusedChangeOrderTarget, state.activeEstimate?.id, isAdmin) {
        val target = focusedChangeOrderTarget ?: return@LaunchedEffect
        if (isAdmin && state.activeEstimate?.id == target.estimateId) {
            // Index 0 = Weather, Index 1 = Accepted & Active Jobs, Index 2 = Change Orders, after any hours warnings
            listState.animateScrollToItem(2 + hoursAlerts.size)
        }
    }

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
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("hub_tab_screen")
    ) {
        // 0. Jobs close to their bid's hours or past them
        items(hoursAlerts, key = { "hub_hours_alert_${it.estimateId}" }) { alert ->
            HoursAlertCard(
                alert,
                onExtraWork = { title, reason -> viewModel.createChangeOrder(alert.estimateId, title, reason, items = emptyList()) },
                onNoExtraWork = { viewModel.saveNoExtraWork(alert) },
                onOpenJob = { onOpenEstimate(alert.estimateId) }
            )
        }

        // 1. Compact Current-Location Weather Card
        item(key = "hub_weather_card") {
            HubWeatherCard(
                weatherState = hubWeatherState,
                isOnline = state.priceBookSync.isOnline,
                onRequestLocationPermission = {
                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                },
                onOpenManualLocation = { showManualLocationDialog = true },
                onRefresh = { viewModel.refreshHubWeatherFromDeviceLocation(forceRefresh = true) }
            )
        }

        // 1b. Jobsite weather-proof check for the open estimate's address (moved from the old Details tab)
        state.activeEstimate?.let { est ->
            item(key = "hub_exterior_weather_check") {
                ExteriorWeatherWarningCard(
                    jobAddress = est.jobAddress.trim(),
                    exteriorScope = state.exteriorScope,
                    weatherState = state.weatherUiState,
                    isOnline = state.priceBookSync.isOnline,
                    onCheckWeather = { forceRefresh -> viewModel.checkProjectWeather(forceRefresh = forceRefresh) }
                )
            }
        }

        // 2. Accepted & Active Jobs Card (ordered by scheduled_date)
        item(key = "hub_accepted_jobs_card") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HubAcceptedJobsCard(
                    acceptedJobs = acceptedJobs,
                    activeEstimateId = state.activeEstimate?.id,
                    isAdmin = isAdmin,
                    onOpenJob = onOpenEstimate,
                    onEditScheduleDate = { job -> if (isAdmin) schedulingJob = job },
                    onGoToEstimate = onJumpToEstimateTab
                )
                Button(onClick = onOpenDailyLog, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("hub_daily_log")) {
                    Text("Daily log for today's jobs")
                }
            }
        }

        // 3. Mid-Job Change Orders Card (for the currently selected active job)
        state.activeEstimate?.let { activeJob ->
            val showChangeOrders = activeJob.estimateStatus().isActiveJob ||
                state.activeJobChangeOrders.isNotEmpty()
            if (showChangeOrders) {
                item(key = "hub_change_orders_card") {
                    val matchingFocusedCoId = focusedChangeOrderTarget
                        ?.takeIf { isAdmin && it.estimateId == activeJob.id }
                        ?.changeOrderId
                    ChangeOrdersCard(
                        estimateId = activeJob.id,
                        summary = state.changeOrdersSummary,
                        settings = state.settings,
                        priceBook = state.priceBook,
                        isAdmin = isAdmin,
                        allowCreateAndEdit = activeJob.estimateStatus().isActiveJob ||
                            (isAdmin && state.activeJobChangeOrders.any { it.isPendingApproval }),
                        testTagPrefix = "hub",
                        crewCostPerHour = crewCostPerHour,
                        jobPhotos = state.projectPhotos,
                        currentUserId = state.cloudSyncState.currentUserId,
                        onOpenPhoto = { photo -> zoomViewerPhotoId = photo.id },
                        onRequestAddJobPhoto = { addPhotoTarget = PhotoAttachmentTarget() },
                        focusedChangeOrderId = matchingFocusedCoId,
                        onFocusedChangeOrderHandled = {
                            focusedChangeOrderTarget?.let {
                                viewModel.consumeFocusedChangeOrderTarget(it.requestToken)
                            }
                        },
                        onCreateChangeOrder = { title, reason, items, status, photoIds ->
                            viewModel.createChangeOrder(activeJob.id, title, reason, items, status, photoIds)
                        },
                        onUpdateChangeOrder = { co, title, reason, items, status, photoIds ->
                            viewModel.updateChangeOrder(co, title, reason, items, status, photoIds)
                        },
                        onToggleStatus = { co, newStatus ->
                            viewModel.toggleChangeOrderStatus(co, newStatus)
                        },
                        onDeleteChangeOrder = { co ->
                            viewModel.deleteChangeOrder(co)
                        }
                    )
                }
            }

            // 4. Job Milestones & Inspection Checklist Card (bound to the currently selected active job)
            item(key = "hub_job_milestones_checklist_card") {
                val checklistItems = remember(activeJob.checklistJson) { activeJob.checklistItems() }
                JobMilestonesChecklistCard(
                    estimateId = activeJob.id,
                    items = checklistItems,
                    onToggleCompleted = { itemId ->
                        viewModel.toggleChecklistItemCompleted(activeJob.id, itemId)
                    },
                    onToggleNotApplicable = { itemId ->
                        viewModel.toggleChecklistItemNotApplicable(activeJob.id, itemId)
                    },
                    onAddCustomItem = { title, note ->
                        viewModel.addCustomChecklistItem(activeJob.id, title, note)
                    },
                    onDeleteCustomItem = { itemId ->
                        viewModel.deleteCustomChecklistItem(activeJob.id, itemId)
                    },
                    isAdmin = isAdmin,
                    initiallyExpanded = activeJob.estimateStatus().isApprovedOrWon,
                    jobTitle = activeJob.projectTitle.ifBlank { "Untitled Estimate" },
                    testTagPrefix = "hub"
                )
            }

            // 5. Job-Site Photos & Field Notes Shared Thumbnail Gallery (for the active job)
            item(key = "hub_shared_photo_gallery_card") {
                SharedCrewPhotoGalleryCard(
                    title = stringResource(R.string.job_photos_card_title),
                    subtitle = stringResource(R.string.job_photos_crew_gallery_subtitle),
                    photos = state.projectPhotos,
                    onAddJobPhoto = { addPhotoTarget = PhotoAttachmentTarget() },
                    onOpenPhoto = { photo -> zoomViewerPhotoId = photo.id },
                    testTagPrefix = "hub"
                )
            }
        }

        // 6. Quick Field Note & Estimate Prompt Card
        item(key = "hub_quick_note_card") {
            HubQuickNoteCard(
                selectableJobs = allSelectableJobs,
                activeEstimateId = state.activeEstimate?.id,
                isAdmin = isAdmin,
                isOnline = state.priceBookSync.isOnline,
                isSendingToScope = state.scopeAiState is AiTaskState.Loading,
                onSaveNoteToJob = { targetId, note ->
                    viewModel.saveHubQuickNote(
                        targetEstimateId = targetId,
                        rawNote = note,
                        sendToEstimateScope = false
                    )
                },
                onSendNoteToScope = { targetId, note ->
                    viewModel.saveHubQuickNote(
                        targetEstimateId = targetId,
                        rawNote = note,
                        sendToEstimateScope = true
                    )
                },
                onNotify = { viewModel.notifyMessage(it) }
            )
        }

        // 4. Quick Job Photo Card
        item(key = "hub_quick_photo_card") {
            HubQuickPhotoCard(
                selectableJobs = allSelectableJobs,
                selectedJobId = quickPhotoJobId,
                selectedCategory = quickPhotoCategory,
                onSelectJob = { quickPhotoJobId = it },
                onSelectCategory = { quickPhotoCategory = it },
                onLaunchPhotoFlow = { category ->
                    quickPhotoCategory = category
                    if (quickPhotoJobId == null) {
                        quickPhotoJobId = state.activeEstimate?.id ?: allSelectableJobs.firstOrNull()?.estimate?.id
                    }
                    if (quickPhotoJobId != null) {
                        showQuickPhotoDialog = true
                    } else {
                        viewModel.notifyMessage("Create or open a job first to attach photos.")
                    }
                }
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Manual City / ZIP Location Fallback Dialog
    if (showManualLocationDialog) {
        HubManualLocationDialog(
            initialHint = state.activeEstimate?.jobAddress?.trim().orEmpty(),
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

    // Existing AddJobPhotoDialog wired directly to the chosen job's gallery & crew cloud sync
    if (showQuickPhotoDialog) {
        val chosenSummary = allSelectableJobs.firstOrNull { it.estimate.id == quickPhotoJobId }
        val chosenTitle = chosenSummary?.estimate?.projectTitle?.ifBlank { "Selected Job" }
            ?: state.activeEstimate?.projectTitle?.ifBlank { "Active Job" }
            ?: "Job Overview"
        AddJobPhotoDialog(
            target = PhotoAttachmentTarget(
                lineItemId = null,
                lineItemName = ""
            ),
            initialCategory = quickPhotoCategory,
            onConfirmPhoto = { uri, category, caption, _, tempFile ->
                showQuickPhotoDialog = false
                viewModel.addProjectGalleryPhotos(
                    uris = listOf(uri),
                    category = category,
                    caption = caption.ifBlank { "Captured from Hub ($chosenTitle)" },
                    lineItemId = null,
                    lineItemName = "",
                    tempFileToDelete = tempFile,
                    targetEstimateId = quickPhotoJobId
                )
            },
            onNotify = { viewModel.notifyMessage(it) },
            onDismiss = { showQuickPhotoDialog = false }
        )
    }

    // Active Job-Site Photo Capture / Gallery Picker Dialog (from Job-Site Photos & Field Notes or Change Orders)
    addPhotoTarget?.let { target ->
        AddJobPhotoDialog(
            target = target,
            onConfirmPhoto = { uri, category, caption, confirmedTarget, tempCameraFile ->
                viewModel.addProjectGalleryPhotos(
                    uris = listOf(uri),
                    category = category,
                    caption = caption,
                    lineItemId = confirmedTarget.lineItemId,
                    lineItemName = confirmedTarget.lineItemName,
                    tempFileToDelete = tempCameraFile
                )
                addPhotoTarget = null
            },
            onNotify = { viewModel.notifyMessage(it) },
            onDismiss = { addPhotoTarget = null }
        )
    }

    // Full-Screen Zoomable Photo Viewer for Hub job-site photos & Change Order photo attachments
    zoomViewerPhotoId?.let { activePhotoId ->
        FullScreenZoomablePhotoDialog(
            photos = state.projectPhotos,
            initialPhotoId = activePhotoId,
            onUpdatePhoto = { photo, category, caption ->
                viewModel.updateProjectPhoto(
                    photo = photo,
                    newCategory = category,
                    newCaption = caption
                )
            },
            onDeletePhoto = if (isAdmin) {
                { photo ->
                    viewModel.deleteProjectPhoto(photo)
                    if (state.projectPhotos.size <= 1) {
                        zoomViewerPhotoId = null
                    }
                }
            } else {
                null
            },
            onRetryUpload = { photo ->
                viewModel.retryProjectPhotoUpload(photo)
            },
            onDismiss = { zoomViewerPhotoId = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HubWeatherCard(
    weatherState: HubWeatherUiState,
    isOnline: Boolean,
    onRequestLocationPermission: () -> Unit,
    onOpenManualLocation: () -> Unit,
    onRefresh: () -> Unit
) {
    val startColor = MaterialTheme.colorScheme.secondary
    val endColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.86f)
    val onBanner = MaterialTheme.colorScheme.onSecondary

    Card(
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub_weather_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(startColor, endColor)))
                .padding(16.dp)
        ) {
            when (weatherState) {
                is HubWeatherUiState.Loaded -> {
                    val w = weatherState.weather
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (w.isFromDeviceLocation) Icons.Default.MyLocation else Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = w.resolvedLocation,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = onBanner,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onOpenManualLocation,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("hub_weather_change_location_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditLocationAlt,
                                        contentDescription = stringResource(R.string.hub_weather_set_location_cd),
                                        tint = onBanner.copy(alpha = 0.9f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onRefresh,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("hub_weather_refresh_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.weather_refresh),
                                        tint = onBanner.copy(alpha = 0.9f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(onBanner.copy(alpha = 0.14f))
                                ) {
                                    Icon(
                                        imageVector = hubWeatherIcon(w),
                                        contentDescription = w.conditionLabel,
                                        tint = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "${w.currentTempF.roundToInt()}°",
                                            style = MonoNumberLarge.copy(fontWeight = FontWeight.Bold),
                                            color = onBanner
                                        )
                                        Text(
                                            text = w.conditionLabel,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                            color = onBanner.copy(alpha = 0.92f),
                                            modifier = Modifier.padding(bottom = 3.dp)
                                        )
                                    }
                                    Text(
                                        text = "H: ${w.highTempF.roundToInt()}°  •  L: ${w.lowTempF.roundToInt()}°",
                                        style = MonoNumberSmall,
                                        color = onBanner.copy(alpha = 0.78f)
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WeatherMetricPill(
                                icon = Icons.Default.WaterDrop,
                                text = "${w.precipProbabilityPct}% precip",
                                tint = onBanner
                            )
                            WeatherMetricPill(
                                icon = Icons.Default.Air,
                                text = "${w.windSpeedMph.roundToInt()} mph wind",
                                tint = onBanner
                            )
                        }
                    }
                }

                is HubWeatherUiState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primaryContainer
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.hub_weather_title),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = onBanner,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoTip(HelpTopics.HubWeather)
                            }
                            Text(
                                text = weatherState.locationHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = onBanner.copy(alpha = 0.82f)
                            )
                        }
                    }
                }

                is HubWeatherUiState.Offline -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.hub_weather_offline_title),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = onBanner
                                )
                                Text(
                                    text = stringResource(R.string.hub_weather_offline_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onBanner.copy(alpha = 0.8f)
                                )
                            }
                        }
                        TextButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("hub_weather_offline_retry_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_retry),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                is HubWeatherUiState.NeedsLocationPermission,
                is HubWeatherUiState.Idle -> {
                    val wasDenied = (weatherState as? HubWeatherUiState.NeedsLocationPermission)?.wasDenied == true
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WbSunny,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.hub_weather_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = onBanner,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.HubWeather)
                                }
                                Text(
                                    text = if (wasDenied) {
                                        stringResource(R.string.hub_weather_denied_prompt)
                                    } else {
                                        stringResource(R.string.hub_weather_location_prompt)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onBanner.copy(alpha = 0.84f)
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onRequestLocationPermission,
                                enabled = isOnline,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("hub_weather_enable_location_button")
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.hub_weather_enable_location),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenManualLocation,
                                enabled = isOnline,
                                border = BorderStroke(1.dp, onBanner.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = onBanner),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("hub_weather_manual_location_button")
                            ) {
                                Icon(Icons.Default.EditLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.hub_weather_enter_city_zip),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                is HubWeatherUiState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.hub_weather_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = onBanner,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.HubWeather)
                                }
                                Text(
                                    text = weatherState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onBanner.copy(alpha = 0.86f)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = if (weatherState.canRequestLocation) onRequestLocationPermission else onRefresh,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hub_weather_error_retry_button")
                            ) {
                                Text(stringResource(R.string.action_retry))
                            }
                            OutlinedButton(
                                onClick = onOpenManualLocation,
                                border = BorderStroke(1.dp, onBanner.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = onBanner),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hub_weather_error_manual_button")
                            ) {
                                Text(stringResource(R.string.hub_weather_enter_city_zip))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherMetricPill(
    icon: ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint.copy(alpha = 0.92f),
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MonoNumberSmall.copy(fontWeight = FontWeight.Medium),
                color = tint
            )
        }
    }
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
private fun HubAcceptedJobsCard(
    acceptedJobs: List<EstimateListSummary>,
    activeEstimateId: Long?,
    isAdmin: Boolean,
    onOpenJob: (Long) -> Unit,
    onEditScheduleDate: (EstimateListSummary) -> Unit,
    onGoToEstimate: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub_accepted_jobs_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Construction,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.hub_accepted_jobs_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.AcceptedJobs)
                        }
                        Text(
                            text = stringResource(R.string.hub_accepted_jobs_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusChip(
                    text = "${acceptedJobs.size} Active",
                    container = if (acceptedJobs.isNotEmpty()) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    content = if (acceptedJobs.isNotEmpty()) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            if (acceptedJobs.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.hub_accepted_jobs_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onGoToEstimate,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hub_open_estimate_empty_cta")
                        ) {
                            Text(stringResource(R.string.hub_go_to_estimate))
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    acceptedJobs.forEach { summary ->
                        HubAcceptedJobRow(
                            summary = summary,
                            isCurrentActive = summary.estimate.id == activeEstimateId,
                            isAdmin = isAdmin,
                            onOpenJob = { onOpenJob(summary.estimate.id) },
                            onEditScheduleDate = { onEditScheduleDate(summary) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HubAcceptedJobRow(
    summary: EstimateListSummary,
    isCurrentActive: Boolean,
    isAdmin: Boolean,
    onOpenJob: () -> Unit,
    onEditScheduleDate: () -> Unit
) {
    val est = summary.estimate
    val checklistProgress = remember(est.checklistJson) { est.checklistProgress() }
    val scheduledLabel = remember(est.scheduledDateMs) {
        est.scheduledDateMs?.let { formatUtcScheduleDate(it) }
    }

    Surface(
        onClick = onOpenJob,
        color = if (isCurrentActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isCurrentActive) 1.5.dp else 1.dp,
            color = if (isCurrentActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub_active_job_card_${est.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = est.projectTitle.ifBlank { "Untitled Job" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = listOfNotNull(
                        est.clientName.trim().takeIf { it.isNotBlank() },
                        est.jobAddress.trim().takeIf { it.isNotBlank() }
                    ).joinToString(" • ").ifBlank { "Tap to open job workspace" }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                // Schedule Date Pill (Admin: tappable to set/update; Crew: read-only schedule indicator)
                Surface(
                    onClick = onEditScheduleDate,
                    enabled = isAdmin,
                    color = if (scheduledLabel != null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (scheduledLabel != null) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("hub_schedule_date_button_${est.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = stringResource(R.string.hub_set_scheduled_date_cd),
                            tint = if (scheduledLabel != null) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = scheduledLabel ?: if (isAdmin) {
                                stringResource(R.string.hub_set_date)
                            } else {
                                "Unscheduled"
                            },
                            style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (scheduledLabel != null) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            // Progress & Scope Metadata (strictly role-safe: zero internal profit/margin exposure)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusChip(
                    text = "${summary.itemCount} scope item${if (summary.itemCount == 1) "" else "s"}",
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    content = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (summary.approvedChangeOrderCount > 0) {
                    StatusChip(
                        text = "+${summary.approvedChangeOrderCount} CO",
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                StatusChip(
                    text = "${checklistProgress.completedCount}/${checklistProgress.applicableCount} milestones",
                    container = if (checklistProgress.isAllDone) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    content = if (checklistProgress.isAllDone) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            if (checklistProgress.applicableCount > 0) {
                LinearProgressIndicator(
                    progress = { checklistProgress.progressFraction },
                    color = if (checklistProgress.isAllDone) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubQuickNoteCard(
    selectableJobs: List<EstimateListSummary>,
    activeEstimateId: Long?,
    isAdmin: Boolean,
    isOnline: Boolean,
    isSendingToScope: Boolean,
    onSaveNoteToJob: (targetEstimateId: Long?, note: String) -> Unit,
    onSendNoteToScope: (targetEstimateId: Long?, note: String) -> Unit,
    onNotify: (String) -> Unit
) {
    var selectedTargetId by remember(activeEstimateId, selectableJobs.size, isAdmin) {
        mutableStateOf(
            activeEstimateId
                ?: selectableJobs.firstOrNull()?.estimate?.id
                ?: if (isAdmin) NEW_WALKTHROUGH_SENTINEL_ID else -2L
        )
    }
    var jobMenuExpanded by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }

    val selectedJobLabel = remember(selectedTargetId, selectableJobs, isAdmin) {
        if (isAdmin && selectedTargetId == NEW_WALKTHROUGH_SENTINEL_ID) {
            "+ New Walkthrough Note"
        } else {
            selectableJobs.firstOrNull { it.estimate.id == selectedTargetId }
                ?.let { summary ->
                    val title = summary.estimate.projectTitle.ifBlank { "Job #${summary.estimate.id}" }
                    "$title (${summary.estimate.estimateStatus().shortLabel})"
                }
                ?: if (isAdmin) "+ New Walkthrough Note" else "Select an active job"
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                noteDraft = if (noteDraft.isBlank()) spoken else "${noteDraft.trim()} — $spoken"
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub_quick_note_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.hub_quick_note_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.QuickNote)
                        }
                        Text(
                            text = stringResource(R.string.hub_quick_note_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!isOnline) {
                    StatusChip(
                        text = "Offline Ready",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Job Selector (or "+ New Walkthrough Note")
            ExposedDropdownMenuBox(
                expanded = jobMenuExpanded,
                onExpandedChange = { jobMenuExpanded = !jobMenuExpanded }
            ) {
                OutlinedTextField(
                    value = selectedJobLabel,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.hub_target_job_label)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = jobMenuExpanded) },
                    singleLine = true,
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("hub_quick_note_job_selector")
                )
                ExposedDropdownMenu(
                    expanded = jobMenuExpanded,
                    onDismissRequest = { jobMenuExpanded = false }
                ) {
                    if (isAdmin) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.hub_new_walkthrough_option),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = {
                                selectedTargetId = NEW_WALKTHROUGH_SENTINEL_ID
                                jobMenuExpanded = false
                            }
                        )
                        if (selectableJobs.isNotEmpty()) {
                            HorizontalDivider()
                        }
                    }
                    selectableJobs.forEach { summary ->
                        val title = summary.estimate.projectTitle.ifBlank { "Job #${summary.estimate.id}" }
                        val client = summary.estimate.clientName.trim()
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            summary.estimate.estimateStatus().label,
                                            client.takeIf { it.isNotBlank() }
                                        ).joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            onClick = {
                                selectedTargetId = summary.estimate.id
                                jobMenuExpanded = false
                            }
                        )
                    }
                }
            }

            // Shorthand Text Input + Voice Dictation Mic
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    label = { Text(stringResource(R.string.hub_quick_note_input_label)) },
                    placeholder = { Text(stringResource(R.string.hub_quick_note_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hub_quick_note_input")
                )
                FilledTonalIconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate walkthrough or scope note")
                        }
                        try {
                            speechLauncher.launch(intent)
                        } catch (_: ActivityNotFoundException) {
                            onNotify("Voice dictation is unavailable on this device. Type your note instead.")
                        }
                    },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(48.dp)
                        .testTag("hub_quick_note_mic_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = stringResource(R.string.hub_quick_note_dictate_cd)
                    )
                }
            }

            // Action Buttons: Save Note to Job (all roles) | Send to Estimate / Scope (Admin only)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val clean = noteDraft.trim()
                        if (clean.isNotEmpty()) {
                            val target = selectedTargetId.takeUnless { it < 0L }
                            onSaveNoteToJob(target, clean)
                            noteDraft = ""
                        }
                    },
                    enabled = noteDraft.isNotBlank() && !isSendingToScope && (isAdmin || selectedTargetId > 0L),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("hub_save_note_button")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.hub_save_note_to_job),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isAdmin) {
                    Button(
                        onClick = {
                            val clean = noteDraft.trim()
                            if (clean.isNotEmpty()) {
                                val target = selectedTargetId.takeUnless { it < 0L }
                                onSendNoteToScope(target, clean)
                                noteDraft = ""
                            }
                        },
                        enabled = noteDraft.isNotBlank() && !isSendingToScope,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("hub_send_to_scope_button")
                    ) {
                        if (isSendingToScope) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.hub_send_to_estimate_scope),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HubQuickPhotoCard(
    selectableJobs: List<EstimateListSummary>,
    selectedJobId: Long?,
    selectedCategory: ProjectPhotoCategory,
    onSelectJob: (Long) -> Unit,
    onSelectCategory: (ProjectPhotoCategory) -> Unit,
    onLaunchPhotoFlow: (ProjectPhotoCategory) -> Unit
) {
    var jobMenuExpanded by remember { mutableStateOf(false) }

    val selectedJobLabel = remember(selectedJobId, selectableJobs) {
        selectableJobs.firstOrNull { it.estimate.id == selectedJobId }
            ?.let { summary ->
                val title = summary.estimate.projectTitle.ifBlank { "Job #${summary.estimate.id}" }
                "$title (${summary.estimate.estimateStatus().shortLabel})"
            }
            ?: "Select a job"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub_quick_photo_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AddAPhoto,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.hub_quick_photo_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        InfoTip(HelpTopics.QuickPhoto)
                    }
                    Text(
                        text = stringResource(R.string.hub_quick_photo_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (selectableJobs.isNotEmpty()) {
                ExposedDropdownMenuBox(
                    expanded = jobMenuExpanded,
                    onExpandedChange = { jobMenuExpanded = !jobMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedJobLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.hub_photo_job_label)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = jobMenuExpanded) },
                        singleLine = true,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("hub_quick_photo_job_selector")
                    )
                    ExposedDropdownMenu(
                        expanded = jobMenuExpanded,
                        onDismissRequest = { jobMenuExpanded = false }
                    ) {
                        selectableJobs.forEach { summary ->
                            val title = summary.estimate.projectTitle.ifBlank { "Job #${summary.estimate.id}" }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$title (${summary.estimate.estimateStatus().shortLabel})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    onSelectJob(summary.estimate.id)
                                    jobMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProjectPhotoCategory.ALL.forEach { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = { Text(category.label) },
                        leadingIcon = if (selectedCategory == category) {
                            {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        modifier = Modifier.testTag("hub_photo_tag_${category.wireValue}")
                    )
                }
            }

            Button(
                onClick = { onLaunchPhotoFlow(selectedCategory) },
                enabled = selectableJobs.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("hub_quick_photo_button")
            ) {
                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Add ${selectedCategory.label} Photo to Job Gallery",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HubManualLocationDialog(
    initialHint: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf(initialHint) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hub_weather_manual_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.hub_weather_manual_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("City, State or ZIP") },
                    placeholder = { Text("e.g., Austin, TX or 78701") },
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
