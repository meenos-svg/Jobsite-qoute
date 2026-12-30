package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ClientEntity
import com.example.data.EstimateStatus
import com.example.domain.ClientJobHistoryItem
import com.example.domain.ClientProfileSummary
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberMedium
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class ClientFilterMode(val label: String) {
    ALL("Everyone"),
    RECURRING("Repeat clients"),
    HAS_WON("Clients with a won job")
}

internal enum class ClientSortMode(val label: String) {
    NAME("A to Z"),
    RECENT("Newest work first"),
    LIFETIME_VALUE("Most won first")
}

/** Who to show and in what order. Every word typed has to be somewhere on the client. */
internal fun pickClients(all: List<ClientProfileSummary>, search: String, filter: ClientFilterMode, sort: ClientSortMode): List<ClientProfileSummary> {
    val words = search.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    val digits = search.filter { it.isDigit() }
    return all.filter { p ->
        val c = p.client
        val text = listOf(c.name, c.companyName, c.phone, c.email, c.address).joinToString(" ").lowercase()
        // A phone number matches however it was typed
        val isPhone = digits.length >= 4 && search.none { it.isLetter() } && c.phone.filter { it.isDigit() }.contains(digits)
        when (filter) {
            ClientFilterMode.ALL -> true
            ClientFilterMode.RECURRING -> p.isRecurring
            ClientFilterMode.HAS_WON -> p.wonJobsCount > 0
        } && (isPhone || words.all { it in text })
    }.sortedWith(
        when (sort) {
            ClientSortMode.NAME -> compareBy { it.client.name.lowercase() }
            ClientSortMode.RECENT -> compareByDescending { it.lastActivityAt }
            ClientSortMode.LIFETIME_VALUE -> compareByDescending<ClientProfileSummary> { it.lifetimeValue }.thenByDescending { it.totalQuotedValue }.thenBy { it.client.name.lowercase() }
        }
    )
}

private fun jobsLine(profile: ClientProfileSummary, showMoney: Boolean): String = when (profile.totalJobsCount) {
    0 -> "No jobs yet"
    else -> listOfNotNull(
        "${profile.totalJobsCount} ${if (profile.totalJobsCount == 1) "job" else "jobs"}",
        if (profile.wonJobsCount > 0) "${profile.wonJobsCount} won" + (if (showMoney) " for ${EstimateCalculator.formatCurrency(profile.lifetimeValue)}" else "") else null
    ).joinToString(", ")
}

