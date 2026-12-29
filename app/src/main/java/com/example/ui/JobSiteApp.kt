package com.example.ui

import com.example.data.EstimateStatus
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.CloudSyncStatus
import com.example.domain.ChangeOrderClock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobSiteApp(
    viewModel: JobSiteViewModel,
    userDisplayName: String = "",
    userEmail: String = "",
    onSignOut: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showEstimateSwitcher by remember { mutableStateOf(false) }
    var showDailyLog by rememberSaveable { mutableStateOf(false) }
    // A receipt scanned from the daily log goes on the job being asked about, not the open estimate
    var receiptJobId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showBusinessSettings by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.sweepExpiredPendingEstimates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        // collectLatest: a newer undo replaces an older one instead of queueing behind it
        viewModel.undoSnackbarEvents.collectLatest { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = event.actionLabel,
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) event.onUndo()
        }
    }

    // Return to primary Hub tab on back press from secondary tabs (only when Business Settings & AI Scope Review aren't open)
    BackHandler(enabled = !showBusinessSettings && state.pendingScopeReview == null && state.selectedTab != AppTab.HUB) {
        viewModel.selectTab(AppTab.HUB)
    }

    val pendingScopeReview = state.pendingScopeReview
    if (pendingScopeReview != null) {
        AiScopeSummaryReviewScreen(
            session = pendingScopeReview,
            existingLines = state.lineItems,
            settings = state.settings,
            priceBook = state.priceBook,
            snackbarHostState = snackbarHostState,
            onToggleItem = { draftId -> viewModel.toggleStagedScopeItem(draftId) },
            onSetAllIncluded = { included -> viewModel.setAllStagedScopeItemsIncluded(included) },
            onUpdateQty = { draftId, qty -> viewModel.updateStagedScopeItemQty(draftId, qty) },
            onUpdateFields = { draftId, cost, waste, labor ->
                viewModel.updateStagedScopeItemFields(
                    draftId = draftId,
                    unitMaterialCost = cost,
                    wastePct = waste,
                    laborHours = labor
                )
            },
            onSwapPriceBookMatch = { draftId, pb ->
                viewModel.swapStagedScopeItemPriceBookMatch(draftId, pb)
            },
            onPickLowes = { draftId, choice -> viewModel.pickLowesForStagedItem(draftId, choice) },
            onSelectCommitMode = { mode -> viewModel.setStagedScopeCommitMode(mode) },
            onCompile = { viewModel.commitStagedScopeReview() },
            onDismiss = { viewModel.dismissStagedScopeReview() },
            onAnswerQuestions = { answers -> viewModel.answerScopeQuestionsAndRerun(answers) },
            onAddSuggestion = { index -> viewModel.addSuggestedAddOn(index) },
            onToggleSaveToPriceBook = { enabled -> viewModel.setSaveNewItemsToPriceBook(enabled) }
        )
        return
    }

    val walkQuestions by viewModel.walkQuestions.collectAsState()
    walkQuestions?.takeIf { it.estimateId == state.activeEstimate?.id }?.let { asked ->
        WalkQuestionsDialog(asked.questions, onBuild = viewModel::answerWalkQuestions, onClose = viewModel::dismissWalkQuestions)
    }

    if (showBusinessSettings) {
        BusinessSettingsScreen(
            settings = state.settings,
            syncState = state.cloudSyncState,
            snackbarHostState = snackbarHostState,
            onSaveBusinessProfile = { name, phone, email, addr, city, st, zip, licenses, web ->
                viewModel.saveBusinessProfile(
                    businessName = name,
                    phone = phone,
                    email = email,
                    address = addr,
                    city = city,
                    state = st,
                    zipCode = zip,
                    licensesRaw = licenses,
                    website = web
                )
            },
            onUploadLogo = { uri, tempFile -> viewModel.saveCompanyLogo(uri, tempFile) },
            onRemoveLogo = { viewModel.removeCompanyLogo() },
            onCopyInviteCode = { code -> viewModel.notifyMessage("Copied invite code: $code") },
            onRegenerateInviteCode = { viewModel.regenerateCompanyInviteCode() },
            onUpdateMemberRole = { member, role -> viewModel.updateCompanyMemberRole(member, role) },
            onRemoveMember = { member -> viewModel.removeCompanyMember(member) },
            onSaveCustomGeminiKey = { key -> viewModel.saveCustomGeminiApiKey(key) },
            onTestCustomGeminiKey = { key -> viewModel.testCustomGeminiApiKey(key) },
            onClearCustomGeminiKey = { viewModel.clearCustomGeminiApiKey() },
            onNotify = { msg -> viewModel.notifyMessage(msg) },
            onBack = { showBusinessSettings = false }
        )
        return
    }

    val oldPriceWarning by viewModel.oldPriceWarning.collectAsStateWithLifecycle()
    oldPriceWarning?.let { warning ->
        OldPriceWarningDialog(
            quoteTitle = warning.quoteTitle,
            missing = warning.missing,
            old = warning.old,
            canRefresh = warning.canRefresh,
            onRefresh = { viewModel.refreshOldPricesFirst() },
            onSendAnyway = { viewModel.sendWithOldPrices() },
            onDismiss = { viewModel.dismissOldPriceWarning() }
        )
    }
    val laborWarning by viewModel.laborWarning.collectAsStateWithLifecycle()
    val crewCost by viewModel.crewCostPerHour.collectAsStateWithLifecycle()
    laborWarning?.let { warning ->
        LaborCheckDialog(
            quoteTitle = warning.quoteTitle,
            check = warning.check.copy(crewCostPerHour = crewCost),
            showMoney = state.cloudSyncState.isAdmin,
            onSetCrewCost = { viewModel.setCrewCostPerHour(it) },
            onUseHours = { line, hours -> viewModel.useCheckHours(line, hours) },
            onTypeHours = { line, hours -> viewModel.useCheckHours(line, hours, typed = true) },
            onAskAi = { viewModel.askAiAboutHours(warning.estimateId) },
            rooms = roomActions(viewModel, warning.estimateId),
            fit = fitActions(viewModel, warning.estimateId),
            onSetCushion = { pct, forNewQuotes -> viewModel.setHoursCushion(warning.estimateId, pct, forNewQuotes) },
            onOkayHours = { viewModel.okayHours(it) },
            onAddDump = { dump, fee, hours -> viewModel.addDump(warning.estimateId, dump, fee, hours) },
            onSetRate = { rate, markup -> viewModel.setCheckRate(warning.estimateId, rate, markup) },
            onSend = { viewModel.sendWithLabor() },
            onGoBack = { viewModel.dismissLaborWarning() }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            // The Estimate tab has its own top with the job's name on it, so it doesn't get two
            topBar = {
                if (state.selectedTab != AppTab.ESTIMATE) TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        titleContentColor = MaterialTheme.colorScheme.onSecondary,
                        actionIconContentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = { showBusinessSettings = true },
                                color = MaterialTheme.colorScheme.secondary,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("header_wrench_settings_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primary)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Build,
                                            contentDescription = stringResource(R.string.business_settings_open_cd),
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1
                                )
                                val subtitleTitle = state.activeEstimate?.projectTitle?.ifBlank { "Untitled Estimate" }
                                    ?: "Loading…"
                                val companyLabel = state.cloudSyncState.companyName.trim()
                                val fullSubtitle = buildString {
                                    if (companyLabel.isNotEmpty()) {
                                        append(companyLabel)
                                        append(" • ")
                                    }
                                    if (state.activeEstimate?.isArchived == true) {
                                        append("Archived • ")
                                    }
                                    append(subtitleTitle)
                                }
                                Text(
                                    text = fullSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        val adminPendingCoCount = if (state.cloudSyncState.isAdmin) {
                            state.pendingChangeOrderRequests.size
                        } else {
                            0
                        }
                        Surface(
                            onClick = { showEstimateSwitcher = true },
                            color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.14f),
                            border = BorderStroke(
                                width = if (adminPendingCoCount > 0) 1.3.dp else 1.dp,
                                color = if (adminPendingCoCount > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.25f)
                                }
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .testTag("estimate_switcher_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = if (adminPendingCoCount > 0) {
                                        "Switch saved estimates. $adminPendingCoCount pending change order request(s)"
                                    } else {
                                        "Switch saved estimates"
                                    },
                                    tint = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Jobs (${state.activeEstimateSummaries.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (adminPendingCoCount > 0) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.testTag("jobs_pending_co_badge")
                                    ) {
                                        Text(
                                            text = "$adminPendingCoCount Req",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        val syncDotColor = when (state.cloudSyncState.status) {
                            CloudSyncStatus.SYNCED -> MaterialTheme.colorScheme.tertiaryContainer
                            CloudSyncStatus.SYNCING, CloudSyncStatus.INITIALIZING -> MaterialTheme.colorScheme.primaryContainer
                            CloudSyncStatus.OFFLINE -> MaterialTheme.colorScheme.secondaryContainer
                            CloudSyncStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(48.dp)
                        ) {
                            Surface(
                                onClick = { showAccountSheet = true },
                                color = MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.25f)),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(48.dp)
                                    .padding(4.dp)
                                    .testTag("account_sync_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = stringResource(R.string.account_open_cd) + ". " + when (state.cloudSyncState.status) {
                                            CloudSyncStatus.SYNCED -> "All changes synced"
                                            CloudSyncStatus.SYNCING, CloudSyncStatus.INITIALIZING -> "Syncing"
                                            CloudSyncStatus.OFFLINE -> "Offline, changes saved on this device"
                                            CloudSyncStatus.ERROR -> "Sync problem, tap for details"
                                        },
                                        tint = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(syncDotColor)
                                    )
                                }
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    val visibleTabs = remember(state.cloudSyncState.isAdmin) {
                        AppTab.entries.filter { tab ->
                            tab.showInNavigation &&
                                (state.cloudSyncState.isAdmin || tab != AppTab.PROFIT_LOSS)
                        }
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        visibleTabs.forEach { tab ->
                            val selected = state.selectedTab.navigationTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithSyncBadge(
                                        tab = tab,
                                        selected = selected,
                                        syncState = state.priceBookSync.state
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (useNavRail) {
                    val visibleTabs = remember(state.cloudSyncState.isAdmin) {
                        AppTab.entries.filter { tab ->
                            tab.showInNavigation &&
                                (state.cloudSyncState.isAdmin || tab != AppTab.PROFIT_LOSS)
                        }
                    }
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.size(12.dp))
                        visibleTabs.forEach { tab ->
                            val selected = state.selectedTab.navigationTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    TabIconWithSyncBadge(
                                        tab = tab,
                                        selected = selected,
                                        syncState = state.priceBookSync.state
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth()
                            .widthIn(max = 880.dp)
                    ) {
                        AppUpdateBanner()
                        val staleQuotes by viewModel.staleQuoteBanners.collectAsStateWithLifecycle()
                        if (state.cloudSyncState.isAdmin) staleQuotes.firstOrNull()?.let { quote ->
                            StaleQuoteBanner(
                                title = quote.projectTitle.ifBlank { quote.clientName.ifBlank { "A quote" } },
                                moreCount = staleQuotes.size - 1,
                                onRestore = { viewModel.unarchiveEstimate(quote.id, switchToRestored = true) },
                                onClose = { viewModel.closeStaleQuoteBanner(quote) }
                            )
                        }
                        val currentEst = state.activeEstimate
                        if (currentEst != null && currentEst.isArchived) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Archive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Viewing archived project — all historical data preserved",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (state.cloudSyncState.isAdmin) {
                                        TextButton(
                                            onClick = { viewModel.unarchiveEstimate(currentEst.id) },
                                            modifier = Modifier.testTag("banner_restore_estimate_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Unarchive,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Restore")
                                        }
                                    }
                                }
                            }
                        }

                        // Time clock: a floating bubble on every tab (see below); state shared with the window
                        val allLabor by viewModel.laborEntries.collectAsState()
                        val allChangeOrders by viewModel.changeOrders.collectAsState()
                        val myUid = viewModel.currentLaborWorkerUid()
                        val myRunningClock = allLabor.firstOrNull { it.isRunning && it.workerUid == myUid }
                        // What the clock goes onto: the running job, else what was picked, else the open estimate
                        var pickedClockTarget by remember { mutableStateOf<ClockTarget?>(null) }
                        val clockTarget: ClockTarget? = myRunningClock?.let { ClockTarget.Job(it.estimateId) }
                            ?: pickedClockTarget
                            ?: state.activeEstimate?.let { ClockTarget.Job(it.id) }
                        val clockJobId = (clockTarget as? ClockTarget.Job)?.estimateId
                        var showClockTargetPicker by remember { mutableStateOf(false) }
                        var wrapUpEntry by remember { mutableStateOf<LaborEntryEntity?>(null) }
                        // Punch being edited (or a new missed punch for punchNewJobId)
                        var punchEditing by remember { mutableStateOf<LaborEntryEntity?>(null) }
                        var punchNewJobId by remember { mutableStateOf<Long?>(null) }
                        val clockClients by viewModel.clientsList.collectAsState()
                        var showTimeClock by rememberSaveable { mutableStateOf(false) }
                        var showWorkerHours by rememberSaveable { mutableStateOf(false) }
                        val clockContext = LocalContext.current
                        val clockNotificationPermission = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestPermission()
                        ) { }

                        // Nothing open yet: go straight to picking a job or client
                        val openClock = { if (clockTarget == null) showClockTargetPicker = true else showTimeClock = true }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            CompositionLocalProvider(LocalLaborEntries provides allLabor) {
                            when (state.selectedTab) {
                                AppTab.HUB -> HubTabScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenEstimate = { id ->
                                        viewModel.switchEstimate(id)
                                        viewModel.selectTab(AppTab.ESTIMATE)
                                    },
                                    onJumpToEstimateTab = { viewModel.selectTab(AppTab.ESTIMATE) },
                                    onOpenDailyLog = { showDailyLog = true }
                                )
                                AppTab.ESTIMATE -> EstimateTabScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenJobs = { showEstimateSwitcher = true },
                                    onOpenClock = openClock,
                                    runningClock = myRunningClock,
                                    onJumpToPriceBook = { viewModel.selectTab(AppTab.PRICE_BOOK) },
                                    onJumpToProposal = { viewModel.selectTab(AppTab.PROPOSAL) },
                                    onOpenDailyLog = { showDailyLog = true }
                                )
                                AppTab.CALENDAR -> CalendarTabScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenEstimate = { id ->
                                        viewModel.switchEstimate(id)
                                        viewModel.selectTab(AppTab.ESTIMATE)
                                    }
                                )
                                AppTab.CLIENTS -> ClientsTabScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenEstimate = { id ->
                                        viewModel.switchEstimate(id)
                                        viewModel.selectTab(AppTab.ESTIMATE)
                                    }
                                )
                                AppTab.PRICE_BOOK -> PriceBookTabScreen(
                                    state = state,
                                    viewModel = viewModel
                                )
                                AppTab.PROPOSAL -> Column(modifier = Modifier.fillMaxSize()) {
                                    BackHandler { viewModel.selectTab(AppTab.ESTIMATE) }
                                    ProposalBackBar(onBack = { viewModel.selectTab(AppTab.ESTIMATE) })
                                    ProposalTabScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                AppTab.PROFIT_LOSS -> if (state.cloudSyncState.isAdmin) {
                                    ProfitLossTabScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        onOpenEstimate = { id ->
                                            viewModel.switchEstimate(id)
                                            viewModel.selectTab(AppTab.ESTIMATE)
                                        }
                                    )
                                } else {
                                    HubTabScreen(
                                        state = state,
                                        viewModel = viewModel,
                                        onOpenEstimate = { id ->
                                            viewModel.switchEstimate(id)
                                            viewModel.selectTab(AppTab.ESTIMATE)
                                        },
                                        onJumpToEstimateTab = { viewModel.selectTab(AppTab.ESTIMATE) },
                                    onOpenDailyLog = { showDailyLog = true }
                                    )
                                }
                            }
                            }

                            // On the Estimate tab the clock is a button at the top instead
                            if (state.selectedTab != AppTab.ESTIMATE) {
                                TimeClockBubble(
                                    running = myRunningClock,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 16.dp, bottom = 96.dp),
                                    onClick = openClock
                                )
                            }
                            val jobLabel: (Long) -> String = { id ->
                                state.allEstimateSummaries.firstOrNull { it.estimate.id == id }?.estimate
                                    ?.let { e -> e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } } } ?: "Job"
                            }
                            if (showTimeClock && clockTarget != null) {
                                val newTm = clockTarget as? ClockTarget.NewTm
                                val jobCategories = if (clockJobId != null && clockJobId == state.activeEstimate?.id) {
                                    state.lineItems.map { it.category.trim() }.filter { it.isNotBlank() }
                                } else emptyList()
                                TimeClockDialog(
                                    jobTitle = newTm?.let { "${it.clientName} (new T&M job)" } ?: jobLabel(clockJobId ?: 0L),
                                    isNewTmTarget = newTm != null,
                                    canChangeTarget = myRunningClock == null,
                                    onChangeTarget = { showClockTargetPicker = true },
                                    jobEntries = if (clockJobId != null) allLabor.filter { it.estimateId == clockJobId } else emptyList(),
                                    myUid = myUid,
                                    myRunning = myRunningClock,
                                    myRunningJobTitle = myRunningClock?.let { jobLabel(it.estimateId) },
                                    taskOptions = (jobCategories + DEFAULT_LABOR_TASKS).distinctBy { it.lowercase() },
                                    estimatedHours = if (clockJobId != null && clockJobId == state.activeEstimate?.id) {
                                        state.calculation.baseLaborHours + state.changeOrdersSummary.approvedLaborHoursDelta
                                    } else 0.0,
                                    changeOrderTasks = clockJobId?.let { id ->
                                        allChangeOrders.filter { it.estimateId == id && !it.isDeclined }
                                            .sortedBy { it.createdAt }.map { ChangeOrderClock.taskFor(it) }
                                    }.orEmpty(),
                                    onFileChangeOrder = clockJobId?.takeIf { id ->
                                        state.allEstimateSummaries.any {
                                            it.estimate.id == id && !it.estimate.isClosedOut && it.estimate.estimateStatus().isActiveJob
                                        }
                                    }?.let { id ->
                                        { title, reason ->
                                            viewModel.fileChangeOrderAndClockIn(id, title, reason)
                                            pickedClockTarget = null
                                            showTimeClock = false
                                        }
                                    },
                                    onClockIn = { task ->
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(clockContext, Manifest.permission.POST_NOTIFICATIONS) !=
                                            PackageManager.PERMISSION_GRANTED
                                        ) {
                                            clockNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        when (val t = clockTarget) {
                                            is ClockTarget.Job -> viewModel.clockIn(t.estimateId, task)
                                            is ClockTarget.NewTm -> viewModel.clockInNewTmJob(t.clientId, t.clientName, t.address, task)
                                        }
                                        pickedClockTarget = null
                                        showTimeClock = false
                                    },
                                    onClockOut = {
                                        wrapUpEntry = myRunningClock
                                        showTimeClock = false
                                    },
                                    onSetTask = { entry, task -> viewModel.setLaborEntryTask(entry, task) },
                                    onAddManual = { hours, note -> clockJobId?.let { viewModel.addManualLaborHours(it, hours, note = note) } },
                                    onEditPunch = { entry -> punchEditing = entry },
                                    onAddPunch = clockJobId?.let { id -> { punchNewJobId = id } },
                                    onOpenJob = if (clockJobId != null && (state.selectedTab != AppTab.ESTIMATE || state.activeEstimate?.id != clockJobId)) {
                                        {
                                            viewModel.switchEstimate(clockJobId)
                                            viewModel.selectTab(AppTab.ESTIMATE)
                                        }
                                    } else null,
                                    onDismiss = { showTimeClock = false },
                                    onShowHours = { showTimeClock = false; showWorkerHours = true },
                                    seesEveryone = state.cloudSyncState.isAdmin
                                )
                            }
                            if (showWorkerHours) {
                                val quotedHours by viewModel.paidLaborHoursByEstimate.collectAsState()
                                WorkerHoursDialog(
                                    entries = allLabor,
                                    estimates = state.allEstimateSummaries.map { it.estimate },
                                    team = state.cloudSyncState.teamMembers.map { m ->
                                        HoursWorker(m.userId, m.displayName.ifBlank { m.email.ifBlank { "Member" } })
                                    },
                                    myUid = myUid,
                                    isAdmin = state.cloudSyncState.isAdmin,
                                    onAddHours = viewModel::addWorkerHours,
                                    onEditPunch = { punchEditing = it },
                                    clockPunches = state.cloudSyncState.clockPunches,
                                    quotedHours = quotedHours,
                                    onNotify = { viewModel.notifyMessage(it) },
                                    onDismiss = { showWorkerHours = false }
                                )
                            }
                            if (showClockTargetPicker) {
                                val openJobs = state.allEstimateSummaries.map { it.estimate }
                                    .filter { e ->
                                        !e.isArchived && e.estimateStatus() != EstimateStatus.COMPLETED &&
                                            e.estimateStatus() != EstimateStatus.DENIED
                                    }
                                    .sortedWith(
                                        compareBy<EstimateEntity> { if (it.estimateStatus() == EstimateStatus.WON_IN_PROGRESS) 0 else 1 }
                                            .thenBy { it.scheduledDateMs ?: Long.MAX_VALUE }
                                            .thenByDescending { it.updatedAt }
                                    )
                                ClockTargetPickerDialog(
                                    jobs = openJobs.map { e ->
                                        ClockJobOption(
                                            id = e.id,
                                            title = e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } },
                                            subtitle = listOf(e.estimateStatus().shortLabel, e.clientName, e.jobAddress)
                                                .filter { it.isNotBlank() }.joinToString(" • "),
                                            clientId = e.clientId,
                                            clientName = e.clientName
                                        )
                                    },
                                    clients = clockClients.map { ClockClientOption(it.id, it.name, it.address) },
                                    onPick = { target ->
                                        pickedClockTarget = target
                                        showClockTargetPicker = false
                                        showTimeClock = true
                                    },
                                    onDismiss = { showClockTargetPicker = false }
                                )
                            }
                            val punchJobId = punchEditing?.estimateId ?: punchNewJobId
                            if (punchJobId != null) {
                                val editing = punchEditing
                                PunchEditDialog(
                                    entry = editing,
                                    jobTitle = jobLabel(punchJobId),
                                    onSave = { start, end, brk, note ->
                                        if (editing != null) viewModel.editLaborEntry(editing, start, end, brk, note)
                                        else if (end != null) viewModel.addLaborPunch(punchJobId, start, end, brk, note)
                                        punchEditing = null; punchNewJobId = null
                                    },
                                    onDelete = if (editing != null && !editing.isRunning && state.cloudSyncState.isAdmin) {
                                        { viewModel.deleteLaborEntry(editing); punchEditing = null }
                                    } else null,
                                    onDismiss = { punchEditing = null; punchNewJobId = null }
                                )
                            }
                            wrapUpEntry?.let { entry ->
                                ClockOutWrapUpDialog(
                                    entry = entry,
                                    jobTitle = jobLabel(entry.estimateId),
                                    viewModel = viewModel,
                                    onFinished = { wrapUpEntry = null }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEstimateSwitcher) {
        EstimateSwitcherSheet(
            activeSummaries = state.activeEstimateSummaries,
            allArchivedSummaries = state.archivedEstimateSummaries,
            activeEstimateId = state.activeEstimate?.id,
            isAdmin = state.cloudSyncState.isAdmin,
            pendingChangeOrderRequests = if (state.cloudSyncState.isAdmin) {
                state.pendingChangeOrderRequests
            } else {
                emptyList()
            },
            onOpenPendingChangeOrder = { estId, coId ->
                viewModel.openChangeOrderForReview(estId, coId)
            },
            onSelect = { viewModel.switchEstimate(it) },
            onCreateNew = { viewModel.createNewEstimate() },
            onDuplicate = { viewModel.duplicateEstimate(it) },
            onArchive = { viewModel.archiveEstimate(it) },
            onUnarchive = { viewModel.unarchiveEstimate(it) },
            onUpdateStatus = { id, status -> viewModel.updateEstimateStatus(id, status) },
            onDelete = { viewModel.deleteEstimate(it) },
            onDismiss = { showEstimateSwitcher = false }
        )
    }

    if (showAccountSheet) {
        AccountSyncSheet(
            displayName = userDisplayName,
            email = userEmail,
            syncState = state.cloudSyncState,
            onSyncNow = { viewModel.triggerCloudSyncNow() },
            onCopyInviteCode = { code -> viewModel.notifyMessage("Copied invite code: $code") },
            onRegenerateInviteCode = { viewModel.regenerateCompanyInviteCode() },
            onUpdateMemberRole = { member, role -> viewModel.updateCompanyMemberRole(member, role) },
            onRemoveMember = { member -> viewModel.removeCompanyMember(member) },
            onSaveCustomGeminiKey = { key -> viewModel.saveCustomGeminiApiKey(key) },
            onTestCustomGeminiKey = { key -> viewModel.testCustomGeminiApiKey(key) },
            onClearCustomGeminiKey = { viewModel.clearCustomGeminiApiKey() },
            onSignOut = {
                viewModel.prepareForSignOut()
                onSignOut()
            },
            onDismiss = { showAccountSheet = false },
            onGenerateTrainingNotes = { viewModel.generateTrainingNotesExport() }
        )
    }

    if (showDailyLog) {
        DailyLogHost(state, viewModel, onScanningFor = { receiptJobId = it }, onDismiss = { showDailyLog = false; receiptJobId = null })
    }

    state.pendingReceiptReview?.let { receipt ->
        ReceiptScanReviewDialog(
            outcome = receipt,
            availableEstimates = state.activeEstimateSummaries,
            activeEstimateId = receiptJobId ?: state.activeEstimate?.id,
            syncStatus = state.receiptSyncStatus,
            cloudSyncState = state.cloudSyncState,
            isOnline = state.priceBookSync.isOnline,
            onToggleItem = { viewModel.toggleScannedReceiptItem(it) },
            onLogAsJobExpense = { targetEstId, notes, paid ->
                viewModel.logScannedReceiptAsJobExpense(targetEstId, notes, paid)
            },
            onLogAsOverhead = { notes, paid -> viewModel.logScannedReceiptAsOverhead(notes, paid) },
            onApplyPriceBookOnly = { viewModel.applyScannedReceiptToPriceBook() },
            onApplyToEstimateAndPriceBook = { viewModel.applyScannedReceiptToEstimateAndPriceBook() },
            onRetryCloudSync = { viewModel.retryPendingReceiptCloudSync() },
            onDismiss = { viewModel.dismissReceiptReview() }
        )
    }

    if (state.isBarcodeScannerOpen) {
        BarcodeScannerDialog(
            onCodeDetected = { raw, format -> viewModel.onBarcodeScanned(raw, format) },
            onDismiss = { viewModel.closeBarcodeScanner() }
        )
    }

    state.pendingBarcodeScan?.let { draft ->
        ScannedBarcodeReviewDialog(
            draft = draft,
            hasActiveEstimate = state.activeEstimate != null,
            isOnline = state.priceBookSync.isOnline,
            lookupAiState = state.barcodeLookupAiState,
            lookupSources = state.barcodeLookupSources,
            onLookupOnline = { current -> viewModel.lookupPendingBarcodeOnline(current) },
            onDismissLookupError = { viewModel.dismissBarcodeLookupError() },
            onSaveToPriceBookOnly = { edited, scanNext ->
                viewModel.applyScannedBarcodeToPriceBook(edited, scanAnother = scanNext)
            },
            onAddToEstimateAndPriceBook = { edited, scanNext ->
                viewModel.applyScannedBarcodeToEstimateAndPriceBook(edited, scanAnother = scanNext)
            },
            onDismiss = { viewModel.dismissPendingBarcodeScan() }
        )
    }
}

