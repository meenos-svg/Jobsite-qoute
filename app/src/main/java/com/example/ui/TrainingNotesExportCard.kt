package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.TrainingNotesExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves every job's site notes and scope as one text file for training the phone AI (Field Brain). */
@Composable
fun TrainingNotesExportCard(
    onGenerate: suspend () -> TrainingNotesExporter.Result,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            working = true
            scope.launch {
                status = runCatching {
                    val result = onGenerate()
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: error("could not open the file")
                        stream.use { it.write(result.text.toByteArray(Charsets.UTF_8)) }
                    }
                    buildString {
                        append("Saved ${result.included} jobs.")
                        if (result.skipped > 0) append(" Skipped ${result.skipped} with no site notes or no scope.")
                    }
                }.getOrElse { "Export failed: ${it.localizedMessage ?: "unknown error"}" }
                working = false
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().testTag("training_notes_card")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Training notes for Field Brain", style = MaterialTheme.typography.titleSmall)
            Text(
                "Save every job's site notes, scope, materials and site checks as one text file " +
                    "to teach the phone AI how you write up jobs. Client names, addresses, phone numbers, " +
                    "emails and prices are left out. Read the file over before you share it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { saveLauncher.launch("jobsite_training_notes.txt") },
                enabled = !working,
                modifier = Modifier.heightIn(min = 48.dp).testTag("export_training_notes_button")
            ) { Text(if (working) "Saving…" else "Export training notes") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