@Composable
fun ClientsTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val overview = state.clientsSummary
    // Crew see who the client is and the jobs, not the money
    val isAdmin = state.cloudSyncState.isAdmin

    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ClientFilterMode.ALL) }
    var sort by rememberSaveable { mutableStateOf(ClientSortMode.NAME) }
    var selectedClientId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingClient by remember { mutableStateOf<ClientEntity?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deletingClient by remember { mutableStateOf<ClientEntity?>(null) }

    val shown = remember(overview.profiles, search, filter, sort) { pickClients(overview.profiles, search, filter, sort) }
    val selected = overview.profiles.firstOrNull { it.client.id == selectedClientId }
    val call: (ClientEntity) -> Unit = { c -> launchDialer(context, c.phone) { viewModel.notifyMessage(it) } }
    val email: (ClientEntity) -> Unit = { c -> launchEmail(context, c.email, c.name) { viewModel.notifyMessage(it) } }

    @Composable
    fun Details(profile: ClientProfileSummary) = ClientDetails(
        profile = profile,
        isAdmin = isAdmin,
        onCall = { call(profile.client) },
        onEmail = { email(profile.client) },
        onEdit = { editingClient = profile.client },
        onDelete = { deletingClient = profile.client },
        onNewEstimate = { selectedClientId = null; viewModel.createEstimateForClient(profile.client) },
        onOpenEstimate = { id -> selectedClientId = null; onOpenEstimate(id) },
        onUpdateEstimateStatus = { id, status -> viewModel.updateEstimateStatus(id, status) }
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val sideBySide = maxWidth >= 740.dp
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("clients_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "clients_search") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text(stringResource(R.string.clients_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = if (search.isEmpty()) null else {
                                { IconButton(onClick = { search = "" }, modifier = Modifier.testTag("clients_search_clear")) { Icon(Icons.Default.Close, contentDescription = "Clear the search") } }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("clients_search_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SortAndFilter(filter, sort, showMoney = isAdmin, onFilter = { filter = it }, onSort = { sort = it }, modifier = Modifier.weight(1f))
                            Button(onClick = { adding = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = 48.dp).testTag("add_client_button")) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.clients_add_button))
                            }
                        }
                    }
                }

                // Names typed on quotes that were never saved as clients
                val unsaved = overview.unlinkedEstimateClientNames
                if (unsaved.isNotEmpty() && search.isBlank()) item(key = "clients_unsaved") {
                    NoticeRow(
                        if (unsaved.size == 1) "Save ${unsaved.first()} from your quotes as a client" else "Save ${unsaved.size} names from your quotes as clients",
                        "import_clients_from_estimates_button"
                    ) { viewModel.importClientsFromEstimates() }
                }

                if (shown.isEmpty()) item(key = "clients_empty") {
                    Text(
                        when {
                            overview.totalClients == 0 -> "No clients saved yet. Tap Add client to put the first one in."
                            search.isNotBlank() -> "Nobody matches \"${search.trim()}\"" + if (filter != ClientFilterMode.ALL) " in ${filter.label.lowercase()}." else "."
                            else -> "No ${filter.label.lowercase()} yet."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
                items(shown, key = { it.client.id }) { profile ->
                    ClientRow(
                        profile, showMoney = isAdmin, isSelected = sideBySide && profile.client.id == selectedClientId,
                        onClick = { selectedClientId = profile.client.id }, onCall = { call(profile.client) }
                    )
                }
            }

            // A tablet shows the client beside the list
            if (sideBySide) Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                val beside = selected ?: shown.firstOrNull()
                if (beside != null) Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(beside.client.name, style = MaterialTheme.typography.titleLarge)
                    Details(beside)
                }
            }
        }
        if (!sideBySide && selected != null) QuoteToolPage(selected.client.name, onClose = { selectedClientId = null }) { Details(selected) }
    }

    if (adding) ClientEditorPage(null, onClose = { adding = false }) { viewModel.saveClient(it); adding = false; search = "" }
    editingClient?.let { client ->
        ClientEditorPage(client, onClose = { editingClient = null }) { viewModel.saveClient(it); editingClient = null }
    }

    if (isAdmin) deletingClient?.let { client ->
        DeleteConfirmationDialog(
            entityLabel = "Client",
            itemName = client.name,
            consequenceDetail = "This takes the client off your list. Their jobs and quotes stay.",
            testTagPrefix = "delete_client_${client.id}",
            onConfirm = {
                if (selectedClientId == client.id) selectedClientId = null
                viewModel.deleteClient(client.id, client.name)
                deletingClient = null
            },
            onDismiss = { deletingClient = null }
        )
    }
}

/** One button that says who is showing and in what order, and changes either. */
@Composable
private fun SortAndFilter(
    filter: ClientFilterMode, sort: ClientSortMode, showMoney: Boolean,
    onFilter: (ClientFilterMode) -> Unit, onSort: (ClientSortMode) -> Unit, modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Choice(label: String, picked: Boolean, tag: String, onPick: () -> Unit) = DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (picked) FontWeight.Bold else null) },
        trailingIcon = if (picked) { { Icon(Icons.Default.Check, contentDescription = "Picked") } } else null,
        onClick = { open = false; onPick() },
        modifier = Modifier.testTag(tag)
    )
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true }, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(start = 12.dp, end = 6.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("clients_sort_filter")
        ) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (filter == ClientFilterMode.ALL) sort.label else filter.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Change who shows and the order")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ClientFilterMode.entries.forEach { f -> Choice(f.label, f == filter, "client_filter_${f.name.lowercase()}") { onFilter(f) } }
            HorizontalDivider()
            ClientSortMode.entries.filter { showMoney || it != ClientSortMode.LIFETIME_VALUE }
                .forEach { o -> Choice(o.label, o == sort, "client_sort_${o.name.lowercase()}") { onSort(o) } }
        }
    }
}