@Composable
private fun TabIconWithSyncBadge(
    tab: AppTab,
    selected: Boolean,
    syncState: PriceBookSyncState
) {
    if (tab == AppTab.PRICE_BOOK && syncState != PriceBookSyncState.SYNCED) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = when (syncState) {
                        PriceBookSyncState.NEEDS_REFRESH -> MaterialTheme.colorScheme.error
                        PriceBookSyncState.PENDING -> MaterialTheme.colorScheme.primary
                        PriceBookSyncState.SYNCED -> MaterialTheme.colorScheme.tertiary
                    },
                    modifier = Modifier.testTag("pricebook_nav_sync_badge")
                )
            }
        ) {
            Icon(
                imageVector = tabIcon(tab, selected),
                contentDescription = "${tab.label} (${syncState.name.lowercase()})"
            )
        }
    } else {
        Icon(
            imageVector = tabIcon(tab, selected),
            contentDescription = tab.label
        )
    }
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
    AppTab.HUB -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    AppTab.ESTIMATE -> if (selected) Icons.Filled.Construction else Icons.Outlined.Construction
    AppTab.CALENDAR -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    AppTab.CLIENTS -> if (selected) Icons.Filled.Groups else Icons.Outlined.Groups
    AppTab.PRICE_BOOK -> if (selected) Icons.Filled.Inventory2 else Icons.Outlined.Inventory2
    AppTab.PROPOSAL -> if (selected) Icons.Filled.Description else Icons.Outlined.Description
    AppTab.PROFIT_LOSS -> if (selected) Icons.Filled.BarChart else Icons.Outlined.BarChart
}

@Composable
private fun ProposalBackBar(onBack: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("proposal_back_to_estimate")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to estimate"
                )
            }
            Text(
                text = "Proposal preview",
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
