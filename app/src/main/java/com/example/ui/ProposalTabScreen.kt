package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EstimateStatus
import com.example.domain.ProposalContact
import com.example.domain.ProposalExporter
import com.example.domain.ScopeFreshness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the client gets, and one button to send it. Everything else is behind the three dots. */
@Composable
fun ProposalTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val estimate = state.activeEstimate
    val calc = state.calculation
    val settings = state.quoteSettings
    val isAdmin = state.cloudSyncState.isAdmin
    val totalOnly = state.proposalGroupedView
    // True when line items changed after the Scope of Work was written, so the scope may promise
    // or exclude the wrong things. Sending asks first.
    val scopeStale = estimate != null && ScopeFreshness.isStale(estimate.proposalScopeNarrative, calc.lines.map { it.item })
    var pendingExport by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit): () -> Unit = {
        val send = { if (estimate == null) action() else viewModel.checkPricesThenSend(estimate.id, action) }
        if (scopeStale) pendingExport = send else send()
    }
    val contact = remember(estimate, state.clientsSummary) { ProposalContact.from(estimate, state.clientsSummary.profiles.map { it.client }) }

    var menuOpen by remember { mutableStateOf(false) }
    var editingScope by rememberSaveable { mutableStateOf(false) }
    var hidingItems by rememberSaveable { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    // The phone doesn't say whether the message went out, so once he's back it asks
    var wentOut by rememberSaveable(estimate?.id) { mutableStateOf(false) }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val csv = viewModel.buildActiveProposalCsv()
                if (csv == null) {
                    viewModel.notifyMessage("No active estimate to export.")
                    return@launch
                }
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(csv.toByteArray(Charsets.UTF_8))
                        }
                    }
                    viewModel.notifyMessage("Saved CSV estimate successfully.")
                }.onFailure {
                    viewModel.notifyMessage("CSV export failed: ${it.localizedMessage}")
                }
            }
        }
    }

    val hasValidLogo = remember(settings.contractorLogoPath, settings.contractorLogoDataUrl) {
        (settings.contractorLogoPath.isNotBlank() && File(settings.contractorLogoPath).exists()) ||
            settings.contractorLogoDataUrl.trim().startsWith("data:image/")
    }
    val today = remember { SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date()) }

    val send = guarded {
        if (estimate != null) ProposalExporter.shareProposalPdf(
            context = context, estimate = estimate, calculation = calc, settings = settings, groupedView = totalOnly,
            changeOrdersSummary = state.changeOrdersSummary, contact = contact
        ).onSuccess { wentOut = true }.onFailure { err ->
            viewModel.notifyMessage("Couldn't share the PDF: ${err.localizedMessage ?: "try Print or save as PDF"}")
        }
    }
    val print = guarded {
        if (estimate != null) {
            ProposalExporter.printProposalPdf(
                context = context, estimate = estimate, calculation = calc, settings = settings, groupedView = totalOnly,
                changeOrdersSummary = state.changeOrdersSummary, contact = contact
            )
            wentOut = true
        }
    }
    val exportCsv = guarded {
        val slug = (estimate?.projectTitle ?: "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "jobsite_quote" }
        csvExportLauncher.launch("${slug}_proposal.csv")
    }

    val writing = state.proposalScopeAiState as? AiTaskState.Loading
    val hasScope = !estimate?.proposalScopeNarrative.isNullOrBlank()
    val menu = listOfNotNull(
        QuoteMenuItem("Show it full screen", Icons.Default.Fullscreen, "client_clean_preview_button", enabled = estimate != null) { fullScreen = true },
        QuoteMenuItem("Print or save as PDF", Icons.Default.Print, "print_pdf_button", enabled = estimate != null, onClick = print),
        QuoteMenuItem("Save as a spreadsheet (CSV)", Icons.Default.TableView, "download_csv_button", enabled = estimate != null, onClick = exportCsv),
        if (isAdmin) QuoteMenuItem("Hide items from the client", Icons.Default.VisibilityOff, "proposal_hide_items", enabled = calc.lines.isNotEmpty()) { hidingItems = true } else null,
        if (isAdmin) QuoteMenuItem("Edit the scope of work", Icons.Default.Edit, "edit_proposal_scope_button", enabled = estimate != null) { editingScope = true } else null,
        if (isAdmin) QuoteMenuItem(
            if (hasScope) "Write the scope again with AI" else "Write the scope with AI", Icons.Default.AutoAwesome, "arrange_proposal_scope_ai_button",
            enabled = estimate != null && writing == null
        ) { viewModel.generateDetailedProposalScope() } else null,
        if (isAdmin) QuoteMenuItem("Change your company info", Icons.Default.Business, "proposal_company_info", onClick = onOpenSettings) else null
    )

    Column(modifier = modifier.fillMaxSize()) {
        // Pinned above the list so it stays in view however far down he is
        if (writing != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            AiProgressPanel(
                label = "Writing the scope", state = writing, expectedSeconds = com.example.domain.AiProgress.SCOPE_WRITER_SECONDS,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("proposal_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "what_shows") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SingleChoiceSegmentedButtonRow(Modifier.weight(1f).testTag("proposal_mode_segmented_row")) {
                        SegmentedButton(
                            selected = totalOnly, onClick = { viewModel.setProposalGrouped(true) }, shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("proposal_grouped_toggle")
                        ) { Text(stringResource(R.string.proposal_view_summary), maxLines = 1) }
                        SegmentedButton(
                            selected = !totalOnly, onClick = { viewModel.setProposalGrouped(false) }, shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("proposal_itemized_toggle")
                        ) { Text(stringResource(R.string.proposal_view_itemized), maxLines = 1) }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp).testTag("proposal_more")) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More for this quote")
                        }
                        QuoteMenu(menuOpen, menu) { menuOpen = false }
                    }
                }
            }
            (state.proposalScopeAiState as? AiTaskState.Error)?.let { item(key = "scope_error") { AiErrorStrip(it.message) { viewModel.dismissProposalScopeError() } } }
            if (isAdmin && estimate != null && writing == null) {
                if (scopeStale) item(key = "scope_old") {
                    NoticeRow("Items changed after the scope was written. Tap to write it again", "proposal_scope_old") { viewModel.generateDetailedProposalScope() }
                } else if (!hasScope && calc.lines.isNotEmpty()) item(key = "scope_none") {
                    NoticeRow("No scope of work yet. Tap to write it with AI", "proposal_scope_none") { viewModel.generateDetailedProposalScope() }
                }
            }
            item(key = "proposal_document") {
                ClientProposalDocumentCard(
                    estimate = estimate, calculation = calc, settings = settings, changeOrdersSummary = state.changeOrdersSummary,
                    summaryTotalMode = totalOnly, todayFormatted = today, hasValidLogo = hasValidLogo, contact = contact
                )
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isAdmin && wentOut && estimate?.estimateStatus() == EstimateStatus.DRAFT) {
                    NoticeRow("Did it go out? Tap to mark this quote sent", "proposal_mark_sent") { viewModel.markJustSent(estimate.id) }
                }
                Button(
                    onClick = send, enabled = estimate != null, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("share_pdf_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send the PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    pendingExport?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingExport = null },
            title = { Text("The scope is out of date") },
            text = { Text("Items changed after the scope of work was written, so it may promise work that isn't in the price, or leave some out. Write it again first?") },
            confirmButton = { Button(onClick = { pendingExport = null; viewModel.generateDetailedProposalScope() }) { Text("Write it again") } },
            dismissButton = { TextButton(onClick = { pendingExport = null; action() }) { Text("Send anyway") } }
        )
    }

    if (editingScope && estimate != null) ScopeTextPage(
        title = "Edit the scope of work",
        fieldLabel = "Scope of work",
        initialText = ScopeFreshness.strip(estimate.proposalScopeNarrative),
        testTagPrefix = "edit_proposal_scope",
        onDismiss = { editingScope = false },
        onSave = {
            if (it.isBlank()) viewModel.clearProposalScopeNarrative() else viewModel.updateProposalScopeNarrative(it)
            editingScope = false
        }
    )

    if (hidingItems) QuoteToolPage("Hide items from the client", onClose = { hidingItems = false }) {
        ProposalHiddenItems(
            calculation = calc, totalOnly = totalOnly,
            onToggle = { viewModel.toggleLineItemProposalVisibility(it) },
            onHideAll = { viewModel.setAllLineItemsProposalVisibility(hidden = it) }
        )
    }

    if (fullScreen && estimate != null) QuoteToolPage(estimate.projectTitle.ifBlank { "Quote" }, onClose = { fullScreen = false }) {
        ClientProposalDocumentCard(
            estimate = estimate, calculation = calc, settings = settings, changeOrdersSummary = state.changeOrdersSummary,
            summaryTotalMode = totalOnly, todayFormatted = today, hasValidLogo = hasValidLogo, contact = contact
        )
    }
}
