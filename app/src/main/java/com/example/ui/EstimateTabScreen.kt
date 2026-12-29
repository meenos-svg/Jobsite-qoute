package com.example.ui

import com.example.domain.DeckCheckResult

import com.example.data.LaborEntryEntity
import com.example.data.EstimateEntity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import com.example.domain.BidGuard
import com.example.domain.InvoicePdfExporter
import com.example.domain.DuplicateLineItemChecker
import android.content.Intent
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import com.example.data.ProjectPhotoCategory
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.BarcodeScanDestination
import com.example.data.ConfidenceLevel
import com.example.data.ConstructionCategories
import com.example.data.EstimateLineItemEntity
import com.example.data.GooglePrices
import com.example.data.EstimateStatus
import com.example.data.EstimateTemplateEntity
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.ScopeStatus
import com.example.domain.CalculatedLineItem
import com.example.domain.EstimateCalculator
import com.example.domain.EstimateTemplateSummary
import com.example.domain.OldPrices
import com.example.domain.QuoteLookup
import com.example.domain.StoreNumbers
import com.example.domain.JobActuals
import com.example.domain.LaborCheck
import com.example.domain.LaborReason
import com.example.domain.PriceBookMatcher
import com.example.domain.ProjectPhotoGalleryOrganizer
import com.example.domain.TemplateApplyMode
import com.example.domain.WeatherDelaySeverity
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    onJumpToPriceBook: () -> Unit,
    onJumpToProposal: () -> Unit,
    onOpenDailyLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeEstimate = state.activeEstimate
    val photos = remember(activeEstimate?.photoPathsSerialized) {
        activeEstimate?.photoPaths().orEmpty()
    }

    // Local draft header state synced when switching estimates
    var clientName by remember(activeEstimate?.id) { mutableStateOf(activeEstimate?.clientName.orEmpty()) }
    var jobAddress by remember(activeEstimate?.id) { mutableStateOf(activeEstimate?.jobAddress.orEmpty()) }
    var projectTitle by remember(activeEstimate?.id) { mutableStateOf(activeEstimate?.projectTitle.orEmpty()) }
    var scopeNotes by remember(activeEstimate?.id) { mutableStateOf(activeEstimate?.scopeNotes.orEmpty()) }

    LaunchedEffect(activeEstimate?.id, activeEstimate?.clientId) {
        activeEstimate?.let {
            clientName = it.clientName
            jobAddress = it.jobAddress
            projectTitle = it.projectTitle
            scopeNotes = it.scopeNotes
        }
    }

    LaunchedEffect(activeEstimate?.projectTitle) {
        val persistedTitle = activeEstimate?.projectTitle ?: return@LaunchedEffect
        val localTrimmed = projectTitle.trim()
        val isLocalGeneric = localTrimmed.isEmpty() ||
            localTrimmed.equals("New Field Walkthrough", ignoreCase = true) ||
            localTrimmed.equals("Untitled Estimate", ignoreCase = true)
        if (persistedTitle != projectTitle && isLocalGeneric && persistedTitle.isNotBlank()) {
            projectTitle = persistedTitle
        }
    }

    LaunchedEffect(activeEstimate?.scopeNotes) {
        val persistedNotes = activeEstimate?.scopeNotes ?: return@LaunchedEffect
        if (persistedNotes != scopeNotes && persistedNotes.length > scopeNotes.length) {
            scopeNotes = persistedNotes
        }
    }

    // Automatically check live 7-day forecast when an exterior project has a valid address
    LaunchedEffect(
        activeEstimate?.id,
        activeEstimate?.jobAddress,
        state.exteriorScope.hasExteriorTasks,
        state.priceBookSync.isOnline
    ) {
        val addr = activeEstimate?.jobAddress?.trim().orEmpty()
        if (addr.length >= 5 &&
            state.exteriorScope.hasExteriorTasks &&
            state.priceBookSync.isOnline &&
            state.weatherUiState is WeatherUiState.Idle
        ) {
            delay(900L)
            viewModel.checkProjectWeather(forceRefresh = false)
        }
    }

    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val isAdmin = state.cloudSyncState.isAdmin
    val defaultSection = if (isAdmin) EstimateWorkspaceSection.QUOTE else EstimateWorkspaceSection.SCOPE
    var activeSection by remember { mutableStateOf(defaultSection) }
    var editingLineItem by remember { mutableStateOf<EstimateLineItemEntity?>(null) }
    var showAddLineDialog by remember { mutableStateOf(false) }
    var pendingDuplicateAdd by remember { mutableStateOf<PendingDuplicateAdd?>(null) }
    val notDuplicatePairs by viewModel.notDuplicatePairs.collectAsState()
    val duplicateFlags = remember(state.lineItems, notDuplicatePairs) {
        DuplicateLineItemChecker.flags(state.lineItems, notDuplicatePairs)
    }
    val notFromLowes = remember(state.lineItems, state.priceBook) {
        OldPrices.notFromLowes(state.lineItems, state.priceBook, System.currentTimeMillis())
    }
    val googlePriceMarks by viewModel.googlePriceMarks.collectAsState()
    val oldPriceDates = remember(state.lineItems, state.priceBook, googlePriceMarks) {
        OldPrices.datesOfOld(state.lineItems, state.priceBook, System.currentTimeMillis(), googlePriceMarks)
    }
    val toLookUp = remember(state.lineItems, state.priceBook, googlePriceMarks) {
        QuoteLookup.wanted(state.lineItems, state.priceBook, googlePriceMarks, System.currentTimeMillis()).size
    }
    var showClientPickerMenu by remember { mutableStateOf(false) }
    var showTemplatesLibrary by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var editingTemplate by remember { mutableStateOf<EstimateTemplateEntity?>(null) }
    var pendingApplyTemplate by remember { mutableStateOf<EstimateTemplateSummary?>(null) }
    var addPhotoTarget by remember { mutableStateOf<PhotoAttachmentTarget?>(null) }
    var zoomViewerPhotoId by remember { mutableStateOf<Long?>(null) }
    var showJobExtras by rememberSaveable(activeEstimate?.id) { mutableStateOf(false) }
    var showFieldGuide by rememberSaveable { mutableStateOf(false) }
    var showAiEstimateSheet by rememberSaveable { mutableStateOf(false) }
    val laborEntries by viewModel.laborEntries.collectAsState()
    val laborReasons by viewModel.laborReasons.collectAsState()
    val changeOrders by viewModel.changeOrders.collectAsState()
    val savedInvoices by viewModel.invoices.collectAsState()
    val fieldHoursAlert = rememberHoursAlerts(remember(state.activeEstimate) { listOfNotNull(state.activeEstimate) }, viewModel).firstOrNull()
    var laborWrapUpEntry by remember { mutableStateOf<LaborEntryEntity?>(null) }
    var showRefineQuote by rememberSaveable { mutableStateOf(false) }
    val deckCheck by viewModel.deckCheck.collectAsState()
    LowesFindHost(viewModel)
    QuoteLookupHost(viewModel)
    var laborPunchEditing by remember { mutableStateOf<LaborEntryEntity?>(null) }
    var laborPunchNew by remember { mutableStateOf(false) }
    val crewCostPerHour by viewModel.crewCostPerHour.collectAsState()
    // Clock reminders need notification permission on Android 13+; asked the first time a clock starts.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    // Sent and won quotes are locked; an admin's "Unlock to edit" lifts it for this one quote.
    val unlockedQuoteId by viewModel.unlockedQuoteId.collectAsState()
    val isLockedStatus = activeEstimate?.isQuoteLocked == true
    // Closed out = locked on purpose until an admin reopens it (any status, including drafts)
    val isClosedOut = activeEstimate?.isClosedOut == true
    val isSentLocked = (isLockedStatus && unlockedQuoteId != activeEstimate.id) || isClosedOut
    val canChangeStatus = isAdmin && !isClosedOut
    val canEditDetails = isAdmin && !isSentLocked
    var showProjectDetails by rememberSaveable { mutableStateOf(false) }
    var showWalkThrough by rememberSaveable { mutableStateOf(false) }
    var walkAfterDetailsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var showWeatherDetails by rememberSaveable { mutableStateOf(false) }
    val pendingDetailsEstimateId by viewModel.pendingProjectDetailsEstimateId.collectAsState()
    LaunchedEffect(pendingDetailsEstimateId, activeEstimate?.id) {
        val pending = pendingDetailsEstimateId
        if (pending != null && pending == activeEstimate?.id) {
            showProjectDetails = true
            walkAfterDetailsFor = pending
            viewModel.consumePendingProjectDetails()
        }
    }
    // A new estimate goes from the client's name straight to the walk-through
    LaunchedEffect(showProjectDetails, walkAfterDetailsFor) {
        if (!showProjectDetails && walkAfterDetailsFor != null) {
            if (walkAfterDetailsFor == activeEstimate?.id && canEditDetails) showWalkThrough = true
            walkAfterDetailsFor = null
        }
    }
    val isEditingSentEstimate = isLockedStatus && !isSentLocked
    // Keep extras open while an AI scope job or receipt scan is running/awaiting review so progress, errors and new receipts stay visible
    val jobExtrasExpanded = showJobExtras ||
        state.scopeAiState !is AiTaskState.Idle ||
        state.scopeModifyAiState !is AiTaskState.Idle ||
        state.pendingScopeModification != null ||
        state.receiptScanAiState !is AiTaskState.Idle

    // Mirrors the item order of the QUOTE section below; keep in sync if items are added/reordered there.
    fun quoteExtrasHeaderIndex(): Int {
        var index = 0
        if (state.receiptScanAiState !is AiTaskState.Idle) index++
        val weather = state.weatherUiState as? WeatherUiState.Loaded
        if (weather != null && weather.assessment.overallRisk != WeatherDelaySeverity.CLEAR) index++
        if (isSentLocked) {
            index += 2 // sent-lock banner + read-only totals
        } else {
            if (isEditingSentEstimate) index++ // "editing a sent estimate" notice
            index++ // price book sync / unpriced alerts
        }
        index++ // line items header
        index += when {
            state.calculation.lines.isNotEmpty() && !isSentLocked -> state.calculation.lines.size + 1 // + quick actions
            state.calculation.lines.isNotEmpty() -> state.calculation.lines.size
            !isSentLocked -> 1 // empty quick-start grid
            else -> 0
        }
        if (isAdmin && !isSentLocked) index++ // rates, markups & tax
        if (activeEstimate != null) index++ // quote-to-job banner
        return index
    }

    LaunchedEffect(isAdmin) {
        if (!isAdmin && (activeSection == EstimateWorkspaceSection.QUOTE || activeSection == EstimateWorkspaceSection.INVOICE)) {
            activeSection = EstimateWorkspaceSection.SCOPE
        }
    }

    BackHandler(enabled = activeSection != defaultSection) {
        activeSection = defaultSection
    }

    LaunchedEffect(viewModel) {
        viewModel.openScopeSectionEvents.collect {
            activeSection = EstimateWorkspaceSection.SCOPE
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(viewModel, isAdmin) {
        viewModel.openQuoteSectionEvents.collect {
            if (isAdmin) {
                activeSection = EstimateWorkspaceSection.QUOTE
                listState.scrollToItem(0)
            }
        }
    }

    val materialListPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importMaterialListPdf(uri)
    }

    val requestCameraForReceiptScan = rememberReceiptScanner(state.priceBookSync.isOnline, viewModel)

    val legacyOnlyPhotoCount = remember(photos, state.projectPhotos) {
        photos.count { legacyPath -> state.projectPhotos.none { it.filePath == legacyPath } }
    }
    val unifiedPhotoCount = state.projectPhotos.size + legacyOnlyPhotoCount
    val fieldCaptureCount = unifiedPhotoCount + state.voiceMemos.size + state.quickNotes.size
    val loadedWeather = state.weatherUiState as? WeatherUiState.Loaded

    Column(modifier = modifier.fillMaxSize()) {
        // Compact Sticky Active Job Header + Section Switcher (Quote | Scope | Field | Invoice)
        EstimateWorkspaceHeaderBar(
            projectTitle = projectTitle,
            clientName = clientName,
            jobAddress = jobAddress,
            status = activeEstimate?.estimateStatus() ?: EstimateStatus.DRAFT,
            scopeStatus = activeEstimate?.scopeStatusEnum() ?: ScopeStatus.DRAFT,
            lastUpdatedByName = activeEstimate?.lastUpdatedByName.orEmpty(),
            updatedAtMs = activeEstimate?.updatedAt ?: 0L,
            activeSection = activeSection,
            lineItemCount = state.calculation.lines.size,
            fieldCaptureCount = fieldCaptureCount,
            onSelectSection = { nextSection ->
                activeSection = nextSection
                coroutineScope.launch { listState.scrollToItem(0) }
            },
            onUpdateStatus = { newStatus ->
                activeEstimate?.let { viewModel.updateEstimateStatus(it.id, newStatus) }
            },
            onUpdateScopeStatus = { newScopeStatus ->
                activeEstimate?.let { viewModel.updateEstimateScopeStatus(it.id, newScopeStatus) }
            },
            onTapEditDetails = { showProjectDetails = true },
            isAdmin = isAdmin,
            photoCount = state.projectPhotos.size,
            onAddJobPhoto = { addPhotoTarget = PhotoAttachmentTarget() }
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (state.receiptScanAiState !is AiTaskState.Idle) {
                    item(key = "home_receipt_scan_status") {
                        HomeReceiptScanStatusBanner(
                            receiptState = state.receiptScanAiState,
                            onDismissError = { viewModel.dismissReceiptError() }
                        )
                    }
                }

                when (activeSection) {
                    EstimateWorkspaceSection.QUOTE -> {
                        // Contextual Weather Alert Strip (only shown when rain/temp risk is detected)
                        if (loadedWeather != null && loadedWeather.assessment.overallRisk != WeatherDelaySeverity.CLEAR) {
                            item(key = "quote_weather_alert_strip") {
                                WeatherRiskCompactStrip(
                                    weatherState = loadedWeather,
                                    onViewForecast = { showWeatherDetails = true }
                                )
                            }
                        }

                        if (isClosedOut) {
                            item(key = "closed_out_banner") {
                                ClosedOutEstimateBanner(
                                    canReopen = isAdmin,
                                    onReopen = { viewModel.setEstimateClosedOut(activeEstimate.id, false) },
                                    onStartNewEstimate = { viewModel.createNewEstimate() }
                                )
                            }
                            item(key = "sent_estimate_totals") {
                                SentEstimateTotalsCard(calculation = state.calculation)
                            }
                        } else if (isSentLocked) {
                            item(key = "sent_estimate_locked_banner") {
                                SentEstimateLockedBanner(
                                    status = activeEstimate.estimateStatus(),
                                    onStartNewEstimate = { viewModel.createNewEstimate() },
                                    onUnlock = if (isAdmin) {
                                        { viewModel.unlockQuote(activeEstimate.id) }
                                    } else null
                                )
                            }
                            item(key = "sent_estimate_totals") {
                                SentEstimateTotalsCard(calculation = state.calculation)
                            }
                        }
                        if (isEditingSentEstimate) {
                            item(key = "sent_estimate_editing_notice") {
                                SentEstimateEditingNotice(
                                    status = activeEstimate.estimateStatus(),
                                    onLockAgain = { viewModel.lockQuoteAgain() }
                                )
                            }
                        }

                        // Price Book Sync + Unpriced Alerts
                        if (!isSentLocked) item(key = "quote_rates_and_sync") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PriceBookSyncCompactBanner(
                                    sync = state.priceBookSync,
                                    onClick = onJumpToPriceBook
                                )

                                val noPrice = remember(state.lineItems) { state.lineItems.filter { OldPrices.missing(it) != null }.map { it.itemName } }
                                if (noPrice.isNotEmpty()) {
                                    Surface(
                                        onClick = onJumpToPriceBook,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.WarningAmber,
                                                contentDescription = "Unpriced items",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "No price on ${noPrice.take(3).joinToString(", ")}${if (noPrice.size > 3) " and ${noPrice.size - 3} more" else ""}. " +
                                                    "Type it on the item, or tap to look it up in the Price Book.",
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = "Open Price Book",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Explicit Scope Line Items Header with "+ Add Item" & Inline Scan Controls (replaces floating FAB)
                        item(key = "line_items_section_title") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${stringResource(R.string.estimate_line_items_title)} (${state.calculation.lines.size})",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            InfoTip(HelpTopics.LineItems)
                                        }
                                        Text(
                                            text = if (isSentLocked) "Locked • unlock above to edit" else "Tap any item to edit inline",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!isSentLocked && duplicateFlags.isNotEmpty()) {
                                            Text(
                                                text = "${duplicateFlags.size} items may be duplicates. Look for the Duplicate? tag.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.testTag("duplicate_flags_summary")
                                            )
                                        }
                                        TextButton(
                                            onClick = { showFieldGuide = !showFieldGuide },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("line_item_field_guide_toggle")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (showFieldGuide) "Hide field guide" else "What do these fields mean?",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (!isSentLocked) Button(
                                        onClick = { showAddLineDialog = true },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        shape = MaterialTheme.shapes.medium,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("estimate_add_item_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.estimate_add_item_button),
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                if (showFieldGuide) {
                                    LineItemFieldGuide()
                                }

                                if (isAdmin && !isSentLocked) {
                                    Button(
                                        onClick = { showWalkThrough = true },
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .testTag("quote_walk_through_button")
                                    ) {
                                        Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Walk-through • room by room", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = { showAiEstimateSheet = true },
                                        enabled = state.scopeAiState !is AiTaskState.Loading,
                                        shape = MaterialTheme.shapes.medium,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .testTag("quote_ai_estimate_button")
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("AI Estimate • describe or photograph the job", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (state.lineItems.isNotEmpty()) {
                                        Button(
                                            onClick = { activeEstimate?.let { viewModel.lookUpQuote(it.id) } },
                                            enabled = toLookUp > 0,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 52.dp)
                                                .testTag("quote_look_up_all_button")
                                        ) {
                                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                if (toLookUp > 0) "Find item numbers and prices ($toLookUp)" else "Item numbers and prices are set",
                                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                showRefineQuote = true
                                                viewModel.refineQuoteWithAi()
                                            },
                                            enabled = state.scopeModifyAiState !is AiTaskState.Loading,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("quote_refine_ai_button")
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Refine quote with AI • checks all notes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.runDeckCheck() },
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("quote_deck_check_button")
                                        ) {
                                            Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Check quote • app rules, no AI", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    val isScanningReceipt = state.receiptScanAiState is AiTaskState.Loading
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                viewModel.openBarcodeScanner(BarcodeScanDestination.ESTIMATE_PREFERRED)
                                            },
                                            shape = MaterialTheme.shapes.medium,
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("quote_inline_scan_barcode_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.QrCodeScanner,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.estimate_inline_scan_barcode),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        FilledTonalButton(
                                            onClick = { requestCameraForReceiptScan() },
                                            enabled = !isScanningReceipt,
                                            shape = MaterialTheme.shapes.medium,
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("quote_inline_scan_receipt_button")
                                        ) {
                                            if (isScanningReceipt) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.estimate_inline_scan_receipt),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    // Supplier material list / quote PDF (e.g. Lowe's) -> staged line items
                                    val aiBusy = state.scopeAiState is AiTaskState.Loading
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = { materialListPdfLauncher.launch(arrayOf("application/pdf")) },
                                            enabled = !aiBusy,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("quote_import_material_pdf_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PictureAsPdf,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Import Lowe's list (PDF)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        InfoTip(HelpTopics.MaterialListPdf)
                                    }
                                    when (val aiState = state.scopeAiState) {
                                        is AiTaskState.Loading -> AiProgressPanel(
                                            label = "AI Estimate",
                                            state = aiState,
                                            expectedSeconds = com.example.domain.AiProgress.ESTIMATE_SECONDS
                                        )
                                        is AiTaskState.Error -> Surface(
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = aiState.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(onClick = { viewModel.dismissScopeError() }) { Text("OK") }
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }

                        if (state.calculation.lines.isEmpty() && !isSentLocked) {
                            // Guided 2x2 Quick-Start Grid for empty estimates
                            item(key = "empty_quick_start") {
                                EstimateQuickStartGrid(
                                    templateCount = state.estimateTemplates.size,
                                    onOpenTemplates = { showTemplatesLibrary = true },
                                    onOpenAiTakeoff = { showAiEstimateSheet = true },
                                    onOpenBarcodeScanner = {
                                        viewModel.openBarcodeScanner(BarcodeScanDestination.ESTIMATE_PREFERRED)
                                    },
                                    onAddManualItem = { showAddLineDialog = true }
                                )
                            }
                        }

                        if (state.calculation.lines.isNotEmpty()) {
                            items(state.calculation.lines, key = { it.item.id }) { calcLine ->
                                val itemPhotos = remember(state.projectPhotos, calcLine.item.id) {
                                    ProjectPhotoGalleryOrganizer.photosForLineItem(
                                        state.projectPhotos,
                                        calcLine.item.id
                                    )
                                }
                                if (isSentLocked) {
                                    ReadOnlyLineItemCard(calcLine = calcLine, laborReason = laborReasons[calcLine.item.id])
                                } else EditableLineItemCard(
                                    calcLine = calcLine,
                                    hourlyRate = state.calculation.effectiveHourlyRate.toDouble(),
                                    isAdmin = isAdmin,
                                    laborReason = laborReasons[calcLine.item.id],
                                    duplicateFlag = duplicateFlags[calcLine.item.id],
                                    priceNotFromLowes = notFromLowes[calcLine.item.id],
                                    oldPriceDate = oldPriceDates[calcLine.item.id],
                                    googlePriceDate = GooglePrices.dateOf(calcLine.item, googlePriceMarks),
                                    onNotDuplicate = { others -> viewModel.markNotDuplicate(calcLine.item, others) },
                                    attachedPhotos = itemPhotos,
                                    onAddPhoto = {
                                        addPhotoTarget = PhotoAttachmentTarget(
                                            lineItemId = calcLine.item.id,
                                            lineItemName = calcLine.item.itemName
                                        )
                                    },
                                    onOpenPhoto = { photo -> zoomViewerPhotoId = photo.id },
                                    onUpdateNumbers = { qty, waste, unitCost, laborHrs ->
                                        viewModel.updateLineItemNumbers(
                                            item = calcLine.item,
                                            qty = qty,
                                            wastePct = waste,
                                            unitCost = unitCost,
                                            laborHours = laborHrs
                                        )
                                    },
                                    onChangeUnit = { newUnit ->
                                        viewModel.updateLineItemDetails(calcLine.item.copy(unit = newUnit))
                                    },
                                    onEditDetails = { editingLineItem = calcLine.item },
                                    onFindAtLowes = { viewModel.findLowesNumber(calcLine.item) },
                                    onDelete = { viewModel.deleteLineItem(calcLine.item.id) }
                                )
                            }
                        }

                        // Compact 1-Tap Quick Action Strip below Line Items
                        if (state.calculation.lines.isNotEmpty() && !isSentLocked) {
                            item(key = "quote_quick_actions") {
                                QuoteQuickActionStrip(
                                    canSaveTemplate = state.lineItems.isNotEmpty(),
                                    onAddManualItem = { showAddLineDialog = true },
                                    onOpenTemplates = { showTemplatesLibrary = true },
                                    onScanLabel = {
                                        viewModel.openBarcodeScanner(BarcodeScanDestination.ESTIMATE_PREFERRED)
                                    },
                                    onSaveAsTemplate = {
                                        editingTemplate = null
                                        showSaveTemplateDialog = true
                                    },
                                    onOpenFieldCapture = {
                                        activeSection = EstimateWorkspaceSection.FIELD
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                                )
                            }
                        }

                        // Collapsible Rates, Markups & Tax Accordion (Admin-only, near quote totals/summary)
                        if (isAdmin && !isSentLocked) {
                            item(key = "quote_rates_markups_tax_accordion") {
                                RatesMarkupsTaxAccordionCard(
                                    settings = state.quoteSettings,
                                    calculation = state.calculation,
                                    // Sent and won quotes always carry their own rates; the switch is for drafts
                                    justThisQuote = activeEstimate?.takeUnless { it.isTimeAndMaterials }
                                        ?.let { it.hasOwnRates || isEditingSentEstimate },
                                    canSwitchBack = !isEditingSentEstimate,
                                    onJustThisQuoteChange = { on ->
                                        activeEstimate?.let { viewModel.setQuoteOwnRates(it.id, if (on) state.quoteSettings else null) }
                                    },
                                    onUpdateSettings = { updated ->
                                        val est = activeEstimate
                                        if (est != null && !est.isTimeAndMaterials && (est.hasOwnRates || isEditingSentEstimate)) {
                                            viewModel.setQuoteOwnRates(est.id, updated)
                                        } else {
                                            viewModel.updateSettings(updated)
                                        }
                                    }
                                )
                            }
                        }

                        // Prominent Quote-to-Job Lifecycle CTA ("Mark Quote Won -> Start Job")
                        activeEstimate?.let { est ->
                            item(key = "quote_convert_to_active_job_banner") {
                                ConvertQuoteToJobBannerCard(
                                    estimate = est,
                                    calculation = state.calculation,
                                    isAdmin = state.cloudSyncState.isAdmin,
                                    isSyncedToCompanyJobs = est.id in state.cloudSyncState.syncedActiveJobEstimateIds,
                                    testTagPrefix = "estimate",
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
                                        activeSection = EstimateWorkspaceSection.SCOPE
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                                )
                            }
                        }

                        // Collapsible "Photos, AI scope & receipts" section keeps line items + totals up top
                        item(key = "quote_job_extras_header") {
                            JobExtrasToggleHeader(
                                expanded = jobExtrasExpanded,
                                photoCount = state.projectPhotos.size,
                                receiptCount = state.activeJobReceipts.size,
                                onToggle = { showJobExtras = !showJobExtras }
                            )
                        }

                        if (jobExtrasExpanded) {
                            // Unified Project Photo Gallery (Before / During / After / Issue + AI Scope Takeoff) above Scope Line Items
                            item(key = "project_photo_gallery") {
                                ProjectPhotoGalleryCard(
                                    estimateId = activeEstimate?.id,
                                    photos = state.projectPhotos,
                                    isAdmin = isAdmin,
                                    scopeAiState = state.scopeAiState,
                                    hasFieldNotes = activeEstimate?.scopeNotes?.isNotBlank() == true ||
                                        state.pendingQuickNotes.isNotEmpty(),
                                    legacyPhotoCount = legacyOnlyPhotoCount,
                                    onGenerateScope = if (isAdmin && !isSentLocked) {
                                        { viewModel.generateScopeFromPhotosAndNotes() }
                                    } else null,
                                    onDismissScopeError = { viewModel.dismissScopeError() },
                                    onAddPhotos = { uris, category, caption, tempFile, onSaved ->
                                        viewModel.addProjectGalleryPhotos(
                                            uris = uris,
                                            category = category,
                                            caption = caption,
                                            tempFileToDelete = tempFile,
                                            onSaved = onSaved
                                        )
                                    },
                                    onUpdatePhoto = { photo, category, caption ->
                                        viewModel.updateProjectPhoto(
                                            photo = photo,
                                            newCategory = category,
                                            newCaption = caption
                                        )
                                    },
                                    onDeletePhoto = { photo ->
                                        viewModel.deleteProjectPhoto(photo)
                                    },
                                    onOpenZoomViewer = { photo -> zoomViewerPhotoId = photo.id },
                                    onNotify = { viewModel.notifyMessage(it) },
                                    estimateTitle = activeEstimate?.let { it.projectTitle.ifBlank { it.jobAddress.ifBlank { "This estimate" } } }.orEmpty(),
                                    moveTargets = state.allEstimateSummaries
                                        .map { it.estimate }
                                        .filter { it.id != activeEstimate?.id }
                                        .map { est ->
                                            est.id to buildString {
                                                append(est.projectTitle.ifBlank { "Untitled estimate" })
                                                if (est.jobAddress.isNotBlank() && est.jobAddress != est.projectTitle) append(" • ${est.jobAddress}")
                                                if (est.isArchived) append(" (archived)")
                                            }
                                        },
                                    onMovePhoto = { photo, targetId -> viewModel.moveProjectPhotoToEstimate(photo, targetId) }
                                )
                            }

                            // Compact AI Scope Modifier directly below "Generate Scope from Photos & Notes" (Admin-only)
                            if (isAdmin && !isSentLocked) {
                                item(key = "ai_scope_modifier_card") {
                                    AiScopeModifierCard(
                                        estimateId = activeEstimate?.id,
                                        scopeModifyAiState = state.scopeModifyAiState,
                                        pendingModification = state.pendingScopeModification,
                                        existingLines = state.lineItems,
                                        onRequestModification = { instruction ->
                                            viewModel.requestScopeModification(instruction)
                                        },
                                        onApplyModification = {
                                            viewModel.applyPendingScopeModification()
                                        },
                                        onCancelModification = {
                                            viewModel.dismissPendingScopeModification()
                                        },
                                        onDismissError = {
                                            viewModel.dismissScopeModifyError()
                                        },
                                        onNotify = { viewModel.notifyMessage(it) }
                                    )
                                }
                            }

                            // Internal Job Receipts & Actual Material Spend Tracker (never alters client Proposal)
                            activeEstimate?.let { est ->
                                item(key = "quote_job_receipts_card") {
                                    JobReceiptsCard(
                                        estimateId = est.id,
                                        receipts = state.activeJobReceipts,
                                        balance = state.materialBalance,
                                        isAdmin = state.cloudSyncState.isAdmin,
                                        isOnline = state.priceBookSync.isOnline,
                                        cloudSyncState = state.cloudSyncState,
                                        onScanReceipt = { requestCameraForReceiptScan() },
                                        onAddManualReceipt = { vendor, date, total, notes ->
                                            viewModel.logManualJobReceipt(
                                                estimateId = est.id,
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
                        }
                        // Estimate Templates (moved here from the old Details tab)
                        if (isAdmin && !isSentLocked) {
                            item(key = "estimate_templates") {
                                EstimateTemplatesStripCard(
                                    templates = state.estimateTemplates,
                                    canSaveCurrentEstimate = state.lineItems.isNotEmpty(),
                                    onQuickApplyTemplate = { summary ->
                                        if (state.lineItems.isEmpty()) {
                                            viewModel.applyEstimateTemplate(
                                                templateId = summary.template.id,
                                                mode = TemplateApplyMode.APPEND_TO_CURRENT
                                            )
                                            activeSection = EstimateWorkspaceSection.QUOTE
                                        } else {
                                            pendingApplyTemplate = summary
                                        }
                                    },
                                    onOpenLibrary = { showTemplatesLibrary = true },
                                    onSaveCurrentAsTemplate = {
                                        editingTemplate = null
                                        showSaveTemplateDialog = true
                                    }
                                )
                            }
                        }
                        // Close out: lock a finished draft so nobody changes it by accident
                        if (isAdmin && activeEstimate != null && !isClosedOut) {
                            item(key = "quote_close_out") {
                                CloseOutEstimateCard(onCloseOut = { viewModel.setEstimateClosedOut(activeEstimate.id, true) })
                            }
                        }
                    }

                    EstimateWorkspaceSection.SCOPE -> {
                        item(key = "field_scope_summary") {
                            FieldScopeSummaryView(
                                estimate = activeEstimate,
                                calculation = state.calculation,
                                priceBook = state.priceBook,
                                isAdmin = isAdmin,
                                isSyncedToCompanyJobs = activeEstimate?.id in state.cloudSyncState.syncedActiveJobEstimateIds,
                                changeOrdersSummary = state.changeOrdersSummary,
                                crewCostPerHour = crewCostPerHour,
                                onUpdateScopeStatus = { newScopeStatus ->
                                    activeEstimate?.let {
                                        viewModel.updateEstimateScopeStatus(it.id, newScopeStatus)
                                    }
                                },
                                onCopyMessage = { msg -> viewModel.notifyMessage(msg) },
                                photos = state.projectPhotos,
                                onAddJobPhoto = { addPhotoTarget = PhotoAttachmentTarget() },
                                onOpenPhoto = { photo -> zoomViewerPhotoId = photo.id },
                                onToggleChecklistCompleted = { estId, itemId ->
                                    viewModel.toggleChecklistItemCompleted(estId, itemId)
                                },
                                onToggleChecklistNotApplicable = { estId, itemId ->
                                    viewModel.toggleChecklistItemNotApplicable(estId, itemId)
                                },
                                onAddCustomChecklistItem = { estId, title, note ->
                                    viewModel.addCustomChecklistItem(estId, title, note)
                                },
                                onDeleteCustomChecklistItem = { estId, itemId ->
                                    viewModel.deleteCustomChecklistItem(estId, itemId)
                                },
                                settings = state.quoteSettings,
                                currentUserId = state.cloudSyncState.currentUserId,
                                onCreateChangeOrder = { title, reason, items, status, photoIds ->
                                    activeEstimate?.let { est ->
                                        viewModel.createChangeOrder(est.id, title, reason, items, status, photoIds)
                                    }
                                },
                                onUpdateChangeOrder = { co, title, reason, items, status, photoIds ->
                                    viewModel.updateChangeOrder(co, title, reason, items, status, photoIds)
                                },
                                onToggleChangeOrderStatus = { co, newStatus ->
                                    viewModel.toggleChangeOrderStatus(co, newStatus)
                                },
                                onDeleteChangeOrder = { co ->
                                    viewModel.deleteChangeOrder(co)
                                },
                                // Same rule as the Quote tab's scope box: admins only, not on closed-out jobs
                                onEditSiteNotes = if (canEditDetails) {
                                    { updated ->
                                        scopeNotes = updated
                                        viewModel.updateEstimateHeader(clientName, jobAddress, projectTitle, updated)
                                    }
                                } else null,
                                onEditScopeNarrative = if (canEditDetails) {
                                    { updated -> viewModel.updateProposalScopeNarrative(updated) }
                                } else null
                            )
                        }
                    }

                    EstimateWorkspaceSection.FIELD -> {
                        // Quick Jump Pills for Field Documentation tools
                        item(key = "field_jump_bar") {
                            FieldCaptureQuickJumpRow(
                                galleryPhotoCount = unifiedPhotoCount,
                                voiceMemoCount = state.voiceMemos.size,
                                quickNoteCount = state.quickNotes.size,
                                onJumpToIndex = { targetIdx ->
                                    coroutineScope.launch { listState.animateScrollToItem(targetIdx) }
                                },
                                onOpenPhotos = if (isAdmin) {
                                    {
                                        activeSection = EstimateWorkspaceSection.QUOTE
                                        showJobExtras = true
                                        coroutineScope.launch { listState.scrollToItem(quoteExtrasHeaderIndex() + 1) }
                                    }
                                } else {
                                    {
                                        activeSection = EstimateWorkspaceSection.SCOPE
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                                }
                            )
                        }

                        // Onsite Audio Voice Memos
                        item(key = "project_voice_memos") {
                            VoiceMemosCard(
                                estimateId = activeEstimate?.id,
                                memos = state.voiceMemos,
                                isOnline = state.priceBookSync.isOnline,
                                voiceMemoAiState = state.voiceMemoAiState,
                                transcribingMemoId = state.transcribingMemoId,
                                onCreateOutputFile = { viewModel.createVoiceMemoOutputFile() },
                                onSaveRecording = { path, durationMs ->
                                    viewModel.saveRecordedVoiceMemo(path, durationMs)
                                },
                                onRenameMemo = { id, newTitle -> viewModel.renameVoiceMemo(id, newTitle) },
                                onDeleteMemo = { memo -> viewModel.deleteVoiceMemo(memo) },
                                canDelete = isAdmin,
                                onTranscribeMemo = { id -> viewModel.transcribeVoiceMemo(id) },
                                onTranscribeAllPending = { viewModel.transcribeAllPendingVoiceMemos() },
                                onAddTranscriptToScope = { memo -> viewModel.addVoiceMemoTranscriptToScopeNotes(memo) },
                                onDismissError = { viewModel.dismissVoiceMemoError() },
                                onNotify = { viewModel.notifyMessage(it) }
                            )
                        }

                        // Offline Quick Notes
                        item(key = "offline_quick_notes") {
                            OfflineQuickNotesCard(
                                notes = state.quickNotes,
                                isOnline = state.priceBookSync.isOnline,
                                isConverting = state.scopeAiState is AiTaskState.Loading,
                                onSaveNote = { viewModel.saveOfflineQuickNote(it) },
                                onDeleteNote = { viewModel.deleteOfflineQuickNote(it) },
                                canDelete = isAdmin,
                                onConvertSingle = { viewModel.convertQuickNotesToScope(singleNoteId = it) },
                                onConvertAllPending = { viewModel.convertQuickNotesToScope() },
                                onNotify = { viewModel.notifyMessage(it) }
                            )
                        }

                        fieldHoursAlert?.let { alert ->
                            item(key = "field_hours_alert") {
                                HoursAlertCard(
                                    alert,
                                    onExtraWork = { title, reason -> viewModel.createChangeOrder(alert.estimateId, title, reason, items = emptyList()) },
                                    onNoExtraWork = { viewModel.saveNoExtraWork(alert) }
                                )
                            }
                        }

                        // Actual hours on this job (start/stop clock); kept last so jump-pill positions don't shift
                        if (activeEstimate != null) {
                            item(key = "field_labor_time") {
                                val myUid = viewModel.currentLaborWorkerUid()
                                val myRunningElsewhere = laborEntries.firstOrNull {
                                    it.isRunning && it.workerUid == myUid && it.estimateId != activeEstimate.id
                                }
                                val laborCheck = remember(activeEstimate, state.lineItems, changeOrders, laborEntries) {
                                    if (!JobActuals.isFinished(activeEstimate) || activeEstimate.isTimeAndMaterials) null
                                    else LaborCheck.forJob(
                                        state.lineItems, changeOrders.filter { it.estimateId == activeEstimate.id },
                                        laborEntries.filter { it.estimateId == activeEstimate.id }, System.currentTimeMillis(), ::laborTaskOf
                                    )
                                }
                                LaborTimeCard(
                                    entries = laborEntries.filter { it.estimateId == activeEstimate.id },
                                    myUid = myUid,
                                    myRunningElsewhereTitle = myRunningElsewhere?.let { r ->
                                        state.allEstimateSummaries.firstOrNull { it.estimate.id == r.estimateId }
                                            ?.estimate?.let { e -> e.projectTitle.ifBlank { e.jobAddress.ifBlank { "another job" } } }
                                            ?: "another job"
                                    },
                                    estimatedHours = state.calculation.baseLaborHours + state.changeOrdersSummary.approvedLaborHoursDelta,
                                    cushionHours = if (isAdmin) state.calculation.cushionHours else 0.0,
                                    isAdmin = isAdmin,
                                    finished = laborCheck,
                                    howFigured = state.lineItems.filter { it.laborHours > 0.0 }.sortedByDescending { it.laborHours }
                                        .map { it to laborReasons[it.id] },
                                    onStart = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                            PackageManager.PERMISSION_GRANTED
                                        ) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        viewModel.clockIn(activeEstimate.id)
                                    },
                                    onEditPunch = { entry ->
                                        laborPunchEditing = entry
                                        laborPunchNew = entry == null
                                    },
                                    onStop = {
                                        // Ask what was done / used + photos before stopping
                                        laborWrapUpEntry = laborEntries.firstOrNull { it.isRunning && it.workerUid == myUid }
                                        if (laborWrapUpEntry == null) viewModel.clockOut()
                                    },
                                    onAddManual = { hours, note -> viewModel.addManualLaborHours(activeEstimate.id, hours, note = note) },
                                    onDelete = { viewModel.deleteLaborEntry(it) }
                                )
                            }

                            item(key = "field_daily_report") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.large,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = onOpenDailyLog,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 52.dp)
                                                .testTag("field_daily_log")
                                        ) {
                                            Text("Daily log")
                                        }
                                        InfoTip(HelpTopics.DailyReport)
                                    }
                                }
                            }
                        }
                    }

                    EstimateWorkspaceSection.INVOICE -> {
                        if (activeEstimate != null && isAdmin) {
                            item(key = "invoice_billing") {
                                JobBillingCard(
                                    isTimeAndMaterials = activeEstimate.isTimeAndMaterials,
                                    crewCostPerHour = crewCostPerHour,
                                    onSetTimeAndMaterials = { viewModel.setJobTimeAndMaterials(activeEstimate.id, it) },
                                    onSetCrewCost = { viewModel.setCrewCostPerHour(it) }
                                )
                            }
                            item(key = "invoice_tm_panel") {
                                TmInvoicePanel(
                                    estimate = activeEstimate,
                                    settings = state.quoteSettings,
                                    laborEntries = laborEntries.filter { it.estimateId == activeEstimate.id },
                                    receipts = state.activeJobReceipts.filter { it.estimateId == activeEstimate.id },
                                    onScanReceipt = { requestCameraForReceiptScan() },
                                    overBid = { BidGuard.overBid(activeEstimate, it, savedInvoices, state.changeOrdersSummary) },
                                    onGeneratePdf = { draft ->
                                        val recorded = savedInvoices.firstOrNull {
                                            it.estimateId == activeEstimate.id &&
                                                it.invoiceNumber.equals(draft.options.invoiceNumber.trim(), ignoreCase = true)
                                        }
                                        val invoice = draft.withPaymentsAtLeast(recorded?.amountPaid ?: 0.0)
                                        viewModel.saveTmInvoice(activeEstimate.id, invoice)
                                        InvoicePdfExporter.shareInvoicePdf(context, activeEstimate, state.settings, invoice)
                                            .onFailure { viewModel.notifyMessage("Couldn't create the invoice PDF: ${it.message ?: "unknown error"}") }
                                    }
                                )
                            }
                            item(key = "invoice_history") {
                                InvoiceHistoryCard(
                                    invoices = savedInvoices.filter { it.estimateId == activeEstimate.id },
                                    onRecordPayment = { inv, amount -> viewModel.recordInvoicePayment(inv.id, amount) },
                                    onMarkPaid = { viewModel.markInvoicePaid(it.id) },
                                    onMarkUnpaid = { viewModel.markInvoiceUnpaid(it.id) },
                                    onDelete = { viewModel.deleteInvoice(it.id) }
                                )
                            }
                            // Every receipt logged on this job (scanned or typed in), with photos and delete
                            item(key = "invoice_job_receipts_card") {
                                JobReceiptsCard(
                                    estimateId = activeEstimate.id,
                                    receipts = state.activeJobReceipts,
                                    balance = state.materialBalance,
                                    isAdmin = true,
                                    isOnline = state.priceBookSync.isOnline,
                                    cloudSyncState = state.cloudSyncState,
                                    onScanReceipt = { requestCameraForReceiptScan() },
                                    onAddManualReceipt = { vendor, date, total, notes ->
                                        viewModel.logManualJobReceipt(
                                            estimateId = activeEstimate.id,
                                            vendorName = vendor,
                                            receiptDate = date,
                                            totalAmount = total,
                                            notes = notes
                                        )
                                    },
                                    onDeleteReceipt = { receiptId -> viewModel.deleteJobReceipt(receiptId) }
                                )
                            }
                        } else {
                            item(key = "invoice_no_estimate") {
                                Text(
                                    "Open or create an estimate to build an invoice.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }

        // Sticky Deterministic Running Summary Bar (Admin-only to keep pricing/margins hidden from crew)
        if (isAdmin) {
        Surface(
            color = MaterialTheme.colorScheme.secondary,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val coSummary = state.changeOrdersSummary
                    val hasApprovedCos = coSummary.hasApprovedChangeOrders
                    val displayedTotal = if (hasApprovedCos) {
                        coSummary.revisedContractTotal
                    } else {
                        state.calculation.grandTotal
                    }
                    Text(
                        text = if (hasApprovedCos) {
                            "REVISED TOTAL • ORIG ${EstimateCalculator.formatCurrency(coSummary.originalBidTotal)} + ${coSummary.approvedCount} CO"
                        } else {
                            "${state.calculation.lines.size} ITEM(S) • ESTIMATED TOTAL"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = EstimateCalculator.formatCurrency(displayedTotal),
                            style = MonoNumberLarge,
                            color = MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                    val margin = com.example.domain.QuoteMargin.of(state.calculation, crewCostPerHour, coSummary)
                    if (state.cloudSyncState.isAdmin && margin.price.signum() > 0) {
                        QuoteMarginChip(margin, state.activeMarginHealth.targetMarginPct, onSaveWorkerCost = { viewModel.setCrewCostPerHour(it) })
                    }
                }
                Button(
                    onClick = onJumpToProposal,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("view_proposal_quick_button")
                ) {
                    Text("Preview & Send", maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        } else if (activeEstimate != null) {
            // Crew members don't see pricing, but can still open the client proposal
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = onJumpToProposal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("crew_view_proposal_button")
                ) {
                    Text("View proposal")
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    // Project details (client, address, title, scope notes, status) — opens for new estimates
    // and when the job header is tapped. Replaces the old Details tab.
    if ((laborPunchEditing != null || laborPunchNew) && activeEstimate != null) {
        val editing = laborPunchEditing
        PunchEditDialog(
            entry = editing,
            jobTitle = activeEstimate.projectTitle.ifBlank { activeEstimate.jobAddress.ifBlank { "Job" } },
            onSave = { start, end, brk, note ->
                if (editing != null) viewModel.editLaborEntry(editing, start, end, brk, note)
                else if (end != null) viewModel.addLaborPunch(activeEstimate.id, start, end, brk, note)
                laborPunchEditing = null; laborPunchNew = false
            },
            onDelete = if (editing != null && !editing.isRunning && isAdmin) {
                { viewModel.deleteLaborEntry(editing); laborPunchEditing = null }
            } else null,
            onDismiss = { laborPunchEditing = null; laborPunchNew = false }
        )
    }

    // Opens by itself after AI changes are applied when the rules find something to fix
    var deckPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var deckRulesEditing by remember { mutableStateOf(false) }
    var doorPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var roomPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var sidingPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var roofPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var floorPlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var framePlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var concretePlanEditing by remember { mutableStateOf<DeckCheckResult?>(null) }
    var blueprintAsk by remember { mutableStateOf<Pair<com.example.domain.DeckPlan, com.example.domain.DeckFacts>?>(null) }
    blueprintAsk?.let { (plan, facts) ->
        BlueprintAskDialog(
            facts = facts,
            stairs = plan.flights.isNotEmpty(),
            widthFt = plan.levels.firstOrNull()?.widthFt ?: 0.0,
            depthFt = plan.levels.firstOrNull()?.depthFt ?: 0.0,
            attached = plan.levels.firstOrNull()?.attached ?: true,
            beamLevels = com.example.domain.BlueprintAnswers.postLevels(plan).map { (i, l) ->
                BeamAsk(i, "${l.name} beam" + if (l.attached) "" else " (each of 2)", l.beamPosts, com.example.domain.DeckTakeoff.guessPostsPerBeam(l))
            },
            placeLevels = com.example.domain.BlueprintAnswers.placeLevels(plan).map { (i, l) -> PlaceAsk(i, l.name, l.attached) },
            firstLevel = plan.levels.firstOrNull()?.name.orEmpty(),
            onClose = { blueprintAsk = null },
            onDraw = { answers, save ->
                blueprintAsk = null
                coroutineScope.launch {
                    android.widget.Toast.makeText(context, "Drawing it…", android.widget.Toast.LENGTH_SHORT).show()
                    if (save) for (c in answers.newRules(facts)) {
                        com.example.data.DeckRulesStore.put(c)
                    }
                    val bp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        runCatching {
                            com.example.domain.DeckBlueprint.pdf(
                                answers.applyTo(plan), answers.apply(facts),
                                title = activeEstimate?.projectTitle.orEmpty().ifBlank { "Deck" }, stairSide = answers.stairSide, places = answers.places,
                                date = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.US).format(java.util.Date())
                            )
                        }.getOrElse { e -> com.example.domain.DeckBlueprint.Result(null, "", "Couldn't draw it: ${e.message}") }
                    }
                    val pdf = bp.pdf
                    if (pdf == null) {
                        android.widget.Toast.makeText(context, bp.why, android.widget.Toast.LENGTH_LONG).show()
                    } else runCatching {
                        val f = java.io.File(java.io.File(context.cacheDir, "shared_proposals").apply { mkdirs() }, bp.file + ".pdf")
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { f.writeBytes(pdf) }
                        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                        val view = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(android.content.Intent.createChooser(view, "Open the blueprint"))
                    }.onFailure { e -> android.widget.Toast.makeText(context, "Couldn't open it: ${e.message}", android.widget.Toast.LENGTH_LONG).show() }
                }
            }
        )
    }
    deckCheck?.let { result ->
        if (!showRefineQuote && blueprintAsk == null && !deckRulesEditing && deckPlanEditing == null && doorPlanEditing == null && roomPlanEditing == null && sidingPlanEditing == null &&
            roofPlanEditing == null && floorPlanEditing == null && framePlanEditing == null && concretePlanEditing == null) {
            val canFix = isAdmin && activeEstimate != null && (!activeEstimate.isQuoteLocked || viewModel.unlockedQuoteId.collectAsState().value == activeEstimate.id)
            DeckCheckDialog(
                result = result.copy(labor = result.labor?.copy(crewCostPerHour = crewCostPerHour)),
                showMoney = state.cloudSyncState.isAdmin,
                onSetCrewCost = { viewModel.setCrewCostPerHour(it) },
                onUseHours = { line: com.example.data.EstimateLineItemEntity, hours: Double -> viewModel.useCheckHours(line, hours) }.takeIf { canFix },
                onTypeHours = { line: com.example.data.EstimateLineItemEntity, hours: Double -> viewModel.useCheckHours(line, hours, typed = true) }.takeIf { canFix },
                onAskAi = { viewModel.askAiAboutHours(activeEstimate!!.id) }.takeIf { canFix },
                rooms = if (canFix) roomActions(viewModel, activeEstimate!!.id) else null,
                fit = if (canFix) fitActions(viewModel, activeEstimate!!.id) else null,
                onSetCushion = { pct: Double, forNewQuotes: Boolean -> viewModel.setHoursCushion(activeEstimate!!.id, pct, forNewQuotes) }.takeIf { canFix },
                onOkayHours = { line: com.example.data.EstimateLineItemEntity -> viewModel.okayHours(line) }.takeIf { canFix },
                onAddDump = { dump: com.example.domain.QuoteLaborCheck.Dump, fee: Double, hours: Double -> viewModel.addDump(activeEstimate!!.id, dump, fee, hours) }.takeIf { canFix },
                onSetRate = { rate: Double, markup: Double -> viewModel.setCheckRate(activeEstimate!!.id, rate, markup) }.takeIf { canFix },
                onApply = { viewModel.applyDeckCheck() },
                onClose = { viewModel.dismissDeckCheck() },
                onEditPlan = { deckPlanEditing = result },
                onEditDoors = { doorPlanEditing = result },
                onEditRooms = { roomPlanEditing = result },
                onEditSiding = { sidingPlanEditing = result },
                onEditRoof = { roofPlanEditing = result },
                onEditFloor = { floorPlanEditing = result },
                onEditFrame = { framePlanEditing = result },
                onEditConcrete = { concretePlanEditing = result },
                onCheckAs = { k -> viewModel.runDeckCheck(asKind = k) },
                onEditRules = { deckRulesEditing = true },
                onBlueprint = result.plan?.let { plan -> {
                    coroutineScope.launch { blueprintAsk = plan to com.example.data.LocalAi.deckFacts() }
                } }
            )
        }
    }
    framePlanEditing?.let { result ->
        FramePlanDialog(
            start = result.framePlan,
            onSave = { plan -> framePlanEditing = null; viewModel.saveFramePlan(plan) },
            onUseQuote = { framePlanEditing = null; viewModel.saveFramePlan(null) },
            onClose = { framePlanEditing = null }
        )
    }
    concretePlanEditing?.let { result ->
        ConcretePlanDialog(
            start = result.concretePlan,
            onSave = { plan -> concretePlanEditing = null; viewModel.saveConcretePlan(plan) },
            onUseQuote = { concretePlanEditing = null; viewModel.saveConcretePlan(null) },
            onClose = { concretePlanEditing = null }
        )
    }
    roofPlanEditing?.let { result ->
        RoofPlanDialog(
            start = result.roofPlan,
            onSave = { plan -> roofPlanEditing = null; viewModel.saveRoofPlan(plan) },
            onUseQuote = { roofPlanEditing = null; viewModel.saveRoofPlan(null) },
            onClose = { roofPlanEditing = null }
        )
    }
    floorPlanEditing?.let { result ->
        FloorPlanDialog(
            start = result.floorPlan,
            onSave = { plan -> floorPlanEditing = null; viewModel.saveFloorPlan(plan) },
            onUseQuote = { floorPlanEditing = null; viewModel.saveFloorPlan(null) },
            onClose = { floorPlanEditing = null }
        )
    }
    sidingPlanEditing?.let { result ->
        SidingPlanDialog(
            start = result.sidingPlan,
            onSave = { plan -> sidingPlanEditing = null; viewModel.saveSidingPlan(plan) },
            onUseQuote = { sidingPlanEditing = null; viewModel.saveSidingPlan(null) },
            onClose = { sidingPlanEditing = null }
        )
    }
    roomPlanEditing?.let { result ->
        RoomPlanDialog(
            start = result.roomPlan,
            onSave = { plan -> roomPlanEditing = null; viewModel.saveRoomPlan(plan) },
            onUseQuote = { roomPlanEditing = null; viewModel.saveRoomPlan(null) },
            onClose = { roomPlanEditing = null }
        )
    }
    doorPlanEditing?.let { result ->
        DoorPlanDialog(
            start = result.doorPlan,
            onSave = { plan -> doorPlanEditing = null; viewModel.saveDoorPlan(plan) },
            onUseQuote = { doorPlanEditing = null; viewModel.saveDoorPlan(null) },
            onClose = { doorPlanEditing = null }
        )
    }
    if (deckRulesEditing) {
        DeckRulesDialog(onDone = { deckRulesEditing = false; viewModel.dismissDeckCheck(); viewModel.runDeckCheck() })
    }
    deckPlanEditing?.let { result ->
        DeckPlanDialog(
            start = result.plan,
            onSave = { plan -> deckPlanEditing = null; viewModel.saveDeckPlan(plan) },
            onUseQuote = { deckPlanEditing = null; viewModel.saveDeckPlan(null) },
            onClose = { deckPlanEditing = null }
        )
    }

    if (showRefineQuote) {
        RefineQuoteDialog(
            aiState = state.scopeModifyAiState,
            pending = state.pendingScopeModification?.takeIf { it.estimateId == activeEstimate?.id },
            existingLines = state.lineItems,
            scopeWriterState = state.proposalScopeAiState,
            onApply = {
                viewModel.applyPendingScopeModification()
                showRefineQuote = false
            },
            onCancel = {
                viewModel.dismissPendingScopeModification()
                viewModel.dismissScopeModifyError()
                showRefineQuote = false
            }
        )
    }

    laborWrapUpEntry?.let { entry ->
        ClockOutWrapUpDialog(
            entry = entry,
            jobTitle = state.allEstimateSummaries.firstOrNull { it.estimate.id == entry.estimateId }?.estimate
                ?.let { e -> e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } } } ?: "Job",
            viewModel = viewModel,
            onFinished = { laborWrapUpEntry = null }
        )
    }

    if (showProjectDetails && activeEstimate != null) {
        Dialog(
            onDismissRequest = { showProjectDetails = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .heightIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isClosedOut) {
                        Text(
                            "Closed out — reopen it from the Quote tab to make changes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.estimate_project_details),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoTip(HelpTopics.ProjectDetails)
                            }
                            val savedClients = state.clientsSummary.profiles
                            val hasMatchingSavedClient = savedClients.any {
                                it.client.id == activeEstimate.clientId ||
                                    (clientName.isNotBlank() && it.client.name.equals(clientName.trim(), ignoreCase = true))
                            }
                            if (canEditDetails) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (clientName.isNotBlank() && !hasMatchingSavedClient) {
                                    TextButton(
                                        onClick = { viewModel.saveActiveEstimateClientToDirectory() },
                                        modifier = Modifier.testTag("save_estimate_client_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save Client")
                                    }
                                }
                                if (savedClients.isNotEmpty()) {
                                    Box {
                                        TextButton(
                                            onClick = { showClientPickerMenu = true },
                                            modifier = Modifier.testTag("pick_saved_client_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Groups,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (activeEstimate.clientId != null) "Change Client" else "Pick Client")
                                        }
                                        DropdownMenu(
                                            expanded = showClientPickerMenu,
                                            onDismissRequest = { showClientPickerMenu = false }
                                        ) {
                                            savedClients.forEach { profile ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Column {
                                                            Text(
                                                                text = profile.client.name,
                                                                fontWeight = if (profile.client.id == activeEstimate.clientId) {
                                                                    FontWeight.Bold
                                                                } else {
                                                                    FontWeight.Normal
                                                                }
                                                            )
                                                            if (profile.client.companyName.isNotBlank() || profile.client.address.isNotBlank()) {
                                                                Text(
                                                                    text = listOf(
                                                                        profile.client.companyName,
                                                                        profile.client.address
                                                                    ).filter { it.isNotBlank() }.joinToString(" • "),
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    },
                                                    onClick = {
                                                        showClientPickerMenu = false
                                                        clientName = profile.client.name
                                                        if (jobAddress.isBlank() && profile.client.address.isNotBlank()) {
                                                            jobAddress = profile.client.address
                                                        }
                                                        viewModel.linkActiveEstimateToClient(profile.client)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                        if (canChangeStatus) {
                            val currentStatus = activeEstimate.estimateStatus()
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val primaryStatuses = EstimateStatus.LIFECYCLE_PRIMARY
                                primaryStatuses.forEachIndexed { idx, statusOption ->
                                    SegmentedButton(
                                        selected = currentStatus == statusOption,
                                        onClick = {
                                            if (currentStatus != statusOption) {
                                                viewModel.updateEstimateStatus(activeEstimate.id, statusOption)
                                            }
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = idx,
                                            count = primaryStatuses.size
                                        ),
                                        modifier = Modifier.testTag("estimate_status_${statusOption.wireValue}")
                                    ) {
                                        Text(
                                            text = statusOption.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            val daysLeft = activeEstimate.daysUntilPendingExpiry()
                            if (daysLeft != null) {
                                Text(
                                    text = if (daysLeft <= 1) {
                                        "This quote expires within 24 hrs and will move to Expired."
                                    } else {
                                        "Sent quotes are valid ${EstimateEntity.PENDING_EXPIRY_DAYS} days, then move to Expired ($daysLeft days left)."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (daysLeft <= 3) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = projectTitle,
                            onValueChange = {
                                if (canEditDetails) {
                                    projectTitle = it
                                    viewModel.updateEstimateHeader(clientName, jobAddress, it, scopeNotes)
                                }
                            },
                            readOnly = !canEditDetails,
                            label = { Text(stringResource(R.string.estimate_project_title)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("project_title_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = clientName,
                                onValueChange = {
                                    if (canEditDetails) {
                                        clientName = it
                                        viewModel.updateEstimateHeader(it, jobAddress, projectTitle, scopeNotes)
                                    }
                                },
                                readOnly = !canEditDetails,
                                label = { Text(stringResource(R.string.estimate_client_name)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("client_name_input")
                            )
                            OutlinedTextField(
                                value = jobAddress,
                                onValueChange = {
                                    if (canEditDetails) {
                                        jobAddress = it
                                        viewModel.updateEstimateHeader(clientName, it, projectTitle, scopeNotes)
                                    }
                                },
                                readOnly = !canEditDetails,
                                label = { Text(stringResource(R.string.estimate_job_address)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("job_address_input")
                            )
                        }
                        OutlinedTextField(
                            value = scopeNotes,
                            onValueChange = {
                                // Only admins can change the scope; crew add field notes instead
                                if (canEditDetails) {
                                    scopeNotes = it
                                    viewModel.updateEstimateHeader(clientName, jobAddress, projectTitle, it)
                                }
                            },
                            readOnly = !canEditDetails,
                            supportingText = if (canEditDetails) null else {
                                {
                                    Text(
                                        if (isAdmin) "Locked. Unlock it on the Quote tab to change it."
                                        else "Only admins can change the scope. Add what you find in Field → Quick Notes or a voice memo."
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.estimate_scope_notes)) },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.estimate_scope_notes_placeholder),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scope_notes_input")
                        )
                    }
                }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = { showProjectDetails = false }) { Text(if (walkAfterDetailsFor != null) "Next: walk-through" else "Done") }
                    }
                }
            }
        }
    }

    if (showWeatherDetails) {
        Dialog(onDismissRequest = { showWeatherDetails = false }) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExteriorWeatherWarningCard(
                        jobAddress = jobAddress.trim(),
                        exteriorScope = state.exteriorScope,
                        weatherState = state.weatherUiState,
                        isOnline = state.priceBookSync.isOnline,
                        onCheckWeather = { forceRefresh -> viewModel.checkProjectWeather(forceRefresh = forceRefresh) }
                    )
                    TextButton(onClick = { showWeatherDetails = false }, modifier = Modifier.align(Alignment.End)) { Text("Close") }
                }
            }
        }
    }

    if (showWalkThrough && activeEstimate != null) {
        // Held for as long as the window is open, so typing can't land on another quote
        val walkId = remember { activeEstimate.id }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        val roomTags by viewModel.walkPhotoTags.collectAsState()
        WalkThroughDialog(
            title = listOf(activeEstimate.clientName, activeEstimate.jobAddress).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { activeEstimate.projectTitle },
            start = remember { viewModel.walkSheet(walkId) },
            onChange = { viewModel.saveWalkSheet(walkId, it) },
            photos = WalkPhotos(
                all = state.projectPhotos.filter { it.estimateId == walkId },
                tags = if (roomTags.first == walkId) roomTags.second else emptyMap(),
                add = { room, uris, file, done -> viewModel.addRoomPhotos(walkId, room, uris, file, done) },
                file = { list, room -> viewModel.filePhotosInRoom(walkId, list, room) },
                note = { photo, note -> viewModel.noteRoomPhoto(walkId, photo, note) }
            ),
            onAdd = { sheet, estimate ->
                showWalkThrough = false
                viewModel.renameRoomPhotos(walkId, sheet)
                viewModel.addWalkToQuote(walkId, sheet) { notes ->
                    if (activeEstimate.id == walkId) scopeNotes = notes
                    if (estimate) viewModel.generateAiEstimate(notes)
                }
            },
            onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(it)); viewModel.notifyMessage("Walk-through copied.") },
            onNotify = { viewModel.notifyMessage(it) },
            onClose = { showWalkThrough = false; viewModel.renameRoomPhotos(walkId, viewModel.walkSheet(walkId)) }
        )
    }

    if (showAiEstimateSheet && activeEstimate != null) {
        AiEstimateSheet(
            estimateTitle = activeEstimate.projectTitle.ifBlank { activeEstimate.jobAddress.ifBlank { "This estimate" } },
            initialDescription = activeEstimate.scopeNotes,
            photoCount = state.projectPhotos.size,
            onAddPhotos = { uris ->
                viewModel.addProjectGalleryPhotos(uris = uris, category = ProjectPhotoCategory.BEFORE)
            },
            onImportPdf = {
                showAiEstimateSheet = false
                materialListPdfLauncher.launch(arrayOf("application/pdf"))
            },
            onGenerate = { description ->
                showAiEstimateSheet = false
                viewModel.generateAiEstimate(description)
            },
            onNotify = { viewModel.notifyMessage(it) },
            onDismiss = { showAiEstimateSheet = false }
        )
    }

    if (showAddLineDialog) {
        AddLineItemBottomSheet(
            priceBook = state.priceBook,
            onAddFromPriceBook = { pbItem, qty ->
                val addAsNew = { viewModel.addLineItemFromPriceBook(item = pbItem, qty = qty) }
                val duplicate = DuplicateLineItemChecker.findDuplicate(
                    existing = state.lineItems,
                    itemName = pbItem.itemName,
                    unit = pbItem.unit,
                    skuCode = pbItem.lowes_item_number
                )
                if (duplicate != null) {
                    pendingDuplicateAdd = PendingDuplicateAdd(
                        existing = duplicate,
                        addQty = qty,
                        addLaborHours = pbItem.defaultLaborHrs.coerceAtLeast(0.0) * qty,
                        addAsNew = addAsNew
                    )
                } else {
                    addAsNew()
                }
                showAddLineDialog = false
            },
            onAddCustomItem = { category, name, qty, unit, unitCost, laborHrs, alsoSaveToPriceBook ->
                val addAsNew = {
                    viewModel.addCustomLineItem(
                        category = category,
                        itemName = name,
                        qty = qty,
                        unit = unit,
                        unitCost = unitCost,
                        laborHours = laborHrs,
                        alsoSaveToPriceBook = alsoSaveToPriceBook
                    )
                }
                val duplicate = DuplicateLineItemChecker.findDuplicate(
                    existing = state.lineItems,
                    itemName = name,
                    unit = unit
                )
                if (duplicate != null) {
                    pendingDuplicateAdd = PendingDuplicateAdd(
                        existing = duplicate,
                        addQty = qty,
                        addLaborHours = laborHrs,
                        addAsNew = addAsNew
                    )
                } else {
                    addAsNew()
                }
                showAddLineDialog = false
            },
            onDismiss = { showAddLineDialog = false },
            onAiFind = { query, onProgress -> viewModel.findItemLowesFirst(query, onProgress) },
            onAiFindList = { entries, onProgress ->
                viewModel.findItemListTogether(entries, onProgress)
                showAddLineDialog = false
            },
            onAddAiItem = { found, qty, laborHrs, alsoSaveToPriceBook ->
                val addAsNew = {
                    viewModel.addAiFoundLineItem(
                        result = found,
                        qty = qty,
                        laborHours = laborHrs,
                        alsoSaveToPriceBook = alsoSaveToPriceBook
                    )
                }
                val duplicate = DuplicateLineItemChecker.findDuplicate(
                    existing = state.lineItems,
                    itemName = found.itemName,
                    unit = found.unit,
                    skuCode = found.lowesItemNumber.ifBlank { null }
                )
                if (duplicate != null) {
                    pendingDuplicateAdd = PendingDuplicateAdd(
                        existing = duplicate,
                        addQty = qty,
                        addLaborHours = laborHrs,
                        addAsNew = addAsNew
                    )
                } else {
                    addAsNew()
                }
                showAddLineDialog = false
            }
        )
    }

    pendingDuplicateAdd?.let { pending ->
        DuplicateLineItemDialog(
            pending = pending,
            onCombine = {
                viewModel.combineIntoLineItem(
                    existing = pending.existing,
                    addQty = pending.addQty,
                    addLaborHours = pending.addLaborHours
                )
                pendingDuplicateAdd = null
            },
            onAddSeparate = {
                pending.addAsNew()
                pendingDuplicateAdd = null
            },
            onCancel = { pendingDuplicateAdd = null }
        )
    }

    editingLineItem?.let { item ->
        LineItemDetailDialog(
            initial = item,
            priceBook = state.priceBook,
            onDismiss = { editingLineItem = null },
            onSave = { category, name, qty, unit, waste, unitCost, laborHrs, itemNumber, needsVerify, note ->
                viewModel.updateLineItemDetails(
                    item.copy(
                        category = category,
                        itemName = name,
                        qty = qty,
                        unit = unit,
                        wastePct = waste,
                        unitMaterialCost = unitCost,
                        laborHours = laborHrs,
                        matchedSkuCode = itemNumber,
                        needsVerification = needsVerify,
                        verificationNote = note
                    )
                )
                editingLineItem = null
            }
        )
    }

    if (showTemplatesLibrary) {
        EstimateTemplatesLibrarySheet(
            templates = state.estimateTemplates,
            canSaveCurrentEstimate = state.lineItems.isNotEmpty(),
            isAdmin = isAdmin,
            onApplyTemplate = { summary, explicitMode ->
                showTemplatesLibrary = false
                when {
                    explicitMode != null -> {
                        viewModel.applyEstimateTemplate(
                            templateId = summary.template.id,
                            mode = explicitMode
                        )
                        activeSection = EstimateWorkspaceSection.QUOTE
                    }
                    state.lineItems.isEmpty() -> {
                        viewModel.applyEstimateTemplate(
                            templateId = summary.template.id,
                            mode = TemplateApplyMode.APPEND_TO_CURRENT
                        )
                        activeSection = EstimateWorkspaceSection.QUOTE
                    }
                    else -> pendingApplyTemplate = summary
                }
            },
            onSaveCurrentAsTemplate = {
                editingTemplate = null
                showSaveTemplateDialog = true
            },
            onEditTemplate = { tpl ->
                showTemplatesLibrary = false
                editingTemplate = tpl
                showSaveTemplateDialog = true
            },
            onDeleteTemplate = { tpl ->
                viewModel.deleteEstimateTemplate(tpl.id, tpl.name)
            },
            onDismiss = { showTemplatesLibrary = false }
        )
    }

    if (showSaveTemplateDialog || editingTemplate != null) {
        val targetEdit = editingTemplate
        val suggestedName = projectTitle.trim().takeUnless {
            it.equals("New Field Walkthrough", ignoreCase = true) ||
                it.equals("Untitled Estimate", ignoreCase = true)
        }.orEmpty()
        SaveOrEditTemplateDialog(
            editingTemplate = targetEdit,
            defaultName = suggestedName,
            defaultDescription = scopeNotes.trim(),
            itemCountPreview = state.lineItems.size,
            onSave = { name, category, description ->
                if (targetEdit != null) {
                    viewModel.updateEstimateTemplateMetadata(
                        template = targetEdit,
                        newName = name,
                        newCategory = category,
                        newDescription = description
                    )
                } else {
                    viewModel.saveActiveEstimateAsTemplate(
                        name = name,
                        category = category,
                        description = description
                    )
                }
                showSaveTemplateDialog = false
                editingTemplate = null
            },
            onDismiss = {
                showSaveTemplateDialog = false
                editingTemplate = null
            }
        )
    }

    pendingApplyTemplate?.let { summary ->
        ApplyTemplateModeDialog(
            summary = summary,
            existingItemCount = state.lineItems.size,
            onSelectMode = { mode ->
                viewModel.applyEstimateTemplate(
                    templateId = summary.template.id,
                    mode = mode
                )
                activeSection = EstimateWorkspaceSection.QUOTE
                pendingApplyTemplate = null
            },
            onDismiss = { pendingApplyTemplate = null }
        )
    }

    addPhotoTarget?.let { target ->
        AddJobPhotoDialog(
            target = target,
            estimateTitle = activeEstimate?.let { it.projectTitle.ifBlank { it.jobAddress.ifBlank { "This estimate" } } }.orEmpty(),
            onConfirmPhoto = { uri, category, caption, confirmedTarget, tempCameraFile ->
                viewModel.addProjectGalleryPhotos(
                    uris = listOf(uri),
                    category = category,
                    caption = caption,
                    lineItemId = confirmedTarget.lineItemId,
                    lineItemName = confirmedTarget.lineItemName,
                    tempFileToDelete = tempCameraFile
                )
                addPhotoTarget = null
            },
            onNotify = { viewModel.notifyMessage(it) },
            onDismiss = { addPhotoTarget = null }
        )
    }

    zoomViewerPhotoId?.let { activePhotoId ->
        FullScreenZoomablePhotoDialog(
            photos = state.projectPhotos,
            initialPhotoId = activePhotoId,
            onUpdatePhoto = { photo, category, caption ->
                viewModel.updateProjectPhoto(
                    photo = photo,
                    newCategory = category,
                    newCaption = caption
                )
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
            onRetryUpload = { photo ->
                viewModel.retryProjectPhotoUpload(photo)
            },
            onDismiss = { zoomViewerPhotoId = null }
        )
    }
}

@Composable
private fun SentEstimateLockedBanner(
    status: EstimateStatus,
    onStartNewEstimate: () -> Unit,
    onUnlock: (() -> Unit)?
) {
    val sent = status == EstimateStatus.PROPOSAL_SENT
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sent_estimate_locked_banner")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = if (sent) "Sent to client — locked" else "${status.label} — locked",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.SentLocked)
            }
            Text(
                text = if (sent) {
                    "This quote matches what the client received, so it can't be changed by accident."
                } else {
                    "The client agreed to this quote. Put extra work on a change order."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Button(
                onClick = onStartNewEstimate,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("sent_estimate_start_new_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Start New Estimate", fontWeight = FontWeight.Bold)
            }
            if (onUnlock != null) TextButton(
                onClick = onUnlock,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sent_estimate_unlock_button")
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Unlock to edit")
            }
        }
    }
}

@Composable
private fun SentEstimateEditingNotice(status: EstimateStatus, onLockAgain: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sent_estimate_editing_notice")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.LockOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (status == EstimateStatus.PROPOSAL_SENT) {
                    "Editing a sent quote. The client still has the old version, so re-send when you're done."
                } else {
                    "Editing a quote the client already agreed to. Lock it again when you're done."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onLockAgain) { Text("Lock") }
        }
    }
}

/** Read-only totals for a sent estimate: item count, labor hours, labor/material cost, markup, tax and total. */
@Composable
private fun SentEstimateTotalsCard(calculation: com.example.domain.EstimateCalculation) {
    val rows = listOf(
        "Line items" to calculation.lines.size.toString(),
        "Labor hours" to "${EstimateCalculator.formatDecimal(calculation.totalLaborHours)} hrs" +
            (if (calculation.cushionHours >= 0.005) " (${EstimateCalculator.formatDecimal(calculation.cushionHours)} cushion)" else ""),
        "Labor" to EstimateCalculator.formatCurrency(calculation.laborSubtotal),
        "Materials" to EstimateCalculator.formatCurrency(calculation.materialSubtotal),
        "Markup" to EstimateCalculator.formatCurrency(calculation.totalMarkup),
        "Tax" to EstimateCalculator.formatCurrency(calculation.taxAmount)
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sent_estimate_totals")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rows.forEach { (label, value) ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(text = value, style = MonoNumberMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Quoted total",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = EstimateCalculator.formatCurrency(calculation.grandTotal),
                    style = MonoNumberLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** Non-editable line item row shown while a sent estimate is locked. */
@Composable
private fun ReadOnlyLineItemCard(calcLine: com.example.domain.CalculatedLineItem, laborReason: LaborReason? = null) {
    val item = calcLine.item
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("readonly_line_item_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.itemName.ifBlank { "Line item" },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = EstimateCalculator.formatCurrency(calcLine.lineTotal),
                    style = MonoNumberMedium
                )
            }
            Text(
                text = "${item.category.ifBlank { "General" }} • ${calcLine.billedQty} ${item.unit} × " +
                    EstimateCalculator.formatCurrency(item.unitMaterialCost) +
                    " • ${EstimateCalculator.formatDecimal(item.laborHours)}" +
                    (if (calcLine.chargedHours > item.laborHours) " + ${EstimateCalculator.formatDecimal(calcLine.chargedHours - item.laborHours)} cushion" else "") + " labor hrs (" +
                    EstimateCalculator.formatCurrency(calcLine.lineLaborCost) + ")",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LaborReasonNote(laborReason, item.laborHours, item.qty)
        }
    }
}

@Composable
private fun LineItemFieldGuide() {
    val entries = listOf(
        "Qty" to "How much the job needs, in the item's unit (boards, sq ft, boxes…).",
        "Waste %" to "Extra material for cuts and mistakes. 10% is typical for lumber and tile. Billed qty rounds up to whole units.",
        "Unit $" to "Your cost per unit, before markup. Markup and tax are added from Rates & Tax.",
        "Labor Hr" to "Total hours of work for this line (not per unit), billed at your hourly rate. On AI Estimate items, the line under it shows how the hours were figured. Only you see that."
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("line_item_field_guide")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            entries.forEach { (term, meaning) ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(term) }
                        append(" — ")
                        append(meaning)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun JobExtrasToggleHeader(
    expanded: Boolean,
    photoCount: Int,
    receiptCount: Int,
    onToggle: () -> Unit
) {
    val summary = buildList {
        add(if (photoCount == 1) "1 photo" else "$photoCount photos")
        add("AI scope")
        add(if (receiptCount == 1) "1 receipt" else "$receiptCount receipts")
    }.joinToString(" • ")
    Surface(
        onClick = onToggle,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .testTag("quote_job_extras_toggle")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Photos, AI scope & receipts",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    InfoTip(HelpTopics.JobExtras)
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null
            )
        }
    }
}

/** Shows both names in full, since the card cuts them off right where two close lines differ. */
@Composable
internal fun DuplicateWarning(
    item: EstimateLineItemEntity,
    flag: DuplicateLineItemChecker.Flag,
    onNotDuplicate: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().testTag("duplicate_warning_${item.id}")) {
        Text(
            text = "This line: ${item.itemName}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        flag.others.take(3).forEach { other ->
            Text(
                text = "${if (flag.kind == DuplicateLineItemChecker.Kind.SAME) "Same as" else "Close to"}: " +
                    "${other.itemName} (${EstimateCalculator.formatDecimal(other.qty)} ${other.unit})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (flag.others.size > 3) {
            Text(
                text = "and ${flag.others.size - 3} more",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(
            onClick = onNotDuplicate,
            modifier = Modifier.testTag("not_duplicate_${item.id}")
        ) { Text("Not a duplicate") }
    }
}

/** Kept apart from the quote, so opening and closing the box doesn't redraw the whole screen. */
@Composable
private fun LowesFindHost(viewModel: JobSiteViewModel) {
    val find = viewModel.lowesFind.collectAsState().value ?: return
    LowesFindDialog(
        itemName = find.itemName,
        unit = find.line.unit,
        result = find.result,
        bookRows = find.bookRows,
        onUse = { item, typed -> viewModel.useLowesItem(find.line, item, typed) },
        onRetry = { viewModel.closeLowesFind(); viewModel.findLowesNumber(find.line) },
        onClose = { viewModel.closeLowesFind() }
    )
}

@Composable
private fun EditableLineItemCard(
    calcLine: CalculatedLineItem,
    hourlyRate: Double,
    isAdmin: Boolean = true,
    laborReason: LaborReason? = null,
    duplicateFlag: DuplicateLineItemChecker.Flag? = null,
    priceNotFromLowes: String? = null,
    oldPriceDate: Long? = null,
    googlePriceDate: Long? = null,
    onNotDuplicate: (List<EstimateLineItemEntity>) -> Unit = {},
    attachedPhotos: List<ProjectPhotoEntity> = emptyList(),
    onAddPhoto: () -> Unit = {},
    onOpenPhoto: (ProjectPhotoEntity) -> Unit = {},
    onUpdateNumbers: (qty: Double, wastePct: Double, unitCost: Double, laborHrs: Double) -> Unit,
    onChangeUnit: (String) -> Unit,
    onEditDetails: () -> Unit,
    onFindAtLowes: () -> Unit,
    onDelete: () -> Unit
) {
    val item = calcLine.item
    val noNumber = StoreNumbers.noNumberLabel(item)
    var expanded by remember(item.id) { mutableStateOf(false) }
    var unitMenuExpanded by remember(item.id) { mutableStateOf(false) }
    var qtyText by remember(item.id) { mutableStateOf(EstimateCalculator.formatDecimal(item.qty)) }
    var wasteText by remember(item.id) { mutableStateOf(EstimateCalculator.formatDecimal(item.wastePct)) }
    var costText by remember(item.id) { mutableStateOf(EstimateCalculator.formatDecimal(item.unitMaterialCost)) }
    var laborText by remember(item.id) { mutableStateOf(EstimateCalculator.formatDecimal(item.laborHours)) }

    // Keep text fields synchronized when external updates happen (e.g., Price Book refresh or detail dialog)
    LaunchedEffect(item.unitMaterialCost) {
        val parsed = costText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.unitMaterialCost) > 0.0001) {
            costText = EstimateCalculator.formatDecimal(item.unitMaterialCost)
        }
    }
    LaunchedEffect(item.qty) {
        val parsed = qtyText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.qty) > 0.0001) {
            qtyText = EstimateCalculator.formatDecimal(item.qty)
        }
    }
    LaunchedEffect(item.wastePct) {
        val parsed = wasteText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.wastePct) > 0.0001) {
            wasteText = EstimateCalculator.formatDecimal(item.wastePct)
        }
    }
    LaunchedEffect(item.laborHours) {
        val parsed = laborText.toDoubleOrNull()
        if (parsed == null || kotlin.math.abs(parsed - item.laborHours) > 0.0001) {
            laborText = EstimateCalculator.formatDecimal(item.laborHours)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (item.needsVerification || expanded) 1.5.dp else 1.dp,
            color = when {
                expanded -> MaterialTheme.colorScheme.primary
                item.needsVerification -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { expanded = !expanded }
            .testTag("line_item_card_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Scannable Summary Header (Always Visible)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // First, so a long row of tags can't push it off the card
                        if (duplicateFlag != null) {
                            StatusChip(
                                text = "Duplicate?",
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        StatusChip(
                            text = item.category,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (OldPrices.missing(item) != null) {
                            StatusChip(
                                text = "No price",
                                container = MaterialTheme.colorScheme.errorContainer,
                                content = MaterialTheme.colorScheme.onErrorContainer
                            )
                        } else if (noNumber != null) {
                            StatusChip(
                                text = noNumber,
                                container = MaterialTheme.colorScheme.surfaceContainerHighest,
                                content = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (!item.matchedSkuCode.isNullOrBlank()) {
                            StatusChip(
                                text = PriceBookIdNormalizer.displayBadge(item.matchedSkuCode),
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            CopyItemNumber(item.matchedSkuCode)
                        }
                        if (item.needsVerification) {
                            StatusChip(
                                text = "Verify",
                                container = MaterialTheme.colorScheme.primaryContainer,
                                content = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Text(
                        text = item.itemName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${calcLine.billedQty} ${item.unit} • Mat ${EstimateCalculator.formatCurrency(calcLine.lineMaterialCost)} • Lab ${EstimateCalculator.formatCurrency(calcLine.lineLaborCost)}",
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = EstimateCalculator.formatCurrency(calcLine.lineTotal),
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (expanded) "Done" else "Edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse editor" else "Expand inline editor",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (oldPriceDate != null) {
                Text(
                    text = "${EstimateCalculator.formatCurrency(item.unitMaterialCost)} is from ${if (googlePriceDate != null) "Google, " else ""}${shortDate(oldPriceDate)}, more than 14 days ago. Check it again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("old_price_${item.id}")
                )
            } else if (googlePriceDate != null) {
                Text(
                    text = "${EstimateCalculator.formatCurrency(item.unitMaterialCost)} is from Google, ${shortDate(googlePriceDate)}. Check it against your store.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("google_price_${item.id}")
                )
            } else if (priceNotFromLowes != null) {
                Text(
                    text = "${EstimateCalculator.formatCurrency(item.unitMaterialCost)} is not Lowe's price: $priceNotFromLowes. Tap Edit and put your store's price in Unit $.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("not_lowes_price_${item.id}")
                )
            }

            if (duplicateFlag != null) {
                DuplicateWarning(item = item, flag = duplicateFlag, onNotDuplicate = { onNotDuplicate(duplicateFlag.others) })
            }

            // Inline Photo Attachments Strip + "+ Add Photo" CTA (Always Visible)
            LineItemPhotoAttachmentRow(
                lineItemId = item.id,
                photos = attachedPhotos,
                onOpenPhoto = onOpenPhoto,
                onAddPhoto = onAddPhoto
            )

            // Expandable Inline Editor (Progressive Disclosure)
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (noNumber == StoreNumbers.NO_NUMBER && isAdmin) {
                        OutlinedButton(
                            onClick = onFindAtLowes,
                            modifier = Modifier.fillMaxWidth().testTag("find_at_lowes_${item.id}")
                        ) { Text("Find at Lowe's") }
                    }

                    // Unit Selector + Full Edit + Delete Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            Surface(
                                onClick = { unitMenuExpanded = true },
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("unit_selector_${item.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Unit: ${item.unit}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Change unit increment",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = unitMenuExpanded,
                                onDismissRequest = { unitMenuExpanded = false }
                            ) {
                                ConstructionCategories.UNITS.forEach { unitOption ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = unitOption,
                                                fontWeight = if (unitOption.equals(item.unit, ignoreCase = true)) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                        },
                                        onClick = {
                                            unitMenuExpanded = false
                                            onChangeUnit(unitOption)
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Custom unit…") },
                                    onClick = {
                                        unitMenuExpanded = false
                                        onEditDetails()
                                    }
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onEditDetails) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Details")
                            }
                            if (isAdmin) {
                                IconButton(
                                    onClick = onDelete,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("delete_line_item_button_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete line item",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    // 4-Column Inline Numeric Editor
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactNumericField(
                            label = "Qty (${item.unit})",
                            value = qtyText,
                            onValueChange = { next ->
                                qtyText = next
                                next.toDoubleOrNull()?.let { q ->
                                    onUpdateNumbers(q, item.wastePct, item.unitMaterialCost, item.laborHours)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CompactNumericField(
                            label = "Waste %",
                            value = wasteText,
                            onValueChange = { next ->
                                wasteText = next
                                next.toDoubleOrNull()?.let { w ->
                                    onUpdateNumbers(item.qty, w, item.unitMaterialCost, item.laborHours)
                                }
                            },
                            modifier = Modifier.weight(0.9f)
                        )
                        CompactNumericField(
                            label = "Unit $",
                            value = costText,
                            onValueChange = { next ->
                                costText = next
                                next.toDoubleOrNull()?.let { c ->
                                    onUpdateNumbers(item.qty, item.wastePct, c, item.laborHours)
                                }
                            },
                            modifier = Modifier.weight(1.05f)
                        )
                        CompactNumericField(
                            label = "Labor Hr",
                            value = laborText,
                            onValueChange = { next ->
                                laborText = next
                                next.toDoubleOrNull()?.let { h ->
                                    onUpdateNumbers(item.qty, item.wastePct, item.unitMaterialCost, h)
                                }
                            },
                            modifier = Modifier.weight(0.95f)
                        )
                    }

                    LaborReasonNote(laborReason, item.laborHours, item.qty)

                    // Verification Note Banner if flagged
                    if (item.needsVerification) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = "Site verification required",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = item.verificationNote.ifBlank { "Needs on-site verification (listed in Proposal Exclusions)." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Text(
                        text = "Billed qty includes waste rounded up • Labor calculated @ $${EstimateCalculator.formatDecimal(hourlyRate, 0)}/hr",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactNumericField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() || it == '.' }
            if (filtered.count { it == '.' } <= 1) {
                onValueChange(filtered)
            }
        },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        textStyle = MonoNumberMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

@Composable
fun StatusChip(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = container,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineItemDetailDialog(
    initial: EstimateLineItemEntity?,
    priceBook: List<PriceBookItemEntity>,
    onDismiss: () -> Unit,
    onSave: (
        category: String,
        name: String,
        qty: Double,
        unit: String,
        wastePct: Double,
        unitCost: Double,
        laborHrs: Double,
        itemNumber: String?,
        needsVerification: Boolean,
        verificationNote: String
    ) -> Unit
) {
    var category by remember { mutableStateOf(initial?.category ?: "Framing") }
    var categoryExpanded by remember { mutableStateOf(false) }
    var itemName by remember { mutableStateOf(initial?.itemName.orEmpty()) }
    var unit by remember { mutableStateOf(initial?.unit ?: "board") }
    var unitExpanded by remember { mutableStateOf(false) }
    var qty by remember { mutableStateOf(EstimateCalculator.formatDecimal(initial?.qty ?: 1.0)) }
    var waste by remember {
        mutableStateOf(
            EstimateCalculator.formatDecimal(
                initial?.wastePct ?: ConstructionCategories.defaultWastePct(category, unit, itemName)
            )
        )
    }
    var unitCost by remember { mutableStateOf(EstimateCalculator.formatDecimal(initial?.unitMaterialCost ?: 0.0)) }
    var laborHrs by remember { mutableStateOf(EstimateCalculator.formatDecimal(initial?.laborHours ?: 1.0)) }
    var itemNumber by remember { mutableStateOf(initial?.clientItemNumber.orEmpty()) }
    val bookItem = remember(itemNumber, priceBook) { PriceBookMatcher.findByNumber(itemNumber, priceBook) }
    val numberChanged = itemNumber.isNotBlank() && !PriceBookIdNormalizer.sameNumber(itemNumber, initial?.clientItemNumber)
    var needsVerification by remember { mutableStateOf(initial?.needsVerification ?: false) }
    var verificationNote by remember { mutableStateOf(initial?.verificationNote.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Scope Line Item" else "Edit Line Item") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        ConstructionCategories.ALL.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    if (initial == null) {
                                        waste = EstimateCalculator.formatDecimal(
                                            ConstructionCategories.defaultWastePct(cat, unit, itemName)
                                        )
                                    }
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("Item Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it },
                        label = { Text("Qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                    ExposedDropdownMenuBox(
                        expanded = unitExpanded,
                        onExpandedChange = { unitExpanded = it },
                        modifier = Modifier.weight(1.1f)
                    ) {
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("Unit") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitExpanded) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = unitExpanded,
                            onDismissRequest = { unitExpanded = false }
                        ) {
                            ConstructionCategories.UNITS.forEach { u ->
                                DropdownMenuItem(
                                    text = { Text(u) },
                                    onClick = {
                                        unit = u
                                        unitExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = waste,
                        onValueChange = { waste = it },
                        label = { Text("Waste %", maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unitCost,
                        onValueChange = { unitCost = it },
                        label = { Text("Unit $", maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = laborHrs,
                        onValueChange = { laborHrs = it },
                        label = { Text("Labor Hr", maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = itemNumber,
                        onValueChange = { itemNumber = it.take(80) },
                        label = { Text("SKU / Item #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("edit_line_item_number")
                    )
                }
                if (numberChanged) {
                    if (bookItem == null) {
                        Text(
                            text = "This number isn't in your Price Book, so the Unit $ stays the same. Check it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Text(
                            text = "Price Book: ${bookItem.itemName}, ${EstimateCalculator.formatCurrency(bookItem.unitCost)} per ${bookItem.unit}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (bookItem.unitCost > 0.0 && unitCost.toDoubleOrNull() != bookItem.unitCost) {
                            TextButton(
                                onClick = { unitCost = EstimateCalculator.formatDecimal(bookItem.unitCost) },
                                modifier = Modifier.testTag("edit_line_use_book_price")
                            ) { Text("Use this price") }
                        }
                    }
                }
                Text(
                    text = "Waste % adds extra material for cuts and mistakes (billed qty rounds up to whole units). " +
                        "Unit $ is your cost per unit before markup. Labor Hr is total hours for this line, not per unit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = needsVerification,
                        onCheckedChange = { needsVerification = it }
                    )
                    Text(
                        text = "Flag for Site Verification & Exclusions",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (needsVerification) {
                    OutlinedTextField(
                        value = verificationNote,
                        onValueChange = { verificationNote = it },
                        label = { Text("Verification / Exclusion Note") },
                        supportingText = { Text("Printed on the client proposal, e.g. \"Subfloor condition unknown until demo.\"") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        category,
                        itemName.trim().ifBlank { "Custom Scope Item" },
                        qty.toDoubleOrNull() ?: 1.0,
                        unit.trim().ifBlank { "each" },
                        waste.toDoubleOrNull() ?: 0.0,
                        unitCost.toDoubleOrNull() ?: 0.0,
                        laborHrs.toDoubleOrNull() ?: 0.0,
                        PriceBookMatcher.itemNumberToSave(itemNumber, initial?.matchedSkuCode, priceBook),
                        needsVerification,
                        verificationNote.trim()
                    )
                }
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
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

@Composable
private fun PriceBookSyncCompactBanner(
    sync: PriceBookSyncSummary,
    onClick: () -> Unit
) {
    val (bg, fg, icon) = when (sync.state) {
        PriceBookSyncState.SYNCED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
            MaterialTheme.colorScheme.onTertiaryContainer,
            if (sync.isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff
        )
        PriceBookSyncState.PENDING -> Triple(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            MaterialTheme.colorScheme.onPrimaryContainer,
            if (sync.isOnline) Icons.Default.Sync else Icons.Default.CloudOff
        )
        PriceBookSyncState.NEEDS_REFRESH -> Triple(
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Default.SyncProblem
        )
    }

    Surface(
        onClick = onClick,
        color = bg,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("estimate_pricebook_sync_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (sync.isActivelySyncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = fg
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = "Price Book sync status: ${sync.label}",
                    tint = fg,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (sync.isActivelySyncing) sync.label else "Price Book: ${sync.label} (${sync.totalSkus} items saved)",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sync.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = fg.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Open Price Book",
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Quote tab: lock a finished estimate so nobody edits it by accident (admins can reopen). */
@Composable
private fun CloseOutEstimateCard(onCloseOut: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Done with this estimate?", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Close it out to lock it so nobody changes it by accident.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoTip(HelpTopics.CloseOut)
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.testTag("close_out_estimate_button")) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Close out")
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Close out this estimate?") },
            text = { Text("Line items, prices, project details and status will be locked. An admin can reopen it any time.") },
            confirmButton = { TextButton(onClick = { confirm = false; onCloseOut() }) { Text("Close out") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ClosedOutEstimateBanner(canReopen: Boolean, onReopen: () -> Unit, onStartNewEstimate: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("closed_out_banner")
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    "Closed out — locked",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.CloseOut)
            }
            Text(
                "Nothing on this estimate can be changed until it's reopened.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canReopen) {
                    OutlinedButton(onClick = onReopen) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reopen")
                    }
                }
                Button(onClick = onStartNewEstimate) { Text("New estimate") }
            }
        }
    }
}

/** An add that matched a line already on the quote, waiting for the estimator to choose. */
private data class PendingDuplicateAdd(
    val existing: EstimateLineItemEntity,
    val addQty: Double,
    val addLaborHours: Double,
    val addAsNew: () -> Unit
)

@Composable
private fun DuplicateLineItemDialog(
    pending: PendingDuplicateAdd,
    onCombine: () -> Unit,
    onAddSeparate: () -> Unit,
    onCancel: () -> Unit
) {
    val existing = pending.existing
    fun qtyLabel(q: Double): String =
        if (q == Math.floor(q)) q.toLong().toString() else String.format(java.util.Locale.US, "%.2f", q).trimEnd('0').trimEnd('.')
    val unit = existing.unit.ifBlank { "each" }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("duplicate_line_item_dialog"),
        icon = { Icon(Icons.Default.WarningAmber, contentDescription = null) },
        title = { Text("Already on this quote") },
        text = {
            Text(
                "\"${existing.itemName}\" is already on this quote (${qtyLabel(existing.qty)} $unit). " +
                    "Combine to make it ${qtyLabel(existing.qty + pending.addQty)} $unit on one line, " +
                    "or add a separate line?"
            )
        },
        confirmButton = {
            Button(
                onClick = onCombine,
                modifier = Modifier.testTag("duplicate_line_item_combine")
            ) { Text("Combine") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("duplicate_line_item_cancel")
                ) { Text("Cancel") }
                TextButton(
                    onClick = onAddSeparate,
                    modifier = Modifier.testTag("duplicate_line_item_add_separate")
                ) { Text("Add separate") }
            }
        }
    )
}
