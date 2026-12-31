package com.example.ui

import com.example.data.ProjectPhotoCategory
import com.example.data.EstimateStatus
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import com.example.widget.ClockWidget
import com.example.domain.WorkerHours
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            settings = state.ratesForQuote(pendingScopeReview.targetEstimateId),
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
            numbers = warning.numbers,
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
            supplies = supplyActions(viewModel, warning.estimateId),
            gaps = gapActions(viewModel, warning.estimateId),
            onSeeEgress = { viewModel.seeEgress(warning.estimateId) },
            onSetCushion = { pct, forNewQuotes -> viewModel.setHoursCushion(warning.estimateId, pct, forNewQuotes) },
            onOkayHours = { viewModel.okayHours(it) },
            onAddDump = { dump, fee, hours -> viewModel.addDump(warning.estimateId, dump, fee, hours) },
            onSetRate = { rate, markup -> viewModel.setCheckRate(warning.estimateId, rate, markup) },
            onSend = { viewModel.sendWithLabor() },
            onGoBack = { viewModel.dismissLaborWarning() }
        )
    }

    val keptOldRate by viewModel.keptOldRate.collectAsStateWithLifecycle()
    if (com.example.domain.RateSwitch.offer(state.settings, state.cloudSyncState.isAdmin, keptOldRate)) {
        RateSwitchDialog(
            plumbingRate = state.settings.plumbingLaborRate ?: com.example.domain.PlumbingRate.STARTING,
            onSwitch = { viewModel.switchCompanyRate() },
            onKeep = { viewModel.keepOldRate() }
        )
    }

    // Time clock: a button at the top of every screen; state shared with the window
    val allLabor by viewModel.laborEntries.collectAsState()
    val allChangeOrders by viewModel.changeOrders.collectAsState()
    val myUid = viewModel.currentLaborWorkerUid()
    val myRunningClock = allLabor.firstOrNull { it.isRunning && it.workerUid == myUid }
    // What the clock goes onto: the running job, else what was picked, else the open estimate
    val lunchEntryId by viewModel.lunchEntryId.collectAsState()
    val myLunch = WorkerHours.atLunch(allLabor, myUid, lunchEntryId, System.currentTimeMillis())
    var pickedClockTarget by remember { mutableStateOf<ClockTarget?>(null) }
    // A pick is only good until the clock starts or stops
    LaunchedEffect(myRunningClock?.id) { pickedClockTarget = null }
    val clockTarget: ClockTarget? = pickedClockTarget
        ?: myRunningClock?.let { ClockTarget.Job(it.estimateId) }
        ?: myLunch?.let { ClockTarget.Job(it.estimateId) }
        ?: state.activeEstimate?.let { ClockTarget.Job(it.id) }
    val clockJobId = (clockTarget as? ClockTarget.Job)?.estimateId
    var showClockTargetPicker by remember { mutableStateOf(false) }
    var wrapUpEntry by remember { mutableStateOf<LaborEntryEntity?>(null) }
    // Punch being edited (or a new missed punch for punchNewJobId)
    var punchEditing by remember { mutableStateOf<LaborEntryEntity?>(null) }
    var punchNewJobId by remember { mutableStateOf<Long?>(null) }
    val clockClients by viewModel.clientsList.collectAsState()
    var showNewTmJob by rememberSaveable { mutableStateOf(false) }
    var showTimeClock by rememberSaveable { mutableStateOf(false) }
    /** Office or yard, while its time is being added. */
    var addingTimeAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var showWorkerHours by rememberSaveable { mutableStateOf(false) }
    var showBackup by rememberSaveable { mutableStateOf(false) }
    val clockContext = LocalContext.current
    val clockNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Nothing open yet: go straight to picking a job or client
    val openClock = { if (clockTarget == null) showClockTargetPicker = true else showTimeClock = true }

    // The home screen widget opens the clock, or straight to picking a job
    val fromWidget by ClockWidget.asked.collectAsState()
    LaunchedEffect(fromWidget) {
        when (fromWidget ?: return@LaunchedEffect) {
            ClockWidget.Open.CLOCK -> showTimeClock = true
            ClockWidget.Open.PICK_JOB -> showClockTargetPicker = true
        }
        ClockWidget.asked.value = null
    }

    // Price Book and P&L open from More, except when the Estimate screen sent him there
    var backTab by rememberSaveable { mutableStateOf(AppTab.MORE) }
    val goBack: (() -> Unit)? = when (state.selectedTab) {
        AppTab.PROPOSAL -> { { viewModel.selectTab(AppTab.ESTIMATE) } }
        AppTab.PRICE_BOOK, AppTab.PROFIT_LOSS -> { { viewModel.selectTab(backTab); backTab = AppTab.MORE } }
        else -> null
    }
    BackHandler(enabled = goBack != null) { goBack?.invoke() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            // These two have Send at the bottom, so messages sit above it instead of covering it
            snackbarHost = {
                SnackbarHost(snackbarHostState, Modifier.padding(bottom = if (state.selectedTab in listOf(AppTab.ESTIMATE, AppTab.PROPOSAL)) 92.dp else 0.dp))
            },
            // The Estimate tab has its own top with the job's name on it, so it doesn't get two
            topBar = {
                if (state.selectedTab != AppTab.ESTIMATE) TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    navigationIcon = {
                        goBack?.let {
                            IconButton(onClick = it, modifier = Modifier.testTag("header_back")) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                state.selectedTab.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("header_title")
                            )
                            // These two work on the open job, so they say which one that is
                            if (state.selectedTab in listOf(AppTab.PRICE_BOOK, AppTab.PROPOSAL)) state.activeEstimate?.let {
                                Text(
                                    "Open job: ${it.projectTitle.ifBlank { "Untitled Estimate" }}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        val waiting = if (state.cloudSyncState.isAdmin) state.pendingChangeOrderRequests.size else 0
                        TextButton(onClick = { showEstimateSwitcher = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("estimate_switcher_button")) {
                            Text("Jobs", style = MaterialTheme.typography.titleSmall)
                            if (waiting > 0) {
                                Spacer(Modifier.width(6.dp))
                                Badge(containerColor = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("jobs_pending_co_badge")) { Text("$waiting") }
                            }
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = if (waiting > 0) "$waiting change requests waiting" else null)
                        }
                        ClockButton(myRunningClock, openClock)
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    val visibleTabs = AppTab.entries.filter { it.showInNavigation }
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
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        needsLook = tab == AppTab.MORE && (state.cloudSyncState.status == CloudSyncStatus.ERROR ||
                                            state.priceBookSync.state == PriceBookSyncState.NEEDS_REFRESH)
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
                    val visibleTabs = AppTab.entries.filter { it.showInNavigation }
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
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        needsLook = tab == AppTab.MORE && (state.cloudSyncState.status == CloudSyncStatus.ERROR ||
                                            state.priceBookSync.state == PriceBookSyncState.NEEDS_REFRESH)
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
                                    onOpenDailyLog = { showDailyLog = true }
                                )
                                AppTab.ESTIMATE -> EstimateTabScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenJobs = { showEstimateSwitcher = true },
                                    onOpenClock = openClock,
                                    runningClock = myRunningClock,
                                    onJumpToPriceBook = { backTab = AppTab.ESTIMATE; viewModel.selectTab(AppTab.PRICE_BOOK) },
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
                                AppTab.MORE -> MoreTabScreen(
                                    isAdmin = state.cloudSyncState.isAdmin,
                                    priceBookCount = state.priceBook.size,
                                    priceBookSync = state.priceBookSync.state,
                                    cloudStatus = state.cloudSyncState.status,
                                    onOpen = { backTab = AppTab.MORE; viewModel.selectTab(it) },
                                    onOpenWorkerHours = { showWorkerHours = true },
                                    onOpenDailyLog = { showDailyLog = true },
                                    onOpenSettings = { showBusinessSettings = true },
                                    onOpenAccount = { showAccountSheet = true },
                                    lastBackupMs = remember(showBackup) { viewModel.lastBackupMs },
                                    onOpenBackup = { showBackup = true },
                                    onAddClockWidget = remember { if (ClockWidget.canAdd(clockContext)) ({ ClockWidget.add(clockContext) }) else null }
                                )
                                AppTab.PROPOSAL -> ProposalTabScreen(state = state, viewModel = viewModel, onOpenSettings = { showBusinessSettings = true })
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
                                    onOpenDailyLog = { showDailyLog = true }
                                    )
                                }
                            }
                            }

                            val jobLabel: (Long) -> String = { id ->
                                EstimateEntity.offJob(id)?.projectTitle ?: state.allEstimateSummaries.firstOrNull { it.estimate.id == id }?.estimate
                                    ?.let { e -> e.projectTitle.ifBlank { e.jobAddress.ifBlank { "Job" } } } ?: "Job"
                            }
                            if (showTimeClock && clockTarget != null) {
                                val newTm = clockTarget as? ClockTarget.NewTm
                                val clockPhotos by viewModel.jobPhotos.collectAsState(initial = emptyList())
                                val jobCategories = if (clockJobId != null && clockJobId == state.activeEstimate?.id) {
                                    state.lineItems.map { it.category.trim() }.filter { it.isNotBlank() }
                                } else emptyList()
                                TimeClockDialog(
                                    jobTitle = newTm?.job?.title ?: jobLabel(clockJobId ?: 0L),
                                    isNewTmTarget = newTm != null,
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
                                            is ClockTarget.NewTm -> viewModel.clockInNewTmJob(t.job, task)
                                        }
                                        pickedClockTarget = null
                                        showTimeClock = false
                                    },
                                    onClockOut = {
                                        wrapUpEntry = myRunningClock
                                        showTimeClock = false
                                    },
                                    lunch = myLunch,
                                    lunchJobTitle = myLunch?.let { jobLabel(it.estimateId) }.orEmpty(),
                                    onStartLunch = { viewModel.startLunch(); showTimeClock = false },
                                    onBackFromLunch = {
                                        myLunch?.let { viewModel.clockIn(it.estimateId, laborTaskOf(it)) }
                                        pickedClockTarget = null
                                        showTimeClock = false
                                    },
                                    onAddOffJobTime = { showTimeClock = false; addingTimeAt = it },
                                    onSetTask = { entry, task -> viewModel.setLaborEntryTask(entry, task) },
                                    onAddManual = { hours, note -> clockJobId?.let { viewModel.addManualLaborHours(it, hours, note = note) } },
                                    onEditPunch = { entry -> punchEditing = entry },
                                    onAddPunch = clockJobId?.let { id -> { punchNewJobId = id } },
                                    onOpenJob = if (clockJobId != null && !EstimateEntity.isOffJob(clockJobId) && (state.selectedTab != AppTab.ESTIMATE || state.activeEstimate?.id != clockJobId)) {
                                        {
                                            viewModel.switchEstimate(clockJobId)
                                            viewModel.selectTab(AppTab.ESTIMATE)
                                        }
                                    } else null,
                                    onDismiss = { showTimeClock = false; if (myRunningClock != null) pickedClockTarget = null },
                                    onShowHours = { showTimeClock = false; showWorkerHours = true },
                                    seesEveryone = state.cloudSyncState.isAdmin,
                                    onAddPictures = myRunningClock?.let { punch ->
                                        { uris, file ->
                                            viewModel.addProjectGalleryPhotos(
                                                uris = uris, category = ProjectPhotoCategory.DURING, caption = laborTaskOf(punch),
                                                tempFileToDelete = file, targetEstimateId = punch.estimateId
                                            )
                                        }
                                    },
                                    pictureCount = clockPhotos.count { p ->
                                        myRunningClock != null && p.estimateId == myRunningClock.estimateId && p.uploadedByUid == myUid && p.takenAt >= myRunningClock.startedAt
                                    },
                                    onNotify = { viewModel.notifyMessage(it) }
                                )
                            }
                            if (showBackup && state.cloudSyncState.isAdmin) BackupPage(viewModel) { showBackup = false }
                            addingTimeAt?.let { place ->
                                OffJobTimeDialog(
                                    place,
                                    onAdd = { minutes, note -> viewModel.addOffJobTime(place, minutes, note); addingTimeAt = null },
                                    onDismiss = { addingTimeAt = null }
                                )
                            }
                            if (showWorkerHours) {
                                val quotedHours by viewModel.paidLaborHoursByEstimate.collectAsState()
                                val jobPhotos by viewModel.jobPhotos.collectAsState(initial = emptyList())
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
                                    isOnline = state.priceBookSync.isOnline,
                                    onNotify = { viewModel.notifyMessage(it) },
                                    onDismiss = { showWorkerHours = false },
                                    photos = jobPhotos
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
                                    savedClients = clockClients,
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
                                    onSave = { start, end, brk, note, jobId ->
                                        if (editing != null) viewModel.editLaborEntry(editing, start, end, brk, note, jobId)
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
            onNewTmJob = { showEstimateSwitcher = false; showNewTmJob = true },
            onDuplicate = { viewModel.duplicateEstimate(it) },
            onArchive = { viewModel.archiveEstimate(it) },
            onUnarchive = { viewModel.unarchiveEstimate(it) },
            onUpdateStatus = { id, status -> viewModel.updateEstimateStatus(id, status) },
            onDelete = { viewModel.deleteEstimate(it) },
            onDismiss = { showEstimateSwitcher = false }
        )
    }

    if (showNewTmJob) NewTmJobDialog(
        clients = clockClients,
        onAdd = { job -> showNewTmJob = false; viewModel.addTmJob(job) { viewModel.selectTab(AppTab.ESTIMATE) } },
        onDismiss = { showNewTmJob = false }
    )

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
            onDismiss = { showAccountSheet = false }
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
private fun TabIconWithBadge(tab: AppTab, selected: Boolean, needsLook: Boolean) {
    val icon = @Composable { Icon(tabIcon(tab, selected), contentDescription = if (needsLook) "${tab.label}, something needs a look" else tab.label) }
    if (needsLook) BadgedBox(badge = { Badge(modifier = Modifier.testTag("more_nav_badge")) }) { icon() } else icon()
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
    AppTab.HUB -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    AppTab.ESTIMATE -> if (selected) Icons.Filled.Construction else Icons.Outlined.Construction
    AppTab.CALENDAR -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    AppTab.CLIENTS -> if (selected) Icons.Filled.Groups else Icons.Outlined.Groups
    AppTab.MORE -> Icons.Filled.Menu
    AppTab.PRICE_BOOK -> if (selected) Icons.Filled.Inventory2 else Icons.Outlined.Inventory2
    AppTab.PROPOSAL -> if (selected) Icons.Filled.Description else Icons.Outlined.Description
    AppTab.PROFIT_LOSS -> if (selected) Icons.Filled.BarChart else Icons.Outlined.BarChart
}
