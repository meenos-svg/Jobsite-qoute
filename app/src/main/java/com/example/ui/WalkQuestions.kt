package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** What the AI thinks he forgot, asked before it builds the estimate. A blank answer is a skip. */
@Composable
internal fun WalkQuestionsDialog(questions: List<String>, onBuild: (List<Pair<String, String>>) -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { WalkQuestionsContent(questions, onBuild, onClose, Modifier.systemBarsPadding().imePadding()) }
    }
}

@Composable
internal fun WalkQuestionsContent(questions: List<String>, onBuild: (List<Pair<String, String>>) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val answers = remember(questions) { mutableStateListOf(*Array(questions.size) { "" }) }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Did you forget anything?", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onClose, modifier = Modifier.testTag("walk_questions_close")) { Icon(Icons.Default.Close, contentDescription = "Close, don't build the estimate") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Answer what you know. Leave a box empty to skip it, and it goes under Still needed in the scope notes.", style = MaterialTheme.typography.bodyMedium)
            questions.forEachIndexed { i, q ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(q, style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(answers[i], { answers[i] = it }, Modifier.fillMaxWidth().testTag("walk_answer_$i"))
                }
            }
        }
        Button({ onBuild(questions.zip(answers.toList())) }, Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 52.dp).testTag("walk_questions_build")) {
            Text(if (answers.all { it.isBlank() }) "Skip all and build it" else "Build the estimate")
        }
    }
}