/** A name, how many jobs, and a button to call. Everything else is on the client's page. */
@Composable
private fun ClientRow(profile: ClientProfileSummary, showMoney: Boolean, isSelected: Boolean, onClick: () -> Unit, onCall: () -> Unit) {
    val client = profile.client
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("client_card_${client.id}")
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(client.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (client.companyName.isBlank()) jobsLine(profile, showMoney) else "${client.companyName}, ${jobsLine(profile, showMoney).replaceFirstChar { it.lowercase() }}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (client.phone.isNotBlank()) IconButton(onClick = onCall, modifier = Modifier.size(48.dp).testTag("client_call_${client.id}")) {
                Icon(Icons.Default.Call, contentDescription = "Call ${client.name}", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** The client's page: reach them, start a quote, then their jobs. */
@Composable
private fun ClientDetails(
    profile: ClientProfileSummary,
    isAdmin: Boolean,
    onCall: () -> Unit,
    onEmail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onNewEstimate: () -> Unit,
    onOpenEstimate: (Long) -> Unit,
    onUpdateEstimateStatus: (Long, EstimateStatus) -> Unit
) {
    val client = profile.client
    val facts = listOf(client.companyName, client.address, client.notes).filter { it.isNotBlank() }
    if (facts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        facts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    if (client.phone.isNotBlank()) OutlinedButton(onClick = onCall, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("detail_call_button")) {
        Icon(Icons.Default.Call, contentDescription = "Call", modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(client.phone, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (client.email.isNotBlank()) OutlinedButton(onClick = onEmail, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("detail_email_button")) {
        Icon(Icons.Default.Email, contentDescription = "Email", modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(client.email, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Button(onClick = onNewEstimate, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("new_estimate_for_client_button")) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.clients_new_estimate), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(jobsLine(profile, isAdmin), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("client_jobs_line"))
        profile.jobs.forEach { job ->
            ClientJobHistoryRow(job, showMoney = isAdmin, onOpen = { onOpenEstimate(job.estimate.id) }, onUpdateStatus = { onUpdateEstimateStatus(job.estimate.id, it) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp).testTag("edit_client_button")) {
            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("Edit")
        }
        if (isAdmin) TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp).testTag("delete_client_button")) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("Delete", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ClientJobHistoryRow(
    job: ClientJobHistoryItem,
    showMoney: Boolean,
    onOpen: () -> Unit,
    onUpdateStatus: (EstimateStatus) -> Unit
) {
    val est = job.estimate
    val dateStr = remember(est.updatedAt) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(est.updatedAt))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("client_job_link_${est.id}")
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = est.projectTitle.ifBlank { "Untitled job #${est.id}" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (est.isArchived) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Archive,
                                        contentDescription = "Archived",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "Archived",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = listOf(
                            "${job.itemCount} ${if (job.itemCount == 1) "item" else "items"}",
                            dateStr,
                            est.jobAddress
                        ).filter { it.isNotBlank() }.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (showMoney) Text(
                    text = EstimateCalculator.formatCurrency(job.grandTotal),
                    style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EstimateStatusDropdownChip(
                    status = job.status,
                    onSelectStatus = onUpdateStatus,
                    testTag = "client_job_status_${est.id}"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ClientEditorPage(initial: ClientEntity?, onClose: () -> Unit, onSave: (ClientEntity) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var company by rememberSaveable { mutableStateOf(initial?.companyName.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(initial?.phone.orEmpty()) }
    var email by rememberSaveable { mutableStateOf(initial?.email.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(initial?.address.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(initial?.notes.orEmpty()) }
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)

    @Composable
    fun Field(value: String, label: String, tag: String, options: KeyboardOptions = words, onChange: (String) -> Unit) = OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, keyboardOptions = options,
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
    QuoteToolPage(if (initial == null) "Add a client" else "Edit client", onClose) {
        Field(name, "Name", "client_dialog_name") { name = it }
        Field(phone, "Phone", "client_dialog_phone", KeyboardOptions(keyboardType = KeyboardType.Phone)) { phone = it }
        Field(address, "Address", "client_dialog_address") { address = it }
        Field(email, "Email", "client_dialog_email", KeyboardOptions(keyboardType = KeyboardType.Email)) { email = it }
        Field(company, "Company, if there is one", "client_dialog_company") { company = it }
        OutlinedTextField(
            value = notes, onValueChange = { notes = it }, label = { Text("Notes, like a gate code") }, minLines = 2, maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("client_dialog_notes")
        )
        Button(
            onClick = {
                onSave((initial ?: ClientEntity(name = name.trim())).copy(
                    name = name.trim(), companyName = company.trim(), phone = phone.trim(), email = email.trim(), address = address.trim(), notes = notes.trim()
                ))
            },
            enabled = name.isNotBlank(), shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("client_dialog_save_button")
        ) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    }
}

private fun launchDialer(context: Context, phone: String, onNotify: (String) -> Unit) {
    val clean = phone.trim()
    if (clean.isEmpty()) return
    runCatching {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(clean)}"))
        context.startActivity(intent)
    }.onFailure {
        onNotify("No dialer app available on this device.")
    }
}

private fun launchEmail(context: Context, email: String, clientName: String, onNotify: (String) -> Unit) {
    val clean = email.trim()
    if (clean.isEmpty()) return
    runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$clean")).apply {
            putExtra(Intent.EXTRA_SUBJECT, "Estimate Follow-up – $clientName")
        }
        context.startActivity(intent)
    }.onFailure {
        onNotify("No email app available on this device.")
    }
}
