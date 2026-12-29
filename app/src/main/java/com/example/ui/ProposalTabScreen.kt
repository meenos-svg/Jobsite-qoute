package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.EstimateStatus
import com.example.domain.EstimateCalculator
import com.example.domain.ProposalExporter
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun ProposalTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val estimate = state.activeEstimate
    val calc = state.calculation
    val settings = state.settings
    // True when line items changed after the Scope of Work was written, so the scope may promise
    // or exclude the wrong things. Print and Share ask first; the scope writer card shows a warning.
    val scopeStale = estimate != null &&
        com.example.domain.ScopeFreshness.isStale(estimate.proposalScopeNarrative, calc.lines.map { it.item })
    var pendingExport by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit): () -> Unit = {
        val send = { if (estimate == null) action() else viewModel.checkPricesThenSend(estimate.id, action) }
        if (scopeStale) pendingExport = send else send()
    }
    val proposalContact = remember(estimate, state.clientsSummary) {
        com.example.domain.ProposalContact.from(estimate, state.clientsSummary.profiles.map { it.client })
    }

    val isAdmin = state.cloudSyncState.isAdmin
    var settingsExpanded by remember { mutableStateOf(false) }
    var showEditScopeDialog by remember { mutableStateOf(false) }
    var showClientPreviewDialog by remember { mutableStateOf(false) }
    var showConfirmClearScope by remember { mutableStateOf(false) }
    var showConfirmRemoveLogo by remember { mutableStateOf(false) }
    var zoomViewerPhotoId by remember { mutableStateOf<Long?>(null) }

    var companyText by remember { mutableStateOf(settings.contractorCompany) }
    var licenseFields by remember { mutableStateOf(settings.contractorLicenses) }
    var phoneText by remember { mutableStateOf(settings.contractorPhone) }
    var emailText by remember { mutableStateOf(settings.contractorEmail) }

    LaunchedEffect(settings.contractorCompany, settings.contractorLicenses, settings.contractorPhone, settings.contractorEmail) {
        if (companyText != settings.contractorCompany) companyText = settings.contractorCompany
        val currentClean = licenseFields.map { it.trim() }.filter { it.isNotBlank() }
        if (currentClean != settings.cleanLicenses) {
            licenseFields = settings.cleanLicenses
        }
        if (phoneText != settings.contractorPhone) phoneText = settings.contractorPhone
        if (emailText != settings.contractorEmail) emailText = settings.contractorEmail
    }

    val logoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.saveCompanyLogo(uri)
        }
    }

    val receiptImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.scanReceiptImage(uri)
        }
    }

    var pendingCameraCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraCaptureFile by remember { mutableStateOf<File?>(null) }

    val takeLogoPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingCameraCaptureUri
        val capturedFile = pendingCameraCaptureFile
        pendingCameraCaptureUri = null
        pendingCameraCaptureFile = null
        if (success && capturedUri != null) {
            viewModel.saveCompanyLogo(capturedUri)
        } else {
            runCatching { capturedFile?.delete() }
        }
    }

    fun launchCameraLogoCapture() {
        runCatching {
            val captureDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val tempFile = File(captureDir, "logo_capture_${UUID.randomUUID()}.jpg")
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile
            )
            pendingCameraCaptureFile = tempFile
            pendingCameraCaptureUri = contentUri
            takeLogoPhotoLauncher.launch(contentUri)
        }.onFailure {
            viewModel.notifyMessage("Camera unavailable on this device. Try uploading from Photos.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraLogoCapture()
        } else {
            viewModel.notifyMessage("Camera permission denied. You can still upload a logo from Photos.")
        }
    }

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

    val todayFormatted = remember {
        SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date())
    }

    Column(modifier = modifier.fillMaxSize()) {
    // Pinned above the list so it stays in view however far down the tab you are
    (state.proposalScopeAiState as? AiTaskState.Loading)?.let { writing ->
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            AiProgressPanel(
                label = "Writing client scope",
                state = writing,
                expectedSeconds = com.example.domain.AiProgress.SCOPE_WRITER_SECONDS,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state.receiptScanAiState !is AiTaskState.Idle) {
            item(key = "proposal_receipt_scan_status") {
                HomeReceiptScanStatusBanner(
                    receiptState = state.receiptScanAiState,
                    onDismissError = { viewModel.dismissReceiptError() }
                )
            }
        }

        // 1. Client Proposal View Mode Toggle ("Summary Total" vs. "Itemized Scope") + Print / Share / Preview
        item(key = "export_controls") {
            ProposalPreviewToolbarCard(
                summaryTotalMode = state.proposalGroupedView,
                hasEstimate = estimate != null,
                onSelectSummaryTotal = { viewModel.setProposalGrouped(true) },
                onSelectItemizedScope = { viewModel.setProposalGrouped(false) },
                onPrintPdf = guarded {
                    if (estimate != null) {
                        ProposalExporter.printProposalPdf(
                            context = context,
                            estimate = estimate,
                            calculation = calc,
                            settings = state.quoteSettings,
                            groupedView = state.proposalGroupedView,
                            changeOrdersSummary = state.changeOrdersSummary,
                            contact = proposalContact
                        )
                    }
                },
                onSharePdf = guarded {
                    if (estimate != null) {
                        ProposalExporter.shareProposalPdf(
                            context = context,
                            estimate = estimate,
                            calculation = calc,
                            settings = state.quoteSettings,
                            groupedView = state.proposalGroupedView,
                            changeOrdersSummary = state.changeOrdersSummary,
                            contact = proposalContact
                        ).onFailure { err ->
                            viewModel.notifyMessage("Unable to share PDF: ${err.localizedMessage ?: "try Print / Save PDF"}")
                        }
                    }
                },
                onOpenClientPreview = {
                    if (estimate != null) {
                        showClientPreviewDialog = true
                    }
                },
                onExportCsv = guarded {
                    val slug = (estimate?.projectTitle ?: "jobsite_quote")
                        .lowercase()
                        .replace(Regex("[^a-z0-9]+"), "_")
                        .trim('_')
                        .ifBlank { "jobsite_quote" }
                    csvExportLauncher.launch("${slug}_proposal.csv")
                }
            )
        }

        // 2. Pure Client-Facing Proposal Document Preview (Zero admin controls, edit buttons, or margin badges)
        item(key = "proposal_document") {
            ClientProposalDocumentCard(
                estimate = estimate,
                calculation = calc,
                settings = state.quoteSettings,
                changeOrdersSummary = state.changeOrdersSummary,
                summaryTotalMode = state.proposalGroupedView,
                todayFormatted = todayFormatted,
                hasValidLogo = hasValidLogo,
                contact = proposalContact
            )
        }

        // 3. Change Orders on Active Jobs (Crew submits requests; Admin reviews, prices & approves)
        estimate?.let { est ->
            val showChangeOrders = est.estimateStatus().isActiveJob ||
                (est.estimateStatus() == EstimateStatus.COMPLETED && state.activeJobChangeOrders.isNotEmpty())
            if (showChangeOrders) {
                item(key = "proposal_change_orders_card") {
                    ChangeOrdersCard(
                        estimateId = est.id,
                        summary = state.changeOrdersSummary,
                        settings = state.quoteSettings,
                        priceBook = state.priceBook,
                        isAdmin = isAdmin,
                        allowCreateAndEdit = est.estimateStatus().isActiveJob,
                        crewCostPerHour = viewModel.crewCostPerHour.collectAsState().value,
                        testTagPrefix = "proposal",
                        jobPhotos = state.projectPhotos,
                        currentUserId = state.cloudSyncState.currentUserId,
                        onOpenPhoto = { photo -> zoomViewerPhotoId = photo.id },
                        onCreateChangeOrder = { title, reason, items, status, photoIds ->
                            viewModel.createChangeOrder(est.id, title, reason, items, status, photoIds)
                        },
                        onUpdateChangeOrder = { co, title, reason, items, status, photoIds ->
                            viewModel.updateChangeOrder(co, title, reason, items, status, photoIds)
                        },
                        onToggleStatus = { co, newStatus ->
                            viewModel.toggleChangeOrderStatus(co, newStatus)
                        },
                        onDeleteChangeOrder = { co ->
                            viewModel.deleteChangeOrder(co)
                        }
                    )
                }
            }
        }

        // 4. Internal Admin & Company Controls (Strictly hidden from Crew Members)
        if (isAdmin) {
        item(key = "internal_controls_divider") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.proposal_internal_controls_header),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Prominent Quote-to-Job Lifecycle CTA ("Mark Quote Won -> Start Job")
        estimate?.let { est ->
            item(key = "proposal_convert_to_active_job_banner") {
                ConvertQuoteToJobBannerCard(
                    estimate = est,
                    calculation = calc,
                    isAdmin = true,
                    isSyncedToCompanyJobs = est.id in state.cloudSyncState.syncedActiveJobEstimateIds,
                    testTagPrefix = "proposal",
                    onConvertQuoteToActiveJob = {
                        viewModel.convertQuoteToActiveJob(est.id)
                    },
                    onMarkProposalSent = {
                        viewModel.updateEstimateStatus(est.id, EstimateStatus.PROPOSAL_SENT)
                    },
                    onMarkCompleted = {
                        viewModel.updateEstimateStatus(est.id, EstimateStatus.COMPLETED)
                    },
                    onOpenFieldScope = {
                        viewModel.jumpToFieldScopeSummary()
                    }
                )
            }
        }

        // Company & Team Workspace Settings Card (Admin-only)
        item(key = "company_team_settings") {
            CompanyTeamCard(
                syncState = state.cloudSyncState,
                onCopyInviteCode = { code -> viewModel.notifyMessage("Copied invite code: $code") },
                onRegenerateInviteCode = { viewModel.regenerateCompanyInviteCode() },
                onUpdateMemberRole = { member, role -> viewModel.updateCompanyMemberRole(member, role) },
                onRemoveMember = { member -> viewModel.removeCompanyMember(member) }
            )
        }

        // Contractor Info & Proposal Header Card (Collapsible, Admin-only)
        item(key = "contractor_header_settings") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.testTag("proposal_contractor_header_card")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { settingsExpanded = !settingsExpanded }
                            .padding(16.dp)
                            .testTag("proposal_contractor_header_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Business,
                                contentDescription = "Contractor info and proposal header",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.proposal_rates_settings),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    InfoTip(HelpTopics.ProposalHeader)
                                }
                                val contractorSubtitle = buildList {
                                    settings.contractorCompany.trim().takeIf { it.isNotBlank() }?.let { add(it) }
                                    if (hasValidLogo) add("Logo set")
                                    val licCount = settings.cleanLicenses.size
                                    if (licCount > 0) add("$licCount license${if (licCount == 1) "" else "s"}")
                                }.joinToString(" • ").ifBlank {
                                    "Company logo, contact details & license numbers"
                                }
                                Text(
                                    text = contractorSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = if (settingsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (settingsExpanded) "Collapse contractor info" else "Expand contractor info"
                        )
                    }

                    AnimatedVisibility(visible = settingsExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Company Logo Upload / Camera Capture Card
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(58.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (hasValidLogo) Color.White else MaterialTheme.colorScheme.surface)
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outlineVariant,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .padding(4.dp)
                                        ) {
                                            if (hasValidLogo) {
                                                AsyncImage(
                                                    model = File(settings.contractorLogoPath),
                                                    contentDescription = "Company logo preview",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .testTag("settings_company_logo_preview")
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.Business,
                                                    contentDescription = "No company logo",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(26.dp)
                                                )
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Company Logo",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                InfoTip(HelpTopics.CompanyLogo)
                                            }
                                            Text(
                                                text = if (hasValidLogo) {
                                                    "Embedded in proposal preview, PDF header, and CSV export."
                                                } else {
                                                    "Upload or photograph your company logo to brand client proposals."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (hasValidLogo) {
                                            IconButton(
                                                onClick = { showConfirmRemoveLogo = true },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("remove_company_logo_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove company logo",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                logoPickerLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("upload_company_logo_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PhotoLibrary,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (hasValidLogo) "Change" else "Upload")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val granted = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.CAMERA
                                                ) == PackageManager.PERMISSION_GRANTED
                                                if (granted) {
                                                    launchCameraLogoCapture()
                                                } else {
                                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("capture_company_logo_camera_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CameraAlt,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Camera")
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = companyText,
                                onValueChange = {
                                    companyText = it
                                    viewModel.updateSettings(settings.copy(contractorCompany = it))
                                },
                                label = { Text("Company Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = phoneText,
                                    onValueChange = {
                                        phoneText = it
                                        viewModel.updateSettings(settings.copy(contractorPhone = it))
                                    },
                                    label = { Text("Phone") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = emailText,
                                    onValueChange = {
                                        emailText = it
                                        viewModel.updateSettings(settings.copy(contractorEmail = it))
                                    },
                                    label = { Text("Email") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.2f)
                                )
                            }

                            // Multiple License Numbers
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "License Numbers (${settings.cleanLicenses.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = {
                                        licenseFields = licenseFields + ""
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("add_license_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add License #")
                                }
                            }

                            if (licenseFields.isEmpty()) {
                                Text(
                                    text = "No license numbers added. Tap \"Add License #\" to display contractor licenses on proposals.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    licenseFields.forEachIndexed { index, licValue ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = licValue,
                                                onValueChange = { next ->
                                                    val updated = licenseFields.toMutableList().apply {
                                                        this[index] = next
                                                    }
                                                    licenseFields = updated
                                                    viewModel.updateSettings(
                                                        settings.copy(
                                                            contractorLicenses = updated.map { it.trim() }.filter { it.isNotBlank() }
                                                        )
                                                    )
                                                },
                                                label = { Text("License #${index + 1}") },
                                                placeholder = { Text("e.g., GC #40892 or Elec #EC-1234") },
                                                singleLine = true,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("contractor_license_input_$index")
                                            )
                                            IconButton(
                                                onClick = {
                                                    val updated = licenseFields.toMutableList().apply {
                                                        removeAt(index)
                                                    }
                                                    licenseFields = updated
                                                    viewModel.updateSettings(
                                                        settings.copy(
                                                            contractorLicenses = updated.map { it.trim() }.filter { it.isNotBlank() }
                                                        )
                                                    )
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("remove_license_button_$index")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove license #${index + 1}",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. AI Detailed Scope Writer Card
        item(key = "ai_proposal_scope_writer") {
            val scopeAiState = state.proposalScopeAiState
            val isGenerating = scopeAiState is AiTaskState.Loading
            val hasDetailedScope = !estimate?.proposalScopeNarrative.isNullOrBlank()

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "AI Proposal Scope Writer",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoTip(HelpTopics.AiProposalWriter)
                            }
                            Text(
                                text = "Rewords your field notes into a phased, client-ready Scope of Work (fills in prep, protection, schedule, and exclusions). It describes the work — it never lists your line items or changes prices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (scopeStale && !isGenerating) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Scope is out of date. Line items changed after it was written, so it may promise or exclude the wrong things.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Button(onClick = { viewModel.generateDetailedProposalScope() }) {
                                    Text("Redo scope")
                                }
                            }
                        }
                    }

                    if (scopeAiState is AiTaskState.Error) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = scopeAiState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.dismissProposalScopeError() },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss error",
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { viewModel.generateDetailedProposalScope() },
                            enabled = estimate != null && !isGenerating,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("arrange_proposal_scope_ai_button")
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = scopeAiState.statusMessage,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (hasDetailedScope) "Regenerate Scope" else "Arrange Detailed Scope",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (hasDetailedScope && !isGenerating) {
                            OutlinedButton(
                                onClick = { showEditScopeDialog = true },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("edit_proposal_scope_button")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit scope text", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit")
                            }
                            IconButton(
                                onClick = { showConfirmClearScope = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("clear_proposal_scope_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Clear detailed scope",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // Client Line-Item Visibility (Show / Hide specific internal items into grouped packages in Itemized Scope)
        item(key = "line_item_visibility") {
            ProposalLineVisibilityCard(
                calculation = calc,
                groupedViewActive = state.proposalGroupedView,
                onToggleItemVisibility = { item -> viewModel.toggleLineItemProposalVisibility(item) },
                onShowAll = { viewModel.setAllLineItemsProposalVisibility(hidden = false) },
                onHideAll = { viewModel.setAllLineItemsProposalVisibility(hidden = true) }
            )
        }

        // Internal Job Receipts & Actual Spend Tracker (excluded from client PDF & CSV exports)
        if (estimate != null) {
            item(key = "proposal_internal_job_receipts") {
                JobReceiptsCard(
                    estimateId = estimate.id,
                    receipts = state.activeJobReceipts,
                    balance = state.materialBalance,
                    isAdmin = state.cloudSyncState.isAdmin,
                    isOnline = state.priceBookSync.isOnline,
                    cloudSyncState = state.cloudSyncState,
                    onScanReceipt = {
                        if (!state.priceBookSync.isOnline) {
                            viewModel.notifyMessage("You're offline. Connect to scan receipts with AI, or tap Add Manual.")
                        } else {
                            receiptImagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    },
                    onAddManualReceipt = { vendor, date, total, notes ->
                        viewModel.logManualJobReceipt(
                            estimateId = estimate.id,
                            vendorName = vendor,
                            receiptDate = date,
                            totalAmount = total,
                            notes = notes
                        )
                    },
                    onDeleteReceipt = { receiptId ->
                        viewModel.deleteJobReceipt(receiptId)
                    }
                )
            }
        }
        } // end if (isAdmin)

        item { Spacer(Modifier.height(16.dp)) }
    }
    }

    pendingExport?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingExport = null },
            title = { Text("Scope is out of date") },
            text = {
                Text("Line items changed after the Scope of Work was written. It may list work as included or excluded that doesn't match the price. Redo the scope first?")
            },
            confirmButton = {
                Button(onClick = {
                    pendingExport = null
                    viewModel.generateDetailedProposalScope()
                }) { Text("Redo scope") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingExport = null
                    action()
                }) { Text("Send anyway") }
            }
        )
    }

    if (showEditScopeDialog && estimate != null) {
        EditProposalScopeDialog(
            initialText = com.example.domain.ScopeFreshness.strip(estimate.proposalScopeNarrative),
            onDismiss = { showEditScopeDialog = false },
            onSave = { updated ->
                viewModel.updateProposalScopeNarrative(updated)
                showEditScopeDialog = false
            }
        )
    }

    if (showClientPreviewDialog && estimate != null) {
        ClientPresentationPreviewDialog(
            estimate = estimate,
            calculation = calc,
            settings = state.quoteSettings,
            changeOrdersSummary = state.changeOrdersSummary,
            summaryTotalMode = state.proposalGroupedView,
            todayFormatted = todayFormatted,
            hasValidLogo = hasValidLogo,
            onSelectSummaryTotal = { viewModel.setProposalGrouped(true) },
            onSelectItemizedScope = { viewModel.setProposalGrouped(false) },
            onPrintPdf = guarded {
                ProposalExporter.printProposalPdf(
                    context = context,
                    estimate = estimate,
                    calculation = calc,
                    settings = state.quoteSettings,
                    groupedView = state.proposalGroupedView,
                    changeOrdersSummary = state.changeOrdersSummary,
                    contact = proposalContact
                )
            },
            onSharePdf = guarded {
                ProposalExporter.shareProposalPdf(
                    context = context,
                    estimate = estimate,
                    calculation = calc,
                    settings = state.quoteSettings,
                    groupedView = state.proposalGroupedView,
                    changeOrdersSummary = state.changeOrdersSummary,
                    contact = proposalContact
                ).onFailure { err ->
                    viewModel.notifyMessage("Unable to share PDF: ${err.localizedMessage ?: "try Print / Save PDF"}")
                }
            },
            onDismiss = { showClientPreviewDialog = false },
            contact = proposalContact,
            scopeWriterState = state.proposalScopeAiState
        )
    }

    if (showConfirmClearScope) {
        val jobTitle = estimate?.projectTitle?.ifBlank { "this proposal" } ?: "this proposal"
        DeleteConfirmationDialog(
            entityLabel = "Proposal Scope",
            itemName = "$jobTitle — Detailed Scope Narrative",
            consequenceDetail = "This clears the custom scope narrative from the client proposal.",
            confirmButtonLabel = "Clear Scope",
            testTagPrefix = "proposal_scope",
            onConfirm = {
                showConfirmClearScope = false
                viewModel.clearProposalScopeNarrative()
            },
            onDismiss = { showConfirmClearScope = false }
        )
    }

    if (showConfirmRemoveLogo) {
        DeleteConfirmationDialog(
            entityLabel = "Company Logo",
            itemName = settings.contractorCompany.ifBlank { "Company Proposal Logo" },
            consequenceDetail = "The logo will be removed from future proposal previews and PDF exports.",
            confirmButtonLabel = "Remove Logo",
            testTagPrefix = "company_logo",
            onConfirm = {
                showConfirmRemoveLogo = false
                viewModel.removeCompanyLogo()
            },
            onDismiss = { showConfirmRemoveLogo = false }
        )
    }

    zoomViewerPhotoId?.let { activePhotoId ->
        FullScreenZoomablePhotoDialog(
            photos = state.projectPhotos,
            initialPhotoId = activePhotoId,
            onUpdatePhoto = { photo, category, caption ->
                viewModel.updateProjectPhoto(photo, category, caption)
            },
            onDeletePhoto = if (isAdmin) {
                { photo ->
                    viewModel.deleteProjectPhoto(photo)
                    if (state.projectPhotos.size <= 1) {
                        zoomViewerPhotoId = null
                    }
                }
            } else {
                null
            },
            onRetryUpload = { photo -> viewModel.retryProjectPhotoUpload(photo) },
            onDismiss = { zoomViewerPhotoId = null }
        )
    }
}

@Composable
private fun EditProposalScopeDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draftText by remember(initialText) { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Detailed Scope of Work") },
        text = {
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it },
                label = { Text("Proposal Scope Narrative") },
                minLines = 10,
                maxLines = 18,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_proposal_scope_text_field")
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(draftText) },
                modifier = Modifier.testTag("save_proposal_scope_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

