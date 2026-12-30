package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BackupResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface BackupState {
    data object Ready : BackupState
    /** [total] is 0 until everything has been gathered. */
    data class Working(val done: Int, val total: Int) : BackupState
    data class Done(val result: BackupResult, val folder: Boolean) : BackupState
    data class Failed(val folder: Boolean, val why: String) : BackupState
}

internal fun lastBackupLabel(ms: Long): String =
    if (ms <= 0L) "Save all your jobs to a hard drive" else "Last one: " + SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ms))

@Composable
internal fun BackupPage(viewModel: JobSiteViewModel, onClose: () -> Unit) {
    val state by viewModel.backup.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) viewModel.startBackup(uri, folder = true) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) viewModel.startBackup(uri, folder = false) }
    val close = { viewModel.clearBackupResult(); onClose() }
    // Going back while it's copying would look like it stopped
    FullPageDialog(onDismissRequest = { if (state !is BackupState.Working) close() }) {
        BackupContent(
            state = state,
            lastBackupMs = viewModel.lastBackupMs,
            onFolder = {
                runCatching { pickFolder.launch(viewModel.lastBackupFolder.takeIf { it.isNotBlank() }?.let(Uri::parse)) }
                    .onFailure { viewModel.notifyMessage("This phone can't open a folder picker. Use one zip file.") }
            },
            onZip = {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                runCatching { pickFile.launch("Job Quotes $day.zip") }.onFailure { viewModel.notifyMessage("This phone can't save a file.") }
            },
            onStop = viewModel::stopBackup,
            onClose = close
        )
    }
}

@Composable
internal fun BackupContent(state: BackupState, lastBackupMs: Long, onFolder: () -> Unit, onZip: () -> Unit, onStop: () -> Unit, onClose: () -> Unit) {
    val working = state is BackupState.Working
    val view = LocalView.current
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Back up everything", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!working) IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state) {
                    BackupState.Ready -> {
                        Text("Makes a Job Quotes folder with a folder for each job. Inside each job:", style = MaterialTheme.typography.bodyLarge)
                        Text("Quote\nChange orders\nPhotos\nReceipts\nWorker hours\nInvoices\nNotes and voice memos\nDaily logs", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                        Text("Office time, clients, your price book and calendar go in too.", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Hard drive: plug it into the phone, tap the button, then pick the drive. Next time it only adds what's new.\n\n" +
                                "Zip file: if the drive only plugs into your computer. Move the file to the computer, then unzip it onto the drive.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (lastBackupMs > 0L) Text(lastBackupLabel(lastBackupMs), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("backup_last"))
                    }
                    is BackupState.Working -> {
                        Text(if (state.total == 0) "Getting everything together" else "Copying ${state.done} of ${state.total}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("backup_progress"))
                        if (state.total > 0) LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                        Text("Keep the app open and the drive plugged in.", style = MaterialTheme.typography.bodyLarge)
                    }
                    is BackupState.Done -> {
                        val r = state.result
                        Text("Backed up ${r.jobs} job${if (r.jobs == 1) "" else "s"}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("backup_done"))
                        Text(
                            "${r.copied} files copied." + (if (r.alreadyThere > 0) " ${r.alreadyThere} were already there." else "") +
                                if (state.folder) " Look for the Job Quotes folder. Eject the drive before you unplug it." else " Unzip it onto the hard drive.",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (r.notCopied.isNotEmpty()) {
                            Text("Not in the backup", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("backup_missing"))
                            r.notCopied.take(20).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            if (r.notCopied.size > 20) Text("${r.notCopied.size - 20} more are listed in READ ME.txt", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is BackupState.Failed -> {
                        Text("The backup didn't finish", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("backup_failed"))
                        Text(
                            if (state.folder) "The drive may have come unplugged, be full, or be set up in a way this phone can't write to. Plug it back in and try again. If it still won't work, use the zip file."
                            else "There may not be enough room there. Try saving it somewhere else.",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (state.why.isNotBlank()) Text(state.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val wide = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                when (state) {
                    is BackupState.Working -> OutlinedButton(onClick = onStop, modifier = wide.testTag("backup_stop")) { Text("Stop") }
                    is BackupState.Done -> Button(onClick = onClose, modifier = wide.testTag("backup_close")) { Text("Done") }
                    else -> {
                        Button(onClick = onFolder, modifier = wide.testTag("backup_folder")) { Text("Save to a hard drive") }
                        OutlinedButton(onClick = onZip, modifier = wide.testTag("backup_zip")) { Text("Save as one zip file") }
                    }
                }
            }
        }
    }
}
