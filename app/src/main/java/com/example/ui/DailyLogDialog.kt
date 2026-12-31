package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.JobReceiptEntity
import com.example.data.OfflineQuickNoteEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.VoiceMemoEntity
import com.example.domain.DailyLog
import com.example.domain.DailyLog.Question
import com.example.domain.MaterialUse
import com.example.domain.OverheadReceipt
import com.example.domain.OverheadReceipts
import com.example.domain.ReceiptWords
import com.example.domain.WeeklyLog
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

/** What the daily log reads besides the clock and the change orders. */
data class DailyLogSources(
    val lines: List<EstimateLineItemEntity> = emptyList(),
    val receipts: List<JobReceiptEntity> = emptyList(),
    val photos: List<ProjectPhotoEntity> = emptyList(),
    val quickNotes: List<OfflineQuickNoteEntity> = emptyList(),
    val voiceMemos: List<VoiceMemoEntity> = emptyList()
)

/** Sending more pictures than this at once chokes some text message apps. */
private const val MAX_PHOTOS = 10

@Composable
internal fun DailyLogHost(state: JobSiteUiState, viewModel: JobSiteViewModel, onScanningFor: (Long) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sources by viewModel.dailyLogSources.collectAsState(null)
    val labor by viewModel.laborEntries.collectAsState()
    val changeOrders by viewModel.changeOrders.collectAsState()
    val quotedHours by viewModel.paidLaborHoursByEstimate.collectAsState()
    val saved by viewModel.dailyLogAnswers.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L); now = System.currentTimeMillis() } }
    var day by rememberSaveable { mutableStateOf(DailyLog.dayKey(now)) }
    val estimates = state.allEstimateSummaries.map { it.estimate }
    fun jobsOn(d: String) = sources?.let { s ->
        DailyLog.jobs(d, estimates, labor, s.lines, changeOrders, s.receipts, s.photos, s.quickNotes, s.voiceMemos, quotedHours, saved, now)
    }
    val jobs = remember(day, estimates, labor, changeOrders, quotedHours, sources, saved, now) { jobsOn(day) }
    val offJob = remember(day, labor, now) { DailyLog.offJob(day, labor, now) }
    // Only admins have these. A crew phone gets none
    val overhead = remember(state.cloudSyncState.financialRecords) { OverheadReceipts.list(state.cloudSyncState.financialRecords) }
    val dayOverhead = overhead.filter { it.date == day }
    val clients by viewModel.clientsList.collectAsState()
    var newJob by rememberSaveable { mutableStateOf(false) }
    var showWeek by rememberSaveable { mutableStateOf(false) }
    val weekDays = WeeklyLog.days(day)
    val week = remember(showWeek, weekDays, estimates, labor, changeOrders, quotedHours, sources, saved, now) {
        if (showWeek && sources != null) weekDays.associateWith { jobsOn(it).orEmpty() } else null
    }
    val weekOverhead = overhead.filter { it.date in weekDays }
    val weekOffJob = remember(showWeek, weekDays, labor, now) { if (showWeek) weekDays.associateWith { DailyLog.offJob(it, labor, now) } else emptyMap() }
    val jobIds = jobs.orEmpty().map { it.id }
    LaunchedEffect(day, jobIds, state.priceBookSync.isOnline) { viewModel.lookUpDailyLogWeather(day, jobIds) }

    val scan = rememberReceiptScanner(state.priceBookSync.isOnline, viewModel)
    var heard by remember { mutableStateOf<(String) -> Unit>({}) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard(it) }
        }
    }

    FullPageDialog(onDismissRequest = onDismiss) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (showWeek) {
                val today = DailyLog.dayKey(now)
                BackHandler { showWeek = false }
                WeeklyLogContent(
                    days = weekDays, isThisWeek = today <= weekDays.last(), week = week, saved = saved,
                    onWeek = { day = minOf(DailyLog.shift(day, it * 7), today) },
                    onOpenDay = { day = it; showWeek = false },
                    onShowDaily = { showWeek = false },
                    onSend = {
                        week?.takeIf { WeeklyLog.canSend(it, saved, weekOffJob, weekOverhead) }?.let { ready ->
                            sendLog(context, "Weekly log: ${WeeklyLog.title(weekDays)}", WeeklyLog.report(state.settings.contractorCompany, weekDays, ready, saved, weekOffJob, weekOverhead))
                                .onFailure { viewModel.notifyMessage("No app available to send the log.") }
                        }
                    },
                    onClose = onDismiss, modifier = Modifier.systemBarsPadding(), offJob = weekOffJob, overhead = weekOverhead
                )
            } else DailyLogContent(
                day = day,
                onShowWeek = { showWeek = true },
                isToday = day >= DailyLog.dayKey(now),
                onDay = { day = it },
                jobs = jobs,
                offJob = offJob,
                overhead = dayOverhead,
                canAdd = estimates.filter { e -> !e.isArchived && e.estimateStatus() == EstimateStatus.WON_IN_PROGRESS && e.id !in jobIds },
                saved = saved,
                onNewJob = { newJob = true },
                onSave = viewModel::saveDailyLogAnswer,
                listen = { onText ->
                    heard = onText
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    runCatching { speech.launch(intent) }.onFailure { viewModel.notifyMessage("Voice typing isn't available on this phone. Type it instead.") }
                },
                // Receipts have prices on them, so only admins scan them
                onScan = if (state.cloudSyncState.isAdmin) { id -> onScanningFor(id); scan() } else null,
                scanStatus = when (val s = state.receiptScanAiState) {
                    is AiTaskState.Loading -> "Reading the receipt…"
                    is AiTaskState.Error -> s.message
                    else -> if (state.priceBookSync.isOnline) "" else "Scanning a receipt needs a signal."
                },
                otherDayReceipts = { id ->
                    sources?.receipts.orEmpty().filter { it.estimateId == id && DailyLog.dayKey(it.createdAt) == day && DailyLog.receiptDay(it) != day }
                },
                onFlagExtra = { id, text ->
                    viewModel.createChangeOrder(id, title = text.trim().lines().first().take(80), reasonNote = text.trim(), items = emptyList())
                },
                onSend = { withPhotos ->
                    jobs?.takeIf { DailyLog.canSend(day, it, saved, offJob, dayOverhead) }?.let { ready ->
                        sendLog(context, "Daily log: ${DailyLog.longDate(day)}", DailyLog.report(state.settings.contractorCompany, day, ready, saved, offJob, dayOverhead), if (withPhotos) photoFiles(ready) else emptyList())
                            .onFailure { viewModel.notifyMessage("No app available to send the log.") }
                    }
                },
                photoCount = photoFiles(jobs.orEmpty()).size,
                onClose = onDismiss,
                modifier = Modifier.systemBarsPadding().imePadding()
            )
        }
    }
    if (newJob) NewTmJobDialog(
        clients = clients,
        onAdd = { job -> newJob = false; val on = day; viewModel.addTmJob(job) { viewModel.saveDailyLogAnswer(DailyLog.Key(on, it, null), "1") } },
        onDismiss = { newJob = false }
    )
}

