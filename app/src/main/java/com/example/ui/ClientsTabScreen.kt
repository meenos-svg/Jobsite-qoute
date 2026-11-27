package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ClientEntity
import com.example.data.EstimateStatus
import com.example.domain.ClientJobHistoryItem
import com.example.domain.ClientProfileSummary
import com.example.domain.ClientsOverviewSummary
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ClientFilterMode(val label: String) {
    ALL("All"),
    RECURRING("Repeat (2+)"),
    HAS_WON("Won Jobs")
}

private enum class ClientSortMode(val label: String) {
    LIFETIME_VALUE("Top LTV"),
    RECENT("Recent"),
    NAME("A–Z")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientsTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenEstimate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val overview = state.clientsSummary
    val isAdmin = state.cloudSyncState.isAdmin

    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(ClientFilterMode.ALL) }
    var sortMode by remember { mutableStateOf(ClientSortMode.LIFETIME_VALUE) }
    var selectedClientId by remember { mutableStateOf<Long?>(null) }
    var editingClient by remember { mutableStateOf<ClientEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var deletingClient by remember { mutableStateOf<ClientEntity?>(null) }

    val filteredProfiles = remember(overview.profiles, searchQuery, filterMode, sortMode) {
        val q = searchQuery.trim().lowercase()
        overview.profiles
            .filter { profile ->
                val matchesFilter = when (filterMode) {
                    ClientFilterMode.ALL -> true
                    ClientFilterMode.RECURRING -> profile.isRecurring
                    ClientFilterMode.HAS_WON -> profile.wonJobsCount > 0
                }
                val c = profile.client
                val matchesQuery = q.isEmpty() ||
                    c.name.lowercase().contains(q) ||
                    c.companyName.lowercase().contains(q) ||
                    c.phone.lowercase().contains(q) ||
                    c.email.lowercase().contains(q) ||
                    c.address.lowercase().contains(q)
                matchesFilter && matchesQuery
            }
            .let { list ->
                when (sortMode) {
                    ClientSortMode.LIFETIME_VALUE -> list.sortedWith(
                        compareByDescending<ClientProfileSummary> { it.lifetimeValue }
                            .thenByDescending { it.totalQuotedValue }
                            .thenBy { it.client.name.lowercase() }
                    )
                    ClientSortMode.RECENT -> list.sortedByDescending { it.lastActivityAt }
                    ClientSortMode.NAME -> list.sortedBy { it.client.name.lowercase() }
                }
            }
    }

    val selectedProfile = remember(overview.profiles, selectedClientId) {
        overview.profiles.firstOrNull { it.client.id == selectedClientId }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useSplitPane = maxWidth >= 740.dp

        Row(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("clients_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header + Add Client CTA
                item(key = "clients_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.clients_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoTip(HelpTopics.Clients)
                            }
                            Text(
                                text = stringResource(R.string.clients_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { showAddDialog = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("add_client_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.clients_add_button))
                        }
                    }
                }

                // Portfolio KPI Strip
                item(key = "clients_kpi_strip") {
                    ClientsPortfolioKpiStrip(
                        overview = overview,
                        darkTheme = darkTheme
                    )
                }

                // 1-Tap Import Banner for Existing Named Estimates
                if (overview.unlinkedEstimateClientNames.isNotEmpty()) {
                    item(key = "import_clients_banner") {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    val count = overview.unlinkedEstimateClientNames.size
                                    Text(
                                        text = "$count client(s) found in saved estimates",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = overview.unlinkedEstimateClientNames.take(3).joinToString(", ") +
                                            if (count > 3) " +${count - 3} more" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { viewModel.importClientsFromEstimates() },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("import_clients_from_estimates_button")
                                ) {
                                    Text("Import")
                                }
                            }
                        }
                    }
                }

                // Search & Filter Controls
                item(key = "clients_search_filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(stringResource(R.string.clients_search_hint)) },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = "Search clients")
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clients_search_input")
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(ClientFilterMode.entries) { mode ->
                                FilterChip(
                                    selected = filterMode == mode,
                                    onClick = { filterMode = mode },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("client_filter_${mode.name.lowercase()}")
                                )
                            }
                            item(key = "sort_divider") {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp, vertical = 10.dp)
                                        .width(1.dp)
                                        .height(20.dp)
                                        .background(MaterialTheme.colorScheme.outlineVariant)
                                )
                            }
                            items(ClientSortMode.entries) { sort ->
                                FilterChip(
                                    selected = sortMode == sort,
                                    onClick = { sortMode = sort },
                                    label = { Text("Sort: ${sort.label}") },
                                    modifier = Modifier.testTag("client_sort_${sort.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                // Client Directory List or Empty State
                if (filteredProfiles.isEmpty()) {
                    item(key = "clients_empty") {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = if (overview.totalClients == 0) {
                                        "No Clients Saved Yet"
                                    } else {
                                        "No Matching Clients"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (overview.totalClients == 0) {
                                        "Add recurring customers to store contact details, track total lifetime value, and jump straight to their estimates."
                                    } else {
                                        "Try clearing your search query or switching the filter chip above."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (overview.totalClients == 0) {
                                    Spacer(Modifier.height(4.dp))
                                    Button(
                                        onClick = { showAddDialog = true },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Add First Client")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(filteredProfiles, key = { it.client.id }) { profile ->
                        ClientDirectoryCard(
                            profile = profile,
                            isSelected = useSplitPane && profile.client.id == selectedClientId,
                            darkTheme = darkTheme,
                            onClick = { selectedClientId = profile.client.id },
                            onCall = { launchDialer(context, profile.client.phone) { viewModel.notifyMessage(it) } },
                            onEmail = { launchEmail(context, profile.client.email, profile.client.name) { viewModel.notifyMessage(it) } }
                        )
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }

            // Expanded Tablet Detail Side-Pane
            if (useSplitPane) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    val paneProfile = selectedProfile ?: filteredProfiles.firstOrNull()
                    if (paneProfile != null) {
                        ClientDetailContent(
                            profile = paneProfile,
                            darkTheme = darkTheme,
                            isAdmin = isAdmin,
                            onCall = { launchDialer(context, paneProfile.client.phone) { viewModel.notifyMessage(it) } },
                            onEmail = { launchEmail(context, paneProfile.client.email, paneProfile.client.name) { viewModel.notifyMessage(it) } },
                            onEdit = { editingClient = paneProfile.client },
                            onDelete = { deletingClient = paneProfile.client },
                            onNewEstimate = { viewModel.createEstimateForClient(paneProfile.client) },
                            onOpenEstimate = onOpenEstimate,
                            onUpdateEstimateStatus = { estId, st -> viewModel.updateEstimateStatus(estId, st) }
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().padding(24.dp)
                        ) {
                            Text(
                                text = "Select a client to inspect contact details, lifetime value, and job history.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Phone / Compact Client Detail Bottom Sheet
        if (!useSplitPane && selectedProfile != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { selectedClientId = null },
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                ClientDetailContent(
                    profile = selectedProfile,
                    darkTheme = darkTheme,
                    isAdmin = isAdmin,
                    onCall = { launchDialer(context, selectedProfile.client.phone) { viewModel.notifyMessage(it) } },
                    onEmail = { launchEmail(context, selectedProfile.client.email, selectedProfile.client.name) { viewModel.notifyMessage(it) } },
                    onEdit = { editingClient = selectedProfile.client },
                    onDelete = { deletingClient = selectedProfile.client },
                    onNewEstimate = {
                        selectedClientId = null
                        viewModel.createEstimateForClient(selectedProfile.client)
                    },
                    onOpenEstimate = { id ->
                        selectedClientId = null
                        onOpenEstimate(id)
                    },
                    onUpdateEstimateStatus = { estId, st -> viewModel.updateEstimateStatus(estId, st) },
                    modifier = Modifier
                        .navigationBarsPadding()
                        .heightIn(max = 640.dp)
                )
            }
        }
    }

    if (showAddDialog) {
        ClientEditorDialog(
            initial = null,
            onDismiss = { showAddDialog = false },
            onSave = { newClient ->
                viewModel.saveClient(newClient)
                showAddDialog = false
            }
        )
    }

    editingClient?.let { clientToEdit ->
        ClientEditorDialog(
            initial = clientToEdit,
            onDismiss = { editingClient = null },
            onSave = { updated ->
                viewModel.saveClient(updated)
                editingClient = null
            }
        )
    }

    if (isAdmin) {
        deletingClient?.let { clientToDelete ->
            DeleteConfirmationDialog(
                entityLabel = "Client",
                itemName = clientToDelete.name,
                consequenceDetail = "This removes the client profile from your directory. Associated estimates and historical data will remain safely preserved.",
                testTagPrefix = "delete_client_${clientToDelete.id}",
                onConfirm = {
                    if (selectedClientId == clientToDelete.id) {
                        selectedClientId = null
                    }
                    viewModel.deleteClient(clientToDelete.id, clientToDelete.name)
                    deletingClient = null
                },
                onDismiss = { deletingClient = null }
            )
        }
    }
}

@Composable
private fun ClientsPortfolioKpiStrip(
    overview: ClientsOverviewSummary,
    darkTheme: Boolean
) {
    val ltvBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val ltvFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val ltvAccent = if (darkTheme) ProfitGreenBright else ProfitGreen

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .weight(0.85f)
                .testTag("clients_kpi_total")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "CLIENTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${overview.totalClients}",
                    style = MonoNumberLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .weight(0.95f)
                .testTag("clients_kpi_recurring")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "REPEAT (2+)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "${overview.recurringClientsCount}",
                    style = MonoNumberLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = ltvBg),
            border = BorderStroke(1.5.dp, ltvAccent.copy(alpha = 0.5f)),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .weight(1.35f)
                .testTag("clients_kpi_ltv")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "LIFETIME VALUE",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = ltvFg,
                    maxLines = 1
                )
                Text(
                    text = EstimateCalculator.formatCurrency(overview.totalLifetimeValue),
                    style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                    color = ltvFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ClientDirectoryCard(
    profile: ClientProfileSummary,
    isSelected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    onCall: () -> Unit,
    onEmail: () -> Unit
) {
    val client = profile.client
    val ltvColor = if (darkTheme) ProfitGreenBright else ProfitGreen
    val repeatBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val repeatFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("client_card_${client.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Avatar Initials
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (profile.isRecurring) repeatBg else MaterialTheme.colorScheme.secondaryContainer
                        )
                ) {
                    Text(
                        text = client.initials(),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (profile.isRecurring) repeatFg else MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = client.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (profile.isRecurring) {
                            Surface(
                                color = repeatBg,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Repeat,
                                        contentDescription = "Repeat client",
                                        tint = repeatFg,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Repeat",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = repeatFg
                                    )
                                }
                            }
                        }
                    }

                    val contactSub = listOf(
                        client.companyName,
                        client.phone,
                        client.email
                    ).filter { it.isNotBlank() }.joinToString(" • ")

                    Text(
                        text = contactSub.ifBlank { client.address.ifBlank { "No contact details added" } },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Quick Zero-Permission Call & Email Buttons
                if (client.phone.isNotBlank()) {
                    IconButton(
                        onClick = onCall,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("client_call_${client.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Call ${client.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (client.email.isNotBlank()) {
                    IconButton(
                        onClick = onEmail,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("client_email_${client.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = "Email ${client.name}",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lifetime Value",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = EstimateCalculator.formatCurrency(profile.lifetimeValue),
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (profile.lifetimeValue > java.math.BigDecimal.ZERO) {
                            ltvColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Total Quoted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = EstimateCalculator.formatCurrency(profile.totalQuotedValue),
                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${profile.wonJobsCount} won / ${profile.totalJobsCount} job(s)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ClientDetailContent(
    profile: ClientProfileSummary,
    darkTheme: Boolean,
    isAdmin: Boolean,
    onCall: () -> Unit,
    onEmail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onNewEstimate: () -> Unit,
    onOpenEstimate: (Long) -> Unit,
    onUpdateEstimateStatus: (Long, EstimateStatus) -> Unit,
    modifier: Modifier = Modifier
) {
    val client = profile.client
    val ltvBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val ltvFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val ltvAccent = if (darkTheme) ProfitGreenBright else ProfitGreen

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row: Name + Edit / Delete
        item(key = "detail_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (profile.isRecurring) ltvBg else MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Text(
                            text = client.initials(),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (profile.isRecurring) ltvFg else MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = client.name,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (client.companyName.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Business,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = client.companyName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Row {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("edit_client_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit client",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isAdmin) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_client_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete client",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        // Lifetime Value & Job Count Banner
        item(key = "detail_ltv_banner") {
            Card(
                colors = CardDefaults.cardColors(containerColor = ltvBg),
                border = BorderStroke(1.5.dp, ltvAccent.copy(alpha = 0.55f)),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "TOTAL LIFETIME VALUE (WON)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = ltvFg
                        )
                        Text(
                            text = EstimateCalculator.formatCurrency(profile.lifetimeValue),
                            style = MonoNumberLarge,
                            color = ltvFg
                        )
                        Text(
                            text = "All quoted: ${EstimateCalculator.formatCurrency(profile.totalQuotedValue)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ltvFg.copy(alpha = 0.85f)
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = ltvAccent,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${profile.wonJobsCount} Won",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "${profile.pendingJobsCount} Pending • ${profile.totalJobsCount} Total",
                            style = MaterialTheme.typography.labelSmall,
                            color = ltvFg
                        )
                    }
                }
            }
        }

        // Contact Information Card
        item(key = "detail_contact_card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Contact Details",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCall,
                            enabled = client.phone.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_call_button")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = client.phone.ifBlank { "No Phone" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onEmail,
                            enabled = client.email.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_email_button")
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = client.email.ifBlank { "No Email" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (client.address.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = "Address",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = client.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (client.notes.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = client.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Primary Action: New Estimate for Client
        item(key = "detail_new_estimate_cta") {
            Button(
                onClick = onNewEstimate,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("new_estimate_for_client_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.clients_new_estimate))
            }
        }

        // Job History Header
        item(key = "detail_history_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stringResource(R.string.clients_job_history)} (${profile.totalJobsCount})",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Tap a job to open estimate",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Job History Rows
        if (profile.jobs.isEmpty()) {
            item(key = "detail_no_jobs") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No estimates linked to ${client.name} yet. Tap New Estimate for Client above to start one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(profile.jobs, key = { it.estimate.id }) { job ->
                ClientJobHistoryRow(
                    job = job,
                    onOpen = { onOpenEstimate(job.estimate.id) },
                    onUpdateStatus = { next -> onUpdateEstimateStatus(job.estimate.id, next) }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ClientJobHistoryRow(
    job: ClientJobHistoryItem,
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
                            text = est.projectTitle.ifBlank { "Untitled Estimate #${est.id}" },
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
                            "${job.itemCount} item(s)",
                            dateStr,
                            est.jobAddress
                        ).filter { it.isNotBlank() }.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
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
                        text = "Open Estimate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Open estimate",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ClientEditorDialog(
    initial: ClientEntity?,
    onDismiss: () -> Unit,
    onSave: (ClientEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var company by remember { mutableStateOf(initial?.companyName.orEmpty()) }
    var phone by remember { mutableStateOf(initial?.phone.orEmpty()) }
    var email by remember { mutableStateOf(initial?.email.orEmpty()) }
    var address by remember { mutableStateOf(initial?.address.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initial == null) "Add Client" else "Edit Client")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Client Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("client_dialog_name")
                )
                OutlinedTextField(
                    value = company,
                    onValueChange = { company = it },
                    label = { Text("Company / Property Group") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("client_dialog_phone")
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("client_dialog_email")
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Primary Job / Billing Address") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("client_dialog_address")
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Customer Notes (gate code, billing terms)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val entity = (initial ?: ClientEntity(name = name.trim())).copy(
                        name = name.trim(),
                        companyName = company.trim(),
                        phone = phone.trim(),
                        email = email.trim(),
                        address = address.trim(),
                        notes = notes.trim()
                    )
                    onSave(entity)
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("client_dialog_save_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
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
