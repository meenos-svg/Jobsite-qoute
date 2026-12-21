package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.unit.dp
import com.example.data.LocalAi
import kotlinx.coroutines.launch

/** Device setting: use Field Brain (the on-phone AI) for the app's AI features. */
@Composable
fun LocalAiSettingsCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(LocalAi.mode) }
    var port by remember { mutableStateOf(LocalAi.port.toString()) }
    var key by remember { mutableStateOf(LocalAi.apiKey) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun persist(newMode: LocalAi.Mode = mode) {
        mode = newMode
        LocalAi.save(ctx, newMode, port.toIntOrNull() ?: 8088, key)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().testTag("local_ai_card")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Phone AI (Field Brain)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Run the AI on this phone with your Field Brain app — free and private, but slower. " +
                    "Open Field Brain → Model & API → load a model and turn on Local API. Saved on this phone only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LocalAi.Mode.entries.forEach { m ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = mode == m, role = Role.RadioButton, onClick = { persist(m) })
                        .testTag("local_ai_mode_${m.name}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = mode == m, onClick = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(m.label, style = MaterialTheme.typography.bodyMedium)
                        Text(m.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (mode != LocalAi.Mode.OFF) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { v -> port = v.filter(Char::isDigit).take(5); persist() },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.35f)
                    )
                    OutlinedTextField(
                        value = key,
                        onValueChange = { v -> key = v; persist() },
                        label = { Text("API key (if set)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(0.65f)
                    )
                }
                OutlinedButton(
                    onClick = {
                        persist()
                        checking = true
                        scope.launch { status = LocalAi.check(); checking = false }
                    },
                    enabled = !checking,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("local_ai_check")
                ) { Text(if (checking) "Checking…" else "Test connection") }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                var facts by remember { mutableStateOf(LocalAi.veraxFacts) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = facts, role = Role.Switch, onValueChange = { facts = it; LocalAi.setVeraxFacts(ctx, it) })
                        .testTag("local_ai_verax_facts"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Use Verax's checked facts", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "AI answers get Verax's checked cards (team mode), and the deck check reads its deck cards. " +
                                "Without Verax, the deck check uses its built-in facts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = facts, onCheckedChange = null)
                }
                if (facts) {
                    var brain by remember { mutableStateOf(LocalAi.brain) }
                    Text("Verax brain for JobSite", style = MaterialTheme.typography.bodyMedium)
                    LocalAi.Brain.entries.forEach { b ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = brain == b, role = Role.RadioButton, onClick = { brain = b; LocalAi.setBrain(ctx, b) })
                                .testTag("local_ai_brain_${b.name}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = brain == b, onClick = null)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(b.label, style = MaterialTheme.typography.bodyMedium)
                                Text(b.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Text(
                        "Only JobSite's requests use it; Verax's own chat stays on its Answering brain. If the brain isn't downloaded in Verax, " +
                            "Verax's Answering brain answers instead. Requests with photos always go to Gemma.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