/** Pictures that are on this phone. One taken on somebody else's phone may only be a small preview here. */
private fun photoFiles(jobs: List<DailyLog.Job>): List<File> =
    jobs.flatMap { it.photos }.map { File(it.filePath) }.filter { it.isFile && it.parentFile?.name == "project_gallery_photos" }.take(MAX_PHOTOS)

private fun sendLog(context: Context, subject: String, text: String, photos: List<File> = emptyList()): Result<Unit> = runCatching {
    val send = Intent(if (photos.isEmpty()) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = if (photos.isEmpty()) "text/plain" else "image/jpeg"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
        if (photos.isNotEmpty()) {
            val uris = ArrayList<Uri>(photos.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    context.startActivity(Intent.createChooser(send, "Send the log"))
}

@Composable
internal fun DailyLogContent(
    day: String,
    isToday: Boolean,
    onShowWeek: () -> Unit,
    onDay: (String) -> Unit,
    /** Null while it's still loading. */
    jobs: List<DailyLog.Job>?,
    canAdd: List<EstimateEntity>,
    saved: Map<DailyLog.Key, String>,
    onSave: (DailyLog.Key, String) -> Unit,
    /** Opens the phone's voice typing and hands back what it heard. */
    listen: ((String) -> Unit) -> Unit,
    onScan: ((Long) -> Unit)?,
    scanStatus: String,
    otherDayReceipts: (Long) -> List<JobReceiptEntity>,
    /** Files typed extra work as a change order for the office to decide on. */
    onFlagExtra: (Long, String) -> Unit,
    onSend: (Boolean) -> Unit,
    photoCount: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onNewJob: () -> Unit = {},
    /** Office and yard time that day. It shows, but there's nothing to answer about it. */
    offJob: List<DailyLog.OffJob> = emptyList(),
    /** Receipts that day that aren't for a job. */
    overhead: List<OverheadReceipt> = emptyList()
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val list = jobs.orEmpty()
    val asked = list.flatMap { j -> j.questions.map { j to it } }
    val at = open?.let(DailyLog.Key::parse)?.takeIf { it.day == day }
    val current = asked.firstOrNull { (j, q) -> j.id == at?.jobId && q == at.question }
    val waiting = DailyLog.unanswered(day, list, saved)
    fun ask(next: Pair<DailyLog.Job, Question>?) { open = next?.let { (j, q) -> DailyLog.Key(day, j.id, q).encode() } }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Daily log", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (current == null) TextButton(onClick = onShowWeek, modifier = Modifier.testTag("daily_log_week")) { Text("Show the week") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close, keeps your answers") }
        }
        if (current != null) {
            BackHandler { open = null }
            val (job, q) = current
            QuestionPage(
                job, q, day, number = asked.indexOf(current) + 1, total = asked.size, saved = saved, onSave = onSave, listen = listen,
                onScan = onScan, scanStatus = scanStatus, otherDayReceipts = otherDayReceipts(job.id), onFlagExtra = onFlagExtra,
                onBack = { open = null },
                onNext = {
                    // The next one with no answer, going around to any that were skipped
                    val after = asked.drop(asked.indexOf(current) + 1)
                    val left = waiting.filter { it != current }
                    ask(after.firstOrNull { it in left } ?: left.firstOrNull())
                }
            )
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDay(DailyLog.shift(day, -1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Day before") }
            Text(DailyLog.longDate(day), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(onClick = { onDay(DailyLog.shift(day, 1)) }, enabled = !isToday) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Day after") }
        }
        HorizontalDivider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DailyLog.peopleText(list.flatMap { it.crew } + offJob.map { it.who }).takeIf { it.isNotBlank() }?.let { Quiet(it) }
            if (jobs != null && list.isEmpty() && offJob.isEmpty() && overhead.isEmpty()) {
                Text("No hours, receipts or photos on any job this day.", style = MaterialTheme.typography.bodyMedium)
            }
            list.forEach { j -> JobCard(j, day, saved, onOpen = { ask(j to it) }, onRemove = { onSave(DailyLog.Key(day, j.id, null), "") }) }
            EstimateEntity.offJobs().forEach { place ->
                offJob.filter { it.jobId == place.id }.takeIf { it.isNotEmpty() }?.let { lines -> OffJobCard(place.projectTitle, lines.map { it.text }) }
            }
            if (overhead.isNotEmpty()) OffJobCard(DailyLog.OVERHEAD_TITLE, overhead.flatMap(ReceiptWords::logLines))
            if (jobs != null) AddJob(canAdd, onNewJob) { onSave(DailyLog.Key(day, it, null), "1") }
        }
        HorizontalDivider()
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (waiting.isNotEmpty()) {
                Button(onClick = { ask(waiting.first()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("daily_log_answer")) {
                    Text(if (waiting.size == 1) "Answer the last question" else "Answer ${waiting.size} questions")
                }
            }
            if (waiting.isEmpty() && photoCount > 0) {
                Button(onClick = { onSend(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("daily_log_send_photos")) {
                    Text(if (photoCount == 1) "Send with 1 photo" else "Send with $photoCount photos")
                }
            }
            OutlinedButton(
                onClick = { onSend(false) }, enabled = jobs != null && DailyLog.canSend(day, list, saved, offJob, overhead),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("daily_log_send")
            ) { Text(if (waiting.isNotEmpty()) "Send (answer everything first)" else if (photoCount > 0) "Send without photos" else "Send") }
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Office or yard time in a log: who, how long and what they were doing. */
@Composable
internal fun OffJobCard(title: String, lines: List<String>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun JobCard(job: DailyLog.Job, day: String, saved: Map<DailyLog.Key, String>, onOpen: (Question) -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(job.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (job.crew.isNotEmpty()) {
                Text("Crew: ${DailyLog.crewText(job)}", style = MaterialTheme.typography.bodyMedium)
                Quiet("Hours so far: ${DailyLog.hoursText(job)}")
            }
            job.crewNotes.forEach { Quiet(it) }
            job.receipts.forEach { Quiet(ReceiptWords.title(it)) }
            if (job.photos.isNotEmpty()) Quiet("Photos: ${job.photos.size}")
            job.questions.forEach { q ->
                val answer = DailyLog.answer(day, job.id, q, saved)
                Column(Modifier.fillMaxWidth().clickable { onOpen(q) }.heightIn(min = 48.dp).padding(vertical = 4.dp).testTag("daily_log_${job.id}_$q")) {
                    Text(q.heading, style = MaterialTheme.typography.labelLarge)
                    if (q == Question.EXTRA) job.changeOrders.forEach { Text(DailyLog.extraText(it), style = MaterialTheme.typography.bodyMedium) }
                    if (!DailyLog.isAnswered(day, job, q, saved)) Text("Needs an answer", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    else Text(if (answer == DailyLog.NONE) job.noneLabel(q) else answer, style = MaterialTheme.typography.bodyMedium)
                    if (q == Question.MATERIALS) UsedLines(DailyLog.usedAgainstQuote(day, job, saved))
                }
            }
            if (job.addedByHand) TextButton(onClick = onRemove) { Text("Take this job off the day") }
        }
    }
}

@Composable
private fun UsedLines(used: List<MaterialUse.Used>) = used.forEach {
    Text(
        it.text(), style = MaterialTheme.typography.bodySmall,
        color = if (it.over > 0.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun AddJob(jobs: List<EstimateEntity>, onNewJob: () -> Unit, onAdd: (Long) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    if (!picking) {
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("daily_log_add_job")) { Text("Add another job") }
        return
    }
    Text("Which job?", style = MaterialTheme.typography.titleMedium)
    NewTmJobRow("daily_log_new_tm") { picking = false; onNewJob() }
    jobs.forEach { e ->
        OutlinedButton(onClick = { picking = false; onAdd(e.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(DailyLog.jobTitle(e)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionPage(
    job: DailyLog.Job,
    q: Question,
    day: String,
    number: Int,
    total: Int,
    saved: Map<DailyLog.Key, String>,
    onSave: (DailyLog.Key, String) -> Unit,
    listen: ((String) -> Unit) -> Unit,
    onScan: ((Long) -> Unit)?,
    scanStatus: String,
    otherDayReceipts: List<JobReceiptEntity>,
    onFlagExtra: (Long, String) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val key = DailyLog.Key(day, job.id, q)
    val answer = DailyLog.answer(day, job.id, q, saved).takeIf { it != DailyLog.NONE }.orEmpty()
    var box by remember(key) { mutableStateOf(TextFieldValue(answer, TextRange(answer.length))) }
    fun set(text: String) { box = TextFieldValue(text, TextRange(text.length)); onSave(key, text) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet("Question $number of $total")
            Text(job.title, style = MaterialTheme.typography.titleMedium)
            Text(q.ask, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("daily_log_question"))
            if (q == Question.WORK && job.crewNotes.isNotEmpty()) {
                Quiet("Already in the log:")
                job.crewNotes.forEach { Quiet(it) }
            }
            if (q == Question.EXTRA) {
                Quiet("Write it up and the office gets it as a change order to say yes or no to.")
                job.changeOrders.forEach { Quiet(DailyLog.extraText(it)) }
            }
            if (q == Question.DELIVERED) {
                job.receipts.forEach { r -> Quiet(ReceiptWords.logLines(r).joinToString("\n")) }
                otherDayReceipts.forEach { Quiet("The ${it.vendorName.ifBlank { "store" }} receipt is saved on the job. It's dated ${it.receiptDate}, so it goes in that day's log.") }
                if (onScan != null) {
                    OutlinedButton(onClick = { onScan(job.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("daily_log_scan")) { Text("Scan a receipt") }
                    if (scanStatus.isNotBlank()) Quiet(scanStatus)
                }
            }
            OutlinedTextField(
                box, { val changed = it.text != box.text; box = it; if (changed) onSave(key, it.text) }, Modifier.fillMaxWidth().testTag("daily_log_text"),
                minLines = 3, placeholder = { Text(q.hint) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )
            if (q == Question.MATERIALS && job.quote.isNotEmpty()) {
                UsedLines(DailyLog.usedAgainstQuote(day, job, saved))
                Quiet("On the quote. Tap one, then type how many:")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MaterialUse.suggestions(box.text, job.quote).forEach { item ->
                        AssistChip(onClick = { set(MaterialUse.pick(box.text, item, job.quote)) }, label = { Text(item.name) })
                    }
                }
            }
            // The system voice window covers the page, so the question can't change while it listens
            OutlinedButton(
                onClick = { val before = box.text; listen { said -> set(listOf(before.trimEnd(), said.trim()).filter(String::isNotBlank).joinToString("\n")) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Icon(Icons.Default.Mic, contentDescription = null); Text(" Talk instead of typing") }
        }
        HorizontalDivider()
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (box.text.isBlank()) {
                OutlinedButton(onClick = { onSave(key, DailyLog.NONE); onNext() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("daily_log_none")) { Text(job.noneLabel(q)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("All jobs") }
                if (q == Question.EXTRA) {
                    Button(
                        onClick = { onFlagExtra(job.id, box.text); onSave(key, DailyLog.NONE); onNext() },
                        enabled = box.text.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("daily_log_flag")
                    ) { Text("Flag for office") }
                } else {
                    Button(onClick = onNext, enabled = box.text.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("daily_log_next")) { Text("Next") }
                }
            }
        }
    }
}
