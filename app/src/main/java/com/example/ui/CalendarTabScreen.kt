package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.CalendarEventEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.domain.CalendarItem
import com.example.domain.CalendarPlanner
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A person who can be picked under "Notify". */
data class NotifyPerson(val uid: String, val name: String)

private val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.US)
private val dayFmt = SimpleDateFormat("EEEE, MMM d", Locale.US)
private val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
private val utcDateFmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

private fun jobName(e: EstimateEntity) = e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } }

/** UTC midnight for the local calendar day containing [localMs] (what the date picker uses). */
internal fun utcDateOf(localMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = localMs }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

internal fun minutesOfDay(localMs: Long): Int =
    Calendar.getInstance().apply { timeInMillis = localMs }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

private fun formatMinutesOfDay(m: Int): String {
    val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60) }
    return timeFmt.format(c.time)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val events by viewModel.calendarEvents.collectAsState()
    val defaults by viewModel.jobReminderDefaults.collectAsState()
    val myUid = viewModel.calendarMyUid()
    val estimates = remember(state.allEstimateSummaries) { state.allEstimateSummaries.map { it.estimate } }
    val people = remember(state.cloudSyncState.teamMembers, myUid) {
        val team = state.cloudSyncState.teamMembers.map { NotifyPerson(it.userId, it.displayName.ifBlank { it.email.ifBlank { "Member" } }) }
        if (team.none { it.uid == myUid }) listOf(NotifyPerson(myUid, "Me")) + team else team
    }
    val nameOf: (String) -> String = { uid -> people.firstOrNull { it.uid == uid }?.name ?: "Former member" }
    val allItems = remember(estimates, events, defaults) { CalendarPlanner.items(estimates, events, defaults.first) }

    var monthAnchor by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedDay by rememberSaveable { mutableLongStateOf(CalendarPlanner.dayStart(System.currentTimeMillis())) }
    var editingMeeting by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var newMeeting by rememberSaveable { mutableStateOf(false) }
    var newWalkthrough by rememberSaveable { mutableStateOf(false) }
    val clients by viewModel.clientsList.collectAsState()
    var jobDialogFor by remember { mutableStateOf<EstimateEntity?>(null) }
    var newJobToSchedule by rememberSaveable { mutableStateOf(false) }
    var addedJobId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The new job takes a moment to reach the list
    LaunchedEffect(addedJobId, estimates) { estimates.firstOrNull { it.id == addedJobId }?.let { jobDialogFor = it; addedJobId = null } }
    var pickJobToSchedule by rememberSaveable { mutableStateOf(false) }
    var showDefaults by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var dotsOpen by remember { mutableStateOf(false) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Month grid, weeks starting Sunday
    val monthStart = Calendar.getInstance().apply {
        timeInMillis = monthAnchor; set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val month = monthStart.get(Calendar.MONTH)
    val gridStart = (monthStart.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -(get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY)) }
    // Only the weeks this month touches, so the day's list sits higher
    val weeks = (monthStart.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY + monthStart.getActualMaximum(Calendar.DAY_OF_MONTH) + 6) / 7
    val days = (0 until weeks * 7).map { (gridStart.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, it) } }
    val today = CalendarPlanner.dayStart(System.currentTimeMillis())
    val itemsByDay = remember(allItems) { allItems.groupBy { CalendarPlanner.dayStart(it.sortMs) } }
    val dayItems = itemsByDay[selectedDay].orEmpty()
    val nextDay = if (dayItems.isEmpty()) itemsByDay.keys.filter { it > selectedDay }.minOrNull() else null
    val showingToday = selectedDay == today && CalendarPlanner.dayStart(monthStart.timeInMillis) == CalendarPlanner.dayStart(
        Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
    )
    val unscheduledWon = estimates.filter { !it.isArchived && it.estimateStatus() == EstimateStatus.WON_IN_PROGRESS && it.scheduledDateMs == null }
    val jobReminders = remember(events) { CalendarPlanner.jobRemindersByEstimate(events) }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("calendar_tab"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "cal_header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { monthAnchor = (monthStart.clone() as Calendar).apply { add(Calendar.MONTH, -1) }.timeInMillis }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(monthFmt.format(monthStart.time), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                IconButton(onClick = { monthAnchor = (monthStart.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
                if (!showingToday) TextButton(onClick = { monthAnchor = System.currentTimeMillis(); selectedDay = today }, modifier = Modifier.testTag("calendar_today")) { Text("Today") }
                Box {
                    IconButton(onClick = { dotsOpen = true }, modifier = Modifier.testTag("calendar_more")) { Icon(Icons.Default.MoreVert, contentDescription = "More for the calendar") }
                    QuoteMenu(dotsOpen, listOf(
                        QuoteMenuItem("Usual start time and reminder", Icons.Default.NotificationsActive, "calendar_defaults") { showDefaults = true },
                        QuoteMenuItem("How the calendar works", Icons.Outlined.Info, "calendar_help") { showHelp = true }
                    )) { dotsOpen = false }
                }
            }
        }
        item(key = "cal_grid") {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(8.dp)) {
                    Row {
                        listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                            Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    days.chunked(7).forEach { week ->
                        Row {
                            week.forEach { d ->
                                val dayMs = d.timeInMillis
                                val inMonth = d.get(Calendar.MONTH) == month
                                val isSelected = dayMs == selectedDay
                                val list = itemsByDay[dayMs].orEmpty()
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .padding(2.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                        .clickable { selectedDay = dayMs }
                                        .testTag("calendar_day_${d.get(Calendar.MONTH) + 1}_${d.get(Calendar.DAY_OF_MONTH)}")
                                        .padding(top = 4.dp)
                                ) {
                                    Text(
                                        "${d.get(Calendar.DAY_OF_MONTH)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (dayMs == today) FontWeight.ExtraBold else FontWeight.Normal,
                                        color = when {
                                            dayMs == today -> MaterialTheme.colorScheme.primary
                                            inMonth -> MaterialTheme.colorScheme.onSurface
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                        }
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 2.dp)) {
                                        list.take(3).forEach { item ->
                                            Box(
                                                Modifier.size(6.dp).clip(CircleShape).background(
                                                    when (item) {
                                                        is CalendarItem.JobStart -> MaterialTheme.colorScheme.primary
                                                        is CalendarItem.Meeting -> if (item.event.isWalkthrough) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                                                        is CalendarItem.QuoteExpires -> MaterialTheme.colorScheme.error
                                                    }
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 8.dp, top = 6.dp)) {
                        LegendDot(MaterialTheme.colorScheme.primary, "Job")
                        LegendDot(MaterialTheme.colorScheme.secondary, "Walkthrough")
                        LegendDot(MaterialTheme.colorScheme.tertiary, "Meeting")
                        LegendDot(MaterialTheme.colorScheme.error, "Quote runs out")
                    }
                }
            }
        }
        item(key = "cal_day_title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dayFmt.format(Date(selectedDay)), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).testTag("calendar_day_title"))
                Box {
                    Button(onClick = { addOpen = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_add")) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Add")
                    }
                    QuoteMenu(addOpen, listOf(
                        QuoteMenuItem("Walkthrough", Icons.Default.HomeWork, "calendar_add_walkthrough") { newWalkthrough = true },
                        QuoteMenuItem("Meeting", Icons.Default.Groups, "calendar_add_meeting") { newMeeting = true },
                        QuoteMenuItem("Job start", Icons.Default.Work, "calendar_add_job") { pickJobToSchedule = true }
                    )) { addOpen = false }
                }
            }
        }
        if (dayItems.isEmpty()) {
            item(key = "cal_day_empty") {
                Text("Nothing on this day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (nextDay != null) item(key = "cal_next") {
                NoticeRow("Next: ${itemName(itemsByDay.getValue(nextDay).first())}, ${dayFmt.format(Date(nextDay))}", "calendar_next") { selectedDay = nextDay; monthAnchor = nextDay }
            }
        }
        items(dayItems, key = { item ->
            when (item) {
                is CalendarItem.JobStart -> "job_${item.estimate.id}"
                is CalendarItem.Meeting -> "evt_${item.event.id}"
                is CalendarItem.QuoteExpires -> "exp_${item.estimate.id}"
            }
        }) { item ->
            when (item) {
                is CalendarItem.JobStart -> AgendaCard(
                    icon = { Icon(Icons.Default.Work, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    title = "Job starts: ${jobName(item.estimate)}",
                    subtitle = listOfNotNull(
                        timeFmt.format(Date(item.startMs)),
                        item.estimate.jobAddress.takeIf { it.isNotBlank() },
                        item.estimate.estimateStatus().let { if (it == EstimateStatus.WON_IN_PROGRESS) null else "Status: ${it.label}" }
                    ).joinToString(", "),
                    detail = item.reminder?.let { r ->
                        if (r.reminderMinutes < 0 || r.notifyUidList.isEmpty()) "No reminder"
                        else "Reminder ${CalendarPlanner.leadLabel(r.reminderMinutes)}: ${r.notifyUidList.joinToString { nameOf(it) }}"
                    } ?: "No reminder",
                    actions = {
                        TextButton(onClick = { onOpenEstimate(item.estimate.id) }) { Text("Open") }
                        TextButton(onClick = { jobDialogFor = item.estimate }) { Text("Change") }
                    }
                )
                is CalendarItem.Meeting -> if (item.event.isWalkthrough) {
                    val linked = estimates.firstOrNull { it.id == item.event.estimateId }
                    AgendaCard(
                        icon = { Icon(Icons.Default.HomeWork, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                        title = "Walkthrough: ${item.event.title}",
                        subtitle = listOfNotNull(
                            "${timeFmt.format(Date(item.event.startMs))} to ${timeFmt.format(Date(item.event.endMs))}",
                            item.event.location.takeIf { it.isNotBlank() },
                            linked?.let { "Quote: ${jobName(it)} (${it.estimateStatus().shortLabel})" }
                        ).joinToString(", "),
                        detail = listOfNotNull(
                            item.event.notes.takeIf { it.isNotBlank() },
                            if (item.event.reminderMinutes >= 0 && item.event.notifyUidList.isNotEmpty())
                                "Reminder ${CalendarPlanner.leadLabel(item.event.reminderMinutes, CalendarPlanner.MEETING_REMINDER_OPTIONS)}: " +
                                    item.event.notifyUidList.joinToString { nameOf(it) }
                            else "No reminder"
                        ).joinToString("\n"),
                        onClick = { editingMeeting = item.event },
                        actions = {
                            TextButton(onClick = { viewModel.startEstimateFromWalkthrough(item.event) }) {
                                Text(if (linked != null) "Open quote" else "Start quote")
                            }
                            TextButton(onClick = { editingMeeting = item.event }) { Text("Edit") }
                        }
                    )
                } else AgendaCard(
                    icon = { Icon(Icons.Default.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
                    title = item.event.title,
                    subtitle = listOfNotNull(
                        "${timeFmt.format(Date(item.event.startMs))} to ${timeFmt.format(Date(item.event.endMs))}",
                        item.event.location.takeIf { it.isNotBlank() },
                        estimates.firstOrNull { it.id == item.event.estimateId }?.let { "Job: ${jobName(it)}" }
                    ).joinToString(", "),
                    detail = listOfNotNull(
                        item.event.notes.takeIf { it.isNotBlank() },
                        if (item.event.reminderMinutes >= 0 && item.event.notifyUidList.isNotEmpty())
                            "Reminder ${CalendarPlanner.leadLabel(item.event.reminderMinutes, CalendarPlanner.MEETING_REMINDER_OPTIONS)}: " +
                                item.event.notifyUidList.joinToString { nameOf(it) }
                        else "No reminder"
                    ).joinToString("\n"),
                    onClick = { editingMeeting = item.event },
                    actions = { TextButton(onClick = { editingMeeting = item.event }) { Text("Edit") } }
                )
                is CalendarItem.QuoteExpires -> AgendaCard(
                    icon = { Icon(Icons.Default.EventBusy, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    title = "Quote ${if (item.estimate.isArchived) "ran out" else "runs out"}: ${jobName(item.estimate)}",
                    subtitle = item.estimate.clientName.ifBlank { "Follow up with the client" },
                    detail = null,
                    actions = { TextButton(onClick = { onOpenEstimate(item.estimate.id) }) { Text("Open") } }
                )
            }
        }
        if (unscheduledWon.isNotEmpty()) {
            item(key = "cal_unscheduled_title") {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Won jobs without a start date", style = MaterialTheme.typography.titleSmall)
            }
            items(unscheduledWon, key = { "uns_${it.id}" }) { e ->
                AgendaCard(
                    icon = { Icon(Icons.Default.Event, contentDescription = null) },
                    title = jobName(e),
                    subtitle = e.clientName.ifBlank { e.jobAddress },
                    detail = null,
                    actions = { TextButton(onClick = { jobDialogFor = e }) { Text("Set date") } }
                )
            }
        }
    }

    if (newMeeting || newWalkthrough || editingMeeting != null) {
        MeetingPage(
            initial = editingMeeting,
            walkthrough = editingMeeting?.isWalkthrough ?: newWalkthrough,
            clients = clients.map { it.name to it.address },
            defaultDayLocalMs = selectedDay,
            estimates = estimates.filter { !it.isArchived },
            people = people,
            myUid = myUid,
            onSave = { ev, startEstimate ->
                if (ev.reminderMinutes >= 0 && ev.notifies(myUid)) askNotifications()
                if (startEstimate) viewModel.saveWalkthroughAndStartEstimate(ev) else viewModel.saveCalendarEvent(ev)
                newMeeting = false; newWalkthrough = false; editingMeeting = null
                selectedDay = CalendarPlanner.dayStart(ev.startMs)
            },
            onDelete = editingMeeting?.let { m -> { viewModel.deleteCalendarEvent(m.id); editingMeeting = null } },
            onDismiss = { newMeeting = false; newWalkthrough = false; editingMeeting = null }
        )
    }

    if (pickJobToSchedule) {
        val candidates = estimates.filter {
            !it.isArchived && it.estimateStatus() != EstimateStatus.COMPLETED && it.estimateStatus() != EstimateStatus.DENIED
        }.sortedByDescending { it.updatedAt }
        AlertDialog(
            onDismissRequest = { pickJobToSchedule = false },
            title = { Text("Which job?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp)) {
                    NewTmJobRow("calendar_new_tm") { pickJobToSchedule = false; newJobToSchedule = true }
                    candidates.forEach { e ->
                        Column(
                            Modifier.fillMaxWidth().clickable { pickJobToSchedule = false; jobDialogFor = e }.padding(vertical = 10.dp)
                        ) {
                            Text(jobName(e), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                listOfNotNull(e.estimateStatus().label, e.clientName.takeIf { it.isNotBlank() },
                                    e.scheduledDateMs?.let { "Starts ${utcDateFmt.format(Date(it))}" }).joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickJobToSchedule = false }) { Text("Cancel") } }
        )
    }

    if (newJobToSchedule) NewTmJobDialog(
        clients = clients,
        onAdd = { job -> newJobToSchedule = false; viewModel.addTmJob(job) { addedJobId = it } },
        onDismiss = { newJobToSchedule = false; pickJobToSchedule = true }
    )

    jobDialogFor?.let { est ->
        JobScheduleDialog(
            estimate = est,
            reminder = jobReminders[est.id],
            initialDateUtc = est.scheduledDateMs ?: utcDateOf(selectedDay),
            defaultStartMinutes = defaults.first * 60,
            defaultLead = defaults.second,
            people = people,
            myUid = myUid,
            onSave = { dateUtc, startMinutes, lead, uids ->
                if (dateUtc != est.scheduledDateMs) viewModel.updateJobScheduledDate(est.id, dateUtc)
                val startLocal = CalendarPlanner.jobStartLocalMs(dateUtc, startMinutes / 60, startMinutes % 60)
                val base = jobReminders[est.id] ?: CalendarEventEntity(kind = CalendarEventEntity.KIND_JOB, estimateId = est.id, title = "Job start", startMs = startLocal)
                if (lead >= 0 && myUid in uids) askNotifications()
                viewModel.saveCalendarEvent(
                    base.copy(
                        title = "Job start: ${jobName(est)}".take(200),
                        startMs = startLocal,
                        reminderMinutes = lead,
                        notifyUids = CalendarEventEntity.joinUids(uids),
                        location = est.jobAddress
                    )
                )
                selectedDay = CalendarPlanner.dayStart(startLocal)
                monthAnchor = startLocal
                jobDialogFor = null
            },
            onClearDate = if (est.scheduledDateMs != null) {
                {
                    viewModel.updateJobScheduledDate(est.id, null)
                    jobReminders[est.id]?.let { viewModel.deleteCalendarEvent(it.id) }
                    jobDialogFor = null
                }
            } else null,
            onDismiss = { jobDialogFor = null }
        )
    }

    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text(HelpTopics.CalendarTab.title) },
        text = { Text(HelpTopics.CalendarTab.body) },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Got it") } }
    )

    if (showDefaults) {
        var hour by remember { mutableIntStateOf(defaults.first) }
        var lead by remember { mutableIntStateOf(defaults.second) }
        AlertDialog(
            onDismissRequest = { showDefaults = false },
            title = { Text("Usual start time and reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("New job starts begin with these. You can change them on each job.", style = MaterialTheme.typography.bodySmall)
                    ChoiceDropdown("Jobs start at", (5..10).map { it * 60 to formatMinutesOfDay(it * 60) }, hour * 60) { hour = it / 60 }
                    ChoiceDropdown("Remind", CalendarPlanner.JOB_LEAD_OPTIONS, lead) { lead = it }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.setJobReminderDefaults(hour, lead); showDefaults = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showDefaults = false }) { Text("Cancel") } }
        )
    }
}

private fun itemName(item: CalendarItem): String = when (item) {
    is CalendarItem.JobStart -> "${jobName(item.estimate)} starts"
    is CalendarItem.Meeting -> (if (item.event.isWalkthrough) "walkthrough with " else "") + item.event.title
    is CalendarItem.QuoteExpires -> "quote runs out for ${jobName(item.estimate)}"
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AgendaCard(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    detail: String?,
    onClick: (() -> Unit)? = null,
    actions: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                icon()
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!detail.isNullOrBlank()) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) { actions() }
        }
    }
}

@Composable
private fun ChoiceDropdown(label: String, options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "$selected", modifier = Modifier.weight(1f))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (v, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { onSelect(v); open = false }) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotifyPicker(people: List<NotifyPerson>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Notify (only these people get the reminder)", style = MaterialTheme.typography.labelMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            people.forEach { p ->
                FilterChip(
                    selected = p.uid in selected,
                    onClick = { onChange(if (p.uid in selected) selected - p.uid else selected + p.uid) },
                    label = { Text(p.name) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimeButtons(dateUtc: Long, minutes: Int, onDate: (Long) -> Unit, onTime: (Int) -> Unit) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1.4f)) { Text(utcDateFmt.format(Date(dateUtc)), maxLines = 1) }
        OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) { Text(formatMinutesOfDay(minutes), maxLines = 1) }
    }
    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = dateUtc)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = { st.selectedDateMillis?.let(onDate); pickDate = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }
        ) { DatePicker(state = st) }
    }
    if (pickTime) {
        val st = rememberTimePickerState(initialHour = minutes / 60, initialMinute = minutes % 60, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { TimePicker(state = st) },
            confirmButton = { TextButton(onClick = { onTime(st.hour * 60 + st.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } }
        )
    }
}

private val MEETING_LENGTHS = listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 90 to "1½ hours", 120 to "2 hours", 240 to "4 hours", 480 to "All day (8 hours)")

/** What, when and where. The rest is already filled in and folded away. */
@Composable
private fun MeetingPage(
    initial: CalendarEventEntity?,
    walkthrough: Boolean,
    clients: List<Pair<String, String>>,
    defaultDayLocalMs: Long,
    estimates: List<EstimateEntity>,
    people: List<NotifyPerson>,
    myUid: String,
    onSave: (CalendarEventEntity, startEstimate: Boolean) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var startEstimateNow by remember { mutableStateOf(false) }
    var clientMenu by remember { mutableStateOf(false) }
    var dateUtc by remember { mutableLongStateOf(utcDateOf(initial?.startMs ?: defaultDayLocalMs)) }
    var minutes by remember { mutableIntStateOf(initial?.let { minutesOfDay(it.startMs) } ?: (9 * 60)) }
    var duration by remember { mutableIntStateOf(initial?.durationMinutes ?: 60) }
    var location by remember { mutableStateOf(initial?.location ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var jobId by remember { mutableLongStateOf(initial?.estimateId ?: 0L) }
    var reminder by remember { mutableIntStateOf(initial?.reminderMinutes ?: 30) }
    var notify by remember { mutableStateOf(initial?.notifyUidList?.toSet() ?: setOf(myUid)) }
    var confirmDelete by remember { mutableStateOf(false) }

    val jobChoices = remember(estimates, initial) {
        // Linked job first (even if older), then the most recent jobs
        val linked = estimates.filter { it.id == initial?.estimateId }
        (linked + estimates.sortedByDescending { it.updatedAt }).distinctBy { it.id }.take(60)
    }
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    val what = if (walkthrough) "walkthrough" else "meeting"
    QuoteToolPage(if (initial == null) "New $what" else "Edit $what", onDismiss) {
        Box {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(200) },
                label = { Text(if (walkthrough) "Client" else "What is it?") },
                singleLine = true,
                keyboardOptions = if (walkthrough) words else sentences,
                trailingIcon = if (walkthrough && clients.isNotEmpty()) {
                    { TextButton(onClick = { clientMenu = true }, modifier = Modifier.testTag("meeting_pick_client")) { Text("Pick") } }
                } else null,
                modifier = Modifier.fillMaxWidth().testTag("meeting_title")
            )
            DropdownMenu(expanded = clientMenu, onDismissRequest = { clientMenu = false }) {
                clients.sortedBy { it.first.lowercase() }.take(80).forEach { (name, address) ->
                    DropdownMenuItem(
                        text = { Text(if (address.isNotBlank()) "$name, $address" else name, maxLines = 1) },
                        onClick = {
                            title = name
                            if (address.isNotBlank()) location = address
                            clientMenu = false
                        }
                    )
                }
            }
        }
        DateTimeButtons(dateUtc, minutes, { dateUtc = it }, { minutes = it })
        OutlinedTextField(
            value = location, onValueChange = { location = it.take(300) }, label = { Text(if (walkthrough) "Address" else "Where") },
            singleLine = true, keyboardOptions = words, modifier = Modifier.fillMaxWidth().testTag("meeting_location")
        )
        OutlinedTextField(
            value = notes, onValueChange = { notes = it.take(2000) }, label = { Text("Notes") }, minLines = 2,
            keyboardOptions = sentences, modifier = Modifier.fillMaxWidth().testTag("meeting_notes")
        )
        if (walkthrough && initial == null && jobId == 0L) Row(
            Modifier.fillMaxWidth().clickable { startEstimateNow = !startEstimateNow }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Start the quote now too", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = startEstimateNow, onCheckedChange = { startEstimateNow = it }, modifier = Modifier.testTag("meeting_start_quote"))
        }
        // These start out filled in, so they only open when he wants something different
        val lengthLabel = MEETING_LENGTHS.firstOrNull { it.first == duration }?.second ?: "$duration min"
        val reminderLabel = if (reminder < 0 || notify.isEmpty()) "no reminder" else "reminder ${CalendarPlanner.leadLabel(reminder, CalendarPlanner.MEETING_REMINDER_OPTIONS)}"
        FoldRow(
            Icons.Default.NotificationsActive, "Length, reminder and job",
            listOfNotNull(lengthLabel, reminderLabel, estimates.firstOrNull { it.id == jobId }?.let(::jobName)).joinToString(", "), "meeting_row_more"
        ) {
            ChoiceDropdown("How long", MEETING_LENGTHS, duration) { duration = it }
            ChoiceDropdown("Reminder", CalendarPlanner.MEETING_REMINDER_OPTIONS, reminder) { reminder = it }
            if (reminder >= 0) NotifyPicker(people, notify) { notify = it }
            if (!(walkthrough && initial == null && startEstimateNow)) ChoiceDropdown(
                "Goes with this job",
                listOf(0 to "None") + jobChoices.mapIndexed { i, e -> (i + 1) to jobName(e) },
                jobChoices.indexOfFirst { it.id == jobId } + 1
            ) { picked ->
                val e = jobChoices.getOrNull(picked - 1)
                jobId = e?.id ?: 0L
                if (e != null && location.isBlank()) location = e.jobAddress
            }
        }
        Button(
            enabled = title.isNotBlank(),
            onClick = {
                val start = CalendarPlanner.jobStartLocalMs(dateUtc, minutes / 60, minutes % 60)
                onSave(
                    (initial ?: CalendarEventEntity(title = title, startMs = start)).copy(
                        kind = if (walkthrough) CalendarEventEntity.KIND_WALKTHROUGH else CalendarEventEntity.KIND_MEETING,
                        title = title.trim(),
                        startMs = start,
                        durationMinutes = duration,
                        location = location.trim(),
                        notes = notes.trim(),
                        estimateId = jobId,
                        reminderMinutes = reminder,
                        notifyUids = CalendarEventEntity.joinUids(notify)
                    ),
                    walkthrough && initial == null && jobId == 0L && startEstimateNow
                )
            },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("meeting_save")
        ) { Text("Save", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
        if (onDelete != null) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("meeting_delete")) {
            Text("Delete this $what", color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (walkthrough) "Delete this walkthrough?" else "Delete this meeting?") },
            text = { Text("It's removed from everyone's calendar and reminders.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun JobScheduleDialog(
    estimate: EstimateEntity,
    reminder: CalendarEventEntity?,
    initialDateUtc: Long,
    defaultStartMinutes: Int,
    defaultLead: Int,
    people: List<NotifyPerson>,
    myUid: String,
    onSave: (dateUtc: Long, startMinutes: Int, lead: Int, uids: Set<String>) -> Unit,
    onClearDate: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var dateUtc by remember { mutableLongStateOf(initialDateUtc) }
    var minutes by remember { mutableIntStateOf(reminder?.let { minutesOfDay(it.startMs) } ?: defaultStartMinutes) }
    var lead by remember { mutableIntStateOf(reminder?.reminderMinutes ?: defaultLead) }
    var notify by remember { mutableStateOf(reminder?.notifyUidList?.toSet() ?: setOf(myUid)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule: ${jobName(estimate)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Start date & time", style = MaterialTheme.typography.labelMedium)
                DateTimeButtons(dateUtc, minutes, { dateUtc = it }, { minutes = it })
                ChoiceDropdown("Reminder", CalendarPlanner.JOB_LEAD_OPTIONS, lead) { lead = it }
                if (lead >= 0) NotifyPicker(people, notify) { notify = it }
                if (onClearDate != null) {
                    TextButton(onClick = onClearDate) { Text("Remove start date", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(dateUtc, minutes, lead, notify) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
