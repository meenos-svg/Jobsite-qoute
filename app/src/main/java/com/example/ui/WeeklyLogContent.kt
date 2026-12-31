package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.DailyLog
import com.example.domain.OverheadReceipt
import com.example.domain.WeeklyLog

/** The week put together from the daily logs. It only shows and sends; anything missing is answered on its own day. */
@Composable
internal fun WeeklyLogContent(
    days: List<String>,
    isThisWeek: Boolean,
    /** Null while it's still loading. */
    week: Map<String, List<DailyLog.Job>>?,
    saved: Map<DailyLog.Key, String>,
    onWeek: (Int) -> Unit,
    onOpenDay: (String) -> Unit,
    onShowDaily: () -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Office and yard time, by day. */
    offJob: Map<String, List<DailyLog.OffJob>> = emptyMap(),
    /** The week's receipts that aren't for a job. */
    overhead: List<OverheadReceipt> = emptyList()
) {
    val jobs = WeeklyLog.jobs(week.orEmpty())
    val unfinished = WeeklyLog.unfinished(week.orEmpty(), saved)
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Weekly log", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onShowDaily, modifier = Modifier.testTag("weekly_log_daily")) { Text("Show the day") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onWeek(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Week before") }
            Text(WeeklyLog.title(days), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(onClick = { onWeek(1) }, enabled = !isThisWeek) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Week after") }
        }
        HorizontalDivider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val offJobLines = WeeklyLog.offJobLines(offJob)
            DailyLog.peopleText(WeeklyLog.crew(week.orEmpty(), offJob)).takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (week != null && jobs.isEmpty() && offJobLines.isEmpty() && overhead.isEmpty()) Text("No hours, receipts or photos on any job this week.", style = MaterialTheme.typography.bodyMedium)
            jobs.forEach { job ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(job.latest.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        WeeklyLog.lines(job, saved).forEach { line ->
                            val indent = (line.length - line.trimStart().length) * 6
                            Text(
                                line.trimStart(), modifier = Modifier.padding(start = indent.dp),
                                style = if (line.endsWith(":") && indent == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
            offJobLines.forEach { (title, hours, lines) -> OffJobCard("$title: ${DailyLog.hrs(hours)} hours", lines) }
            if (overhead.isNotEmpty()) OffJobCard(DailyLog.OVERHEAD_TITLE, WeeklyLog.overheadLines(overhead))
        }
        HorizontalDivider()
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            unfinished.firstOrNull()?.let { (day, count) ->
                Button(onClick = { onOpenDay(day) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("weekly_log_finish")) {
                    Text("Finish ${WeeklyLog.shortDay(day)}: $count question${if (count == 1) "" else "s"}")
                }
            }
            OutlinedButton(
                onClick = onSend, enabled = WeeklyLog.canSend(week.orEmpty(), saved, offJob, overhead),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("weekly_log_send")
            ) { Text(if (unfinished.isEmpty()) "Send the week" else "Send (finish every day first)") }
        }
    }
}
