package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.LaborEntryEntity
import com.example.domain.WorkerDay
import com.example.domain.WorkerHours
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Who worked a day and when: a bar for each punch, and under it the punch itself. Tapping either one fixes it. Punches
 * arrive on their own while the app is open; the clock here only moves the running bars along.
 */
@Composable
internal fun DayHours(
    entries: List<LaborEntryEntity>,
    jobTitle: (Long) -> String,
    isOnline: Boolean,
    /** What about a punch is worth a question, such as being away from the job. */
    notesFor: (LaborEntryEntity) -> List<WorkerHours.PunchNote>,
    onEditPunch: (LaborEntryEntity) -> Unit,
    /** When somebody off the clock left for lunch, or null. */
    lunchSince: (WorkerDay) -> Long? = { null },
    onPerson: (String) -> Unit = {}
) {
    var daysAway by rememberSaveable { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            now = System.currentTimeMillis()
        }
    }
    val dayStart = WorkerHours.dayStart(now, daysAway)
    val day = WorkerHours.day(entries, dayStart, now)
    val window = WorkerHours.dayWindow(day, dayStart, now)
    val dayFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.US) }
    val onNow = day.count { it.running != null }
    val lunchToday = { w: WorkerDay -> if (daysAway == 0) lunchSince(w) else null }
    val eating = day.count { lunchToday(it) != null }

    Column(Modifier.testTag("day_hours"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { daysAway-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Day before") }
            Text(
                (if (daysAway == 0) "Today, " else "") + dayFmt.format(Date(dayStart)),
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { daysAway++ }, enabled = daysAway < 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Day after")
            }
        }
        if (daysAway == 0) {
            Text((if (onNow == 0) "Nobody is on the clock" else "$onNow on the clock now") + if (eating > 0) ", $eating at lunch" else "", style = MaterialTheme.typography.titleSmall)
            Text(
                if (isOnline) "Clock-ins show up here on their own." else "No signal. This is what the phone had last.",
                style = MaterialTheme.typography.bodySmall,
                color = if (isOnline) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
            )
        }
        if (day.isEmpty()) {
            Text(if (daysAway == 0) "No hours yet today." else "No hours this day.", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text("Tap any time to fix it, or a name to see everything they did.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HourMarks(window)
        day.forEach { WorkerDayRow(it, window, dayStart, now, jobTitle, notesFor, onEditPunch, lunchToday(it)) { onPerson(it.workerUid) } }
        HorizontalDivider()
        Row {
            Text("Everybody", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${formatHours(day.sumOf { it.total })} h", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        }
    }
}

private const val HOUR_MS = 3_600_000L

private fun LongRange.part(ms: Long): Float = ((ms - first).toFloat() / (last - first)).coerceIn(0f, 1f)

@Composable
private fun HourMarks(window: LongRange) {
    val fmt = remember { SimpleDateFormat("h a", Locale.US) }
    val step = if (window.last - window.first > 15 * HOUR_MS) 6 else 3
    BoxWithConstraints(Modifier.fillMaxWidth().height(18.dp)) {
        val hours = (window.last - window.first) / HOUR_MS
        (0..hours step step.toLong()).forEach { h ->
            val at = window.first + h * HOUR_MS
            Text(
                fmt.format(Date(at)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (h == 0L) TextAlign.Start else if (h == hours) TextAlign.End else TextAlign.Center, maxLines = 1,
                modifier = Modifier.width(48.dp).offset(x = (maxWidth * window.part(at) - 24.dp).coerceIn(0.dp, maxWidth - 48.dp))
            )
        }
    }
}

@Composable
private fun WorkerDayRow(
    worker: WorkerDay,
    window: LongRange,
    dayStart: Long,
    now: Long,
    jobTitle: (Long) -> String,
    notesFor: (LaborEntryEntity) -> List<WorkerHours.PunchNote>,
    onEditPunch: (LaborEntryEntity) -> Unit,
    atLunchSince: Long?,
    onPerson: () -> Unit
) {
    val onClock = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) ProfitGreen else ProfitGreenBright
    val finished = MaterialTheme.colorScheme.onSurfaceVariant
    val time = remember { SimpleDateFormat("h:mm a", Locale.US) }
    val dayAndTime = remember { SimpleDateFormat("EEE h:mm a", Locale.US) }
    Column {
        PersonName(worker.name, worker.total, "day_person_${worker.workerUid}", onPerson)
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            worker.entries.forEach { e ->
                val from = window.part(e.startedAt)
                val to = window.part(e.endedAt ?: now)
                // A gap's worth comes off the end, so two punches back to back read as two
                val wide = (maxWidth * (to - from) - 2.dp).coerceAtLeast(4.dp)
                Box(
                    Modifier.offset(x = minOf(maxWidth * from, maxWidth - wide)).width(wide).fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp)).background(if (e.isRunning) onClock else finished)
                        .clickable(onClickLabel = "Fix these hours") { onEditPunch(e) }
                )
            }
        }
        atLunchSince?.let { Text("At lunch since ${time.format(Date(it))}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        worker.entries.forEach { e ->
            val leftRunning = e.isRunning && e.startedAt < dayStart
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Fix these hours") { onEditPunch(e) }
                    .testTag("day_punch_${e.id}").padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Dot(if (e.isRunning) onClock else finished)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        (if (leftRunning) dayAndTime else time).format(Date(e.startedAt)) + " to " + (e.endedAt?.let { time.format(Date(it)) } ?: "now") +
                            if (e.breakMinutes > 0) ", ${e.breakMinutes} min lunch" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary
                    )
                    Text(jobTitle(e.estimateId), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val forgot = if (leftRunning) listOf(WorkerHours.PunchNote("Still on from before today. Did they forget to clock out?", warn = true)) else emptyList()
                    (forgot + notesFor(e)).forEach { NoteText(it) }
                }
                Text(if (e.isRunning) "On the clock" else "${formatHours(e.hours())} h", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Red only when it's a question for the worker. */
@Composable
internal fun NoteText(note: WorkerHours.PunchNote) = Text(
    note.text, style = MaterialTheme.typography.bodySmall,
    color = if (note.warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable
private fun Dot(color: Color) = Spacer(Modifier.size(10.dp).clip(CircleShape).background(color))
