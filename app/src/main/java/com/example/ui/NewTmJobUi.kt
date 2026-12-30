package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ClientEntity
import com.example.data.EstimateEntity

/** A time and material job typed in by hand, with no quote behind it. */
data class NewTmJob(val name: String, val clientId: Long? = null, val clientName: String = "", val address: String = "") {
    /** The title starts with "T&M – " because that's how every phone and the office page know it's by the hour. */
    val title: String
        get() = (EstimateEntity.TM_TITLE_PREFIX + bareName.ifBlank { clientName.trim().ifBlank { "Client" } }).take(200)

    private val bareName get() = name.trim().replace(Regex("^T&M\\s*[–-]\\s*", RegexOption.IGNORE_CASE), "").trim()

    companion object {
        /** Ties the job to a saved client when the name is theirs, and uses their address if none was typed. */
        fun of(name: String, clientName: String, address: String, clients: List<ClientEntity>): NewTmJob {
            val typed = clientName.trim()
            // Two clients with the same name could be either one, so neither is picked
            val client = if (typed.isEmpty()) null else clients.filter { it.name.trim().equals(typed, ignoreCase = true) }.singleOrNull()
            return NewTmJob(name.trim(), client?.id, client?.name?.trim() ?: typed, address.trim().ifBlank { client?.address?.trim().orEmpty() })
        }
    }
}

/** First row of every job list: for work that never had a quote. */
@Composable
internal fun NewTmJobRow(tag: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp).testTag(tag), verticalArrangement = Arrangement.Center) {
        Text("New time and material job", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text("No quote needed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun NewTmJobDialog(clients: List<ClientEntity>, onAdd: (NewTmJob) -> Unit, onDismiss: () -> Unit, startName: String = "") {
    var name by rememberSaveable { mutableStateOf(startName) }
    var client by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    val typed = client.trim()
    val matches = if (typed.length < 2) emptyList() else clients
        .filter { it.name.contains(typed, ignoreCase = true) && !it.name.trim().equals(typed, ignoreCase = true) }.take(3)
    AlertDialog(
        // A tap outside doesn't throw away what was typed
        onDismissRequest = { if (name.isBlank() && client.isBlank() && address.isBlank()) onDismiss() },
        title = { Text("New time and material job") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(120) }, label = { Text("What's the job?") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_tm_name")
                )
                OutlinedTextField(
                    value = client, onValueChange = { client = it.take(80) }, label = { Text("Client, if you know it") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_tm_client")
                )
                matches.forEach { c ->
                    Text(
                        listOf(c.name.trim(), c.address.trim()).filter { it.isNotBlank() }.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        modifier = Modifier.fillMaxWidth().clickable { client = c.name.trim(); if (address.isBlank()) address = c.address.trim() }
                            .padding(vertical = 12.dp).testTag("new_tm_client_${c.id}")
                    )
                }
                OutlinedTextField(
                    value = address, onValueChange = { address = it.take(200) }, label = { Text("Address, if you know it") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_tm_address")
                )
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(NewTmJob.of(name, client, address, clients)) }, enabled = name.isNotBlank(), modifier = Modifier.testTag("new_tm_add")) { Text("Add job") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
