package com.example.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import com.example.domain.BidGuard
import com.example.domain.CalendarPlanner
import com.example.data.CalendarEventEntity
import com.example.data.UniqueIds
import com.example.domain.OldPrices
import com.example.domain.NumberCheck
import com.example.domain.QuoteLookup
import com.example.domain.StoreNumbers
import com.example.domain.TmInvoice
import com.example.data.InvoiceEntity
import kotlinx.coroutines.delay
import com.example.domain.LaborInsightsSummary
import com.example.domain.LaborInsightsCalculator
import com.example.domain.LaborReason
import com.example.domain.LaborDefaults
import kotlinx.coroutines.flow.map
import com.example.data.LaborEntryEntity
import com.example.data.LaborReasonEntity
import kotlinx.coroutines.withTimeoutOrNull
import com.example.domain.ScopePriceSource
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ApprovedScopeSnapshot
import com.example.data.BarcodeScanDestination
import com.example.data.BarcodeScanDraft
import com.example.data.BatchRefreshOutcome
import com.example.data.BatchRefreshQuotaResult
import com.example.data.BatchRefreshSkippedItem
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.CloudCompanyMember
import com.example.data.CloudSyncCoordinator
import com.example.data.CloudSyncUiState
import com.example.data.ClientEntity
import com.example.data.CompanyRoles
import com.example.data.ConfidenceLevel
import com.example.data.ConstructionCategories
import com.example.data.DAILY_BATCH_REFRESH_LIMIT
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.EstimateTemplateEntity
import com.example.data.FirestoreCloudSyncRepository
import com.example.data.GeminiAiService
import com.example.data.GlobalSettings
import com.example.data.HoursCushion
import com.example.data.GroundingSource
import com.example.data.AiItemLookupResult
import com.example.data.HubCurrentWeather
import com.example.data.JobChecklistManager
import com.example.data.JobReceiptEntity
import com.example.data.JobSiteRepository
import com.example.data.OfflineQuickNoteEntity
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.PriceLookupRequest
import com.example.data.PriceLookupResult
import com.example.data.ProjectPhotoCategory
import com.example.data.ProjectPhotoEntity
import com.example.data.ReceiptScanOutcome
import com.example.data.ScopeStatus
import com.example.data.SettingsStore
import com.example.data.VoiceMemoEntity
import com.example.data.WeatherService
import java.io.File
import com.example.domain.ActiveMarginHealthCalculator
import com.example.domain.ActiveMarginHealthSummary
import com.example.domain.ActiveMarginSort
import com.example.domain.BarcodeMaterialParser
import com.example.domain.DoorHand
import com.example.domain.LowesCandidate
import com.example.domain.ItemList
import com.example.domain.LowesFind
import com.example.domain.ChangeOrderCalculator
import com.example.domain.ChangeOrderClock
import com.example.domain.ClientMetricsCalculator
import com.example.domain.ClientsOverviewSummary
import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator
import com.example.domain.EstimateTemplateApplier
import com.example.domain.EstimateTemplateSummary
import com.example.domain.ExteriorScopeDetection
import com.example.domain.ExteriorWeatherRiskAnalyzer
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.MaterialBalance
import com.example.domain.OverheadReceipts
import com.example.domain.MarginHealthBand
import com.example.domain.PendingScopeModification
import com.example.domain.PendingScopeReviewSession
import com.example.domain.PnlCostBasis
import com.example.domain.PnlDashboardSummary
import com.example.domain.PnlStatusFilter
import com.example.domain.PnlTimeframeFilter
import com.example.domain.PriceBookCsvImporter
import com.example.domain.PriceBookMatcher
import com.example.domain.ProfitLossCalculator
import com.example.domain.ProjectWeatherReport
import com.example.domain.ProposalExporter
import com.example.domain.ScopeCommitMode
import com.example.domain.ScopeModifierEngine
import com.example.domain.ScopeReviewAggregator
import com.example.domain.StagedScopeReviewItem
import com.example.domain.TemplateApplyMode
import com.example.domain.WeatherDelayAssessment
import com.example.domain.DailyLog
import com.example.domain.WorkerHours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "JobSiteViewModel"

data class UndoSnackbarEvent(
    val message: String,
    val actionLabel: String = "Undo",
    val onUndo: () -> Unit
)

enum class AppTab(val label: String, val showInNavigation: Boolean = true) {
    HUB("Home"),
    ESTIMATE("Estimate"),
    CALENDAR("Calendar"),
    CLIENTS("Clients"),
    MORE("More"),
    // Opened from More, or from the Estimate screen's Send button; not in the bottom bar.
    PRICE_BOOK("Price Book", showInNavigation = false),
    PROPOSAL("Preview & Send", showInNavigation = false),
    PROFIT_LOSS("P&L", showInNavigation = false);

    /** The tab highlighted in the navigation bar while this screen is shown. */
    val navigationTab: AppTab get() = when (this) {
        PROPOSAL -> ESTIMATE
        PRICE_BOOK, PROFIT_LOSS -> MORE
        else -> this
    }
}

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data class Loading(val statusMessage: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

sealed interface ReceiptSyncStatus {
    data object Ready : ReceiptSyncStatus

    data class Syncing(
        val stageLabel: String,
        val costBasisApplied: Boolean,
        val targetJobTitle: String,
        val amount: Double,
        val actionLabel: String
    ) : ReceiptSyncStatus

    data class SyncedToCloud(
        val companyName: String,
        val targetJobTitle: String,
        val vendorName: String,
        val amount: Double,
        val priceBookUpdatedCount: Int,
        val appliedToCostBasis: Boolean,
        val addedToEstimateQuote: Boolean,
        val syncedAtMs: Long
    ) : ReceiptSyncStatus

    data class SavedOffline(
        val companyName: String,
        val targetJobTitle: String,
        val vendorName: String,
        val amount: Double,
        val priceBookUpdatedCount: Int,
        val appliedToCostBasis: Boolean,
        val addedToEstimateQuote: Boolean
    ) : ReceiptSyncStatus

    data class SyncError(
        val message: String,
        val targetJobTitle: String,
        val vendorName: String,
        val amount: Double,
        val appliedToCostBasis: Boolean,
        val savedReceiptId: Long? = null
    ) : ReceiptSyncStatus
}

sealed interface WeatherUiState {
    data object Idle : WeatherUiState
    data class Loading(val address: String) : WeatherUiState
    data class Loaded(
        val report: ProjectWeatherReport,
        val assessment: WeatherDelayAssessment,
        val addressChecked: String
    ) : WeatherUiState
    data class Error(val message: String, val addressChecked: String) : WeatherUiState
}

sealed interface HubWeatherUiState {
    data object Idle : HubWeatherUiState
    data class NeedsLocationPermission(val wasDenied: Boolean = false) : HubWeatherUiState
    data class Loading(val locationHint: String = "Locating…") : HubWeatherUiState
    data class Loaded(val weather: HubCurrentWeather) : HubWeatherUiState
    data object Offline : HubWeatherUiState
    data class Error(val message: String, val canRequestLocation: Boolean = true) : HubWeatherUiState
}

data class EstimateListSummary(
    val estimate: EstimateEntity,
    val itemCount: Int,
    val grandTotal: BigDecimal,
    val approvedChangeOrderCount: Int = 0,
    val pendingChangeOrderCount: Int = 0
)

data class PendingChangeOrderRequestSummary(
    val changeOrder: ChangeOrderEntity,
    val estimateId: Long,
    val jobName: String,
    val clientName: String,
    val jobStatus: EstimateStatus,
    val itemCount: Int,
    val photoCount: Int
)

data class PendingChangeOrderFocus(
    val estimateId: Long,
    val changeOrderId: Long,
    val requestToken: Long = System.nanoTime()
)

enum class PriceBookSyncState {
    SYNCED,
    PENDING,
    NEEDS_REFRESH
}

data class PriceBookSyncSummary(
    val state: PriceBookSyncState = PriceBookSyncState.SYNCED,
    val label: String = "Synced",
    val detail: String = "Local Price Book ready offline",
    val isOnline: Boolean = true,
    val isActivelySyncing: Boolean = false,
    val totalSkus: Int = 0,
    /** Lines on the open draft whose price is old or missing. */
    val oldOnQuote: Int = 0,
    val lastUpdatedMs: Long? = null
)

data class JobSiteUiState(
    val selectedTab: AppTab = AppTab.HUB,
    val activeEstimate: EstimateEntity? = null,
    val allEstimateSummaries: List<EstimateListSummary> = emptyList(),
    val lineItems: List<EstimateLineItemEntity> = emptyList(),
    val quickNotes: List<OfflineQuickNoteEntity> = emptyList(),
    val voiceMemos: List<VoiceMemoEntity> = emptyList(),
    val calculation: EstimateCalculation = EstimateCalculator.calculate(emptyList(), GlobalSettings()),
    val priceBook: List<PriceBookItemEntity> = emptyList(),
    val priceBookSync: PriceBookSyncSummary = PriceBookSyncSummary(),
    val settings: GlobalSettings = GlobalSettings(),
    val scopeAiState: AiTaskState = AiTaskState.Idle,
    val scopeModifyAiState: AiTaskState = AiTaskState.Idle,
    val priceLookupAiState: AiTaskState = AiTaskState.Idle,
    val receiptScanAiState: AiTaskState = AiTaskState.Idle,
    val proposalScopeAiState: AiTaskState = AiTaskState.Idle,
    val voiceMemoAiState: AiTaskState = AiTaskState.Idle,
    val transcribingMemoId: Long? = null,
    val lastBatchRefreshOutcome: BatchRefreshOutcome? = null,
    val pendingScopeReview: PendingScopeReviewSession? = null,
    val pendingScopeModification: PendingScopeModification? = null,
    val pendingReceiptReview: ReceiptScanOutcome? = null,
    val receiptSyncStatus: ReceiptSyncStatus = ReceiptSyncStatus.Ready,
    val pendingCsvImport: PendingCsvImportState? = null,
    val isBarcodeScannerOpen: Boolean = false,
    val pendingBarcodeScan: BarcodeScanDraft? = null,
    val barcodeLookupAiState: AiTaskState = AiTaskState.Idle,
    val barcodeLookupSources: List<GroundingSource> = emptyList(),
    val proposalGroupedView: Boolean = false,
    val pnlStatusFilter: PnlStatusFilter = PnlStatusFilter.APPROVED_WON,
    val pnlTimeframeFilter: PnlTimeframeFilter = PnlTimeframeFilter.ALL_TIME,
    val pnlCostBasis: PnlCostBasis = PnlCostBasis.QUOTED,
    val pnlHealthBandFilter: MarginHealthBand? = null,
    val pnlSummary: PnlDashboardSummary = PnlDashboardSummary(),
    val activeMarginHealth: ActiveMarginHealthSummary = ActiveMarginHealthSummary(),
    val clientsSummary: ClientsOverviewSummary = ClientsOverviewSummary(),
    val estimateTemplates: List<EstimateTemplateSummary> = emptyList(),
    val projectPhotos: List<ProjectPhotoEntity> = emptyList(),
    val activeJobReceipts: List<JobReceiptEntity> = emptyList(),
    val activeJobChangeOrders: List<ChangeOrderEntity> = emptyList(),
    val pendingChangeOrderRequests: List<PendingChangeOrderRequestSummary> = emptyList(),
    val changeOrdersSummary: JobChangeOrdersSummary = JobChangeOrdersSummary(),
    val exteriorScope: ExteriorScopeDetection = ExteriorScopeDetection(),
    val weatherUiState: WeatherUiState = WeatherUiState.Idle,
    val cloudSyncState: CloudSyncUiState = CloudSyncUiState()
) {
    /** The open job's running material tab. */
    val materialBalance: MaterialBalance by lazy {
        MaterialBalance.of(calculation, changeOrdersSummary, activeJobReceipts, activeEstimate?.isTimeAndMaterials == true)
    }

    /** Company settings with the open quote's own rates when it's closed out. */
    val quoteSettings: GlobalSettings
        get() = activeEstimate?.ratesFor(settings) ?: settings

    /** The rates items going onto this quote are charged at; the company's when it isn't the open one. */
    fun ratesForQuote(estimateId: Long): GlobalSettings =
        activeEstimate?.takeIf { it.id == estimateId }?.ratesFor(settings) ?: settings

    val pendingQuickNotes: List<OfflineQuickNoteEntity>
        get() = quickNotes.filter { !it.isConverted }

    val untranscribedVoiceMemos: List<VoiceMemoEntity>
        get() = voiceMemos.filter { !it.isTranscribed }

    val activeEstimateSummaries: List<EstimateListSummary>
        get() = allEstimateSummaries
            .filter { !it.estimate.isArchived }
            .sortedWith(
                compareBy<EstimateListSummary> { it.estimate.estimateStatus().sortPriority }
                    .thenByDescending { it.estimate.approvedAtMs ?: 0L }
                    .thenByDescending { it.estimate.updatedAt }
            )

    /**
     * Active accepted jobs (`Won / In Progress`) ordered by `scheduled_date` ascending when set,
     * followed by unscheduled active jobs ordered by most recently approved / updated.
     */
    val acceptedScheduledJobs: List<EstimateListSummary>
        get() = allEstimateSummaries
            .filter {
                !it.estimate.isArchived &&
                    it.estimate.estimateStatus() == EstimateStatus.WON_IN_PROGRESS
            }
            .sortedWith(
                compareBy<EstimateListSummary> { it.estimate.scheduledDateMs == null }
                    .thenBy { it.estimate.scheduledDateMs ?: Long.MAX_VALUE }
                    .thenByDescending { it.estimate.approvedAtMs ?: 0L }
                    .thenByDescending { it.estimate.updatedAt }
            )

    val archivedEstimateSummaries: List<EstimateListSummary>
        get() = allEstimateSummaries
            .filter { it.estimate.isArchived }
            .sortedByDescending { it.estimate.archivedAt ?: it.estimate.updatedAt }
}

/** Turns low-level network errors into a plain-English message for the field. */
internal fun userFacingAiError(e: Throwable, fallback: String): String {
    var cause: Throwable? = e
    while (cause != null) {
        if (cause is java.net.UnknownHostException ||
            cause.message?.contains("Unable to resolve host", ignoreCase = true) == true
        ) {
            return "Can't reach the AI servers. Check your signal or Wi-Fi, turn off any VPN or ad-blocking " +
                "Private DNS, then try again."
        }
        if (cause.message?.contains("App Check", ignoreCase = true) == true) {
            return "This phone isn't approved for the built-in AI yet. Open More, then Account and syncing → " +
                "AI access, copy the token and add it in Firebase Console → App Check → Manage debug tokens. " +
                "Or use your own Gemini key."
        }
        if (cause is kotlinx.coroutines.TimeoutCancellationException ||
            (cause is java.net.SocketTimeoutException && cause.message?.contains("connect", ignoreCase = true) != true)
        ) {
            return "The AI took too long to answer. Try again — fewer or smaller photos make it faster."
        }
        if (cause is java.net.SocketTimeoutException || cause is java.net.ConnectException ||
            cause is java.net.SocketException || cause is javax.net.ssl.SSLException
        ) {
            return "The connection to the AI servers dropped (we already retried). Move to better signal and try again."
        }
        cause = cause.cause
    }
    return e.message?.takeIf { it.isNotBlank() } ?: fallback
}


/** A quote that's about to go out with [missing] or [old] prices ("name: what's wrong"); [send] carries on anyway. */
data class OldPriceWarning(
    val estimateId: Long,
    val quoteTitle: String,
    val missing: List<String>,
    val old: List<String>,
    val canRefresh: Boolean,
    /** Items whose Lowe's number nobody has checked. */
    val numbers: List<String> = emptyList(),
    val send: () -> Unit
)

/** A draft that's about to go out, with its man-hours to look over first; [send] carries on. */
data class LaborWarning(val estimateId: Long, val quoteTitle: String, val check: com.example.domain.QuoteLaborCheck.Result, val key: Int, val send: () -> Unit)

class JobSiteViewModel(
    private val repository: JobSiteRepository,
    private val aiService: GeminiAiService,
    private val weatherService: WeatherService? = null,
    private val cloudSyncRepository: FirestoreCloudSyncRepository? = null,
    private val settingsStore: SettingsStore? = null,
    private val currentUserId: String? = null,
    private val companyId: String? = null,
    private val userRole: String = CompanyRoles.MEMBER,
    private val userDisplayName: String = "",
    private val userEmail: String = ""
) : ViewModel() {

    private sealed interface RawWeatherState {
        data object Idle : RawWeatherState
        data class Loading(val address: String) : RawWeatherState
        data class Loaded(val report: ProjectWeatherReport, val addressChecked: String) : RawWeatherState
        data class Error(val message: String, val addressChecked: String) : RawWeatherState
    }

    private val _selectedTab = MutableStateFlow(AppTab.HUB)
    private val _scopeAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _scopeModifyAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _priceLookupAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _receiptScanAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _proposalScopeAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _voiceMemoAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _transcribingMemoId = MutableStateFlow<Long?>(null)
    private val _lastBatchRefresh = MutableStateFlow<BatchRefreshOutcome?>(null)
    private val _pendingScopeReview = MutableStateFlow<PendingScopeReviewSession?>(null)
    private val _pendingScopeModification = MutableStateFlow<PendingScopeModification?>(null)

    /** Result of the rules-based deck check (no AI), shown in the Deck check window when not null. */
    private val _deckCheck = MutableStateFlow<com.example.domain.DeckCheckResult?>(null)
    val deckCheck: StateFlow<com.example.domain.DeckCheckResult?> = _deckCheck.asStateFlow()

    /** A "Find at Lowe's" search: still running while [result] is null. */
    data class LowesFindUi(val line: EstimateLineItemEntity, val itemName: String, val result: LowesFind?, val bookRows: Map<String, PriceBookItemEntity> = emptyMap())

    private val _lowesFind = MutableStateFlow<LowesFindUi?>(null)
    val lowesFind: StateFlow<LowesFindUi?> = _lowesFind.asStateFlow()
    private var lowesFindJob: Job? = null

    /** A whole-quote lookup: still running while [rows] is null, then waiting to be looked over. */
    data class QuoteLookupUi(
        val estimateId: Long,
        val total: Int,
        /** How many items are being searched for again, one at a time. */
        val secondLook: Int = 0,
        val rows: List<QuoteLookup.Row>? = null,
        /** Items nothing was found for, and why. */
        val missed: List<Pair<String, String>> = emptyList(),
        val searches: List<String> = emptyList()
    )

    private val _quoteLookup = MutableStateFlow<QuoteLookupUi?>(null)
    val quoteLookup: StateFlow<QuoteLookupUi?> = _quoteLookup.asStateFlow()
    private var quoteLookupJob: Job? = null

    /** Which quote prices came from Google, and when. */
    val googlePriceMarks: StateFlow<Map<String, Long>> = repository.googlePrices.marks

    /** Which item numbers a person checked, and which only came from a search. */
    val numberMarks: StateFlow<Map<String, Boolean>> = repository.numberChecks.marks

    /** "It's right": the number stops asking to be checked, on every quote. */
    fun confirmItemNumber(line: EstimateLineItemEntity) {
        repository.numberChecks.confirmFor(line.clientItemNumber, line.itemName)
        _snackbarEvents.tryEmit("Item ${line.clientItemNumber} is marked as checked.")
    }

    /** "Still good": the price on this line was checked today. */
    fun priceStillGood(line: EstimateLineItemEntity) {
        if (!requireAdminPermission("edit scope line items") || isQuoteLocked(line.estimateId)) return
        viewModelScope.launch {
            val item = repository.priceStillGood(line, System.currentTimeMillis())
            if (item == null) {
                _snackbarEvents.tryEmit("Give this item its right number first, then its price can be saved.")
                return@launch
            }
            _snackbarEvents.tryEmit("${EstimateCalculator.formatCurrency(item.unitCost)} is saved as checked today.")
            runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(listOf(item)) }
        }
    }

    /** A line by the foot that has a whole board's or sheet's price: counts it by the piece instead. */
    fun countByPiece(line: EstimateLineItemEntity, pieces: com.example.domain.UnitPrice.Pieces) {
        if (!requireAdminPermission("edit scope line items") || isQuoteLocked(line.estimateId)) return
        viewModelScope.launch {
            val now = repository.getLineItemsSnapshot(line.estimateId).firstOrNull { it.id == line.id } ?: return@launch
            if (now.qty != line.qty || now.unit != line.unit || now.unitMaterialCost != line.unitMaterialCost) return@launch
            repository.updateLineItem(com.example.domain.UnitPrice.byPiece(now, pieces))
            // The hours were figured by the foot and still hold
            repository.laborReasons.first()[line.id]?.let { repository.saveLaborReasons(listOf(com.example.data.LaborReasonEntity.of(line, it.copy(qty = pieces.count.toDouble())))) }
            repository.touchEstimateAttribution(line.estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            _snackbarEvents.tryEmit("Now ${pieces.count} ${pieces.size} ${pieces.unit}s at ${EstimateCalculator.formatCurrency(line.unitMaterialCost)} each.")
        }
    }

    /** "Wrong number": only ever from a tap. */
    fun itemNumberIsWrong(line: EstimateLineItemEntity) {
        if (!requireAdminPermission("edit scope line items") || isQuoteLocked(line.estimateId)) return
        viewModelScope.launch {
            val changes = repository.takeNumberOff(line)
            _snackbarEvents.tryEmit("Item ${line.clientItemNumber} is off this line" + (if (changes != null) " and out of your Price Book" else "") + ". Tap Find at Lowe's, or type the right one under Details.")
            if (changes != null) runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(changes.save) }
        }
    }
    private val _pendingReceipt = MutableStateFlow<ReceiptScanOutcome?>(null)
    private val _receiptSyncStatus = MutableStateFlow<ReceiptSyncStatus>(ReceiptSyncStatus.Ready)
    private val _pendingCsvImport = MutableStateFlow<PendingCsvImportState?>(null)
    private val _isBarcodeScannerOpen = MutableStateFlow(false)
    private val _barcodeDestination = MutableStateFlow(BarcodeScanDestination.ESTIMATE_PREFERRED)
    private val _pendingBarcodeScan = MutableStateFlow<BarcodeScanDraft?>(null)
    private val _barcodeLookupAiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _barcodeLookupSources = MutableStateFlow<List<GroundingSource>>(emptyList())
    private val _proposalGrouped = MutableStateFlow(false)
    private val _pnlStatusFilter = MutableStateFlow(PnlStatusFilter.APPROVED_WON)
    private val _pnlTimeframeFilter = MutableStateFlow(PnlTimeframeFilter.ALL_TIME)
    private val _pnlCostBasis = MutableStateFlow(PnlCostBasis.QUOTED)
    private val _pnlHealthBandFilter = MutableStateFlow<MarginHealthBand?>(null)
    private val _activeMarginTargetPct = MutableStateFlow(15.0)
    private val _activeMarginSort = MutableStateFlow(ActiveMarginSort.LOWEST_FIRST)
    private val _rawWeatherState = MutableStateFlow<RawWeatherState>(RawWeatherState.Idle)
    private var weatherFetchJob: Job? = null
    private val _hubWeatherState = MutableStateFlow<HubWeatherUiState>(HubWeatherUiState.Idle)
    val hubWeatherState: StateFlow<HubWeatherUiState> = _hubWeatherState.asStateFlow()
    private var hubWeatherFetchJob: Job? = null
    private var lastHubManualLocationQuery: String? = null
    private var batchRefreshJob: Job? = null
    private val batchRefreshStopRequested = AtomicBoolean(false)

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _undoSnackbarEvents = MutableSharedFlow<UndoSnackbarEvent>(extraBufferCapacity = 4)
    /** Snackbars with an "Undo" action (e.g. after deleting a line item). */
    val undoSnackbarEvents: SharedFlow<UndoSnackbarEvent> = _undoSnackbarEvents.asSharedFlow()

    // Holds the ask until the Estimate screen is up to take it; it isn't yet when the ask comes from Preview
    private val _openScopeSectionEvents = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val openScopeSectionEvents: Flow<Unit> = _openScopeSectionEvents.receiveAsFlow()

    private val _openQuoteSectionEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val openQuoteSectionEvents: SharedFlow<Unit> = _openQuoteSectionEvents.asSharedFlow()

    private val _focusedChangeOrderTarget = MutableStateFlow<PendingChangeOrderFocus?>(null)
    val focusedChangeOrderTarget: StateFlow<PendingChangeOrderFocus?> = _focusedChangeOrderTarget.asStateFlow()

    private val cloudSyncCoordinator: CloudSyncCoordinator? =
        if (cloudSyncRepository != null && settingsStore != null && !currentUserId.isNullOrBlank() && !companyId.isNullOrBlank()) {
            CloudSyncCoordinator(
                localRepository = repository,
                cloudRepository = cloudSyncRepository,
                settingsStore = settingsStore,
                currentUserId = currentUserId,
                companyId = companyId,
                initialUserRole = userRole,
                scope = viewModelScope,
                onCustomApiKeyChanged = { activeKey ->
                    aiService.setActiveCustomApiKey(activeKey)
                }
            )
        } else {
            null
        }

    private val cloudSyncStateFlow: StateFlow<CloudSyncUiState> =
        cloudSyncCoordinator?.syncState ?: MutableStateFlow(CloudSyncUiState(currentUserRole = userRole)).asStateFlow()

    init {
        viewModelScope.launch { repository.targetMarginPctFlow.collect { _activeMarginTargetPct.value = it } }
        viewModelScope.launch {
            cloudSyncStateFlow.collect { syncState ->
                if (!syncState.isAdmin && _selectedTab.value == AppTab.PROFIT_LOSS) {
                    _selectedTab.value = AppTab.HUB
                    _snackbarEvents.tryEmit("P&L analytics are restricted to Company Admins.")
                }
            }
        }
        if (cloudSyncCoordinator != null) {
            cloudSyncCoordinator.start()
            viewModelScope.launch {
                sweepExpiredPendingEstimatesInternal()
            }
        } else {
            viewModelScope.launch {
                repository.ensureInitialized()
                repository.clearStarterNumbers()
                sweepExpiredPendingEstimatesInternal()
            }
        }
    }

    fun triggerCloudSyncNow() {
        cloudSyncCoordinator?.syncNow()
    }

    fun regenerateCompanyInviteCode() {
        val repo = cloudSyncRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        val cid = companyId?.takeIf { it.isNotBlank() } ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only company admins can regenerate the invite code.")
            return
        }
        viewModelScope.launch {
            cloudSyncCoordinator?.setTeamActionInProgress(true)
            val result = repo.regenerateInviteCode(
                userId = uid,
                companyId = cid,
                currentInviteCode = sync.inviteCode,
                companyName = sync.companyName.ifBlank { uiState.value.settings.contractorCompany }
            )
            cloudSyncCoordinator?.setTeamActionInProgress(false)
            result
                .onSuccess { newCode ->
                    _snackbarEvents.tryEmit("New company invite code generated: $newCode")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to regenerate invite code.")
                }
        }
    }

    fun removeCompanyMember(member: CloudCompanyMember) {
        val repo = cloudSyncRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        val cid = companyId?.takeIf { it.isNotBlank() } ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only company admins can remove team members.")
            return
        }
        if (member.userId == uid) {
            _snackbarEvents.tryEmit("You cannot remove yourself from the company.")
            return
        }
        if (sync.companyOwnerUid.isNotBlank() && member.userId == sync.companyOwnerUid) {
            _snackbarEvents.tryEmit("The founding company owner cannot be removed.")
            return
        }
        viewModelScope.launch {
            cloudSyncCoordinator?.setTeamActionInProgress(true)
            val result = repo.removeCompanyMember(
                adminUserId = uid,
                companyId = cid,
                targetUserId = member.userId
            )
            cloudSyncCoordinator?.setTeamActionInProgress(false)
            result
                .onSuccess {
                    val label = member.displayName.ifBlank { member.email.ifBlank { "Member" } }
                    _snackbarEvents.tryEmit("Removed $label from ${sync.companyName.ifBlank { "the company" }}.")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to remove team member.")
                }
        }
    }

    fun updateCompanyMemberRole(member: CloudCompanyMember, newRole: String) {
        val repo = cloudSyncRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        val cid = companyId?.takeIf { it.isNotBlank() } ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only company admins can change member roles.")
            return
        }
        if (member.userId == uid) {
            _snackbarEvents.tryEmit("You cannot change your own role.")
            return
        }
        if (sync.companyOwnerUid.isNotBlank() && member.userId == sync.companyOwnerUid) {
            _snackbarEvents.tryEmit("The founding company owner must remain an Admin.")
            return
        }
        if (member.role == newRole) return
        viewModelScope.launch {
            cloudSyncCoordinator?.setTeamActionInProgress(true)
            val result = repo.updateCompanyMemberRole(
                adminUserId = uid,
                companyId = cid,
                targetUserId = member.userId,
                newRole = newRole
            )
            cloudSyncCoordinator?.setTeamActionInProgress(false)
            result
                .onSuccess {
                    val label = member.displayName.ifBlank { member.email.ifBlank { "Team member" } }
                    val msg = if (newRole == CompanyRoles.ADMIN) {
                        "Promoted $label to Admin."
                    } else {
                        "Changed $label to Crew Member."
                    }
                    _snackbarEvents.tryEmit(msg)
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to update team member role.")
                }
        }
    }

    fun saveCompanyFinancialOverhead(monthlyOverheadCost: Double, notes: String) {
        val coordinator = cloudSyncCoordinator ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only company admins can edit private company financials.")
            return
        }
        val state = uiState.value
        viewModelScope.launch {
            coordinator.syncAdminFinancialSummary(
                summary = state.pnlSummary,
                targetMarginPct = _activeMarginTargetPct.value,
                monthlyOverheadCost = monthlyOverheadCost.coerceAtLeast(0.0),
                notes = notes
            )
                .onSuccess {
                    _snackbarEvents.tryEmit("Private company financials synced to Admin workspace.")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to save company financials.")
                }
        }
    }

    fun saveCustomGeminiApiKey(rawKey: String) {
        val coordinator = cloudSyncCoordinator ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only Company Admins can configure a custom Gemini API key.")
            return
        }
        viewModelScope.launch {
            coordinator.setCustomGeminiKeyBusy(isSaving = true)
            val result = coordinator.saveCustomGeminiApiKey(rawKey)
            result
                .onSuccess { masked ->
                    _snackbarEvents.tryEmit("Saved Custom Gemini API Key ($masked).")
                }
                .onFailure { err ->
                    coordinator.setCustomGeminiKeyBusy(isSaving = false)
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to save custom Gemini API key.")
                }
        }
    }

    fun testCustomGeminiApiKey(draftKey: String) {
        val coordinator = cloudSyncCoordinator ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only Company Admins can test the Gemini API key.")
            return
        }
        val candidate = draftKey.trim().takeIf { it.isNotBlank() }
        viewModelScope.launch {
            coordinator.setCustomGeminiKeyBusy(isTesting = true)
            try {
                val testResult = aiService.testApiKey(candidateKey = candidate)
                coordinator.recordCustomGeminiKeyTestResult(
                    testedCandidateKey = candidate,
                    result = testResult
                )
                if (testResult.success) {
                    _snackbarEvents.tryEmit(testResult.message)
                } else {
                    _snackbarEvents.tryEmit("Key test failed: ${testResult.message}")
                }
            } catch (e: CancellationException) {
                coordinator.setCustomGeminiKeyBusy(isTesting = false)
                throw e
            } catch (e: Exception) {
                coordinator.setCustomGeminiKeyBusy(isTesting = false)
                _snackbarEvents.tryEmit(e.localizedMessage ?: "Failed to test Gemini API key.")
            }
        }
    }

    fun clearCustomGeminiApiKey() {
        val coordinator = cloudSyncCoordinator ?: return
        val sync = uiState.value.cloudSyncState
        if (!sync.isAdmin) {
            _snackbarEvents.tryEmit("Only Company Admins can clear the custom Gemini API key.")
            return
        }
        viewModelScope.launch {
            coordinator.setCustomGeminiKeyBusy(isClearing = true)
            val result = coordinator.clearCustomGeminiApiKey()
            result
                .onSuccess {
                    _snackbarEvents.tryEmit("Switched back to Built-in Default Key (Firebase AI Logic).")
                }
                .onFailure { err ->
                    coordinator.setCustomGeminiKeyBusy(isClearing = false)
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to clear custom Gemini API key.")
                }
        }
    }

    fun prepareForSignOut() {
        cloudSyncCoordinator?.stop()
        aiService.setActiveCustomApiKey(null)
        settingsStore?.let { store ->
            viewModelScope.launch(NonCancellable) {
                runCatching { store.clearCachedAdminGeminiConfig() }
            }
        }
    }

    override fun onCleared() {
        cloudSyncCoordinator?.stop()
        aiService.setActiveCustomApiKey(null)
        super.onCleared()
    }

    private val resolvedActiveEstimateId: StateFlow<Long?> = combine(
        repository.activeEstimateIdFlow,
        repository.allEstimates
    ) { savedId, estimates ->
        if (estimates.isEmpty()) null
        else if (savedId != null && estimates.any { it.id == savedId }) savedId
        else estimates.firstOrNull { !it.isArchived }?.id ?: estimates.first().id
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeEstimateFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(null) else repository.observeEstimate(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeLineItemsFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeLineItems(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeQuickNotesFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeQuickNotes(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeVoiceMemosFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeVoiceMemos(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeProjectPhotosFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeProjectPhotos(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeJobReceiptsFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeJobReceipts(id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeChangeOrdersFlow = resolvedActiveEstimateId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeChangeOrders(id)
    }

    private val activePhotosAndReceiptsFlow = combine(
        activeProjectPhotosFlow,
        activeJobReceiptsFlow,
        activeChangeOrdersFlow
    ) { photos, receipts, changeOrders -> Triple(photos, receipts, changeOrders) }

    private val barcodeScannerFlow = combine(
        _isBarcodeScannerOpen,
        _pendingBarcodeScan,
        _barcodeLookupAiState,
        _barcodeLookupSources,
        _pendingCsvImport
    ) { isOpen, draft, lookupState, sources, csvImport ->
        BarcodeScannerBundle(isOpen, draft, lookupState, sources, csvImport)
    }

    private val fieldCaptureFlow = combine(
        activeQuickNotesFlow,
        activeVoiceMemosFlow,
        _voiceMemoAiState,
        _transcribingMemoId,
        barcodeScannerFlow
    ) { quickNotes, voiceMemos, voiceAiState, transcribingId, barcodeBundle ->
        FieldCaptureBundle(quickNotes, voiceMemos, voiceAiState, transcribingId, barcodeBundle)
    }

    // These refigure every job each time any line is saved, so they stay off the main thread
    private val estimateSummariesFlow = combine(
        repository.allEstimates,
        repository.allLineItems,
        repository.allChangeOrders,
        repository.settingsFlow
    ) { estimates, allLines, allChangeOrders, settings ->
        val linesByEstimate = allLines.groupBy { it.estimateId }
        val cosByEstimate = allChangeOrders.groupBy { it.estimateId }
        val estimatesById = estimates.associateBy { it.id }

        val summaries = estimates.map { est ->
            val items = linesByEstimate[est.id].orEmpty()
            val calc = EstimateCalculator.calculate(items, est.ratesFor(settings))
            val coSummary = ChangeOrderCalculator.summarizeJob(calc, cosByEstimate[est.id].orEmpty(), est.ratesFor(settings))
            EstimateListSummary(
                estimate = est,
                itemCount = items.size,
                grandTotal = coSummary.revisedContractTotal,
                approvedChangeOrderCount = coSummary.approvedCount,
                pendingChangeOrderCount = coSummary.pendingCount
            )
        }

        val pendingRequests = allChangeOrders
            .asSequence()
            .filter { it.isPendingApproval }
            .mapNotNull { co ->
                val parentEst = estimatesById[co.estimateId] ?: return@mapNotNull null
                if (parentEst.isArchived) return@mapNotNull null
                PendingChangeOrderRequestSummary(
                    changeOrder = co,
                    estimateId = parentEst.id,
                    jobName = parentEst.projectTitle.ifBlank { "Untitled Estimate #${parentEst.id}" },
                    clientName = parentEst.clientName.trim(),
                    jobStatus = parentEst.estimateStatus(),
                    itemCount = co.items().size,
                    photoCount = co.photoIds().size
                )
            }
            .sortedByDescending { it.changeOrder.createdAt }
            .toList()

        summaries to pendingRequests
    }.flowOn(Dispatchers.Default)

    private val coreDataFlow = combine(
        activeEstimateFlow,
        estimateSummariesFlow,
        activeLineItemsFlow,
        repository.priceBookItems,
        repository.settingsFlow
    ) { activeEst, summariesAndPending, lineItems, priceBook, settings ->
        CoreDataBundle(
            activeEstimate = activeEst,
            summaries = summariesAndPending.first,
            pendingChangeOrderRequests = summariesAndPending.second,
            lineItems = lineItems,
            priceBook = priceBook,
            settings = settings
        )
    }

    private val aiAndUiFlow = combine(
        _selectedTab,
        _scopeAiState,
        _priceLookupAiState,
        _receiptScanAiState,
        _proposalGrouped
    ) { tab, scopeState, lookupState, receiptState, grouped ->
        UiMetaBundle(tab, scopeState, lookupState, receiptState, grouped)
    }

    private val receiptReviewFlow = combine(
        _pendingReceipt,
        _receiptSyncStatus,
        _pendingScopeReview,
        _scopeModifyAiState,
        _pendingScopeModification
    ) { pending, syncStatus, scopeReview, scopeModifyState, scopeMod ->
        ReviewStagingBundle(
            pendingReceipt = pending,
            receiptSyncStatus = syncStatus,
            pendingScopeReview = scopeReview,
            scopeModifyAiState = scopeModifyState,
            pendingScopeModification = scopeMod
        )
    }

    private val syncMetaFlow = combine(
        _lastBatchRefresh,
        receiptReviewFlow,
        _proposalScopeAiState,
        repository.isOnlineFlow,
        fieldCaptureFlow
    ) { batchOutcome, staging, proposalScopeState, isOnline, fieldCapture ->
        SyncMetaBundle(
            lastBatchRefresh = batchOutcome,
            pendingReceipt = staging.pendingReceipt,
            receiptSyncStatus = staging.receiptSyncStatus,
            pendingScopeReview = staging.pendingScopeReview,
            scopeModifyAiState = staging.scopeModifyAiState,
            pendingScopeModification = staging.pendingScopeModification,
            proposalScopeAiState = proposalScopeState,
            isOnline = isOnline,
            fieldCapture = fieldCapture
        )
    }

    private val activeMarginPrefsFlow = combine(
        _activeMarginTargetPct,
        _activeMarginSort,
        _pnlCostBasis,
        _pnlHealthBandFilter
    ) { targetPct, sortMode, costBasis, healthBandFilter ->
        PnlPrefsBundle(
            targetMarginPct = targetPct,
            sortMode = sortMode,
            costBasis = costBasis,
            healthBandFilter = healthBandFilter
        )
    }

    private val pnlFiltersAndMarginPrefsFlow = combine(
        _pnlStatusFilter,
        _pnlTimeframeFilter,
        activeMarginPrefsFlow
    ) { statusFilter, timeframeFilter, marginPrefs ->
        Triple(statusFilter, timeframeFilter, marginPrefs)
    }

    private data class PnlSourceRecords(
        val receipts: List<JobReceiptEntity>,
        val changeOrders: List<ChangeOrderEntity>,
        val invoices: List<InvoiceEntity>,
        val labor: List<LaborEntryEntity>,
        val crewCostPerHour: Double
    )

    private val pnlSourceRecordsFlow = combine(
        repository.allReceipts,
        repository.allChangeOrders,
        repository.observeInvoices(),
        repository.observeLaborEntries(),
        repository.crewCostPerHourFlow
    ) { receipts, changeOrders, invoices, labor, crewCost ->
        PnlSourceRecords(receipts, changeOrders, invoices, labor, crewCost)
    }

    private val pnlBundleFlow = combine(
        repository.allEstimates,
        repository.allLineItems,
        pnlSourceRecordsFlow,
        repository.settingsFlow,
        pnlFiltersAndMarginPrefsFlow
    ) { estimates, allLines, receiptsAndCos, settings, filtersAndPrefs ->
        val allReceipts = receiptsAndCos.receipts
        val allChangeOrders = receiptsAndCos.changeOrders
        val (statusFilter, timeframeFilter, prefs) = filtersAndPrefs
        val summary = ProfitLossCalculator.calculate(
            estimates = estimates,
            allLineItems = allLines,
            settings = settings,
            statusFilter = statusFilter,
            timeframeFilter = timeframeFilter,
            allReceipts = allReceipts,
            allChangeOrders = allChangeOrders,
            costBasis = prefs.costBasis,
            allInvoices = receiptsAndCos.invoices,
            allLaborEntries = receiptsAndCos.labor,
            crewCostPerHour = receiptsAndCos.crewCostPerHour,
            targetMarginPct = prefs.targetMarginPct
        )
        val marginHealth = ActiveMarginHealthCalculator.calculate(
            estimates = estimates,
            allLineItems = allLines,
            settings = settings,
            targetMarginPct = prefs.targetMarginPct,
            sortMode = prefs.sortMode,
            allChangeOrders = allChangeOrders,
            allReceipts = allReceipts,
            costBasis = prefs.costBasis,
            allLaborEntries = receiptsAndCos.labor,
            crewCostPerHour = receiptsAndCos.crewCostPerHour
        )
        PnlBundle(
            statusFilter = statusFilter,
            timeframeFilter = timeframeFilter,
            costBasis = prefs.costBasis,
            healthBandFilter = prefs.healthBandFilter,
            summary = summary,
            activeMarginHealth = marginHealth
        )
    }.flowOn(Dispatchers.Default)

    private val clientsSummaryFlow = combine(
        repository.allClients,
        repository.allEstimates,
        repository.allLineItems,
        repository.settingsFlow,
        combine(repository.allChangeOrders, repository.observeInvoices()) { cos, invoices -> cos to invoices }
    ) { clients, estimates, allLines, settings, (changeOrders, invoices) ->
        ClientMetricsCalculator.calculate(
            clients = clients,
            estimates = estimates,
            allLineItems = allLines,
            settings = settings,
            allChangeOrders = changeOrders,
            allInvoices = invoices
        )
    }.flowOn(Dispatchers.Default)

    private val estimateTemplatesFlow = combine(
        repository.allTemplates,
        repository.allTemplateItems,
        repository.priceBookItems,
        repository.settingsFlow
    ) { templates, templateItems, priceBook, settings ->
        EstimateTemplateApplier.summarizeTemplates(
            templates = templates,
            allTemplateItems = templateItems,
            priceBook = priceBook,
            settings = settings
        )
    }.flowOn(Dispatchers.Default)

    private val directoryAndTemplatesFlow = combine(
        clientsSummaryFlow,
        estimateTemplatesFlow,
        activePhotosAndReceiptsFlow,
        _rawWeatherState,
        cloudSyncStateFlow
    ) { clientsSummary, templates, photosReceiptsCos, rawWeather, cloudSync ->
        DirectoryAndTemplatesBundle(
            clientsSummary = clientsSummary,
            templates = templates,
            projectPhotos = photosReceiptsCos.first,
            activeJobReceipts = photosReceiptsCos.second,
            activeJobChangeOrders = photosReceiptsCos.third,
            rawWeather = rawWeather,
            cloudSync = cloudSync
        )
    }

    val uiState: StateFlow<JobSiteUiState> = combine(
        coreDataFlow,
        aiAndUiFlow,
        syncMetaFlow,
        pnlBundleFlow,
        directoryAndTemplatesFlow
    ) { core, meta, syncMeta, pnl, dirTemplates ->
        val quoteSettings = core.activeEstimate?.ratesFor(core.settings) ?: core.settings
        val calc = EstimateCalculator.calculate(core.lineItems, quoteSettings)
        val changeOrdersSummary = ChangeOrderCalculator.summarizeJob(
            baseCalculation = calc,
            changeOrders = dirTemplates.activeJobChangeOrders,
            settings = quoteSettings,
            priceBook = core.priceBook
        )
        val priceBookSync = computePriceBookSyncSummary(
            priceBook = core.priceBook,
            oldOnQuote = if (core.activeEstimate?.takesPriceBookUpdates == true) {
                val now = System.currentTimeMillis()
                (OldPrices.find(core.lineItems, core.priceBook, now, repository.googlePrices.marks.value).filter { it.canLookUp }.map { it.line.id } +
                    StoreNumbers.missing(core.lineItems, core.priceBook, now).map { it.id }).distinct().size
            } else {
                0
            },
            priceLookupAiState = meta.priceLookupAiState,
            receiptScanAiState = meta.receiptScanAiState,
            pendingReceiptReview = syncMeta.pendingReceipt,
            isOnline = syncMeta.isOnline
        )
        val exteriorScope = ExteriorWeatherRiskAnalyzer.detectExteriorScope(
            estimate = core.activeEstimate,
            lineItems = core.lineItems
        )
        val activeAddr = core.activeEstimate?.jobAddress?.trim().orEmpty()
        val resolvedWeatherState = when (val raw = dirTemplates.rawWeather) {
            is RawWeatherState.Idle -> WeatherUiState.Idle
            is RawWeatherState.Loading -> if (raw.address.equals(activeAddr, ignoreCase = true)) {
                WeatherUiState.Loading(raw.address)
            } else {
                WeatherUiState.Idle
            }
            is RawWeatherState.Loaded -> if (activeAddr.isNotBlank() && raw.addressChecked.equals(activeAddr, ignoreCase = true)) {
                WeatherUiState.Loaded(
                    report = raw.report,
                    assessment = ExteriorWeatherRiskAnalyzer.evaluateForecast(
                        days = raw.report.days,
                        exteriorScope = exteriorScope
                    ),
                    addressChecked = raw.addressChecked
                )
            } else {
                WeatherUiState.Idle
            }
            is RawWeatherState.Error -> if (activeAddr.isNotBlank() && raw.addressChecked.equals(activeAddr, ignoreCase = true)) {
                WeatherUiState.Error(raw.message, raw.addressChecked)
            } else {
                WeatherUiState.Idle
            }
        }

        JobSiteUiState(
            selectedTab = meta.tab,
            activeEstimate = core.activeEstimate,
            allEstimateSummaries = core.summaries,
            lineItems = core.lineItems,
            quickNotes = syncMeta.fieldCapture.quickNotes,
            voiceMemos = syncMeta.fieldCapture.voiceMemos,
            calculation = calc,
            priceBook = core.priceBook,
            priceBookSync = priceBookSync,
            settings = core.settings,
            scopeAiState = meta.scopeAiState,
            scopeModifyAiState = syncMeta.scopeModifyAiState,
            priceLookupAiState = meta.priceLookupAiState,
            receiptScanAiState = meta.receiptScanAiState,
            proposalScopeAiState = syncMeta.proposalScopeAiState,
            voiceMemoAiState = syncMeta.fieldCapture.voiceMemoAiState,
            transcribingMemoId = syncMeta.fieldCapture.transcribingMemoId,
            lastBatchRefreshOutcome = syncMeta.lastBatchRefresh,
            pendingScopeReview = syncMeta.pendingScopeReview,
            pendingScopeModification = syncMeta.pendingScopeModification
                ?.takeIf { it.estimateId == core.activeEstimate?.id },
            pendingReceiptReview = syncMeta.pendingReceipt,
            receiptSyncStatus = syncMeta.receiptSyncStatus,
            pendingCsvImport = syncMeta.fieldCapture.barcode.pendingCsvImport,
            isBarcodeScannerOpen = syncMeta.fieldCapture.barcode.isOpen,
            pendingBarcodeScan = syncMeta.fieldCapture.barcode.pendingDraft,
            barcodeLookupAiState = syncMeta.fieldCapture.barcode.lookupAiState,
            barcodeLookupSources = syncMeta.fieldCapture.barcode.lookupSources,
            proposalGroupedView = meta.proposalGrouped,
            pnlStatusFilter = pnl.statusFilter,
            pnlTimeframeFilter = pnl.timeframeFilter,
            pnlCostBasis = pnl.costBasis,
            pnlHealthBandFilter = pnl.healthBandFilter,
            pnlSummary = pnl.summary,
            activeMarginHealth = pnl.activeMarginHealth,
            clientsSummary = dirTemplates.clientsSummary,
            estimateTemplates = dirTemplates.templates,
            projectPhotos = dirTemplates.projectPhotos,
            activeJobReceipts = dirTemplates.activeJobReceipts,
            activeJobChangeOrders = dirTemplates.activeJobChangeOrders,
            pendingChangeOrderRequests = core.pendingChangeOrderRequests,
            changeOrdersSummary = changeOrdersSummary,
            exteriorScope = exteriorScope,
            weatherUiState = resolvedWeatherState,
            cloudSyncState = dirTemplates.cloudSync
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = JobSiteUiState()
    )

    fun selectTab(tab: AppTab) {
        if (tab == AppTab.PROFIT_LOSS && !uiState.value.cloudSyncState.isAdmin) {
            _snackbarEvents.tryEmit("P&L analytics are restricted to Company Admins.")
            return
        }
        _selectedTab.value = tab
    }

    fun jumpToFieldScopeSummary() {
        _selectedTab.value = AppTab.ESTIMATE
        _openScopeSectionEvents.trySend(Unit)
    }

    /**
     * Admin-only shortcut from the Jobs dropdown Pending Change Order Requests section:
     * switches to the request's job, opens its Scope tab, and targets that exact
     * Change Order so the admin can scroll to it and review/approve immediately.
     */
    fun openChangeOrderForReview(estimateId: Long, changeOrderId: Long) {
        if (!requireAdminPermission("review and approve change order requests")) return
        switchEstimate(estimateId)
        _selectedTab.value = AppTab.ESTIMATE
        _focusedChangeOrderTarget.value = PendingChangeOrderFocus(
            estimateId = estimateId,
            changeOrderId = changeOrderId
        )
    }

    fun consumeFocusedChangeOrderTarget(requestToken: Long) {
        if (_focusedChangeOrderTarget.value?.requestToken == requestToken) {
            _focusedChangeOrderTarget.value = null
        }
    }

    fun setProposalGrouped(grouped: Boolean) {
        _proposalGrouped.value = grouped
    }

    fun setPnlStatusFilter(filter: PnlStatusFilter) {
        _pnlStatusFilter.value = filter
    }

    fun setPnlTimeframeFilter(filter: PnlTimeframeFilter) {
        _pnlTimeframeFilter.value = filter
    }

    fun setPnlCostBasis(basis: PnlCostBasis) {
        _pnlCostBasis.value = basis
    }

    fun togglePnlHealthBandFilter(band: MarginHealthBand?) {
        _pnlHealthBandFilter.value = if (band == null || _pnlHealthBandFilter.value == band) {
            null
        } else {
            band
        }
    }

    fun setActiveMarginTargetPct(targetPct: Double) {
        val target = targetPct.coerceIn(5.0, 75.0)
        _activeMarginTargetPct.value = target
        viewModelScope.launch { repository.setTargetMarginPct(target) }
    }

    fun setActiveMarginSort(sortMode: ActiveMarginSort) {
        _activeMarginSort.value = sortMode
    }

    // --- Exterior Weather Check ---

    fun checkProjectWeather(forceRefresh: Boolean = false) {
        val service = weatherService ?: return
        val state = uiState.value
        val address = state.activeEstimate?.jobAddress?.trim().orEmpty()
        if (address.isBlank()) {
            _snackbarEvents.tryEmit("Enter a Job Address first to check weather.")
            return
        }
        if (!state.priceBookSync.isOnline) {
            _rawWeatherState.value = RawWeatherState.Error(
                message = "You are offline. Connect to check the 7-day weather forecast.",
                addressChecked = address
            )
            return
        }
        if (!forceRefresh) {
            val current = _rawWeatherState.value
            if (current is RawWeatherState.Loaded && current.addressChecked.equals(address, ignoreCase = true)) {
                return
            }
            if (current is RawWeatherState.Loading && current.address.equals(address, ignoreCase = true)) {
                return
            }
        }

        weatherFetchJob?.cancel()
        weatherFetchJob = viewModelScope.launch {
            _rawWeatherState.value = RawWeatherState.Loading(address)
            try {
                val report = service.fetch7DayForecastForAddress(
                    address = address,
                    forceRefresh = forceRefresh,
                    areaHint = uiState.value.settings.formattedCityStateZip
                )
                _rawWeatherState.value = RawWeatherState.Loaded(
                    report = report,
                    addressChecked = address
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Weather check failed for $address", e)
                _rawWeatherState.value = RawWeatherState.Error(
                    message = e.message ?: "Unable to fetch forecast for \"$address\".",
                    addressChecked = address
                )
            }
        }
    }

    // --- Hub Dashboard Weather, Scheduled Date & Quick Prompts ---

    private fun resolveBusinessWeatherFallback(settings: GlobalSettings): String? {
        val zip = settings.cleanZipCode
        val cityStateZip = settings.formattedCityStateZip
        return when {
            zip.isNotBlank() && cityStateZip.isNotBlank() -> cityStateZip
            zip.isNotBlank() -> zip
            cityStateZip.isNotBlank() -> cityStateZip
            else -> null
        }
    }

    fun refreshHubWeatherFromDeviceLocation(forceRefresh: Boolean = false) {
        val service = weatherService ?: return
        val state = uiState.value
        if (!state.priceBookSync.isOnline) {
            _hubWeatherState.value = HubWeatherUiState.Offline
            return
        }
        val manualFallback = lastHubManualLocationQuery?.takeIf { it.isNotBlank() }
        val businessZipFallback = resolveBusinessWeatherFallback(state.settings)
        if (!service.hasCoarseLocationPermission()) {
            when {
                manualFallback != null -> {
                    refreshHubWeatherForManualLocation(
                        query = manualFallback,
                        forceRefresh = forceRefresh,
                        rememberAsManualOverride = true
                    )
                }
                businessZipFallback != null -> {
                    refreshHubWeatherForManualLocation(
                        query = businessZipFallback,
                        forceRefresh = forceRefresh,
                        rememberAsManualOverride = false
                    )
                }
                else -> {
                    _hubWeatherState.value = HubWeatherUiState.NeedsLocationPermission(wasDenied = false)
                }
            }
            return
        }
        if (!forceRefresh && _hubWeatherState.value is HubWeatherUiState.Loaded) {
            return
        }

        hubWeatherFetchJob?.cancel()
        hubWeatherFetchJob = viewModelScope.launch {
            _hubWeatherState.value = HubWeatherUiState.Loading("Checking local weather…")
            try {
                val weather = service.fetchCurrentWeatherForDeviceLocation(forceRefresh = forceRefresh)
                lastHubManualLocationQuery = null
                _hubWeatherState.value = HubWeatherUiState.Loaded(weather)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Hub device location weather failed", e)
                val fallbackAddr = businessZipFallback
                    ?: state.activeEstimate?.jobAddress?.trim()?.takeIf { it.length >= 5 }
                    ?: state.acceptedScheduledJobs.firstOrNull { it.estimate.jobAddress.trim().length >= 5 }
                        ?.estimate?.jobAddress?.trim()
                if (fallbackAddr != null) {
                    try {
                        val fallbackWeather = service.fetchCurrentWeatherForLocationQuery(
                            query = fallbackAddr,
                            forceRefresh = forceRefresh,
                            areaHint = uiState.value.settings.formattedCityStateZip
                        )
                        _hubWeatherState.value = HubWeatherUiState.Loaded(fallbackWeather)
                        return@launch
                    } catch (inner: CancellationException) {
                        throw inner
                    } catch (_: Exception) {
                        // Fall through to graceful error state below
                    }
                }
                _hubWeatherState.value = HubWeatherUiState.Error(
                    message = e.message ?: "Unable to fetch local weather right now.",
                    canRequestLocation = !service.hasCoarseLocationPermission()
                )
            }
        }
    }

    fun refreshHubWeatherForManualLocation(
        query: String,
        forceRefresh: Boolean = true,
        rememberAsManualOverride: Boolean = true
    ) {
        val service = weatherService ?: return
        val clean = query.trim()
        if (clean.isEmpty()) {
            _snackbarEvents.tryEmit("Enter a city, state, or ZIP code.")
            return
        }
        if (!uiState.value.priceBookSync.isOnline) {
            _hubWeatherState.value = HubWeatherUiState.Offline
            return
        }
        if (rememberAsManualOverride) {
            lastHubManualLocationQuery = clean
        }
        hubWeatherFetchJob?.cancel()
        hubWeatherFetchJob = viewModelScope.launch {
            _hubWeatherState.value = HubWeatherUiState.Loading("Checking weather for $clean…")
            try {
                val weather = service.fetchCurrentWeatherForLocationQuery(
                    query = clean,
                    forceRefresh = forceRefresh,
                    areaHint = uiState.value.settings.formattedCityStateZip
                )
                _hubWeatherState.value = HubWeatherUiState.Loaded(weather)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Hub manual location weather failed for $clean", e)
                _hubWeatherState.value = HubWeatherUiState.Error(
                    message = e.message ?: "Could not load weather for \"$clean\".",
                    canRequestLocation = !service.hasCoarseLocationPermission()
                )
            }
        }
    }

    fun onHubLocationPermissionDenied() {
        val state = uiState.value
        val manualQuery = lastHubManualLocationQuery?.takeIf { it.isNotBlank() }
        val businessFallback = resolveBusinessWeatherFallback(state.settings)
        val fallbackAddr = manualQuery
            ?: businessFallback
            ?: state.activeEstimate?.jobAddress?.trim()?.takeIf { it.length >= 5 }
            ?: state.acceptedScheduledJobs.firstOrNull { it.estimate.jobAddress.trim().length >= 5 }
                ?.estimate?.jobAddress?.trim()
        if (fallbackAddr != null && state.priceBookSync.isOnline) {
            refreshHubWeatherForManualLocation(
                query = fallbackAddr,
                forceRefresh = false,
                rememberAsManualOverride = manualQuery != null
            )
        } else {
            _hubWeatherState.value = HubWeatherUiState.NeedsLocationPermission(wasDenied = true)
        }
    }

    fun updateJobScheduledDate(estimateId: Long, scheduledDateMs: Long?) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.updateEstimateScheduledDate(
                estimateId = estimateId,
                scheduledDateMs = scheduledDateMs,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            if (scheduledDateMs != null) {
                val fmt = SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                _snackbarEvents.tryEmit("Scheduled date set to ${fmt.format(Date(scheduledDateMs))}.")
            } else {
                _snackbarEvents.tryEmit("Cleared scheduled date.")
            }
        }
    }

    fun saveHubQuickNote(
        targetEstimateId: Long?,
        rawNote: String,
        sendToEstimateScope: Boolean
    ) {
        val trimmed = rawNote.trim()
        if (trimmed.isEmpty()) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        val isOnline = uiState.value.priceBookSync.isOnline

        viewModelScope.launch {
            val resolvedEstimateId = if (targetEstimateId == null) {
                val titleSeed = trimmed
                    .lineSequence()
                    .firstOrNull()
                    ?.trim()
                    ?.take(42)
                    ?.ifBlank { "New Field Walkthrough" }
                    ?: "New Field Walkthrough"
                repository.createNewEstimate(
                    projectTitle = titleSeed,
                    createdByName = actorName,
                    createdByUid = actorUid
                )
            } else {
                targetEstimateId
            }

            val noteId = repository.addQuickNote(resolvedEstimateId, trimmed)
            val targetEstimate = repository.getEstimateById(resolvedEstimateId)
            val targetLabel = targetEstimate?.projectTitle?.ifBlank { "Job #$resolvedEstimateId" }
                ?: "Job #$resolvedEstimateId"

            if (!sendToEstimateScope) {
                val suffix = if (!isOnline) " (queued offline)" else ""
                _snackbarEvents.tryEmit("Saved field note to $targetLabel$suffix.")
                return@launch
            }

            // Switch to the target job & open Estimate workspace
            repository.setActiveEstimate(resolvedEstimateId)
            _selectedTab.value = AppTab.ESTIMATE

            if (!isOnline || targetEstimate == null) {
                // Offline fallback: append directly into scopeNotes so contractor sees it immediately in Estimate
                if (targetEstimate != null) {
                    val appendedScope = if (targetEstimate.scopeNotes.isBlank()) {
                        "- $trimmed"
                    } else {
                        "${targetEstimate.scopeNotes.trim()}\n- $trimmed"
                    }
                    repository.updateEstimate(
                        targetEstimate.copy(
                            scopeNotes = appendedScope,
                            lastUpdatedByName = actorName,
                            lastUpdatedByUid = actorUid
                        )
                    )
                }
                _snackbarEvents.tryEmit("Saved note to $targetLabel & opened Estimate (ready to convert when online).")
                return@launch
            }

            // Online: convert the shorthand note into structured scope line items + append to scopeNotes
            val formattedNote = "- $trimmed"
            val combinedNotes = buildString {
                if (targetEstimate.scopeNotes.isNotBlank()) {
                    appendLine(targetEstimate.scopeNotes.trim())
                    appendLine()
                }
                appendLine("Field Shorthand Notes:")
                append(formattedNote)
            }.trim()

            _scopeAiState.value = AiTaskState.Loading("Sending note to scope for $targetLabel…")
            try {
                val priceBook = repository.getPriceBookSnapshot()
                val extracted = aiService.extractScopeFromPhotosAndNotes(
                    photoJpegBytes = emptyList(),
                    projectTitle = targetEstimate.projectTitle,
                    scopeNotes = combinedNotes,
                    priceBook = priceBook,
                    onProgress = { status -> _scopeAiState.value = AiTaskState.Loading(status) }
                )
                if (extracted.isEmpty()) {
                    val appendedScope = if (targetEstimate.scopeNotes.isBlank()) {
                        formattedNote
                    } else {
                        "${targetEstimate.scopeNotes.trim()}\n$formattedNote"
                    }
                    repository.updateEstimate(
                        targetEstimate.copy(
                            scopeNotes = appendedScope,
                            lastUpdatedByName = actorName,
                            lastUpdatedByUid = actorUid
                        )
                    )
                    _scopeAiState.value = AiTaskState.Idle
                    _snackbarEvents.tryEmit("Added note to $targetLabel scope notes. Add more detail to extract line items.")
                    return@launch
                }

                _scopeAiState.value = AiTaskState.Loading("Matching against Company Price Book…")
                val existingLines = repository.getLineItemsSnapshot(resolvedEstimateId)
                val stagedItems = buildStagedScopeItems(extracted = extracted, priceBook = priceBook)

                _scopeAiState.value = AiTaskState.Idle
                _pendingScopeReview.value = PendingScopeReviewSession(
                    targetEstimateId = resolvedEstimateId,
                    targetEstimateTitle = targetLabel,
                    sourceLabel = "Note",
                    existingLineCount = existingLines.size,
                    items = stagedItems,
                    commitMode = ScopeCommitMode.APPEND,
                    quickNoteIdsToMarkConverted = listOf(noteId),
                    appendToScopeNotesText = formattedNote,
                    openEstimateTabOnCommit = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Hub quick note scope conversion failed", e)
                _scopeAiState.value = AiTaskState.Error(e.message ?: "Saved note, but scope conversion failed.")
            }
        }
    }

    // --- Estimate Management ---

    fun switchEstimate(estimateId: Long) {
        viewModelScope.launch {
            repository.setActiveEstimate(estimateId)
            _scopeAiState.value = AiTaskState.Idle
            _proposalScopeAiState.value = AiTaskState.Idle
        }
    }

    fun createNewEstimate(title: String = "New Field Walkthrough") {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val newId = repository.createNewEstimate(
                projectTitle = title,
                createdByName = actorName,
                createdByUid = actorUid
            )
            if (newId > 0L) _pendingProjectDetailsEstimateId.value = newId
            _scopeAiState.value = AiTaskState.Idle
            _proposalScopeAiState.value = AiTaskState.Idle
            _snackbarEvents.tryEmit("Created new estimate.")
        }
    }

    fun duplicateEstimate(estimateId: Long) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val newId = repository.duplicateEstimate(
                sourceId = estimateId,
                createdByName = actorName,
                createdByUid = actorUid
            )
            if (newId != null) {
                _snackbarEvents.tryEmit("Duplicated estimate.")
            }
        }
    }

    fun archiveEstimate(estimateId: Long) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val currentState = uiState.value
            val wasActive = currentState.activeEstimate?.id == estimateId
            val otherActive = currentState.activeEstimateSummaries
                .firstOrNull { it.estimate.id != estimateId }

            repository.archiveEstimate(estimateId)
            repository.touchEstimateAttribution(estimateId, actorName, actorUid)
            if (wasActive) {
                if (otherActive != null) {
                    repository.setActiveEstimate(otherActive.estimate.id)
                } else {
                    repository.createNewEstimate(
                        projectTitle = "New Field Walkthrough",
                        createdByName = actorName,
                        createdByUid = actorUid
                    )
                }
                _scopeAiState.value = AiTaskState.Idle
                _proposalScopeAiState.value = AiTaskState.Idle
            }
            _snackbarEvents.tryEmit("Moved to Project Archive.")
        }
    }

    fun unarchiveEstimate(estimateId: Long, switchToRestored: Boolean = false) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val needsResend = repository.unarchiveEstimate(estimateId)
            if (needsResend) pushQuoteRates(estimateId)
            repository.touchEstimateAttribution(estimateId, actorName, actorUid)
            if (switchToRestored) {
                repository.setActiveEstimate(estimateId)
                _scopeAiState.value = AiTaskState.Idle
                _proposalScopeAiState.value = AiTaskState.Idle
            }
            _snackbarEvents.tryEmit(
                if (needsResend) "Back in Drafts. Old prices on it get looked up now. Check it and send it again." else "Restored to Active Jobs."
            )
            if (needsResend) refreshQuotePrices(estimateId)
        }
    }

    fun updateEstimateStatus(estimateId: Long, status: EstimateStatus) {
        if (isClosedOutLocked(estimateId)) return
        if (status == EstimateStatus.WON_IN_PROGRESS) {
            convertQuoteToActiveJob(estimateId)
            return
        }
        if (status == EstimateStatus.PROPOSAL_SENT) {
            checkPricesThenSend(estimateId) { saveEstimateStatus(estimateId, status) }
        } else {
            saveEstimateStatus(estimateId, status)
        }
    }

    /** For a quote that just went out. The checks already ran on the way, so they don't ask again. */
    fun markJustSent(estimateId: Long) {
        if (!isClosedOutLocked(estimateId)) saveEstimateStatus(estimateId, EstimateStatus.PROPOSAL_SENT)
    }

    private fun saveEstimateStatus(estimateId: Long, status: EstimateStatus) {
        if (_unlockedQuoteId.value == estimateId) lockQuoteAgain()
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.updateEstimateStatus(
                estimateId = estimateId,
                status = status,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            pushQuoteRates(estimateId)
            _snackbarEvents.tryEmit("Status updated to ${status.label}.")
        }
    }

    /**
     * Converts a Draft or Proposal Sent quote into an active `Won / In Progress` field job:
     * 1. Captures and locks an immutable [ApprovedScopeSnapshot] baseline (original items,
     *    quantities, quoted material cost, quoted labor hours, and quoted total).
     * 2. Marks the job `Won / In Progress` and scope status `In Progress`, pushing it to the
     *    top of the Jobs list.
     * 3. Publishes immediately to `/companies/{companyId}/jobs` so linked crew members see
     *    the active field scope and Material Shopping List right away.
     */
    fun convertQuoteToActiveJob(
        estimateId: Long,
        onSuccess: () -> Unit = {}
    ) {
        if (isClosedOutLocked(estimateId)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId)
            if (estimate == null) {
                _snackbarEvents.tryEmit("Could not find estimate to convert.")
                return@launch
            }
            val lineItems = repository.getLineItemsSnapshot(estimateId)
            val priceBook = repository.getPriceBookSnapshot()
            val settings = estimate.ratesFor(uiState.value.settings)
            val snapshot = estimate.approvedScopeSnapshot() ?: ApprovedScopeSnapshot.captureFromEntities(
                estimate = estimate,
                lineItems = lineItems,
                settings = settings,
                priceBook = priceBook,
                lockedByUid = actorUid,
                lockedByName = actorName
            )
            val updated = repository.convertQuoteToActiveJob(
                estimateId = estimateId,
                snapshot = snapshot,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            if (updated == null) {
                _snackbarEvents.tryEmit("Unable to start job right now.")
                return@launch
            }
            if (_unlockedQuoteId.value == estimateId) lockQuoteAgain()
            pushQuoteRates(estimateId)
            val syncCoordinator = cloudSyncCoordinator
            if (syncCoordinator != null) {
                val publishResult = syncCoordinator.publishActiveJobNow(
                    estimate = updated,
                    snapshot = snapshot,
                    currentLineItems = lineItems,
                    priceBook = priceBook
                )
                if (publishResult.isSuccess) {
                    _snackbarEvents.tryEmit("Quote marked Won! Scope locked & synced to active team jobs.")
                } else {
                    _snackbarEvents.tryEmit("Quote marked Won & scope locked locally — will sync to crew when online.")
                }
            } else {
                _snackbarEvents.tryEmit("Quote marked Won! Approved scope locked.")
            }
            onSuccess()
        }
    }

    fun updateEstimateScopeStatus(estimateId: Long, scopeStatus: ScopeStatus) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.updateEstimateScopeStatus(
                estimateId = estimateId,
                scopeStatus = scopeStatus,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            _snackbarEvents.tryEmit("Scope status updated to ${scopeStatus.label}.")
        }
    }

    fun toggleChecklistItemCompleted(estimateId: Long, itemId: String) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val currentItems = estimate.checklistItems()
            val updatedItems = JobChecklistManager.toggleCompleted(
                items = currentItems,
                itemId = itemId,
                actorUid = actorUid,
                actorName = actorName
            )
            repository.updateEstimateChecklist(
                estimateId = estimateId,
                items = updatedItems,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
        }
    }

    fun toggleChecklistItemNotApplicable(estimateId: Long, itemId: String) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val currentItems = estimate.checklistItems()
            val updatedItems = JobChecklistManager.toggleNotApplicable(
                items = currentItems,
                itemId = itemId,
                actorUid = actorUid,
                actorName = actorName
            )
            repository.updateEstimateChecklist(
                estimateId = estimateId,
                items = updatedItems,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
        }
    }

    fun addCustomChecklistItem(estimateId: Long, title: String, note: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val currentItems = estimate.checklistItems()
            val updatedItems = JobChecklistManager.addCustomItem(
                items = currentItems,
                title = cleanTitle,
                note = note
            )
            repository.updateEstimateChecklist(
                estimateId = estimateId,
                items = updatedItems,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            _snackbarEvents.tryEmit("Added milestone \"$cleanTitle\" to Job Checklist.")
        }
    }

    fun deleteCustomChecklistItem(estimateId: Long, itemId: String) {
        if (!requireAdminPermission("delete checklist milestones")) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val currentItems = estimate.checklistItems()
            val updatedItems = JobChecklistManager.deleteCustomItem(
                items = currentItems,
                itemId = itemId
            )
            repository.updateEstimateChecklist(
                estimateId = estimateId,
                items = updatedItems,
                updatedByName = actorName,
                updatedByUid = actorUid
            )
            _snackbarEvents.tryEmit("Removed custom milestone from Job Checklist.")
        }
    }

    private val _closedStaleBanners = MutableStateFlow(repository.closedStaleQuoteBanners())
    /** Quotes in the Expired folder whose banner nobody has closed yet, newest first. */
    val staleQuoteBanners: StateFlow<List<EstimateEntity>> =
        combine(repository.allEstimates, _closedStaleBanners) { estimates, closed ->
            estimates.filter {
                it.isArchived && it.estimateStatus() == EstimateStatus.PROPOSAL_SENT && staleBannerKey(it) !in closed
            }.sortedByDescending { it.archivedAt ?: 0L }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** A quote that's sent again and goes stale again gets a new banner. */
    private fun staleBannerKey(est: EstimateEntity) = "${est.id}:${est.archivedAt ?: 0L}"

    fun closeStaleQuoteBanner(estimate: EstimateEntity) {
        repository.closeStaleQuoteBanner(staleBannerKey(estimate))
        _closedStaleBanners.value = repository.closedStaleQuoteBanners()
    }

    fun sweepExpiredPendingEstimates() {
        viewModelScope.launch {
            sweepExpiredPendingEstimatesInternal()
        }
    }

    private suspend fun sweepExpiredPendingEstimatesInternal() {
        val archivedCount = repository.archiveExpiredPendingEstimates()
        if (archivedCount > 0) {
            val allAfter = repository.getAllEstimatesSnapshot()
            val currentActiveId = uiState.value.activeEstimate?.id
            val currentEst = allAfter.firstOrNull { it.id == currentActiveId }
            if (currentEst != null && currentEst.isArchived) {
                val nextActive = allAfter.firstOrNull { !it.isArchived && !it.isOffJob }
                if (nextActive != null) {
                    repository.setActiveEstimate(nextActive.id)
                } else {
                    repository.createNewEstimate(
                        projectTitle = "New Field Walkthrough",
                        createdByName = resolveCurrentUserDisplayLabel(),
                        createdByUid = resolveCurrentActorUid()
                    )
                }
                _scopeAiState.value = AiTaskState.Idle
                _proposalScopeAiState.value = AiTaskState.Idle
            }
            val noun = if (archivedCount == 1) "sent quote" else "sent quotes"
            _snackbarEvents.tryEmit("$archivedCount $noun passed ${EstimateEntity.PENDING_EXPIRY_DAYS} days and moved to Expired.")
        }
    }

    fun deleteEstimate(estimateId: Long) {
        if (!requireAdminPermission("delete jobs or estimates")) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val currentList = uiState.value.allEstimateSummaries
            val remainingAfterDelete = currentList.filterNot { it.estimate.id == estimateId }
            val wasActive = uiState.value.activeEstimate?.id == estimateId
            repository.deleteEstimate(estimateId)
            if (remainingAfterDelete.isEmpty()) {
                repository.createNewEstimate(
                    projectTitle = "New Field Walkthrough",
                    createdByName = actorName,
                    createdByUid = actorUid
                )
            } else if (wasActive) {
                val nextId = remainingAfterDelete.firstOrNull { !it.estimate.isArchived }?.estimate?.id
                    ?: remainingAfterDelete.first().estimate.id
                repository.setActiveEstimate(nextId)
            }
            _snackbarEvents.tryEmit("Estimate deleted.")
        }
    }

    fun updateEstimateHeader(
        clientName: String,
        jobAddress: String,
        projectTitle: String,
        scopeNotes: String
    ) {
        if (!requireAdminPermission("edit the estimate scope")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        if (current.clientName == clientName &&
            current.jobAddress == jobAddress &&
            current.projectTitle == projectTitle &&
            current.scopeNotes == scopeNotes
        ) return
        val keptClientId = if (current.clientName == clientName) current.clientId else null
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.updateEstimate(
                current.copy(
                    clientId = keptClientId,
                    clientName = clientName,
                    jobAddress = jobAddress,
                    projectTitle = projectTitle,
                    scopeNotes = scopeNotes,
                    lastUpdatedByName = actorName,
                    lastUpdatedByUid = actorUid
                )
            )
        }
    }

    // --- Estimate Templates ---

    fun saveActiveEstimateAsTemplate(
        name: String,
        category: String,
        description: String
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            _snackbarEvents.tryEmit("Enter a template name first.")
            return
        }
        val currentLines = uiState.value.lineItems
        if (currentLines.isEmpty()) {
            _snackbarEvents.tryEmit("Add at least one line item before saving as a template.")
            return
        }
        viewModelScope.launch {
            val templateItems = EstimateTemplateApplier.createTemplateItemsFromEstimate(currentLines)
            repository.saveEstimateTemplate(
                name = cleanName,
                category = category.trim().ifBlank { "Custom" },
                description = description.trim(),
                items = templateItems
            )
            _snackbarEvents.tryEmit("Saved template \"$cleanName\" (${templateItems.size} items).")
        }
    }

    fun applyEstimateTemplate(
        templateId: Long,
        mode: TemplateApplyMode = TemplateApplyMode.APPEND_TO_CURRENT
    ) {
        if (!requireAdminPermission("apply templates to the scope")) return
        if (mode != TemplateApplyMode.CREATE_NEW_ESTIMATE && isQuoteLocked(uiState.value.activeEstimate?.id)) return
        viewModelScope.launch {
            val loaded = repository.getTemplateWithItems(templateId)
            if (loaded == null) {
                _snackbarEvents.tryEmit("Template could not be found.")
                return@launch
            }
            val (template, templateItems) = loaded
            if (templateItems.isEmpty()) {
                _snackbarEvents.tryEmit("Template \"${template.name}\" has no line items.")
                return@launch
            }

            val priceBook = repository.getPriceBookSnapshot()
            val currentEst = uiState.value.activeEstimate
            val actorName = resolveCurrentUserDisplayLabel()
            val actorUid = resolveCurrentActorUid()

            when {
                mode == TemplateApplyMode.CREATE_NEW_ESTIMATE || currentEst == null -> {
                    val newId = repository.createNewEstimate(
                        projectTitle = template.name,
                        createdByName = actorName,
                        createdByUid = actorUid
                    )
                    if (template.description.isNotBlank()) {
                        val freshEst = repository.getAllEstimatesSnapshot().firstOrNull { it.id == newId }
                        if (freshEst != null) {
                            repository.updateEstimate(
                                freshEst.copy(
                                    scopeNotes = template.description,
                                    lastUpdatedByName = actorName,
                                    lastUpdatedByUid = actorUid
                                )
                            )
                        }
                    }
                    val newLines = EstimateTemplateApplier.buildLineItemsFromTemplate(
                        targetEstimateId = newId,
                        templateItems = templateItems,
                        priceBook = priceBook,
                        startingSortOrder = 0
                    )
                    repository.addLineItems(newLines)
                    repository.touchEstimateAttribution(newId, actorName, actorUid)
                    _scopeAiState.value = AiTaskState.Idle
                    _proposalScopeAiState.value = AiTaskState.Idle
                    _snackbarEvents.tryEmit("Created \"${template.name}\" with ${newLines.size} template items.")
                }

                mode == TemplateApplyMode.REPLACE_CURRENT -> {
                    val newLines = EstimateTemplateApplier.buildLineItemsFromTemplate(
                        targetEstimateId = currentEst.id,
                        templateItems = templateItems,
                        priceBook = priceBook,
                        startingSortOrder = 0
                    )
                    repository.replaceEstimateLineItems(currentEst.id, newLines)
                    val updatedTitle = if (isGenericProjectTitle(currentEst.projectTitle)) {
                        template.name
                    } else {
                        currentEst.projectTitle
                    }
                    val updatedNotes = if (currentEst.scopeNotes.isBlank() && template.description.isNotBlank()) {
                        template.description
                    } else {
                        currentEst.scopeNotes
                    }
                    repository.updateEstimate(
                        currentEst.copy(
                            projectTitle = updatedTitle,
                            scopeNotes = updatedNotes,
                            lastUpdatedByName = actorName,
                            lastUpdatedByUid = actorUid
                        )
                    )
                    _snackbarEvents.tryEmit("Populated estimate from \"${template.name}\" (${newLines.size} items).")
                }

                else -> {
                    val existingLines = repository.getLineItemsSnapshot(currentEst.id)
                    val startOrder = (existingLines.maxOfOrNull { it.sortOrder } ?: -1) + 1
                    val newLines = EstimateTemplateApplier.buildLineItemsFromTemplate(
                        targetEstimateId = currentEst.id,
                        templateItems = templateItems,
                        priceBook = priceBook,
                        startingSortOrder = startOrder
                    )
                    repository.addLineItems(newLines)
                    val updatedTitle = if (isGenericProjectTitle(currentEst.projectTitle)) {
                        template.name
                    } else {
                        currentEst.projectTitle
                    }
                    val updatedNotes = if (currentEst.scopeNotes.isBlank() && template.description.isNotBlank()) {
                        template.description
                    } else {
                        currentEst.scopeNotes
                    }
                    repository.updateEstimate(
                        currentEst.copy(
                            projectTitle = updatedTitle,
                            scopeNotes = updatedNotes,
                            lastUpdatedByName = actorName,
                            lastUpdatedByUid = actorUid
                        )
                    )
                    _snackbarEvents.tryEmit("Added ${newLines.size} items from \"${template.name}\".")
                }
            }
        }
    }

    fun updateEstimateTemplateMetadata(
        template: EstimateTemplateEntity,
        newName: String,
        newCategory: String,
        newDescription: String
    ) {
        if (newName.isBlank()) {
            _snackbarEvents.tryEmit("Template name cannot be blank.")
            return
        }
        viewModelScope.launch {
            repository.updateEstimateTemplateMetadata(template, newName, newCategory, newDescription)
            _snackbarEvents.tryEmit("Updated template \"${newName.trim()}\".")
        }
    }

    fun deleteEstimateTemplate(templateId: Long, templateName: String) {
        if (!requireAdminPermission("delete templates or assemblies")) return
        viewModelScope.launch {
            repository.deleteEstimateTemplate(templateId)
            _snackbarEvents.tryEmit("Deleted template \"$templateName\".")
        }
    }

    private fun isGenericProjectTitle(title: String): Boolean {
        val trimmed = title.trim()
        return trimmed.isEmpty() ||
            trimmed.equals("New Field Walkthrough", ignoreCase = true) ||
            trimmed.equals("Untitled Estimate", ignoreCase = true)
    }

    // --- Project Photo Gallery & Line-Item Photo Attachments ---

    fun addProjectGalleryPhotos(
        uris: List<Uri>,
        category: ProjectPhotoCategory,
        caption: String = "",
        lineItemId: Long? = null,
        lineItemName: String = "",
        tempFileToDelete: File? = null,
        targetEstimateId: Long? = null,
        onSaved: ((List<ProjectPhotoEntity>) -> Unit)? = null,
        /** Runs once the photos are on the phone (before upload) with how many couldn't be read. */
        onImported: ((failed: Int) -> Unit)? = null
    ) {
        val resolvedEstimateId = targetEstimateId ?: uiState.value.activeEstimate?.id ?: return
        if (uris.isEmpty()) {
            runCatching { tempFileToDelete?.delete() }
            return
        }
        viewModelScope.launch {
            var unreported = onImported
            try {
                val uploaderName = resolveCurrentUserDisplayLabel()
                val uploaderUid = resolveCurrentActorUid()
                val saved = repository.importGalleryPhotosFromUris(
                    estimateId = resolvedEstimateId,
                    uris = uris,
                    category = category,
                    caption = caption,
                    lineItemId = lineItemId,
                    lineItemName = lineItemName,
                    uploadedByName = uploaderName,
                    uploadedByUid = uploaderUid
                )
                if (saved.isNotEmpty()) onSaved?.invoke(saved)
                unreported = null
                onImported?.invoke(uris.size - saved.size)
                if (saved.isNotEmpty()) {
                    val targetDesc = if (lineItemName.isNotBlank()) {
                        "\"${lineItemName.trim()}\""
                    } else {
                        "${category.label} gallery"
                    }
                    val coordinator = cloudSyncCoordinator
                    if (coordinator != null) {
                        var storageUploaded = 0
                        var firestoreSynced = 0
                        saved.forEach { entity ->
                            val syncRes = coordinator.uploadAndSyncJobPhotoNow(entity)
                            if (syncRes.isSuccess) {
                                firestoreSynced++
                                if (syncRes.getOrNull()?.photoSyncStatus() == com.example.data.PhotoSyncStatus.SYNCED) {
                                    storageUploaded++
                                }
                            }
                        }
                        val msg = when {
                            storageUploaded == saved.size ->
                                if (saved.size == 1) "Photo compressed & uploaded to $targetDesc."
                                else "${saved.size} photos compressed & uploaded to $targetDesc."
                            firestoreSynced == saved.size ->
                                if (saved.size == 1) "Photo saved & shared with crew for $targetDesc."
                                else "${saved.size} photos saved & shared with crew for $targetDesc."
                            else ->
                                "Saved photo locally — will sync to company workspace when back online."
                        }
                        _snackbarEvents.tryEmit(msg)
                    } else {
                        _snackbarEvents.tryEmit(
                            if (saved.size == 1) "Saved compressed photo to $targetDesc."
                            else "Saved ${saved.size} compressed photos to $targetDesc."
                        )
                    }
                } else {
                    _snackbarEvents.tryEmit("Could not read selected image(s).")
                }
            } finally {
                unreported?.invoke(uris.size)
                runCatching { tempFileToDelete?.delete() }
            }
        }
    }

    fun updateProjectPhoto(
        photo: ProjectPhotoEntity,
        newCategory: ProjectPhotoCategory,
        newCaption: String
    ) {
        viewModelScope.launch {
            recaptionPhoto(photo, newCaption, newCategory)
            _snackbarEvents.tryEmit("Updated photo note (${newCategory.label}).")
        }
    }

    /** Saves on top of the photo as it is now, so an upload that finished in the meantime isn't undone. */
    private suspend fun recaptionPhoto(photo: ProjectPhotoEntity, caption: String, category: ProjectPhotoCategory? = null) {
        val now = repository.getProjectPhoto(photo.id) ?: photo
        val updated = now.copy(category = category?.wireValue ?: now.category, caption = caption.trim())
        repository.updateProjectPhoto(updated)
        cloudSyncCoordinator?.updateJobPhotoNow(updated)
    }

    fun retryProjectPhotoUpload(photo: ProjectPhotoEntity) {
        val coordinator = cloudSyncCoordinator ?: return
        viewModelScope.launch {
            val res = coordinator.uploadAndSyncJobPhotoNow(photo)
            if (res.isSuccess) {
                val synced = res.getOrNull()?.photoSyncStatus() == com.example.data.PhotoSyncStatus.SYNCED
                _snackbarEvents.tryEmit(
                    if (synced) "Photo uploaded to Firebase Storage & shared with crew."
                    else "Photo preview synced with crew workspace."
                )
            } else {
                _snackbarEvents.tryEmit("Upload retry failed — check connection and try again.")
            }
        }
    }

    /** Moves a photo from its estimate to another one (locally and in the shared cloud gallery). */
    fun moveProjectPhotoToEstimate(photo: ProjectPhotoEntity, targetEstimateId: Long) {
        if (photo.estimateId == targetEstimateId) return
        val targetTitle = uiState.value.allEstimateSummaries.map { it.estimate }.firstOrNull { it.id == targetEstimateId }
            ?.let { it.projectTitle.ifBlank { it.jobAddress.ifBlank { "the selected estimate" } } }
            ?: "the selected estimate"
        viewModelScope.launch {
            val coordinator = cloudSyncCoordinator
            if (coordinator == null) {
                if (photo.remotePhotoId.isNotBlank()) {
                    _snackbarEvents.tryEmit("Connect to sync before moving a photo that's already shared with your team.")
                    return@launch
                }
                repository.updateProjectPhoto(
                    photo.copy(estimateId = targetEstimateId, lineItemId = null, lineItemName = "")
                )
                _snackbarEvents.tryEmit("Moved photo to $targetTitle.")
                return@launch
            }
            coordinator.moveJobPhotoNow(photo, targetEstimateId)
                .onSuccess { moved ->
                    if (moved.remotePhotoId.isBlank() && moved.filePath.isNotBlank()) {
                        coordinator.uploadAndSyncJobPhotoNow(moved)
                    }
                    _snackbarEvents.tryEmit("Moved photo to $targetTitle.")
                }
                .onFailure { e ->
                    _snackbarEvents.tryEmit(userFacingAiError(e, "Couldn't move that photo. Try again."))
                }
        }
    }

    fun deleteProjectPhoto(photo: ProjectPhotoEntity) {
        if (!requireAdminPermission("delete job photos")) return
        viewModelScope.launch {
            repository.deleteProjectPhoto(photo)
            cloudSyncCoordinator?.deleteJobPhotoNow(photo)
            _snackbarEvents.tryEmit("Deleted photo from shared job gallery.")
        }
    }

    // --- Client Management ---

    fun saveClient(client: ClientEntity) {
        if (client.name.isBlank()) {
            _snackbarEvents.tryEmit("Client name is required.")
            return
        }
        viewModelScope.launch {
            val isNew = client.id == 0L
            repository.saveClient(client)
            _snackbarEvents.tryEmit(
                if (isNew) "Added client ${client.name.trim()}." else "Updated ${client.name.trim()}."
            )
        }
    }

    fun deleteClient(clientId: Long, clientName: String) {
        if (!requireAdminPermission("delete clients")) return
        viewModelScope.launch {
            repository.deleteClient(clientId)
            _snackbarEvents.tryEmit("Removed $clientName from Clients (estimates preserved).")
        }
    }

    fun createEstimateForClient(client: ClientEntity) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val title = "${client.name} – New Estimate"
            repository.createNewEstimate(
                projectTitle = title,
                clientId = client.id,
                clientName = client.name,
                jobAddress = client.address,
                createdByName = actorName,
                createdByUid = actorUid
            )
            _scopeAiState.value = AiTaskState.Idle
            _proposalScopeAiState.value = AiTaskState.Idle
            _selectedTab.value = AppTab.ESTIMATE
            _snackbarEvents.tryEmit("Started new estimate for ${client.name}.")
        }
    }

    fun linkActiveEstimateToClient(client: ClientEntity) {
        val current = uiState.value.activeEstimate ?: return
        viewModelScope.launch {
            repository.linkEstimateToClient(current.id, client)
            _snackbarEvents.tryEmit("Linked estimate to ${client.name}.")
        }
    }

    fun saveActiveEstimateClientToDirectory() {
        val current = uiState.value.activeEstimate ?: return
        val cleanName = current.clientName.trim()
        if (cleanName.isBlank()) {
            _snackbarEvents.tryEmit("Enter a Client Name first.")
            return
        }
        viewModelScope.launch {
            val newId = repository.saveClient(
                ClientEntity(
                    name = cleanName,
                    address = current.jobAddress.trim()
                )
            )
            val savedClient = ClientEntity(
                id = newId,
                name = cleanName,
                address = current.jobAddress.trim()
            )
            repository.linkEstimateToClient(current.id, savedClient)
            _snackbarEvents.tryEmit("Saved $cleanName to Clients.")
        }
    }

    fun importClientsFromEstimates() {
        viewModelScope.launch {
            val count = repository.importMissingClientsFromEstimates()
            if (count > 0) {
                _snackbarEvents.tryEmit("Imported $count client(s) from saved estimates.")
            } else {
                _snackbarEvents.tryEmit("All named estimates are already linked to Clients.")
            }
        }
    }

    // --- Photos (1 to 8) ---

    fun addJobsitePhotos(uris: List<Uri>) {
        val current = uiState.value.activeEstimate ?: return
        val existingPaths = current.photoPaths()
        val remaining = (8 - existingPaths.size).coerceAtLeast(0)
        if (remaining == 0) {
            _snackbarEvents.tryEmit("Maximum of 8 jobsite photos reached.")
            return
        }
        viewModelScope.launch {
            val imported = repository.importPhotosToLocalCache(uris, maxToKeep = remaining)
            if (imported.isEmpty()) {
                _snackbarEvents.tryEmit("Could not load selected photos.")
                return@launch
            }
            val merged = (existingPaths + imported).take(8)
            repository.updateEstimate(
                current.copy(photoPathsSerialized = EstimateEntity.serializePhotoPaths(merged))
            )
            _snackbarEvents.tryEmit("Added ${imported.size} photo(s) (${merged.size}/8).")
        }
    }

    fun removeJobsitePhoto(path: String) {
        val current = uiState.value.activeEstimate ?: return
        val updated = current.photoPaths().filterNot { it == path }
        viewModelScope.launch {
            repository.updateEstimate(
                current.copy(photoPathsSerialized = EstimateEntity.serializePhotoPaths(updated))
            )
            repository.deleteCachedPhotoFileIfUnused(path)
        }
    }

    // --- Tab 1: Offline Quick Notes & AI Scope Generation + Instant Local Price Book Match ---

    fun saveOfflineQuickNote(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        val current = uiState.value.activeEstimate ?: return
        viewModelScope.launch {
            repository.addQuickNote(current.id, trimmed)
            val suffix = if (!uiState.value.priceBookSync.isOnline) {
                " (queued offline for AI scope sync)"
            } else {
                ""
            }
            _snackbarEvents.tryEmit("Saved the note$suffix.")
        }
    }

    fun deleteOfflineQuickNote(noteId: Long) {
        if (!requireAdminPermission("delete field notes")) return
        viewModelScope.launch {
            repository.deleteQuickNote(noteId)
            _snackbarEvents.tryEmit("Deleted the note.")
        }
    }

    // --- Tab 1: Onsite Audio Voice Memos (Record Offline, Transcribe Later) ---

    fun createVoiceMemoOutputFile(): java.io.File = repository.createVoiceMemoOutputFile()

    fun saveRecordedVoiceMemo(filePath: String, durationMs: Long, estimateId: Long? = null) {
        val state = uiState.value
        val jobId = estimateId ?: state.activeEstimate?.id ?: return
        val nextNum = state.voiceMemos.size + 1
        viewModelScope.launch {
            repository.addVoiceMemo(
                estimateId = jobId,
                title = "Onsite Voice Memo #$nextNum",
                filePath = filePath,
                durationMs = durationMs
            )
            val suffix = if (!state.priceBookSync.isOnline) " (saved offline — ready to transcribe later)" else ""
            _snackbarEvents.tryEmit("Saved voice memo$suffix.")
        }
    }

    fun renameVoiceMemo(memoId: Long, newTitle: String) {
        viewModelScope.launch {
            repository.renameVoiceMemo(memoId, newTitle)
        }
    }

    fun deleteVoiceMemo(memo: VoiceMemoEntity) {
        if (!requireAdminPermission("delete voice memos")) return
        viewModelScope.launch {
            repository.deleteVoiceMemo(memo)
            _snackbarEvents.tryEmit("Deleted voice memo.")
        }
    }

    fun transcribeVoiceMemo(memoId: Long) {
        val state = uiState.value
        if (!state.priceBookSync.isOnline) {
            _voiceMemoAiState.value = AiTaskState.Error(
                "You're offline. Your voice memo is safely stored on this device and ready to transcribe once back online."
            )
            return
        }
        if (_voiceMemoAiState.value is AiTaskState.Loading) return

        val projectTitle = state.activeEstimate?.projectTitle.orEmpty()
        viewModelScope.launch {
            val memo = repository.getVoiceMemoById(memoId) ?: return@launch
            _transcribingMemoId.value = memo.id
            _voiceMemoAiState.value = AiTaskState.Loading("Reading audio file…")
            try {
                val audioBytes = repository.readVoiceMemoBytes(memo.filePath)
                if (audioBytes == null || audioBytes.isEmpty()) {
                    _voiceMemoAiState.value = AiTaskState.Error("Voice memo audio file could not be read or exceeded 18MB.")
                    return@launch
                }
                val result = aiService.transcribeVoiceMemo(
                    audioBytes = audioBytes,
                    projectTitle = projectTitle,
                    onProgress = { status -> _voiceMemoAiState.value = AiTaskState.Loading(status) }
                )
                val updatedTitle = if (memo.title.startsWith("Onsite Voice Memo", ignoreCase = true) && result.suggestedTitle.isNotBlank()) {
                    result.suggestedTitle
                } else {
                    memo.title
                }
                repository.updateVoiceMemoTranscript(
                    memoId = memo.id,
                    title = updatedTitle,
                    transcript = result.transcript
                )
                _voiceMemoAiState.value = AiTaskState.Idle
                _snackbarEvents.tryEmit("Transcribed \"$updatedTitle\".")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice memo transcription failed", e)
                _voiceMemoAiState.value = AiTaskState.Error(e.message ?: "Failed to transcribe voice memo.")
            } finally {
                _transcribingMemoId.value = null
            }
        }
    }

    fun transcribeAllPendingVoiceMemos() {
        val state = uiState.value
        if (!state.priceBookSync.isOnline) {
            _voiceMemoAiState.value = AiTaskState.Error(
                "You're offline. Connect to the internet to transcribe saved voice memos."
            )
            return
        }
        val pending = state.untranscribedVoiceMemos
        if (pending.isEmpty()) {
            _snackbarEvents.tryEmit("All voice memos are already transcribed.")
            return
        }
        if (_voiceMemoAiState.value is AiTaskState.Loading) return

        val projectTitle = state.activeEstimate?.projectTitle.orEmpty()
        viewModelScope.launch {
            var completed = 0
            try {
                pending.forEachIndexed { idx, memo ->
                    _transcribingMemoId.value = memo.id
                    _voiceMemoAiState.value = AiTaskState.Loading("Transcribing memo ${idx + 1} of ${pending.size}…")
                    val audioBytes = repository.readVoiceMemoBytes(memo.filePath) ?: return@forEachIndexed
                    val result = aiService.transcribeVoiceMemo(
                        audioBytes = audioBytes,
                        projectTitle = projectTitle,
                        onProgress = { status ->
                            _voiceMemoAiState.value = AiTaskState.Loading("(${idx + 1}/${pending.size}) $status")
                        }
                    )
                    val updatedTitle = if (memo.title.startsWith("Onsite Voice Memo", ignoreCase = true) && result.suggestedTitle.isNotBlank()) {
                        result.suggestedTitle
                    } else {
                        memo.title
                    }
                    repository.updateVoiceMemoTranscript(
                        memoId = memo.id,
                        title = updatedTitle,
                        transcript = result.transcript
                    )
                    completed++
                }
                _voiceMemoAiState.value = AiTaskState.Idle
                _snackbarEvents.tryEmit("Transcribed $completed voice memo(s).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch voice memo transcription failed", e)
                _voiceMemoAiState.value = AiTaskState.Error(e.message ?: "Failed while transcribing voice memos.")
            } finally {
                _transcribingMemoId.value = null
            }
        }
    }

    fun addVoiceMemoTranscriptToScopeNotes(memo: VoiceMemoEntity) {
        val current = uiState.value.activeEstimate ?: return
        val cleanTranscript = memo.transcript.trim()
        if (cleanTranscript.isBlank()) {
            _snackbarEvents.tryEmit("Tap Write it out first.")
            return
        }
        viewModelScope.launch {
            val formattedEntry = "[Voice Memo – ${memo.title}]: $cleanTranscript"
            val updatedScope = if (current.scopeNotes.isBlank()) {
                formattedEntry
            } else {
                "${current.scopeNotes.trim()}\n\n$formattedEntry"
            }
            repository.updateEstimate(current.copy(scopeNotes = updatedScope))
            repository.markVoiceMemoAddedToScope(memo.id)
            _snackbarEvents.tryEmit("Added voice memo transcript to Field Scope Notes.")
        }
    }

    fun dismissVoiceMemoError() {
        _voiceMemoAiState.value = AiTaskState.Idle
    }

    fun convertQuickNotesToScope(singleNoteId: Long? = null) {
        val state = uiState.value
        val current = state.activeEstimate ?: return
        if (!state.priceBookSync.isOnline) {
            _scopeAiState.value = AiTaskState.Error(
                "You're offline. Your quick note(s) are safely saved locally and ready to convert once connected."
            )
            return
        }

        val targetNotes = if (singleNoteId != null) {
            state.quickNotes.filter { it.id == singleNoteId && !it.isConverted }
        } else {
            state.pendingQuickNotes
        }
        if (targetNotes.isEmpty()) {
            _snackbarEvents.tryEmit("No pending offline quick notes to convert.")
            return
        }

        viewModelScope.launch {
            val formattedNotes = targetNotes.joinToString("\n") { "- ${it.noteText}" }
            val combinedNotes = buildString {
                if (current.scopeNotes.isNotBlank()) {
                    appendLine(current.scopeNotes.trim())
                    appendLine()
                }
                appendLine("Field Shorthand Notes:")
                append(formattedNotes)
            }.trim()

            _scopeAiState.value = AiTaskState.Loading(
                "Converting ${targetNotes.size} offline note(s) into scope…"
            )
            try {
                val priceBook = repository.getPriceBookSnapshot()
                val extracted = aiService.extractScopeFromPhotosAndNotes(
                    photoJpegBytes = emptyList(),
                    projectTitle = current.projectTitle,
                    scopeNotes = combinedNotes,
                    priceBook = priceBook,
                    onProgress = { status -> _scopeAiState.value = AiTaskState.Loading(status) }
                )
                if (extracted.isEmpty()) {
                    _scopeAiState.value = AiTaskState.Error(
                        "No scope line items were detected from those notes. Try adding more detail."
                    )
                    return@launch
                }

                _scopeAiState.value = AiTaskState.Loading("Matching against Company Price Book…")
                val existingLines = repository.getLineItemsSnapshot(current.id)
                val stagedItems = buildStagedScopeItems(extracted = extracted, priceBook = priceBook)
                val targetTitle = current.projectTitle.ifBlank { current.clientName.ifBlank { "Active Estimate" } }

                _scopeAiState.value = AiTaskState.Idle
                _pendingScopeReview.value = PendingScopeReviewSession(
                    targetEstimateId = current.id,
                    targetEstimateTitle = targetTitle,
                    sourceLabel = "Offline Quick Notes (${targetNotes.size})",
                    existingLineCount = existingLines.size,
                    items = stagedItems,
                    commitMode = ScopeCommitMode.APPEND,
                    quickNoteIdsToMarkConverted = targetNotes.map { it.id },
                    appendToScopeNotesText = formattedNotes,
                    openEstimateTabOnCommit = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Offline quick note conversion error", e)
                _scopeAiState.value = AiTaskState.Error(e.message ?: "Failed to convert offline notes.")
            }
        }
    }

    fun generateScopeFromPhotosAndNotes(
        extraAnswers: String = "",
        notesOverride: String? = null,
        /** True on the redo after the contractor answered questions: build the final list, no new questions. */
        finalPass: Boolean = false
    ) {
        if (!requireAdminPermission("build the scope with AI")) return
        val state = uiState.value
        val current = state.activeEstimate ?: return
        _walkQuestions.value = null
        val baseNotes = notesOverride ?: current.scopeNotes
        val galleryPhotos = state.projectPhotos
        val legacyPhotoPaths = current.photoPaths()
        val totalAvailablePhotos = galleryPhotos.size + legacyPhotoPaths.count { legacyPath ->
            galleryPhotos.none { it.filePath == legacyPath }
        }
        val pendingNotes = state.pendingQuickNotes

        if (!state.priceBookSync.isOnline) {
            _scopeAiState.value = AiTaskState.Error(
                "No internet right now. Your notes are saved. Try again when you're back online."
            )
            return
        }

        if (totalAvailablePhotos == 0 && baseNotes.isBlank() && pendingNotes.isEmpty()) {
            _scopeAiState.value = AiTaskState.Error(
                "Add at least 1 photo to the gallery, field scope notes, or an offline quick note first."
            )
            return
        }

        val combinedNotes = buildString {
            if (baseNotes.isNotBlank()) {
                appendLine(baseNotes.trim())
            }
            if (pendingNotes.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("Offline Quick Notes:")
                pendingNotes.forEach { appendLine("- ${it.noteText}") }
            }
            if (extraAnswers.isNotBlank()) {
                if (isNotEmpty()) appendLine()
                appendLine(extraAnswers.trim())
            }
        }.trim()

        // A walk-through can have more pictures than get sent, so every room gets one before any gets two
        val roomTags = com.example.data.DeckPlanStore.loadWalkPhotos(current.id)
        val aiPhotos = if (roomTags.isEmpty()) galleryPhotos else com.example.domain.WalkEstimate.spread(galleryPhotos) { roomTags[it.id]?.roomId }
        val photoCaptions = aiPhotos.take(8).mapNotNull { photo ->
            val tag = photo.photoCategory().label
            val cap = photo.caption.trim()
            val itemRef = photo.lineItemName.trim()
            when {
                cap.isNotBlank() && itemRef.isNotBlank() -> "[$tag • $itemRef] $cap"
                cap.isNotBlank() -> "[$tag] $cap"
                itemRef.isNotBlank() -> "[$tag] $itemRef"
                else -> "[$tag] Jobsite photo"
            }
        }

        // Reword the client scope from the notes first (separately from building the line items). On a walk-through quote
        // a scope he wrote himself is left alone.
        val walked = com.example.domain.WalkNotes.has(combinedNotes)
        fun writeClientScope() = viewModelScope.launch {
            val now = repository.getAllEstimatesSnapshot().firstOrNull { it.id == current.id } ?: return@launch
            if (walked && !walkMayWriteScope(now)) return@launch
            generateDetailedProposalScope(
                current.id,
                extraNotes = listOf(jobNotesForAi(current.id, includeScopeNotes = false), extraAnswers.trim())
                    .filter { it.isNotBlank() }.joinToString("\n\n"),
                onWritten = { if (walked) com.example.data.DeckPlanStore.saveWalkScope(current.id, it) }
            )
        }
        // On a walk-through it waits until he has answered what's missing
        if (!walked && (combinedNotes.isNotBlank() || current.scopeNotes.isNotBlank())) writeClientScope()

        viewModelScope.launch {
            val photosToSend = totalAvailablePhotos.coerceAtMost(8)
            _scopeAiState.value = AiTaskState.Loading(
                if (photosToSend > 0) "Compressing $photosToSend photo(s) (≤1024px)…"
                else "Analyzing field scope notes…"
            )
            val photoBytes = repository.loadCompressedGalleryPhotosForAi(
                galleryPhotos = aiPhotos,
                legacyPaths = legacyPhotoPaths,
                maxPhotos = 8
            )
            if (totalAvailablePhotos > 0 && photoBytes.isEmpty() && combinedNotes.isBlank()) {
                _scopeAiState.value = AiTaskState.Error(
                    "Unable to read attached photo files for AI analysis. Re-capture or pick a photo and try again."
                )
                return@launch
            }
            val totalKb = (photoBytes.sumOf { it.size } / 1024).coerceAtLeast(if (photoBytes.isEmpty()) 0 else 1)
            try {
                val priceBook = repository.getPriceBookSnapshot()
                val onQuote = repository.getLineItemsSnapshot(current.id)
                val fromWalk = com.example.domain.WalkEstimate.applies(combinedNotes, onQuote)
                if (fromWalk && !finalPass) {
                    // Ask what he forgot before building anything. If that doesn't work, build without it.
                    _scopeAiState.value = AiTaskState.Loading("Checking the walk-through for what's missing…")
                    var asks = emptyList<String>()
                    try {
                        aiService.extractScopeFromPhotosAndNotes(photoJpegBytes = photoBytes, projectTitle = current.projectTitle, scopeNotes = combinedNotes,
                            photoCaptions = photoCaptions.take(photoBytes.size), onClarifyingQuestions = { asks = it }, existingLines = onQuote, walkThrough = true, questionsOnly = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Walk-through questions skipped: ${e.message}")
                    }
                    if (asks.isNotEmpty()) {
                        _scopeAiState.value = AiTaskState.Idle
                        _walkQuestions.value = com.example.domain.WalkQuestions(current.id, asks)
                        return@launch
                    }
                }
                if (walked) writeClientScope()
                _scopeAiState.value = AiTaskState.Loading(
                    if (photoBytes.isNotEmpty()) {
                        "Analyzing ${photoBytes.size} photo(s) (${totalKb} KB) with Gemini Flash…"
                    } else {
                        "Extracting structured scope with Gemini Flash…"
                    }
                )
                var clarifyingQuestions = emptyList<String>()
                var addOnSuggestions = emptyList<com.example.data.AddOnSuggestion>()
                val extracted = aiService.extractScopeFromPhotosAndNotes(
                    photoJpegBytes = photoBytes,
                    projectTitle = current.projectTitle,
                    scopeNotes = combinedNotes,
                    priceBook = priceBook,
                    photoCaptions = photoCaptions.take(photoBytes.size),
                    onProgress = { status -> _scopeAiState.value = AiTaskState.Loading(status) },
                    onClarifyingQuestions = { clarifyingQuestions = it },
                    onAddOnSuggestions = { addOnSuggestions = it },
                    existingLines = if (fromWalk) onQuote else emptyList(),
                    walkThrough = fromWalk
                )
                val existingLines = repository.getLineItemsSnapshot(current.id)
                val built = buildStagedScopeItems(extracted = extracted, priceBook = priceBook)
                val sorted = if (fromWalk) com.example.domain.WalkEstimate.sort(built, existingLines) else built
                if (sorted.isEmpty()) {
                    _scopeAiState.value = if (fromWalk) AiTaskState.Idle else AiTaskState.Error("No scope line items were detected. Try adding clearer notes or photos.")
                    if (fromWalk) _snackbarEvents.tryEmit("The AI found nothing to add to your walk-through.")
                    return@launch
                }

                _scopeAiState.value = AiTaskState.Loading("Matching against Company Price Book…")
                val stagedItems = priceStagedItemsLocally(
                    items = sorted,
                    jobAddress = current.jobAddress
                )
                val targetTitle = current.projectTitle.ifBlank { current.clientName.ifBlank { "Active Estimate" } }
                val sourceLabel = if (photoBytes.isNotEmpty()) {
                    "Photo Scope Analysis (${photoBytes.size} photo${if (photoBytes.size == 1) "" else "s"})"
                } else {
                    "Scope Notes Analysis"
                }

                _scopeAiState.value = AiTaskState.Idle
                _pendingScopeReview.value = PendingScopeReviewSession(
                    targetEstimateId = current.id,
                    targetEstimateTitle = targetTitle,
                    sourceLabel = sourceLabel,
                    existingLineCount = existingLines.size,
                    items = stagedItems,
                    commitMode = ScopeCommitMode.APPEND,
                    quickNoteIdsToMarkConverted = pendingNotes.map { it.id },
                    appendToScopeNotesText = null,
                    openEstimateTabOnCommit = true,
                    clarifyingQuestions = if (finalPass || fromWalk) emptyList() else clarifyingQuestions,
                    addOnSuggestions = addOnSuggestions,
                    addOnly = fromWalk
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scope generation error", e)
                _scopeAiState.value = AiTaskState.Error(userFacingAiError(e, "Failed to generate scope."))
            }
        }
    }

    private fun buildStagedScopeItems(
        extracted: List<com.example.data.ExtractedLineItem>,
        priceBook: List<PriceBookItemEntity>
    ): List<StagedScopeReviewItem> = extracted.map { ext ->
        val match = PriceBookMatcher.findBestMatch(
            itemName = ext.itemName,
            category = ext.category,
            // The AI may point at a saved door of either hand when nobody said which one it is
            skuHint = ext.matchedLowesItemNumber?.takeIf { hint -> PriceBookMatcher.findByNumber(hint, priceBook)?.let { DoorHand.mayMatch(ext.itemName, it) } ?: true },
            priceBook = priceBook
        )
        val bookPrice = match?.unitCost?.takeIf { it > 0.0 && !com.example.domain.UnitPrice.clash(ext.unit.ifBlank { match.unit }, match.unit) }
        val checkHand = match != null && !match.isCustomItemId && !ext.isLaborOnly && DoorHand.isPrehung(ext.itemName) && DoorHand.of(ext.itemName) == null
        StagedScopeReviewItem(
            draftId = UUID.randomUUID().toString(),
            isIncluded = true,
            category = ext.category.ifBlank { "General" },
            itemName = ext.itemName,
            qty = ext.qty.coerceAtLeast(0.0),
            unit = ext.unit.ifBlank { match?.unit ?: "each" },
            wastePct = ext.wastePct.coerceIn(0.0, 50.0),
            unitMaterialCost = when {
                ext.isLaborOnly -> 0.0
                bookPrice != null -> bookPrice
                else -> ext.estimatedUnitCost
            }.coerceAtLeast(0.0),
            laborHours = if (ext.laborHours > 0.0) {
                ext.laborHours
            } else {
                (match?.defaultLaborHrs ?: 0.0) * ext.qty
            }.coerceAtLeast(0.0),
            confidence = ext.confidence,
            needsVerification = ext.needsVerification || checkHand,
            verificationNote = listOfNotNull(ext.verificationNote.ifBlank { null }, "Check that this item number is for the way this door swings.".takeIf { checkHand }).joinToString(" "),
            matchedSkuCode = match?.lowes_item_number,
            matchedPriceBookName = match?.itemName,
            priceSource = when {
                ext.isLaborOnly -> ScopePriceSource.NONE
                bookPrice != null -> ScopePriceSource.PRICE_BOOK
                ext.estimatedUnitCost > 0.0 -> ScopePriceSource.AI_ESTIMATE
                else -> ScopePriceSource.NONE
            },
            isLaborOnly = ext.isLaborOnly,
            laborReason = if (ext.laborHours > 0.0) LaborReason.fromAi(ext.laborMath, ext.laborHours, ext.qty)
                else LaborReason.fromPriceBook(match?.defaultLaborHrs ?: 0.0, ext.qty, match?.unit ?: ext.unit)
        )
    }

    /**
     * Finds the Lowe's Item # and price for staged materials that don't have one, all of them together, at the store
     * nearest the company ZIP (or the job's, when there's none). What isn't found keeps its AI price and no number.
     */
    private suspend fun priceStagedItemsLocally(
        items: List<StagedScopeReviewItem>,
        jobAddress: String
    ): List<StagedScopeReviewItem> {
        val priceBook = repository.getPriceBookSnapshot()
        val toPrice = items.filter { StoreNumbers.wantsLookup(it, priceBook) }
        if (toPrice.isEmpty() || !uiState.value.priceBookSync.isOnline) return items
        val settings = uiState.value.settings
        val zip = settings.cleanZipCode.ifBlank { Regex("\\b\\d{5}\\b").findAll(jobAddress).lastOrNull()?.value.orEmpty() }
        val requests = toPrice.mapIndexed { index, item ->
            PriceLookupRequest(lowesItemNumber = "CUSTOM-${index + 1}", itemName = StoreNumbers.productName(item.itemName), category = item.category, unit = item.unit)
        }
        val draftIds = requests.zip(toPrice) { req, item -> req.lowesItemNumber to item.draftId }.toMap()
        val found = java.util.concurrent.ConcurrentHashMap<String, PriceLookupResult>()
        val problems = CopyOnWriteArrayList<String>()
        _scopeAiState.value = AiTaskState.Loading("Finding ${requests.size} item(s) at Lowe's${if (zip.isNotBlank()) " near $zip" else ""}…")
        try {
            aiService.lookUpPricesTogether(
                requests = requests,
                localZipCode = zip,
                localRegionHint = settings.formattedCityStateZip,
                withChoices = true,
                onPage = { results, _, _ -> results.forEach { r -> draftIds[r.lowesItemNumber]?.let { found[it] = r } } },
                onSkipped = { problems += it.reason }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Takeoff live pricing skipped: ${e.message}")
            problems += e.message.orEmpty()
        }
        val nowMs = System.currentTimeMillis()
        val priced = items.map { item -> found[item.draftId]?.let { StoreNumbers.apply(item, it, priceBook, nowMs) } ?: item }
        val lookedUp = toPrice.map { it.draftId }.toSet()
        val (toPick, noNumber) = priced.filter { it.draftId in lookedUp && it.lowesItemNumber.isNullOrBlank() }.partition { it.lowesChoices.isNotEmpty() }
        if (found.isEmpty()) {
            _snackbarEvents.tryEmit("Lowe's lookup didn't work: ${problems.firstOrNull { it.isNotBlank() } ?: "nothing came back"}. Prices are AI guesses.")
        } else if (toPick.isNotEmpty()) {
            _snackbarEvents.tryEmit("${toPick.size} item(s) need your pick from Lowe's" + (if (noNumber.isNotEmpty()) ", and ${noNumber.size} had no Lowe's # at all." else "."))
        } else if (noNumber.isNotEmpty()) {
            _snackbarEvents.tryEmit("${noNumber.size} of ${toPrice.size} item(s) have no Lowe's # yet. They're marked below.")
        }
        return priced
    }

    /** Puts the Lowe's item the contractor picked on a staged item. */
    fun pickLowesForStagedItem(draftId: String, choice: LowesCandidate) {
        viewModelScope.launch {
            val priceBook = repository.getPriceBookSnapshot()
            _pendingScopeReview.update { session ->
                session?.copy(items = session.items.map { if (it.draftId == draftId) StoreNumbers.pick(it, choice, priceBook, System.currentTimeMillis()) else it })
            }
        }
    }

    fun setSaveNewItemsToPriceBook(enabled: Boolean) {
        _pendingScopeReview.update { it?.copy(saveNewItemsToPriceBook = enabled) }
    }

    /**
     * Adds staged items that have a real price but no Price Book entry to the company Price Book,
     * using the Lowe's Item # when one was found. Returns draftId -> Price Book id to link line items.
     */
    private suspend fun savePricedItemsToPriceBook(items: List<StagedScopeReviewItem>): Map<String, String> {
        val candidates = items.filter {
            it.matchedSkuCode.isNullOrBlank() && !it.isLaborOnly && it.unitMaterialCost > 0.0 &&
                it.priceSource in setOf(ScopePriceSource.LOCAL_WEB, ScopePriceSource.AI_ESTIMATE, ScopePriceSource.SUPPLIER_LIST)
        }
        val priceBook = repository.getPriceBookSnapshot()
        val byId = priceBook.associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
        val changes = StoreNumbers.bookChanges(candidates, priceBook, System.currentTimeMillis())
        val links = changes.links
        val toSave = changes.save.toMutableList()
        // Fill in labor on matched Price Book items that don't have any yet (keeps contractor-set labor)
        items.forEach { item ->
            val pb = item.matchedSkuCode?.let { byId[PriceBookIdNormalizer.normalize(it)] } ?: return@forEach
            if (pb.defaultLaborHrs <= 0.0 && item.laborHours > 0.0 && item.qty > 0.0 && toSave.none { it.lowes_item_number == pb.lowes_item_number }) {
                toSave += pb.copy(defaultLaborHrs = item.laborHours / item.qty, sourceNote = LaborDefaults.tagNote(pb.sourceNote))
            }
        }
        if (toSave.isNotEmpty()) {
            repository.upsertPriceBookItems(toSave)
            repository.renumberPriceBookItems(changes.renumbered)
            runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(toSave) }
                .onFailure { Log.w(TAG, "Deferred Price Book push for AI estimate items: ${it.message}") }
            _snackbarEvents.tryEmit("Updated ${toSave.size} Price Book item(s) with prices and labor.")
        }
        return links
    }

    /** Moves one AI add-on suggestion into the staged review list (included). */
    fun addSuggestedAddOn(index: Int) {
        val session = _pendingScopeReview.value ?: return
        val suggestion = session.addOnSuggestions.getOrNull(index) ?: return
        val match = PriceBookMatcher.findBestMatch(
            itemName = suggestion.itemName,
            category = suggestion.category,
            skuHint = null,
            priceBook = uiState.value.priceBook
        )
        val pbMatch = match?.takeIf { it.unitCost > 0.0 && !com.example.domain.UnitPrice.clash(suggestion.unit, it.unit) }
        val staged = StagedScopeReviewItem(
            draftId = UUID.randomUUID().toString(),
            isIncluded = true,
            category = suggestion.category,
            itemName = suggestion.itemName,
            qty = suggestion.qty,
            unit = suggestion.unit,
            wastePct = 0.0,
            unitMaterialCost = pbMatch?.unitCost ?: suggestion.estimatedUnitCost,
            laborHours = suggestion.laborHours,
            confidence = ConfidenceLevel.MEDIUM,
            needsVerification = false,
            verificationNote = suggestion.reason,
            matchedSkuCode = pbMatch?.lowes_item_number,
            matchedPriceBookName = pbMatch?.itemName,
            priceSource = when {
                pbMatch != null -> ScopePriceSource.PRICE_BOOK
                suggestion.estimatedUnitCost > 0.0 -> ScopePriceSource.AI_ESTIMATE
                else -> ScopePriceSource.NONE
            },
            laborReason = LaborReason.fromAi(suggestion.laborMath, suggestion.laborHours, suggestion.qty)
        )
        _pendingScopeReview.value = session.copy(
            items = session.items + staged,
            addOnSuggestions = session.addOnSuggestions.filterIndexed { i, _ -> i != index }
        )
        _snackbarEvents.tryEmit("Added \"${suggestion.itemName}\" to the list.")
    }

    fun toggleStagedScopeItem(draftId: String) {
        _pendingScopeReview.update { session ->
            session?.copy(
                items = session.items.map { item ->
                    if (item.draftId == draftId) item.copy(isIncluded = !item.isIncluded) else item
                }
            )
        }
    }

    fun setAllStagedScopeItemsIncluded(included: Boolean) {
        _pendingScopeReview.update { session ->
            session?.copy(items = session.items.map { it.copy(isIncluded = included) })
        }
    }

    fun updateStagedScopeItemQty(draftId: String, newQty: Double) {
        val safeQty = if (newQty.isNaN() || newQty.isInfinite()) 0.0 else newQty.coerceAtLeast(0.0)
        _pendingScopeReview.update { session ->
            session?.copy(
                items = session.items.map { item ->
                    if (item.draftId == draftId) item.copy(qty = safeQty) else item
                }
            )
        }
    }

    fun updateStagedScopeItemFields(
        draftId: String,
        unitMaterialCost: Double? = null,
        wastePct: Double? = null,
        laborHours: Double? = null
    ) {
        _pendingScopeReview.update { session ->
            session?.copy(
                items = session.items.map { item ->
                    if (item.draftId == draftId) {
                        val safeCost = unitMaterialCost?.takeIf { !it.isNaN() && !it.isInfinite() }
                            ?.coerceAtLeast(0.0) ?: item.unitMaterialCost
                        val safeWaste = wastePct?.takeIf { !it.isNaN() && !it.isInfinite() }
                            ?.coerceIn(0.0, 50.0) ?: item.wastePct
                        val safeLabor = laborHours?.takeIf { !it.isNaN() && !it.isInfinite() }
                            ?.coerceAtLeast(0.0) ?: item.laborHours
                        item.copy(
                            unitMaterialCost = safeCost,
                            // His own price is the one to keep from here on
                            costBeforeLowes = if (unitMaterialCost != null) null else item.costBeforeLowes,
                            wastePct = safeWaste,
                            laborHours = safeLabor
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun swapStagedScopeItemPriceBookMatch(draftId: String, priceBookItem: PriceBookItemEntity) {
        _pendingScopeReview.update { session ->
            session?.copy(
                items = session.items.map { item ->
                    if (item.draftId == draftId) {
                        val bookLabor = item.laborHours <= 0.0 && priceBookItem.defaultLaborHrs > 0.0
                        val updatedLabor = if (bookLabor) {
                            priceBookItem.defaultLaborHrs * item.qty
                        } else {
                            item.laborHours
                        }
                        item.copy(
                            unitMaterialCost = priceBookItem.unitCost.coerceAtLeast(0.0),
                            unit = priceBookItem.unit.ifBlank { item.unit },
                            laborHours = updatedLabor.coerceAtLeast(0.0),
                            laborReason = if (bookLabor) LaborReason.fromPriceBook(priceBookItem.defaultLaborHrs, item.qty, priceBookItem.unit) else item.laborReason,
                            matchedSkuCode = priceBookItem.lowes_item_number,
                            matchedPriceBookName = priceBookItem.itemName,
                            pickedAtLowes = false,
                            costBeforeLowes = null
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun setStagedScopeCommitMode(mode: ScopeCommitMode) {
        _pendingScopeReview.update { session ->
            session?.copy(commitMode = mode)
        }
    }

    fun dismissStagedScopeReview() {
        _pendingScopeReview.value = null
    }

    /**
     * Saves the contractor's answers to the AI's questions into the estimate's scope notes
     * (so they're kept for next time) and re-runs the photo/notes takeoff with them.
     */
    fun answerScopeQuestionsAndRerun(answers: List<Pair<String, String>>) {
        if (!requireAdminPermission("build the scope with AI")) return
        val answered = answers.filter { it.second.isNotBlank() }
        if (answered.isEmpty()) {
            _snackbarEvents.tryEmit("Type at least one answer first.")
            return
        }
        val current = uiState.value.activeEstimate ?: return
        val answersText = buildString {
            appendLine("Takeoff details:")
            answered.forEach { (q, a) -> appendLine("- ${q.trim()} ${a.trim()}") }
        }.trim()
        _pendingScopeReview.value = null
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val newNotes = listOf(current.scopeNotes.trim(), answersText)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            repository.updateEstimate(
                current.copy(scopeNotes = newNotes, lastUpdatedByName = actorName, lastUpdatedByUid = actorUid)
            )
        }
        // Pass the answers directly too, so the re-run doesn't depend on the notes update landing first
        generateScopeFromPhotosAndNotes(extraAnswers = answersText, finalPass = true)
    }

    private val _walkQuestions = MutableStateFlow<com.example.domain.WalkQuestions?>(null)
    /** What the AI wants to know before it builds on the walk-through. */
    val walkQuestions: StateFlow<com.example.domain.WalkQuestions?> = _walkQuestions
    fun dismissWalkQuestions() { _walkQuestions.value = null }

    /** Saves the answers (skipped ones go under still needed) and builds the estimate. */
    fun answerWalkQuestions(answers: List<Pair<String, String>>) {
        if (!requireAdminPermission("build the scope with AI")) return
        val asked = _walkQuestions.value ?: return
        _walkQuestions.value = null
        if (uiState.value.activeEstimate?.id != asked.estimateId) return
        viewModelScope.launch {
            val now = repository.getAllEstimatesSnapshot().firstOrNull { it.id == asked.estimateId } ?: return@launch
            val notes = com.example.domain.WalkEstimate.putAnswers(now.scopeNotes, answers)
            repository.updateEstimate(now.copy(scopeNotes = notes, lastUpdatedByName = resolveCurrentUserDisplayLabel(), lastUpdatedByUid = resolveCurrentActorUid()))
            generateScopeFromPhotosAndNotes(notesOverride = notes, finalPass = true)
        }
    }

    /** One-tap AI Estimate: saves the job description as the scope notes and runs the takeoff on it. */
    fun generateAiEstimate(description: String) {
        if (!requireAdminPermission("build the scope with AI")) return
        val current = uiState.value.activeEstimate ?: return
        val cleaned = description.trim()
        if (cleaned.isNotBlank() && cleaned != current.scopeNotes.trim()) {
            val actorName = resolveCurrentUserDisplayLabel()
            val actorUid = resolveCurrentActorUid()
            viewModelScope.launch {
                val now = repository.getAllEstimatesSnapshot().firstOrNull { it.id == current.id } ?: current
                repository.updateEstimate(
                    now.copy(scopeNotes = cleaned, lastUpdatedByName = actorName, lastUpdatedByUid = actorUid)
                )
            }
        }
        generateScopeFromPhotosAndNotes(notesOverride = cleaned.ifBlank { current.scopeNotes })
    }

    /** Reads a supplier material list / quote PDF (e.g. from Lowe's) and stages its items for review. */
    fun importMaterialListPdf(uri: Uri) {
        if (!requireAdminPermission("import material lists into the scope")) return
        val current = uiState.value.activeEstimate ?: return
        if (!uiState.value.priceBookSync.isOnline) {
            _scopeAiState.value = AiTaskState.Error("Importing a PDF needs an internet connection.")
            return
        }
        viewModelScope.launch {
            _scopeAiState.value = AiTaskState.Loading("Reading material list PDF…")
            val pdfBytes = repository.loadPdfBytes(uri)
            if (pdfBytes == null) {
                _scopeAiState.value = AiTaskState.Error("Couldn't open that PDF. It may be too large (15 MB max) or not a PDF.")
                return@launch
            }
            try {
                _scopeAiState.value = AiTaskState.Loading("Pulling items and prices from the PDF…")
                val outcome = aiService.scanReceiptOrQuote(pdfBytes, mimeType = "application/pdf")
                if (outcome.items.isEmpty()) {
                    _scopeAiState.value = AiTaskState.Error("No priced items were found in that PDF.")
                    return@launch
                }
                val priceBook = repository.getPriceBookSnapshot()
                val staged = outcome.items.map { scanned ->
                    val match = PriceBookMatcher.findBestMatch(
                        itemName = scanned.itemName,
                        category = scanned.category,
                        skuHint = scanned.lowesItemNumber,
                        priceBook = priceBook
                    )
                    StagedScopeReviewItem(
                        draftId = UUID.randomUUID().toString(),
                        isIncluded = true,
                        category = scanned.category.ifBlank { "General" },
                        itemName = scanned.itemName,
                        qty = scanned.qty.coerceAtLeast(0.0),
                        unit = scanned.unit.ifBlank { "each" },
                        // Supplier lists already have the quantities you plan to buy
                        wastePct = 0.0,
                        // Price from the PDF wins; fall back to the Price Book
                        unitMaterialCost = scanned.unitCost.takeIf { it > 0.0 } ?: (match?.takeUnless { com.example.domain.UnitPrice.clash(scanned.unit.ifBlank { "each" }, it.unit) }?.unitCost ?: 0.0),
                        laborHours = ((match?.defaultLaborHrs?.takeIf { it > 0.0 } ?: scanned.laborHoursPerUnit) * scanned.qty)
                            .coerceAtLeast(0.0),
                        confidence = ConfidenceLevel.HIGH,
                        needsVerification = false,
                        verificationNote = "",
                        matchedSkuCode = match?.lowes_item_number,
                        matchedPriceBookName = match?.itemName,
                        lowesItemNumber = scanned.lowesItemNumber.takeIf { id -> id.isNotBlank() && id.all { it.isDigit() } },
                        priceSource = if (scanned.unitCost > 0.0) ScopePriceSource.SUPPLIER_LIST else ScopePriceSource.PRICE_BOOK
                    )
                }
                val existingLines = repository.getLineItemsSnapshot(current.id)
                _scopeAiState.value = AiTaskState.Idle
                _pendingScopeReview.value = PendingScopeReviewSession(
                    targetEstimateId = current.id,
                    targetEstimateTitle = current.projectTitle.ifBlank { current.clientName.ifBlank { "Active Estimate" } },
                    sourceLabel = "${outcome.vendorName.ifBlank { "Supplier" }} material list (PDF, ${staged.size} items)",
                    existingLineCount = existingLines.size,
                    items = staged,
                    commitMode = ScopeCommitMode.APPEND,
                    openEstimateTabOnCommit = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Material list PDF import error", e)
                _scopeAiState.value = AiTaskState.Error(userFacingAiError(e, "Couldn't read that PDF."))
            }
        }
    }

    fun commitStagedScopeReview() {
        if (!requireAdminPermission("add AI scope items")) return
        val session = _pendingScopeReview.value ?: return
        if (isQuoteLocked(session.targetEstimateId)) return
        val includedItems = session.items.filter { it.isIncluded }
        if (includedItems.isEmpty()) {
            _snackbarEvents.tryEmit("Select at least 1 material item to compile into the estimate.")
            return
        }

        val currentSettings = uiState.value.ratesForQuote(session.targetEstimateId)
        val summary = ScopeReviewAggregator.summarize(session.items, currentSettings)

        viewModelScope.launch {
            val targetId = session.targetEstimateId
            val existingLines = repository.getLineItemsSnapshot(targetId)
            val useReplace = session.commitMode == ScopeCommitMode.REPLACE && existingLines.isNotEmpty()
            var nextOrder = if (useReplace) 0 else (existingLines.maxOfOrNull { it.sortOrder } ?: -1) + 1

            // Add priced items that aren't in the Price Book yet (with their Lowe's #) so future estimates match them
            val newPriceBookLinks = if (session.saveNewItemsToPriceBook) {
                savePricedItemsToPriceBook(includedItems.filter { it.fillsLineId == null })
            } else emptyMap()

            // These fill blanks on lines already there. A line deleted since then stays deleted.
            if (!useReplace) includedItems.filter { it.fillsLineId != null }.forEach { s ->
                existingLines.firstOrNull { it.id == s.fillsLineId }?.let { line ->
                    repository.updateLineItem(com.example.domain.WalkEstimate.fill(line, s))
                    if (com.example.domain.WalkEstimate.needsHours(line)) s.laborReason?.let { repository.saveLaborReasons(listOf(LaborReasonEntity.of(line, it))) }
                }
            }
            val reasons = mutableListOf<LaborReasonEntity>()
            val entities = includedItems.filter { useReplace || it.fillsLineId == null }.map { staged ->
                EstimateLineItemEntity(
                    id = UniqueIds.next(),
                    estimateId = targetId,
                    category = staged.category.ifBlank { "General" },
                    itemName = staged.itemName.trim().ifBlank { "Material Item" },
                    qty = staged.qty.coerceAtLeast(0.0),
                    unit = staged.unit.ifBlank { "each" },
                    wastePct = staged.wastePct.coerceIn(0.0, 50.0),
                    unitMaterialCost = staged.unitMaterialCost.coerceAtLeast(0.0),
                    laborHours = staged.laborHours.coerceAtLeast(0.0),
                    confidence = staged.confidence.wireValue,
                    needsVerification = staged.needsVerification,
                    verificationNote = staged.verificationNote,
                    matchedSkuCode = StoreNumbers.lineNumber(staged, newPriceBookLinks),
                    sortOrder = nextOrder++
                ).also { line -> staged.laborReason?.let { reasons += LaborReasonEntity.of(line, it) } }
            }

            if (useReplace) {
                repository.replaceEstimateLineItems(targetId, entities)
            } else {
                repository.addLineItems(entities)
            }
            repository.saveLaborReasons(reasons)

            if (session.quickNoteIdsToMarkConverted.isNotEmpty()) {
                repository.markQuickNotesConverted(session.quickNoteIdsToMarkConverted)
            }

            val appendNotes = session.appendToScopeNotesText?.trim().orEmpty()
            if (appendNotes.isNotBlank()) {
                val targetEstimate = repository.getAllEstimatesSnapshot().firstOrNull { it.id == targetId }
                if (targetEstimate != null) {
                    val mergedNotes = if (targetEstimate.scopeNotes.isBlank()) {
                        appendNotes
                    } else {
                        "${targetEstimate.scopeNotes.trim()}\n$appendNotes"
                    }
                    repository.updateEstimate(
                        targetEstimate.copy(
                            scopeNotes = mergedNotes,
                            lastUpdatedByName = resolveCurrentUserDisplayLabel(),
                            lastUpdatedByUid = resolveCurrentActorUid()
                        )
                    )
                }
            } else {
                repository.touchEstimateAttribution(
                    estimateId = targetId,
                    updatedByName = resolveCurrentUserDisplayLabel(),
                    updatedByUid = resolveCurrentActorUid()
                )
            }

            _pendingScopeReview.value = null
            if (session.openEstimateTabOnCommit) {
                repository.setActiveEstimate(targetId)
                _selectedTab.value = AppTab.ESTIMATE
                _openQuoteSectionEvents.tryEmit(Unit)
            }
            val verb = if (useReplace) "Replaced estimate with" else "Compiled"
            val formattedMat = EstimateCalculator.formatCurrency(summary.totalMaterialCost)
            _snackbarEvents.tryEmit(
                if (session.fromItemList) "Added ${entities.size} item(s) ($formattedMat materials) to ${session.targetEstimateTitle}."
                else if (session.addOnly) "Added ${entities.size}, filled in ${includedItems.count { it.fillsLineId != null }} from your walk-through."
                else "$verb ${entities.size} item(s) ($formattedMat materials) into ${session.targetEstimateTitle}."
            )
            runDeckCheck(estimateId = targetId, auto = true)
        }
    }

    fun dismissScopeError() {
        _scopeAiState.value = AiTaskState.Idle
    }

    // --- Tab 1: Deterministic Line-Item Editing ---

    fun addManualLineItem(
        category: String = "Framing",
        itemName: String = "Custom Material / Task",
        qty: Double = 1.0,
        unit: String = "each",
        wastePct: Double = ConstructionCategories.defaultWastePct(category, unit, itemName),
        unitCost: Double = 0.0,
        laborHours: Double = 1.0,
        needsVerification: Boolean = false,
        verificationNote: String = ""
    ) {
        if (!requireAdminPermission("add scope line items")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        viewModelScope.launch {
            val priceBook = repository.getPriceBookSnapshot()
            val match = if (unitCost <= 0.0) {
                PriceBookMatcher.findBestMatch(itemName, category, priceBook = priceBook)
            } else null

            val existing = repository.getLineItemsSnapshot(current.id)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.addLineItem(
                EstimateLineItemEntity(
                    estimateId = current.id,
                    category = category,
                    itemName = itemName,
                    qty = qty.coerceAtLeast(0.0),
                    unit = unit.ifBlank { "each" },
                    wastePct = wastePct.coerceIn(0.0, 100.0),
                    unitMaterialCost = if (unitCost > 0.0) unitCost else (match?.takeUnless { com.example.domain.UnitPrice.clash(unit.ifBlank { "each" }, it.unit) }?.unitCost ?: 0.0),
                    laborHours = laborHours.coerceAtLeast(0.0),
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = needsVerification,
                    verificationNote = verificationNote,
                    matchedSkuCode = match?.lowes_item_number,
                    sortOrder = nextOrder
                )
            )
            repository.touchEstimateAttribution(
                estimateId = current.id,
                updatedByName = resolveCurrentUserDisplayLabel(),
                updatedByUid = resolveCurrentActorUid()
            )
        }
    }

    /**
     * Appends an item selected from the Company Price Book directly to the active quote,
     * preserving its `lowes_item_number`, unit cost, category waste %, and scaled labor hours.
     */
    fun addLineItemFromPriceBook(
        item: PriceBookItemEntity,
        qty: Double
    ) {
        if (!requireAdminPermission("add scope line items")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        val cleanQty = qty.takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
        val cleanCategory = ConstructionCategories.normalizeCategory(item.category)
        val cleanUnit = item.unit.trim().ifBlank { "each" }
        val wastePct = ConstructionCategories.defaultWastePct(cleanCategory, cleanUnit, item.itemName)
        val computedLabor = (item.defaultLaborHrs.coerceAtLeast(0.0) * cleanQty)
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()

        viewModelScope.launch {
            val existing = repository.getLineItemsSnapshot(current.id)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.addLineItem(
                EstimateLineItemEntity(
                    estimateId = current.id,
                    category = cleanCategory,
                    itemName = item.itemName.trim(),
                    qty = cleanQty,
                    unit = cleanUnit,
                    wastePct = wastePct,
                    unitMaterialCost = item.unitCost.coerceAtLeast(0.0),
                    laborHours = computedLabor,
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = false,
                    verificationNote = "",
                    matchedSkuCode = item.lowes_item_number,
                    sortOrder = nextOrder
                )
            )
            repository.touchEstimateAttribution(current.id, actorName, actorUid)
            _snackbarEvents.tryEmit("Added ${item.itemName} (${cleanQty} $cleanUnit) to quote.")
        }
    }

    /**
     * Appends a custom one-off line item to the active quote and optionally saves it into
     * the shared Company Price Book (Room + immediate Firestore sync).
     */
    fun addTypedItem(typed: TypedItem) {
        if (!requireAdminPermission("add scope line items")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        val cleanName = typed.name.trim()
        if (cleanName.isBlank()) return
        val cleanCategory = ConstructionCategories.normalizeCategory(typed.category)
        val cleanUnit = typed.unit.trim().ifBlank { "each" }
        val cleanQty = typed.qty.takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
        val cleanUnitCost = typed.unitCost.takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
        val cleanLabor = typed.laborHours.takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()

        viewModelScope.launch {
            val priceBook = repository.getPriceBookSnapshot()
            val number = PriceBookMatcher.itemNumberToSave(typed.itemNumber, null, priceBook)
            // He typed the number himself, so it doesn't ask to be checked
            if (number != null) repository.numberChecks.confirmFor(number, cleanName)
            var linkedSku: String? = number
            var savedToBook = false

            if (typed.saveToPriceBook) {
                val existingIds = priceBook
                    .map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
                    .toSet()
                val existingExact = priceBook.firstOrNull {
                    it.itemName.equals(cleanName, ignoreCase = true) &&
                        it.unit.equals(cleanUnit, ignoreCase = true)
                }
                val itemId = number ?: existingExact?.lowes_item_number ?: PriceBookIdNormalizer.generateCustomId(
                    seed = "$cleanCategory|$cleanName",
                    existingIds = existingIds
                )
                val perUnitLabor = if (cleanQty > 0.0) cleanLabor / cleanQty else 0.0
                val newPbItem = PriceBookItemEntity(
                    lowes_item_number = itemId,
                    itemName = cleanName,
                    category = cleanCategory,
                    unit = cleanUnit,
                    unitCost = cleanUnitCost,
                    defaultLaborHrs = perUnitLabor,
                    lastUpdated = System.currentTimeMillis(),
                    sourceNote = "Added from Quote"
                )
                repository.upsertPriceBookItems(listOf(newPbItem))
                // The same item saved before without a number takes this one, so it isn't in there twice
                existingExact?.lowes_item_number?.takeIf { PriceBookIdNormalizer.isCustomId(it) && it != itemId }
                    ?.let { repository.renumberPriceBookItems(mapOf(it to itemId)) }
                runCatching {
                    cloudSyncCoordinator?.pushPriceBookItemsNow(listOf(newPbItem))
                }.onFailure { err ->
                    Log.w(TAG, "Deferred Firestore push for custom Price Book item: ${err.message}")
                }
                linkedSku = itemId
                savedToBook = true
            } else if (number == null && cleanUnitCost <= 0.0) {
                val match = PriceBookMatcher.findBestMatch(cleanName, cleanCategory, priceBook = priceBook)
                linkedSku = match?.lowes_item_number
            }

            val existing = repository.getLineItemsSnapshot(current.id)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.addLineItem(
                EstimateLineItemEntity(
                    estimateId = current.id,
                    category = cleanCategory,
                    itemName = cleanName,
                    qty = cleanQty,
                    unit = cleanUnit,
                    wastePct = typed.wastePct,
                    unitMaterialCost = cleanUnitCost,
                    laborHours = cleanLabor,
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = false,
                    verificationNote = "",
                    matchedSkuCode = linkedSku,
                    sortOrder = nextOrder
                )
            )
            repository.touchEstimateAttribution(current.id, actorName, actorUid)
            val suffix = if (savedToBook) " & saved to Company Price Book." else " to quote."
            _snackbarEvents.tryEmit("Added $cleanName$suffix")
        }
    }

    /**
     * "AI Find" in the Add Item sheet: looks the item up at Lowe's first, then other stores.
     * Uses the job's ZIP (or the company ZIP) for local pricing. Throws with a readable
     * message when offline or nothing is found.
     */
    suspend fun findItemLowesFirst(
        description: String,
        onProgress: (String) -> Unit = {}
    ): AiItemLookupResult {
        if (!uiState.value.priceBookSync.isOnline) {
            throw IllegalStateException("You're offline. Add it as a Custom item, or try again once you're back online.")
        }
        val settings = uiState.value.settings
        val jobAddress = uiState.value.activeEstimate?.jobAddress.orEmpty()
        val jobZip = Regex("\\b\\d{5}\\b").findAll(jobAddress).lastOrNull()?.value.orEmpty()
        val zip = jobZip.ifBlank { settings.cleanZipCode }
        val region = if (jobZip.isNotBlank()) "" else settings.formattedCityStateZip
        return aiService.lookupItemLowesFirst(
            description = description,
            localZipCode = zip,
            localRegionHint = region,
            onProgress = onProgress
        )
    }

    /**
     * "AI Find" with more than one item typed: prices what it can from the Price Book, looks up the rest together, and
     * opens the review screen. Throws with a readable message when the lookup didn't work, so the list can be sent again.
     */
    suspend fun findItemListTogether(entries: List<ItemList.Entry>, onProgress: (String) -> Unit = {}) {
        if (!requireAdminPermission("add scope line items")) throw IllegalStateException("Only an admin can add items to this quote.")
        val current = uiState.value.activeEstimate ?: throw IllegalStateException("Open a quote first.")
        if (isQuoteLocked(current.id)) throw IllegalStateException("This quote is locked.")
        val priceBook = repository.getPriceBookSnapshot()
        val staged = ItemList.staged(entries, priceBook, System.currentTimeMillis()) { UUID.randomUUID().toString() }
        val toFind = staged.filter(ItemList::needsLookup)
        val found = java.util.concurrent.ConcurrentHashMap<String, PriceLookupResult>()
        val problems = CopyOnWriteArrayList<String>()
        if (toFind.isNotEmpty()) {
            if (!uiState.value.priceBookSync.isOnline) throw IllegalStateException("You're offline. Try again once you're back online.")
            val settings = uiState.value.settings
            val jobZip = Regex("\\b\\d{5}\\b").findAll(current.jobAddress).lastOrNull()?.value.orEmpty()
            val requests = toFind.mapIndexed { index, item ->
                PriceLookupRequest(lowesItemNumber = "CUSTOM-${index + 1}", itemName = StoreNumbers.productName(item.itemName), category = item.category, unit = item.unit)
            }
            val draftIds = requests.zip(toFind) { req, item -> req.lowesItemNumber to item.draftId }.toMap()
            onProgress("Finding ${toFind.size} item(s) at Lowe's…")
            aiService.lookUpPricesTogether(
                requests = requests,
                localZipCode = jobZip.ifBlank { settings.cleanZipCode },
                localRegionHint = if (jobZip.isNotBlank()) "" else settings.formattedCityStateZip,
                withChoices = true,
                oneSearchEach = true,
                onPage = { results, _, _ -> results.forEach { r -> draftIds[r.lowesItemNumber]?.let { found[it] = r } } },
                onSkipped = { problems += it.reason }
            )
            if (found.isEmpty()) {
                throw IllegalStateException("Nothing came back from Lowe's: ${problems.firstOrNull { it.isNotBlank() } ?: "no answer"}. Your list is still here to try again.")
            }
        }
        val nowMs = System.currentTimeMillis()
        val items = staged.map { item -> found[item.draftId]?.let { ItemList.apply(item, it, priceBook, nowMs) } ?: item }
        val noPrice = items.count { it.unitMaterialCost <= 0.0 }
        if (noPrice > 0) _snackbarEvents.tryEmit("$noPrice of ${items.size} item(s) still need a price. They're marked in red.")
        _pendingScopeReview.value = PendingScopeReviewSession(
            targetEstimateId = current.id,
            targetEstimateTitle = current.projectTitle.ifBlank { current.clientName.ifBlank { "Active Estimate" } },
            sourceLabel = "Your list (${items.size} items)",
            existingLineCount = repository.getLineItemsSnapshot(current.id).size,
            items = items,
            addOnly = true,
            fromItemList = true
        )
    }

    /**
     * Adds an item found by [findItemLowesFirst] to the active quote. When it came from Lowe's
     * its Lowe's Item # is kept, and saving it to the Price Book uses that # as the ID.
     */
    fun addAiFoundLineItem(
        result: AiItemLookupResult,
        qty: Double,
        laborHours: Double,
        alsoSaveToPriceBook: Boolean
    ) {
        if (!requireAdminPermission("add scope line items")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        val cleanName = result.itemName.trim()
        if (cleanName.isBlank()) return
        val cleanCategory = ConstructionCategories.normalizeCategory(result.category)
        val cleanUnit = result.unit.trim().ifBlank { "each" }
        val cleanQty = qty.takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
        val cleanUnitCost = result.unitCost.takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
        val cleanLabor = laborHours.takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
        val lowesNumber = PriceBookIdNormalizer.normalize(result.lowesItemNumber)
        val wastePct = ConstructionCategories.defaultWastePct(cleanCategory, cleanUnit, cleanName)
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()

        viewModelScope.launch {
            val priceBook = repository.getPriceBookSnapshot()
            var linkedSku: String? = lowesNumber.takeIf { id ->
                id.isNotBlank() && priceBook.any { PriceBookIdNormalizer.normalize(it.lowes_item_number) == id }
            }
            var savedToBook = false

            if (alsoSaveToPriceBook) {
                val existingIds = priceBook.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toSet()
                val itemId = lowesNumber.ifBlank {
                    priceBook.firstOrNull {
                        it.itemName.equals(cleanName, ignoreCase = true) && it.unit.equals(cleanUnit, ignoreCase = true)
                    }?.lowes_item_number ?: PriceBookIdNormalizer.generateCustomId(
                        seed = "$cleanCategory|$cleanName",
                        existingIds = existingIds
                    )
                }
                val newPbItem = PriceBookItemEntity(
                    lowes_item_number = itemId,
                    itemName = cleanName,
                    category = cleanCategory,
                    unit = cleanUnit,
                    unitCost = cleanUnitCost,
                    defaultLaborHrs = if (cleanQty > 0.0) cleanLabor / cleanQty else 0.0,
                    lastUpdated = System.currentTimeMillis(),
                    sourceNote = listOf("AI Find: ${result.store.label}", result.standardSpec)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                )
                repository.upsertPriceBookItems(listOf(newPbItem))
                runCatching {
                    cloudSyncCoordinator?.pushPriceBookItemsNow(listOf(newPbItem))
                }.onFailure { err ->
                    Log.w(TAG, "Deferred Firestore push for AI Find Price Book item: ${err.message}")
                }
                linkedSku = itemId
                savedToBook = true
            }

            val existing = repository.getLineItemsSnapshot(current.id)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.addLineItem(
                EstimateLineItemEntity(
                    estimateId = current.id,
                    category = cleanCategory,
                    itemName = cleanName,
                    qty = cleanQty,
                    unit = cleanUnit,
                    wastePct = wastePct,
                    unitMaterialCost = cleanUnitCost,
                    laborHours = cleanLabor,
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = false,
                    verificationNote = "",
                    matchedSkuCode = linkedSku,
                    sortOrder = nextOrder
                )
            )
            repository.touchEstimateAttribution(current.id, actorName, actorUid)
            val from = "from ${result.store.label}"
            val suffix = if (savedToBook) " $from & saved to Company Price Book." else " $from."
            _snackbarEvents.tryEmit("Added $cleanName$suffix")
        }
    }

    /**
     * Non-destructive AI Scope Modifier: sends current Scope Line Items + Price Book + user
     * instruction to `gemini-3.8-flash` and stages an inline diff preview (additions & qty
     * adjustments only — never deletes or overwrites untouched items).
     */
    fun requestScopeModification(instruction: String) {
        if (!requireAdminPermission("modify quote scope with AI")) return
        val current = uiState.value.activeEstimate ?: return
        val cleanInstruction = instruction.trim()
        if (cleanInstruction.isBlank()) {
            _snackbarEvents.tryEmit("Enter or dictate what you want to add or adjust first.")
            return
        }

        viewModelScope.launch {
            _scopeModifyAiState.value = AiTaskState.Loading("Reading your line items, notes and Price Book…")
            _pendingScopeModification.value = null
            try {
                val existingLines = repository.getLineItemsSnapshot(current.id)
                val priceBook = repository.getPriceBookSnapshot()
                val raw = aiService.modifyScopeWithAi(
                    existingLines = existingLines,
                    priceBook = priceBook,
                    instruction = cleanInstruction,
                    onProgress = { step -> _scopeModifyAiState.value = AiTaskState.Loading(step) }
                )
                _scopeModifyAiState.value = AiTaskState.Loading("Matching new items to your Price Book…")
                val preview = ScopeModifierEngine.resolve(
                    estimateId = current.id,
                    instruction = cleanInstruction,
                    raw = raw,
                    existingLines = existingLines,
                    priceBook = priceBook
                )
                _scopeModifyAiState.value = AiTaskState.Idle
                if (!preview.hasChanges) {
                    val note = preview.assistantNote.ifBlank {
                        "No additions or quantity updates were needed. Existing items are preserved."
                    }
                    _snackbarEvents.tryEmit(note)
                } else {
                    _pendingScopeModification.value = preview
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "AI scope modifier failed", e)
                _scopeModifyAiState.value = AiTaskState.Error(
                    e.message ?: "Could not compute scope changes with AI."
                )
            }
        }
    }

    /**
     * "Refine quote with AI": gathers everything known about the job (scope notes, site/quick notes,
     * voice memo transcripts, walkthrough notes, crew work logs, photo captions) and asks the AI to
     * check the current quote against it — add what's missing, fix quantities, and flag (not delete)
     * anything that looks unnecessary. Results come back as a review before anything changes.
     */
    /** Everything written down about a job (for the AI), newest data from the open estimate's state. */
    private fun jobNotesForAi(estimateId: Long, includeScopeNotes: Boolean): String {
        val state = uiState.value
        val isOpen = state.activeEstimate?.id == estimateId
        return buildString {
            fun section(title: String, lines: List<String>) {
                val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
                if (clean.isEmpty()) return
                appendLine("## $title")
                clean.forEach { appendLine("- ${it.take(600)}") }
                appendLine()
            }
            if (includeScopeNotes) section("Scope notes", listOfNotNull(state.activeEstimate?.takeIf { isOpen }?.scopeNotes))
            if (isOpen) {
                section("Site / quick notes", state.quickNotes.map { it.noteText })
                section("Voice memo transcripts", state.voiceMemos.map { it.transcript })
            }
            section(
                "Walkthrough notes",
                calendarEvents.value.filter { it.isWalkthrough && it.estimateId == estimateId }.map { it.notes }
            )
        }.trim().take(6000)
    }

    fun refineQuoteWithAi() {
        val state = uiState.value
        val current = state.activeEstimate ?: return
        // The client scope is reworded from the notes right away (it doesn't depend on the line items)
        generateDetailedProposalScope(current.id)
        val context = buildString {
            fun section(title: String, lines: List<String>) {
                val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
                if (clean.isEmpty()) return
                appendLine("## $title")
                clean.forEach { appendLine("- ${it.take(600)}") }
                appendLine()
            }
            section("Scope notes", listOf(current.scopeNotes))
            section("Site / quick notes", state.quickNotes.map { it.noteText })
            section("Voice memo transcripts", state.voiceMemos.map { it.transcript })
            section(
                "Walkthrough notes",
                calendarEvents.value.filter { it.isWalkthrough && it.estimateId == current.id }.map { it.notes }
            )
            section(
                "Crew work logs (what was done / used)",
                laborEntries.value.filter { it.estimateId == current.id && it.note.contains(" — ") }
                    .map { it.note.substringAfter(" — ") }
            )
            section(
                "Photo captions",
                state.projectPhotos.map { p ->
                    listOf(p.photoCategory().label, p.lineItemName, p.caption).filter { it.isNotBlank() }.joinToString(": ")
                }.filter { it.contains(':') }
            )
        }.trim().take(9000)
        if (context.isBlank()) {
            _snackbarEvents.tryEmit("Add scope notes, site notes, a voice memo or photo captions first — the AI checks the quote against them.")
            return
        }
        requestScopeModification(
            """
            REFINE THIS QUOTE against everything we know about the job (below). Make sure the quote covers ALL the work and materials described:
            - Add any materials, fixtures, consumables, prep/protection, demo, disposal or labor tasks that are described or clearly needed but missing.
            - Adjust quantities or labor hours on existing lines when the notes show different amounts (use the line_item_id).
            - Do not add anything already covered by an existing line.
            - In assistant_note, briefly list existing lines that look unnecessary or duplicated (the estimator will decide whether to delete them) and anything to verify on site.

            JOB INFORMATION:
            $context
            """.trimIndent()
        )
    }

    fun applyPendingScopeModification() {
        if (!requireAdminPermission("modify quote scope with AI")) return
        val pending = _pendingScopeModification.value ?: return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        if (pending.estimateId != current.id) {
            _pendingScopeModification.value = null
            return
        }
        viewModelScope.launch { commitScopeModification(current, pending) }
    }

    /** Writes [pending] to the quote's lines. The caller has checked permission and locks. */
    private suspend fun commitScopeModification(current: EstimateEntity, pending: PendingScopeModification) {
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        val existingLines = repository.getLineItemsSnapshot(current.id)
        val existingById = existingLines.associateBy { it.id }

        // 1. Apply surgical quantity / labor updates ONLY to matched existing lines
        var updatedCount = 0
        pending.updates.forEach { upd ->
            val target = existingById[upd.lineItemId] ?: return@forEach
            val swapped = upd.newItemName?.takeIf { it.isNotBlank() && it != target.itemName }
            repository.updateLineItem(
                target.copy(
                    qty = upd.newQty.coerceAtLeast(0.01),
                    laborHours = upd.newLaborHours.coerceAtLeast(0.0),
                    itemName = swapped ?: target.itemName,
                    unitMaterialCost = upd.newUnitMaterialCost?.coerceAtLeast(0.0) ?: target.unitMaterialCost,
                    // A swapped product no longer matches the old Price Book item
                    matchedSkuCode = if (swapped != null) null else target.matchedSkuCode,
                    // keep what the line was for ("landing posts") so the next check still knows it
                    verificationNote = if (swapped != null && upd.reason.isNotBlank())
                        listOf(target.verificationNote, upd.reason).filter { it.isNotBlank() }.joinToString(" ") else target.verificationNote,
                    needsVerification = target.needsVerification || swapped != null
                )
            )
            updatedCount++
        }

        // 2. Append brand-new items at the end without touching existing line order
        var nextOrder = (existingLines.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val newEntities = pending.additions.map { add ->
            EstimateLineItemEntity(
                estimateId = current.id,
                category = add.category,
                itemName = add.itemName,
                qty = add.qty.coerceAtLeast(0.01),
                unit = add.unit.ifBlank { "each" },
                wastePct = add.wastePct.coerceIn(0.0, 100.0),
                unitMaterialCost = add.unitMaterialCost.coerceAtLeast(0.0),
                laborHours = add.laborHours.coerceAtLeast(0.0),
                confidence = add.confidence.wireValue,
                needsVerification = add.needsVerification,
                verificationNote = add.verificationNote,
                matchedSkuCode = add.matchedSkuCode,
                sortOrder = nextOrder++
            )
        }
        if (newEntities.isNotEmpty()) {
            repository.addLineItems(newEntities)
        }

        repository.touchEstimateAttribution(current.id, actorName, actorUid)
        _pendingScopeModification.value = null
        _scopeModifyAiState.value = AiTaskState.Idle

        // Name what changed, so a check's Apply isn't a mystery
        fun names(all: List<String>) = all.map { it.substringBefore(" (").take(40) }.let { n ->
            if (n.size <= 3) n.joinToString(", ") else n.take(3).joinToString(", ") + " and ${n.size - 3} more"
        }
        val summaryParts = buildList {
            if (newEntities.isNotEmpty()) add("Added ${newEntities.size}: ${names(newEntities.map { it.itemName })}")
            if (updatedCount > 0) add("Changed $updatedCount: ${names(pending.updates.filter { existingById.containsKey(it.lineItemId) }.map { it.newItemName ?: it.itemName })}")
        }
        _snackbarEvents.tryEmit(
            if (summaryParts.isNotEmpty()) {
                summaryParts.joinToString(" • ")
            } else {
                "No changes applied."
            }
        )
        // Catch what the AI tends to skip (caps, guard posts, tall 4x4s, short rails)
        if (pending.instruction != "Deck check") runDeckCheck(estimateId = current.id, auto = true)
    }

    // ---- Walk-through ----

    fun walkSheet(estimateId: Long): com.example.domain.WalkSheet {
        val store = com.example.data.DeckPlanStore
        _walkPhotoTags.value = estimateId to store.loadWalkPhotos(estimateId)
        return store.loadWalk(estimateId)
    }

    fun saveWalkSheet(estimateId: Long, sheet: com.example.domain.WalkSheet) = com.example.data.DeckPlanStore.saveWalk(estimateId, sheet)

    /** Which room each photo is in, for the quote whose walk-through was opened last. */
    private val _walkPhotoTags = MutableStateFlow(0L to emptyMap<Long, com.example.domain.RoomPhotos.Tag>())
    val walkPhotoTags: StateFlow<Pair<Long, Map<Long, com.example.domain.RoomPhotos.Tag>>> = _walkPhotoTags

    /** "Kitchen: rot under the window" for every room picture with a note on it. */
    private suspend fun walkPictureNotes(estimateId: Long, sheet: com.example.domain.WalkSheet): List<String> {
        val tags = com.example.data.DeckPlanStore.loadWalkPhotos(estimateId)
        val names = sheet.rooms.associate { it.id to it.name.trim() }
        return repository.getAllProjectPhotosSnapshot().filter { it.estimateId == estimateId }.mapNotNull { p ->
            val t = tags[p.id] ?: return@mapNotNull null
            val room = names[t.roomId] ?: return@mapNotNull null
            com.example.domain.RoomPhotos.note(p.caption, t.label).takeIf { it.isNotBlank() }?.let { com.example.domain.RoomPhotos.caption(room, it) }
        }
    }

    private fun tagWalkPhotos(estimateId: Long, change: (Map<Long, com.example.domain.RoomPhotos.Tag>) -> Map<Long, com.example.domain.RoomPhotos.Tag>) {
        val store = com.example.data.DeckPlanStore
        val tags = change(store.loadWalkPhotos(estimateId))
        store.saveWalkPhotos(estimateId, tags)
        if (_walkPhotoTags.value.first == estimateId) _walkPhotoTags.value = estimateId to tags
    }

    /** New pictures for one room: into the quote's gallery with the room's name on them. [onImported] gets how many couldn't be read. */
    fun addRoomPhotos(estimateId: Long, room: com.example.domain.WalkSheet.Room, uris: List<Uri>, tempFile: File?, onImported: (Int) -> Unit) =
        addProjectGalleryPhotos(
            uris = uris, category = ProjectPhotoCategory.BEFORE, caption = room.name.trim(), tempFileToDelete = tempFile, targetEstimateId = estimateId,
            onSaved = { saved -> tagWalkPhotos(estimateId) { it + saved.associate { p -> p.id to com.example.domain.RoomPhotos.Tag(room.id, room.name.trim()) } } },
            onImported = onImported
        )

    /** Files pictures already on the quote under [room], or takes them out of their room when it's null. */
    fun filePhotosInRoom(estimateId: Long, photos: List<ProjectPhotoEntity>, room: com.example.domain.WalkSheet.Room?) {
        val before = com.example.data.DeckPlanStore.loadWalkPhotos(estimateId)
        val name = room?.name?.trim().orEmpty()
        tagWalkPhotos(estimateId) { tags ->
            if (room == null) tags - photos.map { it.id }.toSet() else tags + photos.associate { it.id to com.example.domain.RoomPhotos.Tag(room.id, name) }
        }
        viewModelScope.launch {
            photos.forEach { p -> recaptionPhoto(p, com.example.domain.RoomPhotos.caption(name, com.example.domain.RoomPhotos.note(p.caption, before[p.id]?.label))) }
        }
    }

    /** The note on one picture; the room's name stays in front of it. */
    fun noteRoomPhoto(estimateId: Long, photo: ProjectPhotoEntity, note: String) {
        val label = com.example.data.DeckPlanStore.loadWalkPhotos(estimateId)[photo.id]?.label.orEmpty()
        viewModelScope.launch { recaptionPhoto(photo, com.example.domain.RoomPhotos.caption(label, note)) }
    }

    /** After rooms were renamed, puts the new names on their pictures. */
    fun renameRoomPhotos(estimateId: Long, sheet: com.example.domain.WalkSheet) {
        val names = sheet.rooms.associate { it.id to it.name.trim() }
        val old = com.example.data.DeckPlanStore.loadWalkPhotos(estimateId).filter { (_, t) -> names[t.roomId].let { !it.isNullOrBlank() && it != t.label } }
        if (old.isEmpty()) return
        tagWalkPhotos(estimateId) { tags -> tags.mapValues { (id, t) -> if (id in old) t.copy(label = names.getValue(t.roomId)) else t } }
        viewModelScope.launch {
            old.forEach { (id, t) ->
                val p = repository.getProjectPhoto(id) ?: return@forEach
                recaptionPhoto(p, com.example.domain.RoomPhotos.caption(names.getValue(t.roomId), com.example.domain.RoomPhotos.note(p.caption, t.label)))
            }
        }
    }

    /**
     * Puts what he typed in the quote's scope notes. The client's scope of work isn't touched: his own notes can have
     * hours and costs in them, so the AI Estimate rewords them for the client. Lines already there stay as they are.
     */
    fun addWalkToQuote(estimateId: Long, sheet: com.example.domain.WalkSheet, onNotes: (String) -> Unit) {
        if (!requireAdminPermission("add the walk-through to the quote")) return
        if (isQuoteLocked(estimateId)) return
        viewModelScope.launch {
            val pictures = walkPictureNotes(estimateId, sheet)
            val now = repository.getAllEstimatesSnapshot().firstOrNull { it.id == estimateId } ?: return@launch
            val notes = com.example.domain.WalkNotes.put(now.scopeNotes, sheet, pictures)
            repository.updateEstimate(now.copy(
                scopeNotes = notes,
                lastUpdatedByName = resolveCurrentUserDisplayLabel(), lastUpdatedByUid = resolveCurrentActorUid()
            ))
            onNotes(notes)
            _snackbarEvents.tryEmit("Saved in the quote's notes.")
        }
    }

    /** The client's scope of work is blank, or still the one that came from the walk-through. */
    private fun walkMayWriteScope(e: EstimateEntity): Boolean {
        val written = com.example.domain.ScopeFreshness.strip(e.proposalScopeNarrative).trim()
        return written.isBlank() || written == com.example.data.DeckPlanStore.loadWalkScope(e.id).trim()
    }

    fun dismissPendingScopeModification() {
        _pendingScopeModification.value = null
    }

    /**
     * Runs the rules-based deck check (no AI) on a quote. [auto] = after AI changes were applied:
     * the window only opens when there is something it can fix, so it doesn't nag.
     */
    fun runDeckCheck(estimateId: Long? = null, auto: Boolean = false, asKind: com.example.domain.CheckKind? = null) {
        val targetId = estimateId ?: uiState.value.activeEstimate?.id ?: return
        // Egress opens by itself while something is missing, so it never takes the place of the quote's own trade
        if (asKind != null && asKind != com.example.domain.CheckKind.EGRESS) com.example.data.DeckPlanStore.saveKind(targetId, asKind)
        viewModelScope.launch {
            val estimate = repository.getAllEstimatesSnapshot().firstOrNull { it.id == targetId } ?: return@launch
            val lines = repository.getLineItemsSnapshot(targetId)
            // Phillip's own deck rules over the built-in ones
            val facts = com.example.data.DeckRulesStore.facts()
            // The deck plan saved by hand for this quote, else the one read from the quote's own notes
            val plan = com.example.data.DeckPlanStore.load(targetId)
                ?: com.example.domain.DeckPlanReader.read(lines, estimate.scopeNotes + "\n" + estimate.projectTitle)
            // The trade picked by hand for this quote, else the one its words point to most
            val egress = egressCheck(estimate, lines)
            val gap = com.example.domain.EgressChecker.gap(egress, targetId, repository.keptLines.keys())
            val kind = asKind ?: com.example.domain.CheckKind.EGRESS.takeIf { gap != null } ?: com.example.data.DeckPlanStore.loadKind(targetId)
                ?: com.example.domain.TradeDetect.detect(estimate.projectTitle, estimate.scopeNotes, lines)
            val notes = estimate.scopeNotes + "\n" + estimate.projectTitle + "\n" + estimate.proposalScopeNarrative
            val book = repository.getPriceBookSnapshot()
            val checked = when (kind) {
                com.example.domain.CheckKind.EGRESS -> egress
                com.example.domain.CheckKind.DOOR -> com.example.domain.DoorChecker.check(
                    lines = lines, clientName = estimate.clientName, scopeNarrative = estimate.proposalScopeNarrative, priceBook = book,
                    plan = com.example.data.DeckPlanStore.loadDoor(targetId)
                        ?: com.example.domain.DoorPlanReader.read(lines, estimate.scopeNotes + "\n" + estimate.proposalScopeNarrative))
                com.example.domain.CheckKind.CONCRETE -> com.example.domain.ConcreteChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadConcrete(targetId) ?: com.example.domain.ConcretePlanReader.read(lines, notes))
                com.example.domain.CheckKind.FRAME -> com.example.domain.FrameChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadFrame(targetId) ?: com.example.domain.FramePlanReader.read(lines, notes))
                com.example.domain.CheckKind.ROOF -> com.example.domain.RoofChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadRoof(targetId) ?: com.example.domain.RoofPlanReader.read(lines, notes))
                com.example.domain.CheckKind.FLOOR -> com.example.domain.FloorChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadFloor(targetId) ?: com.example.domain.FloorPlanReader.read(lines, notes))
                com.example.domain.CheckKind.SIDING -> com.example.domain.SidingChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadSiding(targetId) ?: com.example.domain.SidingPlanReader.read(lines, notes))
                com.example.domain.CheckKind.ROOMS -> com.example.domain.RoomChecker.check(lines, estimate.clientName, book,
                    com.example.data.DeckPlanStore.loadRooms(targetId) ?: com.example.domain.RoomPlanReader.read(lines, notes))
                com.example.domain.CheckKind.DECK -> com.example.domain.DeckChecker.check(
                    lines = lines, clientName = estimate.clientName, scopeNarrative = estimate.proposalScopeNarrative,
                    priceBook = book, facts = facts, plan = plan)
            }.let { com.example.domain.NeedsHours.withBookHours(it, book) }
            // Rooms from the walk-through it had to leave out, unless he typed the list himself
            val savedList = checked.roomPlan?.fromQuote == false || checked.floorPlan?.fromQuote == false
            val result = (if (savedList) checked else checked.copy(warnings = checked.warnings + com.example.domain.WalkSizes.missing(estimate.scopeNotes, kind)))
                .copy(labor = laborCheck(estimate, lines, checked.additions.map { it.itemName }))
            when {
                auto && !result.hasFixes -> Unit
                asKind == null && !auto && result.isClean && result.labor == null -> _snackbarEvents.tryEmit("${result.kind.title}: nothing to fix.")
                else -> _deckCheck.value = result
            }
        }
    }

    /** Applies the deck check's fixes through the same non-destructive path as AI changes. */
    fun applyDeckCheck() {
        val result = _deckCheck.value ?: return
        val current = uiState.value.activeEstimate ?: return
        _deckCheck.value = null
        if (!result.hasFixes) return
        _pendingScopeModification.value = result.toPending(current.id)
        applyPendingScopeModification()
    }

    fun dismissDeckCheck() {
        _deckCheck.value = null
    }

    fun saveFramePlan(plan: com.example.domain.FramePlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveFrame(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    fun saveEgressPlan(plan: com.example.domain.EgressPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveEgress(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, asKind = com.example.domain.CheckKind.EGRESS)
    }

    /** From the look before sending to the list of what the egress window needs. Nothing goes out. */
    fun seeEgress(estimateId: Long) {
        dismissLaborWarning()
        selectTab(AppTab.ESTIMATE)
        runDeckCheck(estimateId, asKind = com.example.domain.CheckKind.EGRESS)
    }

    private suspend fun egressCheck(estimate: EstimateEntity, lines: List<EstimateLineItemEntity>) = com.example.domain.EgressChecker.check(
        lines, estimate.clientName,
        com.example.data.DeckPlanStore.loadEgress(estimate.id)
            ?: com.example.domain.EgressPlanReader.read(lines, estimate.projectTitle + "\n" + estimate.scopeNotes, com.example.data.DeckPlanStore.egressDigPrice()),
        estimate.ratesFor(repository.settingsFlow.first()).hoursCushion
    )

    fun saveConcretePlan(plan: com.example.domain.ConcretePlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveConcrete(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    /** Saves a roof plan or floor list typed in the check window (null = back to the one read from the quote), then checks again. */
    fun saveRoofPlan(plan: com.example.domain.RoofPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveRoof(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    fun saveFloorPlan(plan: com.example.domain.FloorPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveFloor(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    /** Saves the wall list typed in the check window ([plan] null = back to the one read from the quote), then checks again. */
    fun saveSidingPlan(plan: com.example.domain.SidingPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveSiding(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    /** Saves the room list typed in the check window ([plan] null = back to the one read from the quote), then checks again. */
    fun saveRoomPlan(plan: com.example.domain.RoomPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveRooms(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    /** Saves the opening list typed in the check window ([plan] null = back to the one read from the quote), then checks again. */
    fun saveDoorPlan(plan: com.example.domain.DoorPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        com.example.data.DeckPlanStore.saveDoor(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    /** Saves the deck plan typed in the deck check window ([plan] null = back to the one read from the quote), then checks again. */
    fun saveDeckPlan(plan: com.example.domain.DeckPlan?) {
        val id = uiState.value.activeEstimate?.id ?: return
        if (plan == null) com.example.data.DeckPlanStore.clear(id) else com.example.data.DeckPlanStore.save(id, plan)
        _deckCheck.value = null
        runDeckCheck(estimateId = id, auto = false)
    }

    fun dismissScopeModifyError() {
        _scopeModifyAiState.value = AiTaskState.Idle
    }

    fun updateLineItemNumbers(
        item: EstimateLineItemEntity,
        qty: Double = item.qty,
        wastePct: Double = item.wastePct,
        unitCost: Double = item.unitMaterialCost,
        laborHours: Double = item.laborHours
    ) {
        if (!requireAdminPermission("edit scope line items")) return
        if (isQuoteLocked(item.estimateId)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        val hours = laborHours.coerceAtLeast(0.0)
        val before = hoursBeforeTyping[item.id]?.takeIf { it.second == item.laborHours }?.first ?: item.laborHours
        if (hours != item.laborHours) hoursBeforeTyping[item.id] = before to hours
        viewModelScope.launch {
            repository.updateLineItem(
                item.copy(
                    qty = qty.coerceAtLeast(0.0),
                    wastePct = wastePct.coerceIn(0.0, 100.0),
                    unitMaterialCost = unitCost.coerceAtLeast(0.0),
                    laborHours = hours
                )
            )
            if (hours != item.laborHours && hours > before) keepHoursAsSet(item.estimateId, item.id, hours)
            repository.touchEstimateAttribution(item.estimateId, actorName, actorUid)
        }
    }

    /**
     * Adds quantity (and its labor) onto a line already on the quote, used when the estimator
     * picks "Combine" after the duplicate item check instead of adding a second line.
     */
    fun combineIntoLineItem(existing: EstimateLineItemEntity, addQty: Double, addLaborHours: Double) {
        if (!requireAdminPermission("edit scope line items")) return
        if (isQuoteLocked(existing.estimateId)) return
        val cleanQty = addQty.takeIf { !it.isNaN() && it > 0.0 } ?: return
        val cleanLabor = addLaborHours.takeIf { !it.isNaN() && it > 0.0 } ?: 0.0
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            // Re-read so we add onto the latest quantity, not a stale copy from the UI.
            val latest = repository.getLineItemsSnapshot(existing.estimateId)
                .firstOrNull { it.id == existing.id } ?: existing
            val newQty = latest.qty + cleanQty
            repository.updateLineItem(
                latest.copy(qty = newQty, laborHours = latest.laborHours + cleanLabor)
            )
            repository.touchEstimateAttribution(latest.estimateId, actorName, actorUid)
            _snackbarEvents.tryEmit(
                "Combined: ${latest.itemName} is now ${formatQtyForMessage(newQty)} ${latest.unit}."
            )
        }
    }

    private fun formatQtyForMessage(qty: Double): String =
        if (qty == Math.floor(qty)) qty.toLong().toString() else String.format(Locale.US, "%.2f", qty).trimEnd('0').trimEnd('.')

    fun updateLineItemDetails(updated: EstimateLineItemEntity) {
        if (!requireAdminPermission("edit scope line items")) return
        if (isQuoteLocked(updated.estimateId)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val before = repository.getLineItemsSnapshot(updated.estimateId).firstOrNull { it.id == updated.id }
            repository.updateLineItem(updated)
            if (before != null && before.qty == updated.qty && updated.laborHours > before.laborHours) keepHoursAsSet(updated.estimateId, updated.id, updated.laborHours)
            repository.touchEstimateAttribution(updated.estimateId, actorName, actorUid)
            val learned = before?.let { StoreNumbers.learnTyped(it, updated, repository.getPriceBookSnapshot(), System.currentTimeMillis()) }
                ?: before?.let { NumberCheck.corrected(it, updated, repository.getPriceBookSnapshot(), repository.numberChecks.marks.value) }
            if (learned != null) {
                repository.upsertPriceBookItems(learned.save)
                repository.renumberPriceBookItems(learned.renumbered)
            }
            if (before != null && updated.clientItemNumber != before.clientItemNumber) repository.numberChecks.confirmFor(updated.clientItemNumber, updated.itemName)
        }
    }

    /** Pairs of lines the estimator already said are not duplicates. */
    val notDuplicatePairs: StateFlow<Set<String>> = repository.notDuplicates.pairs

    fun markNotDuplicate(line: EstimateLineItemEntity, others: List<EstimateLineItemEntity>) {
        repository.notDuplicates.add(line, others)
    }

    fun deleteLineItem(itemId: Long, then: suspend () -> Unit = {}) {
        if (!requireAdminPermission("delete scope line items")) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val estId = repository.getEstimateIdForLineItem(itemId)
            if (isQuoteLocked(estId)) return@launch
            val removedItem = estId?.let { id ->
                repository.getLineItemsSnapshot(id).firstOrNull { it.id == itemId }
            }
            repository.deleteLineItem(itemId)
            if (estId != null) {
                repository.touchEstimateAttribution(estId, actorName, actorUid)
            }
            if (removedItem != null) {
                val label = removedItem.itemName.ifBlank { "line item" }
                _undoSnackbarEvents.tryEmit(
                    UndoSnackbarEvent(message = "Deleted \"$label\"") { restoreLineItem(removedItem) }
                )
            }
            then()
        }
    }

    /** Re-inserts a deleted line item with its original id, so attached photos stay linked and cloud sync re-uploads it. */
    fun restoreLineItem(item: EstimateLineItemEntity) {
        if (!requireAdminPermission("restore scope line items")) return
        if (isQuoteLocked(item.estimateId)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.addLineItem(item)
            repository.touchEstimateAttribution(item.estimateId, actorName, actorUid)
        }
    }

    // --- Tab 2: Price Book CRUD, JSON Export/Import, Batch Search Refresh, Receipt Scan ---

    fun upsertPriceBookItem(item: PriceBookItemEntity, previousItemId: String? = null) {
        viewModelScope.launch {
            val existingBook = repository.getPriceBookSnapshot()
            val normalizedPrev = previousItemId?.let { PriceBookIdNormalizer.normalize(it) }?.takeIf { it.isNotBlank() }
            val existingIds = existingBook
                .map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
                .filter { it.isNotBlank() && it != normalizedPrev }
                .toSet()
            val resolvedId = PriceBookIdNormalizer.resolveOrGenerate(
                raw = item.lowes_item_number,
                seed = "${item.category}|${item.itemName}",
                existingIds = existingIds
            )
            val stamped = item.copy(
                lowes_item_number = resolvedId,
                lastUpdated = System.currentTimeMillis()
            )
            // A number typed here was put in by a person. Changing only the price doesn't check a number from a search
            if (normalizedPrev != resolvedId) repository.numberChecks.confirm(listOf(resolvedId)) else repository.noteSearchNumberKept(resolvedId)
            if (normalizedPrev != null && normalizedPrev != resolvedId) {
                // Re-keyed item (e.g. upgraded CUSTOM-XXXX to a Lowe's Item #): clean up old local row and re-link active lines
                repository.deletePriceBookItem(normalizedPrev)
                val activeEst = uiState.value.activeEstimate
                if (activeEst != null) {
                    val activeLines = repository.getLineItemsSnapshot(activeEst.id)
                    activeLines
                        .filter { PriceBookIdNormalizer.normalize(it.matchedSkuCode.orEmpty()) == normalizedPrev }
                        .forEach { line ->
                            repository.updateLineItem(line.copy(matchedSkuCode = resolvedId))
                        }
                }
            }
            repository.upsertPriceBookItem(stamped)
            propagatePriceBookUpdatesToDrafts(listOf(stamped))
            val badge = stamped.displayBadge
            val coordinator = cloudSyncCoordinator
            if (coordinator != null) {
                coordinator.pushPriceBookItemsNow(listOf(stamped))
                    .onSuccess {
                        _snackbarEvents.tryEmit("Synced $badge to Company Price Book.")
                    }
                    .onFailure { err ->
                        val msg = err.localizedMessage ?: err.message ?: "Unknown Firestore error"
                        _snackbarEvents.tryEmit("Saved $badge locally — Firestore sync failed: $msg")
                    }
            } else {
                _snackbarEvents.tryEmit("Saved $badge to Price Book.")
            }
        }
    }

    fun deletePriceBookItem(lowesItemNumber: String) {
        if (!requireAdminPermission("delete Price Book items")) return
        viewModelScope.launch {
            repository.deletePriceBookItem(lowesItemNumber)
            val badge = PriceBookIdNormalizer.displayBadge(lowesItemNumber).ifBlank { lowesItemNumber }
            _snackbarEvents.tryEmit("Removed $badge from Price Book.")
        }
    }

    suspend fun generatePriceBookJson(): String = repository.exportPriceBookJson()

    suspend fun generatePriceBookCsvExport(): String =
        PriceBookCsvImporter.exportToCsv(repository.getPriceBookSnapshot())

    fun importPriceBookJson(rawJson: String) {
        viewModelScope.launch {
            try {
                val count = repository.importPriceBookJson(rawJson)
                val updatedBook = repository.getPriceBookSnapshot()
                propagatePriceBookUpdatesToDrafts(updatedBook)
                val coordinator = cloudSyncCoordinator
                if (coordinator != null && updatedBook.isNotEmpty()) {
                    coordinator.pushPriceBookItemsNow(updatedBook)
                        .onSuccess { syncedCount ->
                            val word = if (syncedCount == 1) "item" else "items"
                            _snackbarEvents.tryEmit("Synced $syncedCount $word to Company Price Book.")
                        }
                        .onFailure { err ->
                            val msg = err.localizedMessage ?: err.message ?: "Unknown Firestore error"
                            _snackbarEvents.tryEmit("Imported $count locally — Firestore sync failed: $msg")
                        }
                } else {
                    _snackbarEvents.tryEmit("Imported $count Price Book item(s).")
                }
            } catch (e: Exception) {
                Log.e(TAG, "JSON import failed", e)
                _snackbarEvents.tryEmit("Import failed: ${e.localizedMessage ?: "Invalid JSON"}")
            }
        }
    }

    fun generatePriceBookCsvTemplate(): String = PriceBookCsvImporter.buildSampleCsvTemplate()

    fun openPriceBookCsvImportModal(initialMode: CsvImportInputMode = CsvImportInputMode.UPLOAD_FILE) {
        _pendingCsvImport.value = PendingCsvImportState(inputMode = initialMode)
    }

    fun selectCsvImportInputMode(mode: CsvImportInputMode) {
        val current = _pendingCsvImport.value ?: PendingCsvImportState()
        _pendingCsvImport.value = current.copy(
            inputMode = mode,
            parseError = null
        )
    }

    fun updatePastedCsvText(text: String) {
        val current = _pendingCsvImport.value ?: PendingCsvImportState(inputMode = CsvImportInputMode.PASTE_TEXT)
        _pendingCsvImport.value = current.copy(
            pastedCsvText = text,
            parseError = null
        )
    }

    fun returnToCsvImportInput() {
        val current = _pendingCsvImport.value ?: return
        _pendingCsvImport.value = current.copy(
            table = null,
            mapping = null,
            preview = null,
            parseError = null,
            syncState = CsvImportSyncState.Idle
        )
    }

    fun parsePastedPriceBookCsv() {
        val current = _pendingCsvImport.value ?: return
        preparePriceBookCsvImport(
            rawCsv = current.pastedCsvText,
            fileName = "pasted.csv",
            inputMode = CsvImportInputMode.PASTE_TEXT
        )
    }

    fun preparePriceBookCsvImport(
        rawCsv: String,
        fileName: String,
        inputMode: CsvImportInputMode = CsvImportInputMode.UPLOAD_FILE
    ) {
        viewModelScope.launch {
            val previous = _pendingCsvImport.value ?: PendingCsvImportState(inputMode = inputMode)
            try {
                val table = PriceBookCsvImporter.parseCsv(rawCsv, fileName = fileName)
                val mapping = PriceBookCsvImporter.autoDetectMapping(table.headers)
                val existingBook = repository.getPriceBookSnapshot()
                val preview = PriceBookCsvImporter.mapToPriceBookPreview(
                    table = table,
                    mapping = mapping,
                    existingPriceBook = existingBook
                )
                _pendingCsvImport.value = previous.copy(
                    inputMode = inputMode,
                    pastedCsvText = if (inputMode == CsvImportInputMode.PASTE_TEXT) rawCsv else previous.pastedCsvText,
                    parseError = null,
                    table = table,
                    mapping = mapping,
                    preview = preview,
                    syncState = CsvImportSyncState.Idle
                )
            } catch (e: Exception) {
                Log.e(TAG, "CSV parse failed", e)
                val errorMsg = e.localizedMessage ?: "Unreadable CSV format"
                _pendingCsvImport.value = previous.copy(
                    inputMode = inputMode,
                    parseError = errorMsg,
                    table = null,
                    mapping = null,
                    preview = null,
                    syncState = CsvImportSyncState.Idle
                )
            }
        }
    }

    fun updateCsvImportMapping(newMapping: PriceBookCsvImporter.CsvColumnMapping) {
        val current = _pendingCsvImport.value ?: return
        val table = current.table ?: return
        val existingBook = uiState.value.priceBook
        val updatedPreview = PriceBookCsvImporter.mapToPriceBookPreview(
            table = table,
            mapping = newMapping,
            existingPriceBook = existingBook
        )
        _pendingCsvImport.value = current.copy(
            mapping = newMapping,
            preview = updatedPreview
        )
    }

    fun confirmPriceBookCsvImport() {
        val pending = _pendingCsvImport.value ?: return
        val preview = pending.preview ?: return
        val itemsToSave = preview.validItems
        if (itemsToSave.isEmpty()) {
            _pendingCsvImport.value = null
            return
        }
        viewModelScope.launch {
            _pendingCsvImport.value = pending.copy(
                syncState = CsvImportSyncState.Syncing(itemCount = itemsToSave.size)
            )
            try {
                repository.upsertPriceBookItems(itemsToSave)
                propagatePriceBookUpdatesToDrafts(itemsToSave)
            } catch (e: Exception) {
                Log.e(TAG, "CSV Room upsert failed", e)
                val errMsg = e.localizedMessage ?: e.message ?: "Failed to write items locally"
                _pendingCsvImport.value = pending.copy(
                    syncState = CsvImportSyncState.Error(
                        savedLocallyCount = 0,
                        errorMessage = "Local save failed: $errMsg"
                    )
                )
                _snackbarEvents.tryEmit("CSV import failed: $errMsg")
                return@launch
            }

            syncCsvItemsToFirestore(pending, preview, itemsToSave)
        }
    }

    fun retryPriceBookCsvCloudSync() {
        val pending = _pendingCsvImport.value ?: return
        val preview = pending.preview ?: return
        val itemsToSave = preview.validItems
        if (itemsToSave.isEmpty()) return
        viewModelScope.launch {
            _pendingCsvImport.value = pending.copy(
                syncState = CsvImportSyncState.Syncing(itemCount = itemsToSave.size)
            )
            syncCsvItemsToFirestore(pending, preview, itemsToSave)
        }
    }

    private suspend fun syncCsvItemsToFirestore(
        pending: PendingCsvImportState,
        preview: PriceBookCsvImporter.CsvPreviewResult,
        itemsToSave: List<PriceBookItemEntity>
    ) {
        val coordinator = cloudSyncCoordinator
        val cloudState = uiState.value.cloudSyncState
        val companyId = cloudState.companyId.trim()
        val companyName = cloudState.companyName.trim().ifBlank { "Company Workspace" }

        if (coordinator == null || companyId.isBlank()) {
            val errMsg = "Not signed in to an active Company Workspace. Join or create a company to sync to Firestore."
            _pendingCsvImport.value = pending.copy(
                syncState = CsvImportSyncState.Error(
                    savedLocallyCount = itemsToSave.size,
                    errorMessage = errMsg
                )
            )
            _snackbarEvents.tryEmit(errMsg)
            return
        }

        coordinator.pushPriceBookItemsNow(itemsToSave)
            .onSuccess { syncedCount ->
                val itemWord = if (syncedCount == 1) "item" else "items"
                val confirmation = "Synced $syncedCount $itemWord to Company Price Book"
                _pendingCsvImport.value = pending.copy(
                    syncState = CsvImportSyncState.Synced(
                        syncedCount = syncedCount,
                        newCount = preview.newCount,
                        updateCount = preview.updateCount,
                        companyName = companyName,
                        firestorePath = "companies/$companyId/price_book"
                    )
                )
                _snackbarEvents.tryEmit(confirmation)
            }
            .onFailure { err ->
                Log.e(TAG, "CSV Firestore batch sync failed", err)
                val exactError = err.localizedMessage ?: err.message ?: err.javaClass.simpleName
                _pendingCsvImport.value = pending.copy(
                    syncState = CsvImportSyncState.Error(
                        savedLocallyCount = itemsToSave.size,
                        errorMessage = exactError
                    )
                )
                _snackbarEvents.tryEmit("Firestore sync failed: $exactError")
            }
    }

    fun dismissPriceBookCsvImport() {
        _pendingCsvImport.value = null
    }

    fun cancelBatchRefreshPrices() {
        val job = batchRefreshJob
        if (job != null && job.isActive) {
            batchRefreshStopRequested.set(true)
            _priceLookupAiState.value = AiTaskState.Loading("Stopping & saving refreshed items…")
            job.cancel()
        } else if (_priceLookupAiState.value is AiTaskState.Loading) {
            _priceLookupAiState.value = AiTaskState.Idle
        }
    }

    /**
     * Looks up prices for [lines] and nothing else. Every lookup costs AI use, so the only ones made are for lines on a
     * quote whose price is old or missing.
     */
    private fun lookUpPrices(lines: List<EstimateLineItemEntity>) {
        if (batchRefreshJob?.isActive == true) return
        batchRefreshStopRequested.set(false)

        batchRefreshJob = viewModelScope.launch {
            var requestList: List<PriceLookupRequest> = emptyList()
            var requestsMap: LinkedHashMap<String, PriceLookupRequest> = LinkedHashMap()
            var priceBookSnapshot: List<PriceBookItemEntity> = emptyList()
            val collectedResults = CopyOnWriteArrayList<PriceLookupResult>()
            val collectedQueries = CopyOnWriteArrayList<String>()
            val collectedSources = CopyOnWriteArrayList<GroundingSource>()
            val collectedSkipped = CopyOnWriteArrayList<BatchRefreshSkippedItem>()

            suspend fun persistPartialAndBuildOutcome(wasCanceled: Boolean): Pair<List<PriceBookItemEntity>, BatchRefreshOutcome> {
                val resultsSnapshot = collectedResults.toList()
                val changes = StoreNumbers.refreshed(resultsSnapshot, requestsMap, priceBookSnapshot, System.currentTimeMillis())
                val updatedEntities = changes.save

                if (updatedEntities.isNotEmpty()) {
                    changes.renumbered.values.forEach { repository.noteSearchNumber(it) }
                    repository.upsertLookedUp(updatedEntities)
                    repository.renumberPriceBookItems(changes.renumbered)
                    propagatePriceBookUpdatesToDrafts(updatedEntities)
                    runCatching {
                        cloudSyncCoordinator?.pushPriceBookItemsNow(updatedEntities)
                    }.onFailure { syncErr ->
                        Log.w(TAG, "Immediate Firestore push after batch refresh deferred: ${syncErr.message}")
                    }
                }

                val refreshedIdSet = resultsSnapshot
                    .map { PriceBookIdNormalizer.normalize(it.lowesItemNumber) }
                    .toSet()
                val recordedSkipIds = collectedSkipped
                    .map { PriceBookIdNormalizer.normalize(it.lowesItemNumber) }
                    .toMutableSet()
                val allSkipped = collectedSkipped.toMutableList()
                requestList.forEach { req ->
                    val normId = PriceBookIdNormalizer.normalize(req.lowesItemNumber)
                    if (normId !in refreshedIdSet && normId !in recordedSkipIds) {
                        recordedSkipIds.add(normId)
                        allSkipped.add(
                            BatchRefreshSkippedItem(
                                lowesItemNumber = req.lowesItemNumber,
                                itemName = req.itemName,
                                reason = if (wasCanceled) "Stopped by user" else "Skipped"
                            )
                        )
                    }
                }

                val outcome = BatchRefreshOutcome(
                    updatedCount = updatedEntities.size,
                    requestedCount = requestList.size,
                    results = resultsSnapshot,
                    searchQueries = collectedQueries.distinct(),
                    sources = collectedSources.distinctBy { it.uri },
                    skippedItems = allSkipped,
                    wasCanceled = wasCanceled
                )
                return updatedEntities to outcome
            }

            try {
                val now = System.currentTimeMillis()
                priceBookSnapshot = repository.getPriceBookSnapshot()
                val existingIds = priceBookSnapshot.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toMutableSet()
                val requests = LinkedHashMap<String, PriceLookupRequest>()
                lines.forEach { line ->
                        val itemId = PriceBookIdNormalizer.normalize(line.matchedSkuCode.orEmpty()).ifBlank {
                            val gen = PriceBookIdNormalizer.generateCustomId("${line.category}|${line.itemName}", existingIds)
                            existingIds.add(gen)
                            gen
                        }
                        if (!requests.containsKey(itemId)) {
                            requests[itemId] = PriceLookupRequest(
                                lowesItemNumber = itemId,
                                itemName = StoreNumbers.productName(line.itemName),
                                category = line.category,
                                unit = line.unit
                            )
                        }
                    }

                if (requests.isEmpty()) return@launch

                requestsMap = requests
                requestList = requests.values.toList()

                // 15/day counter is a soft UI advisory only — never block paid-tier calls.
                val currentSyncState = uiState.value.cloudSyncState
                var softWarningReached = currentSyncState.isDailyBatchRefreshLimitReached
                var quotaRemainingAfter: Int? = null

                val currentSettings = uiState.value.settings
                val savedZip = currentSettings.cleanZipCode
                val savedRegion = currentSettings.formattedCityStateZip
                if (savedZip.isBlank()) {
                    _snackbarEvents.tryEmit("Add your ZIP in Business Settings so prices come from your closest Lowe's.")
                }
                _priceLookupAiState.value = AiTaskState.Loading(
                    if (savedZip.isNotBlank()) {
                        "${requestList.size} price(s) from this quote, near ZIP $savedZip…"
                    } else {
                        "${requestList.size} price(s) from this quote…"
                    }
                )

                // Best-effort company counter tracking (soft guideline; never blocks refresh)
                if (
                    !softWarningReached &&
                    cloudSyncRepository != null &&
                    !currentUserId.isNullOrBlank() &&
                    !companyId.isNullOrBlank()
                ) {
                    val quotaResult = cloudSyncRepository.consumeCompanyBatchRefreshQuota(
                        userId = currentUserId,
                        companyId = companyId,
                        maxPerDay = DAILY_BATCH_REFRESH_LIMIT
                    )
                    quotaResult
                        .onSuccess { quotaOutcome ->
                            when (quotaOutcome) {
                                is BatchRefreshQuotaResult.LimitReached -> {
                                    softWarningReached = true
                                    Log.i(
                                        TAG,
                                        "Soft daily batch refresh guideline reached (${quotaOutcome.usedToday}/${quotaOutcome.dailyLimit}); continuing without blocking."
                                    )
                                }
                                is BatchRefreshQuotaResult.Allowed -> {
                                    quotaRemainingAfter = quotaOutcome.remainingToday
                                    if (quotaOutcome.remainingToday == 0) {
                                        softWarningReached = true
                                    }
                                }
                            }
                        }
                        .onFailure { error ->
                            Log.w(
                                TAG,
                                "Non-blocking daily batch counter update skipped (${error.message}); continuing refresh."
                            )
                        }
                }

                aiService.lookUpPricesTogether(
                    requests = requestList,
                    localZipCode = savedZip,
                    localRegionHint = savedRegion,
                    onPage = { results, queries, sources ->
                        collectedResults.addAll(results)
                        collectedQueries.addAll(queries)
                        collectedSources.addAll(sources)
                    },
                    onSkipped = { skipped -> collectedSkipped.add(skipped) }
                )

                val wasCanceled = batchRefreshStopRequested.get()
                val (updatedEntities, finalOutcome) = withContext(NonCancellable) {
                    persistPartialAndBuildOutcome(wasCanceled = wasCanceled)
                }

                _lastBatchRefresh.value = finalOutcome
                if (!wasCanceled && updatedEntities.isEmpty() && finalOutcome.skippedItems.isNotEmpty()) {
                    val firstReason = finalOutcome.skippedItems.first().reason
                    _priceLookupAiState.value = AiTaskState.Error(
                        "Updated 0 of ${finalOutcome.requestedCount} items • ${finalOutcome.skippedCount} skipped ($firstReason)"
                    )
                } else {
                    val skippedSuffix = if (finalOutcome.skippedCount > 0) {
                        " • ${finalOutcome.skippedCount} skipped"
                    } else {
                        ""
                    }
                    val quotaSuffix = when {
                        wasCanceled -> ""
                        softWarningReached -> " • Soft daily guideline ($DAILY_BATCH_REFRESH_LIMIT/day) reached"
                        quotaRemainingAfter != null -> " • $quotaRemainingAfter/$DAILY_BATCH_REFRESH_LIMIT left"
                        else -> ""
                    }
                    val prefix = if (wasCanceled) "Stopped • " else ""
                    _snackbarEvents.tryEmit(
                        "${prefix}Updated ${updatedEntities.size} of ${finalOutcome.requestedCount} items$skippedSuffix$quotaSuffix"
                    )
                }
            } catch (ce: CancellationException) {
                if (batchRefreshStopRequested.get()) {
                    val (updatedEntities, finalOutcome) = withContext(NonCancellable) {
                        persistPartialAndBuildOutcome(wasCanceled = true)
                    }
                    _lastBatchRefresh.value = finalOutcome
                    val skippedSuffix = if (finalOutcome.skippedCount > 0) {
                        " • ${finalOutcome.skippedCount} skipped"
                    } else {
                        ""
                    }
                    _snackbarEvents.tryEmit(
                        "Stopped • Updated ${updatedEntities.size} of ${finalOutcome.requestedCount} items$skippedSuffix"
                    )
                } else {
                    throw ce
                }
            } catch (e: Exception) {
                Log.e(TAG, "Batch refresh error", e)
                val (updatedEntities, finalOutcome) = withContext(NonCancellable) {
                    persistPartialAndBuildOutcome(wasCanceled = false)
                }
                if (updatedEntities.isNotEmpty()) {
                    _lastBatchRefresh.value = finalOutcome
                    _snackbarEvents.tryEmit(
                        "Updated ${updatedEntities.size} of ${finalOutcome.requestedCount} items • ${finalOutcome.skippedCount} skipped"
                    )
                } else {
                    _priceLookupAiState.value = AiTaskState.Error(e.message ?: "Batch price refresh failed.")
                }
            } finally {
                if (_priceLookupAiState.value is AiTaskState.Loading) {
                    _priceLookupAiState.value = AiTaskState.Idle
                }
                batchRefreshStopRequested.set(false)
                batchRefreshJob = null
            }
        }
    }

    fun dismissBatchRefreshOutcome() {
        _lastBatchRefresh.value = null
    }

    fun dismissPriceLookupError() {
        _priceLookupAiState.value = AiTaskState.Idle
    }

    fun scanReceiptImage(uri: Uri, tempFileToDelete: java.io.File? = null) {
        viewModelScope.launch {
            _receiptScanAiState.value = AiTaskState.Loading("Reading receipt / pro quote photo…")
            val receiptBytes = try {
                repository.loadCompressedReceiptBytes(uri)
            } finally {
                if (tempFileToDelete != null) {
                    runCatching { tempFileToDelete.delete() }
                }
            }
            if (receiptBytes == null) {
                _receiptScanAiState.value = AiTaskState.Error("Could not decode the selected receipt image.")
                return@launch
            }
            try {
                val rawOutcome = aiService.scanReceiptOrQuote(receiptBytes)
                if (rawOutcome.items.isEmpty()) {
                    _receiptScanAiState.value = AiTaskState.Error("No priced line items were found on that receipt.")
                    return@launch
                }
                val priceBook = repository.getPriceBookSnapshot()
                val enrichedItems = rawOutcome.items.map { scanned ->
                    val existing = PriceBookMatcher.findBestMatch(
                        itemName = scanned.itemName,
                        category = scanned.category,
                        skuHint = scanned.lowesItemNumber,
                        priceBook = priceBook
                    )
                    scanned.copy(
                        lowesItemNumber = existing?.lowes_item_number ?: scanned.lowesItemNumber,
                        matchedExistingItemId = existing?.lowes_item_number
                    )
                }
                val savedPhotoPath = repository.saveReceiptPhotoBytes(receiptBytes).orEmpty()
                _receiptScanAiState.value = AiTaskState.Idle
                _receiptSyncStatus.value = ReceiptSyncStatus.Ready
                _pendingReceipt.value = rawOutcome.copy(
                    items = enrichedItems,
                    photoPath = savedPhotoPath
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Receipt scan error", e)
                _receiptScanAiState.value = AiTaskState.Error(userFacingAiError(e, "Receipt scan failed."))
            }
        }
    }

    /** Reads a supplier price list / quote PDF (e.g. Lowe's) and opens it for review to add items to the Price Book. */
    fun importPriceBookPdf(uri: Uri) {
        if (!uiState.value.priceBookSync.isOnline) {
            _receiptScanAiState.value = AiTaskState.Error("Importing a PDF needs an internet connection.")
            return
        }
        viewModelScope.launch {
            _receiptScanAiState.value = AiTaskState.Loading("Reading price list PDF…")
            val pdfBytes = repository.loadPdfBytes(uri)
            if (pdfBytes == null) {
                _receiptScanAiState.value = AiTaskState.Error("Couldn't open that PDF. It may be too large (15 MB max) or not a PDF.")
                return@launch
            }
            try {
                _receiptScanAiState.value = AiTaskState.Loading("Pulling items, Lowe's #s and prices from the PDF…")
                val rawOutcome = aiService.scanReceiptOrQuote(pdfBytes, mimeType = "application/pdf")
                if (rawOutcome.items.isEmpty()) {
                    _receiptScanAiState.value = AiTaskState.Error("No priced items were found in that PDF.")
                    return@launch
                }
                val priceBook = repository.getPriceBookSnapshot()
                val enrichedItems = rawOutcome.items.map { scanned ->
                    val existing = PriceBookMatcher.findBestMatch(
                        itemName = scanned.itemName,
                        category = scanned.category,
                        skuHint = scanned.lowesItemNumber,
                        priceBook = priceBook
                    )
                    scanned.copy(
                        lowesItemNumber = existing?.lowes_item_number ?: scanned.lowesItemNumber,
                        matchedExistingItemId = existing?.lowes_item_number
                    )
                }
                _receiptScanAiState.value = AiTaskState.Idle
                _receiptSyncStatus.value = ReceiptSyncStatus.Ready
                _pendingReceipt.value = rawOutcome.copy(items = enrichedItems, isPriceList = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Price list PDF import error", e)
                _receiptScanAiState.value = AiTaskState.Error(userFacingAiError(e, "Couldn't read that PDF."))
            }
        }
    }

    fun toggleScannedReceiptItem(index: Int) {
        if (_receiptSyncStatus.value !is ReceiptSyncStatus.Ready) return
        val current = _pendingReceipt.value ?: return
        val updated = current.items.mapIndexed { idx, item ->
            if (idx == index) item.copy(selected = !item.selected) else item
        }
        _pendingReceipt.value = current.copy(items = updated)
    }

    /** [paidAmount] is what was really paid for the ticked items; it's what comes off the job's material money. */
    fun logScannedReceiptAsJobExpense(targetEstimateId: Long?, notes: String = "", paidAmount: Double? = null) {
        if (_receiptSyncStatus.value is ReceiptSyncStatus.Syncing) return
        val outcome = _pendingReceipt.value ?: return
        val selected = outcome.items.filter { it.selected }
        if (selected.isEmpty()) {
            dismissReceiptReview()
            return
        }
        val resolvedEstimateId = targetEstimateId ?: uiState.value.activeEstimate?.id
        if (resolvedEstimateId == null) {
            applyScannedReceiptToPriceBook()
            return
        }
        val stateSnapshot = uiState.value
        val companyLabel = stateSnapshot.cloudSyncState.companyName
            .ifBlank { stateSnapshot.settings.contractorCompany }
            .ifBlank { "Company" }
        val targetJobTitle = stateSnapshot.allEstimateSummaries
            .firstOrNull { it.estimate.id == resolvedEstimateId }
            ?.estimate?.projectTitle?.ifBlank { "Estimate #$resolvedEstimateId" }
            ?: "Active Job"
        val vendorLabel = outcome.vendorName.trim().ifBlank { "Supply Receipt" }
        val totalAmount = paidAmount?.takeIf { it.isFinite() && it >= 0.0 } ?: outcome.selectedPaidAmount

        viewModelScope.launch {
            _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                stageLabel = "Applying receipt to project cost basis & Price Book…",
                costBasisApplied = false,
                targetJobTitle = targetJobTitle,
                amount = totalAmount,
                actionLabel = "Log as Job Expense"
            )

            val priceBook = repository.getPriceBookSnapshot()
            val now = System.currentTimeMillis()
            val sourceLabel = (if (outcome.isPriceList) "Price list PDF: $vendorLabel" else "Receipt: $vendorLabel") +
                if (outcome.receiptDate.isNotBlank()) " (${outcome.receiptDate})" else ""

            val usedIds = priceBook.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toMutableSet()
            val toUpsert = selected.map { item ->
                val normalizedId = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
                val existing = priceBook.firstOrNull {
                    PriceBookIdNormalizer.normalize(it.lowes_item_number) == normalizedId
                }
                val resolvedId = existing?.lowes_item_number ?: PriceBookIdNormalizer.resolveOrGenerate(
                    raw = item.lowesItemNumber,
                    seed = "${item.category}|${item.itemName}",
                    existingIds = usedIds
                )
                usedIds.add(resolvedId)
                PriceBookItemEntity(
                    lowes_item_number = resolvedId,
                    itemName = existing?.itemName ?: item.itemName,
                    category = existing?.category ?: item.category,
                    unit = existing?.unit ?: item.unit,
                    unitCost = item.unitCost,
                    // Keep the contractor's own labor; otherwise use the AI's per-unit labor estimate
                    defaultLaborHrs = existing?.defaultLaborHrs?.takeIf { it > 0.0 } ?: item.laborHoursPerUnit,
                    lastUpdated = now,
                    sourceNote = sourceLabel
                )
            }
            repository.upsertPriceBookItems(toUpsert)
            propagatePriceBookUpdatesToDrafts(toUpsert)

            val itemsSummary = selected.joinToString("\n") { item ->
                val qtyStr = EstimateCalculator.formatDecimal(item.qty.coerceAtLeast(0.0))
                val unitStr = item.unit.ifBlank { "ea" }
                val priceStr = EstimateCalculator.formatCurrency(item.unitCost.coerceAtLeast(0.0))
                "$qtyStr $unitStr × ${item.itemName} ($priceStr)"
            }
            val effectiveDate = outcome.receiptDate.trim().ifBlank { todayIsoDate() }
            val loggedBy = resolveCurrentUserDisplayLabel()

            val newReceipt = JobReceiptEntity(
                estimateId = resolvedEstimateId,
                vendorName = vendorLabel,
                receiptDate = effectiveDate,
                totalAmount = totalAmount,
                itemCount = selected.size,
                itemsSummary = itemsSummary,
                notes = notes.trim(),
                photoPath = outcome.photoPath,
                loggedByName = loggedBy,
                createdAt = now,
                updatedAt = now
            )
            val savedReceiptId = repository.addJobReceipt(newReceipt)
            val savedReceipt = newReceipt.copy(id = savedReceiptId)
            val left = materialStatus(resolvedEstimateId)

            val coordinator = cloudSyncCoordinator
            val isOnline = uiState.value.priceBookSync.isOnline
            if (coordinator != null && isOnline) {
                _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                    stageLabel = "Uploading receipt to $companyLabel Firestore workspace…",
                    costBasisApplied = true,
                    targetJobTitle = targetJobTitle,
                    amount = totalAmount,
                    actionLabel = "Log as Job Expense"
                )
                coordinator.pushReceiptNow(savedReceipt, toUpsert)
                    .onSuccess {
                        _receiptSyncStatus.value = ReceiptSyncStatus.SyncedToCloud(
                            companyName = companyLabel,
                            targetJobTitle = targetJobTitle,
                            vendorName = vendorLabel,
                            amount = totalAmount,
                            priceBookUpdatedCount = toUpsert.size,
                            appliedToCostBasis = true,
                            addedToEstimateQuote = false,
                            syncedAtMs = System.currentTimeMillis()
                        )
                        _snackbarEvents.tryEmit(
                            "Uploaded ${EstimateCalculator.formatCurrency(totalAmount)} receipt ($vendorLabel) to $companyLabel workspace & applied to cost basis.$left"
                        )
                    }
                    .onFailure { err ->
                        val msg = err.localizedMessage.orEmpty()
                        val looksOffline = msg.contains("UNAVAILABLE", ignoreCase = true) ||
                            msg.contains("offline", ignoreCase = true) ||
                            !uiState.value.priceBookSync.isOnline
                        if (looksOffline) {
                            _receiptSyncStatus.value = ReceiptSyncStatus.SavedOffline(
                                companyName = companyLabel,
                                targetJobTitle = targetJobTitle,
                                vendorName = vendorLabel,
                                amount = totalAmount,
                                priceBookUpdatedCount = toUpsert.size,
                                appliedToCostBasis = true,
                                addedToEstimateQuote = false
                            )
                        } else {
                            _receiptSyncStatus.value = ReceiptSyncStatus.SyncError(
                                message = msg.ifBlank { "Cloud upload failed. Receipt is safely saved to project cost basis locally." },
                                targetJobTitle = targetJobTitle,
                                vendorName = vendorLabel,
                                amount = totalAmount,
                                appliedToCostBasis = true,
                                savedReceiptId = savedReceiptId
                            )
                        }
                    }
            } else {
                _receiptSyncStatus.value = ReceiptSyncStatus.SavedOffline(
                    companyName = companyLabel,
                    targetJobTitle = targetJobTitle,
                    vendorName = vendorLabel,
                    amount = totalAmount,
                    priceBookUpdatedCount = toUpsert.size,
                    appliedToCostBasis = true,
                    addedToEstimateQuote = false
                )
                _snackbarEvents.tryEmit(
                    "Saved ${EstimateCalculator.formatCurrency(totalAmount)} receipt ($vendorLabel) to job cost basis — queued for cloud sync.$left"
                )
            }
        }
    }

    fun retryPendingReceiptCloudSync() {
        val currentError = _receiptSyncStatus.value as? ReceiptSyncStatus.SyncError ?: return
        val coordinator = cloudSyncCoordinator ?: return
        val companyLabel = uiState.value.cloudSyncState.companyName
            .ifBlank { uiState.value.settings.contractorCompany }
            .ifBlank { "Company" }
        val receiptId = currentError.savedReceiptId

        viewModelScope.launch {
            _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                stageLabel = "Retrying upload to $companyLabel Firestore workspace…",
                costBasisApplied = currentError.appliedToCostBasis,
                targetJobTitle = currentError.targetJobTitle,
                amount = currentError.amount,
                actionLabel = "Cloud Sync Retry"
            )
            if (receiptId != null) {
                val savedReceipt = repository.getAllReceiptsSnapshot().firstOrNull { it.id == receiptId }
                if (savedReceipt != null) {
                    coordinator.pushReceiptNow(savedReceipt)
                        .onSuccess {
                            _receiptSyncStatus.value = ReceiptSyncStatus.SyncedToCloud(
                                companyName = companyLabel,
                                targetJobTitle = currentError.targetJobTitle,
                                vendorName = currentError.vendorName,
                                amount = currentError.amount,
                                priceBookUpdatedCount = savedReceipt.itemCount,
                                appliedToCostBasis = true,
                                addedToEstimateQuote = false,
                                syncedAtMs = System.currentTimeMillis()
                            )
                            _snackbarEvents.tryEmit("Receipt uploaded to $companyLabel workspace.")
                        }
                        .onFailure { err ->
                            _receiptSyncStatus.value = currentError.copy(
                                message = err.localizedMessage ?: "Retry failed. Receipt remains saved locally."
                            )
                        }
                    return@launch
                }
            }
            coordinator.syncNow()
            _receiptSyncStatus.value = ReceiptSyncStatus.SavedOffline(
                companyName = companyLabel,
                targetJobTitle = currentError.targetJobTitle,
                vendorName = currentError.vendorName,
                amount = currentError.amount,
                priceBookUpdatedCount = 0,
                appliedToCostBasis = currentError.appliedToCostBasis,
                addedToEstimateQuote = false
            )
        }
    }

    fun logManualJobReceipt(
        estimateId: Long,
        vendorName: String,
        receiptDate: String,
        totalAmount: Double,
        notes: String
    ) {
        val cleanVendor = vendorName.trim()
        if (cleanVendor.isBlank()) {
            _snackbarEvents.tryEmit("Enter a vendor or supplier name.")
            return
        }
        val cleanAmount = totalAmount.coerceAtLeast(0.0)
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val effectiveDate = receiptDate.trim().ifBlank { todayIsoDate() }
            repository.addJobReceipt(
                JobReceiptEntity(
                    estimateId = estimateId,
                    vendorName = cleanVendor,
                    receiptDate = effectiveDate,
                    totalAmount = cleanAmount,
                    itemCount = 0,
                    itemsSummary = "",
                    notes = notes.trim(),
                    photoPath = "",
                    loggedByName = resolveCurrentUserDisplayLabel(),
                    createdAt = now,
                    updatedAt = now
                )
            )
            _snackbarEvents.tryEmit(
                "Logged ${EstimateCalculator.formatCurrency(cleanAmount)} receipt ($cleanVendor) to job expenses.${materialStatus(estimateId)}"
            )
        }
    }

    /** " $312.40 left for materials." for the message after a receipt is saved. Empty for crew and jobs with no material money. */
    private suspend fun materialStatus(estimateId: Long): String {
        val state = uiState.value
        if (!state.cloudSyncState.isAdmin) return ""
        val estimate = repository.getEstimate(estimateId) ?: return ""
        val rates = estimate.ratesFor(state.settings)
        val calc = EstimateCalculator.calculate(repository.getLineItemsSnapshot(estimateId), rates)
        val changeOrders = ChangeOrderCalculator.summarizeJob(calc, repository.getChangeOrdersForEstimate(estimateId), rates)
        val receipts = repository.getAllReceiptsSnapshot().filter { it.estimateId == estimateId }
        return MaterialBalance.of(calc, changeOrders, receipts, estimate.isTimeAndMaterials).shortStatus()?.let { " $it" }.orEmpty()
    }

    /** One at a time, so a second tap while it saves doesn't log the receipt twice. */
    private var overheadSaving = false

    /** A purchase for the business, not a job. It never touches a job's cost or its material money. */
    fun logOverheadReceipt(vendorName: String, receiptDate: String, amount: Double, notes: String, onSaved: () -> Unit = {}) {
        if (overheadSaving || !requireAdminPermission("log overhead")) return
        val coordinator = cloudSyncCoordinator
        if (coordinator == null || !uiState.value.priceBookSync.isOnline) {
            _snackbarEvents.tryEmit("Overhead receipts need an internet connection. Try again when you're online.")
            return
        }
        val record = OverheadReceipts.record(vendorName, receiptDate, amount.coerceAtLeast(0.0), notes, System.currentTimeMillis())
        overheadSaving = true
        viewModelScope.launch {
            val result = try {
                coordinator.addOverheadReceipt(record)
            } finally {
                overheadSaving = false
            }
            result
                .onSuccess {
                    onSaved()
                    _snackbarEvents.tryEmit("Saved ${EstimateCalculator.formatCurrency(amount)} (${record.title}) to monthly overhead.")
                }
                .onFailure { _snackbarEvents.tryEmit("That overhead receipt didn't save: ${it.localizedMessage ?: "unknown error"}") }
        }
    }

    fun logScannedReceiptAsOverhead(notes: String, paidAmount: Double) {
        if (_receiptSyncStatus.value !is ReceiptSyncStatus.Ready) return
        val outcome = _pendingReceipt.value ?: return
        val items = outcome.items.filter { it.selected }.joinToString("\n") { "${EstimateCalculator.formatDecimal(it.qty)} × ${it.itemName}" }
        val note = listOf(notes.trim(), items).filter { it.isNotBlank() }.joinToString("\n")
        logOverheadReceipt(outcome.vendorName, outcome.receiptDate, paidAmount, note) { dismissReceiptReview() }
    }

    fun deleteOverheadReceipt(id: String) {
        if (!requireAdminPermission("delete overhead receipts")) return
        val coordinator = cloudSyncCoordinator ?: return
        viewModelScope.launch {
            coordinator.deleteOverheadReceipt(id)
                .onSuccess { _snackbarEvents.tryEmit("Removed that overhead receipt.") }
                .onFailure { _snackbarEvents.tryEmit("Couldn't remove it: ${it.localizedMessage ?: "unknown error"}") }
        }
    }

    fun deleteJobReceipt(receiptId: Long) {
        if (!requireAdminPermission("delete job receipts")) return
        viewModelScope.launch {
            repository.deleteJobReceipt(receiptId)
            _snackbarEvents.tryEmit("Removed receipt from job expenses.")
        }
    }

    private fun requireAdminPermission(actionLabel: String): Boolean {
        if (!uiState.value.cloudSyncState.isAdmin) {
            _snackbarEvents.tryEmit("Admin permission required to $actionLabel.")
            return false
        }
        return true
    }

    /** Closed out = nothing changes the quote's lines until an admin reopens it, whichever screen the change comes from. */
    private fun isClosedOutLocked(estimateId: Long?): Boolean {
        val estimate = uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == estimateId }?.estimate
        if (estimate?.isClosedOut != true) return false
        _snackbarEvents.tryEmit("This quote is closed out. Reopen it to change it.")
        return true
    }

    private val _unlockedQuoteId = MutableStateFlow<Long?>(null)
    /** The one sent or won quote an admin unlocked to edit. It locks again when its status changes or the app restarts. */
    val unlockedQuoteId: StateFlow<Long?> = _unlockedQuoteId.asStateFlow()

    fun unlockQuote(estimateId: Long) {
        if (!requireAdminPermission("unlock a sent or won quote")) return
        _unlockedQuoteId.value = estimateId
    }

    fun lockQuoteAgain() {
        _unlockedQuoteId.value = null
    }

    /** Sent, won, completed or closed out: nothing changes the quote, whichever screen the change comes from. */
    private fun isQuoteLocked(estimateId: Long?): Boolean {
        if (isClosedOutLocked(estimateId)) return true
        val estimate = uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == estimateId }?.estimate
        if (estimate?.isQuoteLocked != true || _unlockedQuoteId.value == estimateId) return false
        _snackbarEvents.tryEmit("This quote is locked (${estimate.estimateStatus().label}). An admin can unlock it on the Quote tab.")
        return true
    }

    /** Sends a quote's saved rates and send day to the office and other phones. */
    private suspend fun pushQuoteRates(estimateId: Long) {
        if (uiState.value.cloudSyncState.isAdmin) cloudSyncCoordinator?.pushJobBillingNow(estimateId)
    }

    /** Gives this one draft its own labor rate, markups and tax; null goes back to the company's. */
    fun setQuoteOwnRates(estimateId: Long, rates: GlobalSettings?) {
        if (!requireAdminPermission("change this quote's rates")) return
        if (isQuoteLocked(estimateId)) return
        viewModelScope.launch {
            repository.setQuoteOwnRates(estimateId, rates)
            pushQuoteRates(estimateId)
        }
    }

    /** True until it's read, so the question never flashes up at someone who already said no. */
    val keptOldRate: StateFlow<Boolean> = repository.keptOldRateFlow.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun keepOldRate() {
        viewModelScope.launch { repository.keepOldRate() }
    }

    /** Moves the company to the new hourly rate; quotes already written stay where they are. */
    fun switchCompanyRate() {
        if (!requireAdminPermission("update company rates and settings")) return
        viewModelScope.launch {
            repository.switchCompanyRate(com.example.domain.RateSwitch.NEW).forEach { pushQuoteRates(it) }
            _snackbarEvents.tryEmit("New quotes now charge \$${com.example.domain.EstimateCalculator.formatDecimal(com.example.domain.RateSwitch.NEW)} an hour.")
        }
    }

    /**
     * The Rates card on a quote. A quote with its own rates changes alone, else the company's do. The plumbing rate is
     * always saved with the quote; off "Just this quote", new quotes start with it too.
     */
    fun updateQuoteRates(estimate: EstimateEntity?, before: GlobalSettings, updated: GlobalSettings, justThisQuote: Boolean) {
        if (estimate != null && justThisQuote) return setQuoteOwnRates(estimate.id, updated)
        val plumbingChanged = updated.plumbingLaborRate != before.plumbingLaborRate
        if (!requireAdminPermission("update company rates and settings")) return
        viewModelScope.launch {
            repository.updateSettings(if (plumbingChanged) updated else updated.copy(plumbingLaborRate = null))
            if (plumbingChanged && estimate != null && !estimate.isTimeAndMaterials) {
                repository.setPlumbingRate(estimate.id, updated.plumbingLaborRate)
                pushQuoteRates(estimate.id)
            }
        }
    }

    private val _oldPriceWarning = MutableStateFlow<OldPriceWarning?>(null)
    /** Set when a draft is about to go out with prices that need a fresh look. */
    val oldPriceWarning: StateFlow<OldPriceWarning?> = _oldPriceWarning.asStateFlow()

    /**
     * Runs [send], unless this quote has missing prices, or is a draft with old ones: then the person fixes them,
     * refreshes, or sends anyway. A sent quote keeps the prices it went out with, so only missing ones count there.
     * A quote that can still change then shows its man-hours to say yes to, once until something on it changes.
     */
    fun checkPricesThenSend(estimateId: Long, send: () -> Unit) {
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId)
            val flags = when (estimate?.estimateStatus()) {
                EstimateStatus.DRAFT ->
                    OldPrices.find(repository.getLineItemsSnapshot(estimateId), repository.getPriceBookSnapshot(), System.currentTimeMillis(), repository.googlePrices.marks.value)
                EstimateStatus.PROPOSAL_SENT -> repository.getLineItemsSnapshot(estimateId).mapNotNull(OldPrices::missing)
                else -> emptyList()
            }
            val title = estimate?.projectTitle.orEmpty().ifBlank { "this quote" }
            val labor = estimate?.takeIf { it.estimateStatus() == EstimateStatus.DRAFT || (it.estimateStatus() == EstimateStatus.PROPOSAL_SENT && _unlockedQuoteId.value == it.id) }
                ?.let { laborCheck(it, repository.getLineItemsSnapshot(estimateId)) }
            val key = labor?.let(::laborKey) ?: 0
            val sendAfterLabor: () -> Unit =
                if (labor == null || laborOkayed[estimateId] == key) send else ({ _laborWarning.value = LaborWarning(estimateId, title, labor, key, send) })
            val (missing, old) = flags.partition { it.missing }
            fun words(list: List<OldPrices.Flag>) = list.map { "${it.line.itemName}: ${it.why}" }
            val numbers = if (estimate?.estimateStatus() != EstimateStatus.DRAFT) emptyList() else {
                val lines = repository.getLineItemsSnapshot(estimateId)
                val unchecked = NumberCheck.unchecked(lines, repository.getPriceBookSnapshot(), repository.numberChecks.marks.value)
                lines.filter { it.id in unchecked }.map { "${it.itemName}: ${it.clientItemNumber}" }
            }
            if (flags.isEmpty() && numbers.isEmpty()) sendAfterLabor() else _oldPriceWarning.value = OldPriceWarning(
                estimateId = estimateId,
                quoteTitle = title,
                missing = words(missing),
                old = words(old),
                canRefresh = estimate?.takesPriceBookUpdates == true && flags.any { it.canLookUp },
                numbers = numbers,
                send = sendAfterLabor
            )
        }
    }

    private val _laborWarning = MutableStateFlow<LaborWarning?>(null)
    /** Set when a quote is about to go out and its man-hours haven't been looked over. */
    val laborWarning: StateFlow<LaborWarning?> = _laborWarning.asStateFlow()

    /** Quotes whose labor got a yes, with what was on them then, so printing and then sending doesn't ask twice. */
    private val laborOkayed = mutableMapOf<Long, Int>()

    /** [soon] = what the trade check on the same screen already wants to add. */
    private suspend fun laborCheck(estimate: EstimateEntity, lines: List<EstimateLineItemEntity>, soon: List<String> = emptyList()) = com.example.domain.QuoteLaborCheck.check(
        items = lines,
        rates = estimate.ratesFor(repository.settingsFlow.first()),
        priceBook = repository.getPriceBookSnapshot(),
        reasons = repository.laborReasons.first(),
        crewCostPerHour = repository.crewCostPerHourFlow.first(),
        okayed = repository.hoursOkayed.keys(),
        spots = com.example.domain.RoomPace.spots(lines, estimate.projectTitle, estimate.scopeNotes, repository.roomPace.picks()),
        picks = repository.roomPace.picks(),
        pace = repository.roomPace.numbers()
    )?.copy(
        fit = com.example.domain.FitCheck.check(lines, estimate.projectTitle, estimate.scopeNotes, estimate.id, repository.keptLines.keys(), repository.notDuplicates.pairs.value),
        egress = com.example.domain.EgressChecker.gap(egressCheck(estimate, lines), estimate.id, repository.keptLines.keys()),
        supplies = suppliesCheck(estimate, lines),
        gaps = gapsCheck(estimate, lines, soon),
        rateIsThisQuotes = rateIsThisQuotes(estimate),
        usualCushionPct = if (estimate.isTimeAndMaterials) null else repository.hoursCushionPctFlow.first(),
        past = com.example.domain.PastJobs.find(
            quoteId = estimate.id,
            quoteLines = lines,
            estimates = repository.getAllEstimatesSnapshot(),
            allLines = repository.getAllLineItemsSnapshot(),
            changeOrders = repository.getAllChangeOrdersSnapshot(),
            punches = repository.getAllLaborEntriesSnapshot(),
            receipts = repository.getAllReceiptsSnapshot(),
            nowMs = System.currentTimeMillis(),
            taskOf = ::laborTaskOf,
            picks = repository.roomPace.picks()
        )
    )?.withAi(aiHours[estimate.id] ?: com.example.domain.AiHours.State())

    /** What the AI said about each quote's hours. Kept until the app closes, so looking again doesn't cost another request. */
    private val aiHours = mutableMapOf<Long, com.example.domain.AiHours.State>()

    /** "Ask AI about the hours": one request for the whole quote, only ever from a tap. It changes nothing on the quote. */
    fun askAiAboutHours(estimateId: Long) {
        if (!requireAdminPermission("ask the AI about hours") || aiHours[estimateId]?.asking == true) return
        val last = aiHours[estimateId]?.answer
        aiHours[estimateId] = com.example.domain.AiHours.State(asking = true, answer = last)
        viewModelScope.launch {
            lookOverAgain(estimateId)
            aiHours[estimateId] = try {
                if (!uiState.value.priceBookSync.isOnline) throw IllegalStateException("You're offline. Try again once you're back online.")
                val estimate = repository.getEstimateById(estimateId) ?: throw IllegalStateException("This quote was deleted.")
                val lines = repository.getLineItemsSnapshot(estimateId).filter { it.itemName.isNotBlank() && it.qty > 0.0 }
                if (lines.isEmpty()) throw IllegalStateException("There's nothing on this quote to ask about.")
                com.example.domain.AiHours.State(answer = aiService.estimateLaborHours(estimate, lines))
            } catch (e: CancellationException) {
                aiHours.remove(estimateId)
                throw e
            } catch (e: Exception) {
                com.example.domain.AiHours.State(problem = e.message ?: "The AI couldn't be reached. Try again.", answer = last)
            }
            lookOverAgain(estimateId)
        }
    }

    /** "Use 5.1 hrs": puts past jobs' hours, the Price Book's or typed ones on one line, then looks the open check over again. */
    fun useCheckHours(line: EstimateLineItemEntity, hours: Double, typed: Boolean = false) {
        if (!requireAdminPermission("edit scope line items")) return
        if (isQuoteLocked(line.estimateId)) return
        viewModelScope.launch {
            val now = repository.getLineItemsSnapshot(line.estimateId).firstOrNull { it.id == line.id } ?: return@launch
            // Changed since the check was made, so those hours are for something else
            if (now.qty != line.qty || now.unit != line.unit || now.itemName != line.itemName) {
                _snackbarEvents.tryEmit("${now.itemName} was changed. Run the check again.")
                return@launch
            }
            repository.updateLineItem(now.copy(laborHours = hours))
            if (typed) keepHoursAsSet(line.estimateId, line.id, hours)
            repository.touchEstimateAttribution(line.estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            lookOverAgain(line.estimateId)
        }
    }

    /** "Hours are right": the check stops asking about this line until its hours or amount change. */
    fun okayHours(line: EstimateLineItemEntity) {
        if (!requireAdminPermission("edit scope line items")) return
        repository.hoursOkayed.add(line)
        viewModelScope.launch {
            keepHoursAsSet(line.estimateId, line.id, line.laborHours)
            lookOverAgain(line.estimateId)
        }
    }

    /** Hours the contractor raised or said are right already have what they want in them, so no cushion goes on top. */
    private suspend fun keepHoursAsSet(estimateId: Long, lineId: Long, hours: Double) {
        if (hours <= 0.0) return
        if (repository.setHoursCushion(estimateId) { it.copy(handSet = it.handSet + (lineId to hours)) }) pushQuoteRates(estimateId)
    }

    /** What a line's hours were before typing started, and what was typed last. Each key press saves, so "12" over "10" passes through "1". */
    private val hoursBeforeTyping = mutableMapOf<Long, Pair<Double, Double>>()

    /** Puts an hours cushion on one quote; [forNewQuotes] makes it what new quotes start with too. Other saved quotes don't move. */
    fun setHoursCushion(estimateId: Long, pct: Double, forNewQuotes: Boolean) {
        if (!requireAdminPermission("change this quote's hours")) return
        if (isQuoteLocked(estimateId) || !pct.isFinite() || pct < 0.0 || pct > HoursCushion.MAX_PCT) return
        viewModelScope.launch {
            if (repository.getEstimateById(estimateId)?.isTimeAndMaterials != false) return@launch
            // Hours okayed before quotes had a cushion are only remembered on this phone
            val okayed = repository.hoursOkayed.keys()
            val right = repository.getLineItemsSnapshot(estimateId)
                .filter { it.laborHours > 0.0 && com.example.domain.QuoteLaborCheck.okayKey(it) in okayed }.associate { it.id to it.laborHours }
            repository.setHoursCushion(estimateId) { it.copy(pct = pct, handSet = right + it.handSet) }
            if (forNewQuotes) repository.setHoursCushionPct(pct)
            pushQuoteRates(estimateId)
            lookOverAgain(estimateId)
        }
    }

    /** The room, the coats or the tear-out answer tapped on a line. It changes what the check offers, never the line itself. */
    fun pickRoom(line: EstimateLineItemEntity, pick: com.example.domain.RoomPace.Pick) {
        if (!requireAdminPermission("edit scope line items")) return
        repository.roomPace.pick(line.id, pick)
        viewModelScope.launch { lookOverAgain(line.estimateId) }
    }

    /** "Keep it" and "It's right": the check stops asking about that line or title until it's renamed. */
    fun keepAsIs(estimateId: Long, key: String) {
        if (!requireAdminPermission("edit scope line items")) return
        repository.keptLines.add(key)
        lookOver(estimateId)
    }

    fun lookOver(estimateId: Long) {
        viewModelScope.launch { lookOverAgain(estimateId) }
    }

    fun removeOddLine(line: EstimateLineItemEntity) = deleteLineItem(line.id) { lookOverAgain(line.estimateId) }

    fun setRoomNumbers(estimateId: Long, numbers: com.example.domain.RoomPace.Numbers) {
        if (!requireAdminPermission("update company rates and settings")) return
        repository.roomPace.save(numbers)
        viewModelScope.launch { lookOverAgain(estimateId) }
    }

    /** Puts tearing out the old floor on the quote. The check then asks for the dump, as for any tear-out. */
    fun addTearOut(estimateId: Long, hours: Double) {
        if (!requireAdminPermission("add scope line items")) return
        if (isQuoteLocked(estimateId) || !hours.isFinite() || hours <= 0.0) return
        viewModelScope.launch {
            val lines = repository.getLineItemsSnapshot(estimateId)
            // Somebody added demolition since the check was made
            if (com.example.domain.RoomPace.tearOutFloor(lines, emptyMap()) != null) {
                val line = com.example.domain.RoomPace.tearOutLine(lines, estimateId, hours, (lines.maxOfOrNull { it.sortOrder } ?: -1) + 1)
                val id = repository.addLineItem(line)
                keepHoursAsSet(estimateId, id, hours)
                repository.touchEstimateAttribution(estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            } else _snackbarEvents.tryEmit("Demolition is already on this quote.")
            lookOverAgain(estimateId)
        }
    }

    /** Puts the dump's charge and the man-hours to load, haul and unload on the quote's dump line, or on a new one. */
    fun addDump(estimateId: Long, dump: com.example.domain.QuoteLaborCheck.Dump, fee: Double, hours: Double) {
        if (!requireAdminPermission("add scope line items")) return
        if (isQuoteLocked(estimateId) || !fee.isFinite() || fee < 0.0 || !hours.isFinite() || hours < 0.0) return
        viewModelScope.launch {
            val lines = repository.getLineItemsSnapshot(estimateId)
            val existing = dump.line?.let { old -> lines.firstOrNull { it.id == old.id } }
            if (dump.line != null && existing == null) {
                _snackbarEvents.tryEmit("${dump.line.itemName} was removed. Run the check again.")
                return@launch
            }
            val line = com.example.domain.QuoteLaborCheck.dumpLine(existing, estimateId, fee, hours, (lines.maxOfOrNull { it.sortOrder } ?: -1) + 1)
            val id = if (existing != null) line.id.also { repository.updateLineItem(line) } else repository.addLineItem(line)
            // A typed 0 is an answer: the hauling is in the tear-out hours
            if (line.laborHours <= 0.0) repository.hoursOkayed.add(line.copy(id = id))
            repository.touchEstimateAttribution(estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            lookOverAgain(estimateId)
        }
    }

    private suspend fun suppliesCheck(estimate: EstimateEntity, lines: List<EstimateLineItemEntity>) = com.example.domain.JobSupplies.check(
        lines, estimate.projectTitle + "\n" + estimate.scopeNotes, repository.getPriceBookSnapshot(), estimate.id, repository.keptLines.keys()
    )

    /** Puts the blades or trash bags on the quote, leaving out any that got there since the check was made. */
    fun addSupplies(estimateId: Long, needs: List<com.example.domain.JobSupplies.Need>) {
        if (!requireAdminPermission("add scope line items")) return
        if (isQuoteLocked(estimateId)) return
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val lines = repository.getLineItemsSnapshot(estimateId)
            val wanted = needs.map { it.kind }.toSet()
            val add = suppliesCheck(estimate, lines).missing.filter { it.kind in wanted }
            val last = lines.maxOfOrNull { it.sortOrder } ?: -1
            add.forEachIndexed { i, need -> repository.addLineItem(need.line.copy(sortOrder = last + 1 + i)) }
            if (add.isNotEmpty()) repository.touchEstimateAttribution(estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            lookOverAgain(estimateId)
        }
    }

    private suspend fun gapsCheck(estimate: EstimateEntity, lines: List<EstimateLineItemEntity>, soon: List<String> = emptyList()): List<com.example.domain.JobGaps.Need> {
        // A wall or roof list saved with nothing to tear off has answered that already
        val answered = listOfNotNull(
            "out-siding".takeIf { com.example.data.DeckPlanStore.loadSiding(estimate.id)?.tearOff == false },
            "out-shingles".takeIf { com.example.data.DeckPlanStore.loadRoof(estimate.id)?.layersOff == 0 }
        ).map { com.example.domain.JobGaps.key(estimate.id, it) }
        return com.example.domain.JobGaps.check(
            lines, estimate.projectTitle + "\n" + estimate.scopeNotes, repository.getPriceBookSnapshot(), estimate.id,
            repository.keptLines.keys() + answered, soon, estimate.isTimeAndMaterials
        )
    }

    /** Puts missing parts and work on the quote, leaving out any that got there since the check was made. */
    fun addGaps(estimateId: Long, needs: List<com.example.domain.JobGaps.Need>) {
        if (!requireAdminPermission("add scope line items")) return
        if (isQuoteLocked(estimateId)) return
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val lines = repository.getLineItemsSnapshot(estimateId)
            val wanted = needs.map { it.key }.toSet()
            val add = gapsCheck(estimate, lines).filter { it.key in wanted }.mapNotNull { it.line }
            val last = lines.maxOfOrNull { it.sortOrder } ?: -1
            add.forEachIndexed { i, line -> repository.addLineItem(line.copy(sortOrder = last + 1 + i)) }
            if (add.isNotEmpty()) repository.touchEstimateAttribution(estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            lookOverAgain(estimateId)
        }
    }

    fun keepAllAsIs(estimateId: Long, keys: List<String>) {
        if (!requireAdminPermission("edit scope line items")) return
        keys.forEach { repository.keptLines.add(it) }
        lookOver(estimateId)
    }

    /** Puts a cleaner on the quote, hours and supplies on one line. [typed] = he put the hours in himself, so they get no cushion. */
    fun addCleaning(estimateId: Long, cleaning: EstimateLineItemEntity, typed: Boolean) {
        if (!requireAdminPermission("add scope line items")) return
        if (isQuoteLocked(estimateId)) return
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val lines = repository.getLineItemsSnapshot(estimateId)
            if (!suppliesCheck(estimate, lines).hasCleaner) {
                val id = repository.addLineItem(cleaning.copy(id = 0, estimateId = estimateId, sortOrder = (lines.maxOfOrNull { it.sortOrder } ?: -1) + 1))
                if (typed) keepHoursAsSet(estimateId, id, cleaning.laborHours)
                repository.touchEstimateAttribution(estimateId, resolveCurrentUserDisplayLabel(), resolveCurrentActorUid())
            }
            lookOverAgain(estimateId)
        }
    }

    /** The labor rate and markup typed in the check. Same reach as the Rates card: the quote's own rates if it has them, else the company's. */
    fun setCheckRate(estimateId: Long, rate: Double, markupPct: Double) {
        if (!requireAdminPermission("update company rates and settings")) return
        if (isQuoteLocked(estimateId) || !rate.isFinite() || rate <= 0.0 || !markupPct.isFinite() || markupPct < 0.0) return
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            val company = repository.settingsFlow.first()
            if (rateIsThisQuotes(estimate)) {
                repository.setQuoteOwnRates(estimateId, estimate.ratesFor(company).copy(hourlyLaborRate = rate, laborMarkupPct = markupPct))
                pushQuoteRates(estimateId)
            } else {
                repository.updateSettings(company.copy(hourlyLaborRate = rate, laborMarkupPct = markupPct))
            }
            lookOverAgain(estimateId)
        }
    }

    private fun rateIsThisQuotes(estimate: EstimateEntity): Boolean =
        !estimate.isTimeAndMaterials && (estimate.hasOwnRates || estimate.isQuoteLocked)

    /** After a fix from the check: whichever check window is open shows the quote as it is now. */
    private suspend fun lookOverAgain(estimateId: Long) {
        _laborWarning.value?.takeIf { it.estimateId == estimateId }?.let { warning ->
            val estimate = repository.getEstimateById(estimateId) ?: return@let
            val fresh = laborCheck(estimate, repository.getLineItemsSnapshot(estimateId)) ?: return@let
            _laborWarning.value = warning.copy(check = fresh, key = laborKey(fresh))
        }
        // Its fixes were worked out from the old lines, so the whole check runs again
        _deckCheck.value?.let { runDeckCheck(estimateId, asKind = it.kind) }
    }

    /** What was on the quote when its labor got a yes. Not the crew cost: saving that while the window is up must not make it ask again. */
    private fun laborKey(check: com.example.domain.QuoteLaborCheck.Result): Int =
        listOf(check.laborPrice, check.dump, check.lines.map { l -> listOf(l.item, l.flags) }).hashCode()

    fun dismissLaborWarning() {
        _laborWarning.value = null
    }

    fun sendWithLabor() {
        val warning = _laborWarning.value ?: return
        _laborWarning.value = null
        laborOkayed[warning.estimateId] = warning.key
        warning.send()
    }

    fun dismissOldPriceWarning() {
        _oldPriceWarning.value = null
    }

    fun sendWithOldPrices() {
        val warning = _oldPriceWarning.value ?: return
        _oldPriceWarning.value = null
        warning.send()
    }

    fun refreshOldPricesFirst() {
        val warning = _oldPriceWarning.value ?: return
        _oldPriceWarning.value = null
        refreshQuotePrices(warning.estimateId, doneMessage = "Prices looked up. Check the total on ${warning.quoteTitle}, then send it.")
    }

    /** "Find at Lowe's" on one line of a draft: looks up its Lowe's Item # and price. */
    fun findLowesNumber(line: EstimateLineItemEntity) {
        if (isQuoteLocked(line.estimateId)) return
        if (batchRefreshJob?.isActive == true || _lowesFind.value?.result == null && _lowesFind.value != null) {
            _snackbarEvents.tryEmit("Already looking up prices. Try again when it's done.")
            return
        }
        if (!uiState.value.priceBookSync.isOnline) {
            _snackbarEvents.tryEmit("No signal. Try again when you have one.")
            return
        }
        val name = StoreNumbers.productName(line.itemName)
        _lowesFind.value = LowesFindUi(line, name, null)
        lowesFindJob = viewModelScope.launch {
            val settings = uiState.value.settings
            val found = aiService.findAtLowes(name, line.unit, settings.cleanZipCode, settings.formattedCityStateZip).let { f ->
                f.copy(candidates = com.example.domain.ProductKind.offered(line.itemName, f.candidates, numberMarks.value))
            }
            val priceBook = repository.getPriceBookSnapshot()
            // Even one that looks sure waits for a tap: the number is only what the AI said it saw
            val rows = found.candidates.mapNotNull { c -> PriceBookMatcher.findByNumber(c.itemNumber, priceBook)?.let { c.itemNumber to it } }.toMap()
            _lowesFind.value = LowesFindUi(line, name, found, rows)
        }
    }

    /**
     * Puts a found Lowe's item on the line, its Price Book item and the other drafts that use it. [typedPrice] is what
     * the contractor saw at the store, so it beats every other price.
     */
    fun useLowesItem(line: EstimateLineItemEntity, found: LowesCandidate, typedPrice: Double? = null) {
        _lowesFind.value = null
        viewModelScope.launch {
            // Saved in one go off the main thread: every separate save redraws the quote and refigures every job
            val put = withContext(Dispatchers.Default) {
                repository.runInTransaction {
                    // The line may have been changed or deleted during the search
                    val now = repository.getLineItemsSnapshot(line.estimateId).firstOrNull { it.id == line.id } ?: return@runInTransaction null
                    if (now.clientItemNumber != null || isQuoteLocked(line.estimateId)) return@runInTransaction null
                    val put = StoreNumbers.putOnLine(now, found, typedPrice, repository.getPriceBookSnapshot(), System.currentTimeMillis())
                    repository.noteSearchNumber(put.line.matchedSkuCode)
                    repository.upsertLookedUp(put.save)
                    repository.renumberPriceBookItems(put.renumbered)
                    propagatePriceBookUpdatesToDrafts(put.save)
                    repository.updateLineItem(put.line)
                    put
                }
            } ?: return@launch
            val number = put.line.matchedSkuCode
            val price = EstimateCalculator.formatCurrency(put.line.unitMaterialCost)
            _snackbarEvents.tryEmit(
                when (put.priceFrom) {
                    StoreNumbers.PriceFrom.TYPED -> "Lowe's #$number is on at $price."
                    StoreNumbers.PriceFrom.PRICE_BOOK -> "Lowe's #$number is on, with your Price Book's price."
                    StoreNumbers.PriceFrom.SEARCH -> "Lowe's #$number is on. Check the price against your store."
                    StoreNumbers.PriceFrom.BEFORE -> if (com.example.domain.UnitPrice.measured(put.line.unit)) "Lowe's #$number is on. This line is priced by the ${put.line.unit}, so its price stayed at $price."
                    else "Lowe's #$number is on. Lowe's didn't show a price, so " +
                        if (put.line.unitMaterialCost > 0.0) "$price is not theirs. Check it." else "it still needs one."
                }
            )
            // Last, so a slow connection doesn't hold up the quote
            if (put.save.isNotEmpty()) runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(put.save) }
        }
    }

    fun closeLowesFind() {
        lowesFindJob?.cancel()
        _lowesFind.value = null
    }

    /** Finds the Lowe's Item # and price of every line on a draft that needs one. The answers wait to be looked over. */
    fun lookUpQuote(estimateId: Long) {
        if (batchRefreshJob?.isActive == true || _quoteLookup.value != null || _lowesFind.value != null) {
            _snackbarEvents.tryEmit("Already looking up prices. Try again when it's done.")
            return
        }
        if (isQuoteLocked(estimateId)) return
        if (!uiState.value.priceBookSync.isOnline) {
            _snackbarEvents.tryEmit("No signal. Try again when you have one.")
            return
        }
        _quoteLookup.value = QuoteLookupUi(estimateId, 0)
        quoteLookupJob = viewModelScope.launch {
            val results = CopyOnWriteArrayList<PriceLookupResult>()
            val searches = CopyOnWriteArrayList<String>()
            val skipped = java.util.concurrent.ConcurrentHashMap<String, String>()
            var ask = QuoteLookup.Ask(emptyList(), emptyMap())
            suspend fun show(stopped: Boolean) {
                val book = repository.getPriceBookSnapshot()
                val rows = withContext(Dispatchers.Default) { QuoteLookup.rows(ask, results.toList(), book, System.currentTimeMillis(), numberMarks.value) }
                val shown = rows.map { it.id }.toSet()
                val missed = ask.requests.filter { it.lowesItemNumber !in shown }.map {
                    val name = it.itemName + (ask.lines[it.lowesItemNumber]?.size?.takeIf { n -> n > 1 }?.let { n -> " ($n lines)" } ?: "")
                    name to (skipped[it.lowesItemNumber] ?: if (stopped) "Stopped before it was looked up" else "Nothing found")
                }
                _quoteLookup.value = QuoteLookupUi(estimateId, ask.requests.size, 0, rows, missed, searches.distinct())
            }
            try {
                val wanted = QuoteLookup.wanted(repository.getLineItemsSnapshot(estimateId), repository.getPriceBookSnapshot(), googlePriceMarks.value, System.currentTimeMillis())
                ask = QuoteLookup.ask(wanted)
                if (ask.requests.isEmpty()) {
                    _quoteLookup.value = null
                    _snackbarEvents.tryEmit("Every item on this quote has a number and a current price.")
                    return@launch
                }
                _quoteLookup.value = QuoteLookupUi(estimateId, ask.requests.size)
                val settings = uiState.value.settings
                aiService.lookUpPricesTogether(
                    requests = ask.requests,
                    localZipCode = settings.cleanZipCode,
                    localRegionHint = settings.formattedCityStateZip,
                    withChoices = true,
                    oneSearchEach = true,
                    lowesOnly = true,
                    onPage = { found, queries, _ ->
                        results.addAll(found)
                        searches.addAll(queries)
                    },
                    onSkipped = { skipped[it.lowesItemNumber] = it.reason }
                )
                val foundNothing = skipped.filterValues { it == com.example.data.NO_PRICE_FOUND }.keys
                // One that already has its number still gets a price box
                ask.requests.filter { it.lowesItemNumber in foundNothing && !PriceBookIdNormalizer.isCustomId(it.lowesItemNumber) }
                    .forEach { results.add(PriceLookupResult(it.lowesItemNumber, it.itemName, 0.0, "", it.unit, null)) }
                // The big search can come back empty for an item that "Find at Lowe's" does find
                val again = QuoteLookup.secondLook(ask, results.toList(), foundNothing)
                if (again.isNotEmpty()) {
                    _quoteLookup.value = QuoteLookupUi(estimateId, ask.requests.size, again.size)
                    coroutineScope {
                        again.forEach { req ->
                            launch {
                                val find = aiService.findAtLowes(req.itemName, req.unit, settings.cleanZipCode, settings.formattedCityStateZip)
                                searches.addAll(find.queries)
                                QuoteLookup.fromFind(req, find)?.let { results.add(it) } ?: run { skipped[req.lowesItemNumber] = find.why() }
                            }
                        }
                    }
                }
                show(stopped = false)
            } catch (ce: CancellationException) {
                // Searches that already came back were used up, so they're still worth showing
                if (results.isEmpty()) _quoteLookup.value = null else withContext(NonCancellable) { show(stopped = true) }
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "Whole-quote lookup failed", e)
                _quoteLookup.value = null
                _snackbarEvents.tryEmit("The lookup didn't work: ${e.message ?: "no answer"}")
            }
        }
    }

    fun stopQuoteLookup() {
        quoteLookupJob?.cancel()
    }

    fun changeQuoteLookupRow(row: QuoteLookup.Row) {
        _quoteLookup.value = _quoteLookup.value?.let { ui -> ui.copy(rows = ui.rows?.map { if (it.id == row.id) row else it }) }
    }

    /** "Not at my store": it isn't offered again, now or later. */
    fun notAtMyStore(number: String) {
        repository.numberChecks.notSoldHere(number)
        _quoteLookup.value = _quoteLookup.value?.let { ui ->
            val left = ui.rows?.map { it to it.without(number) }
            ui.copy(rows = left?.mapNotNull { it.second }, missed = ui.missed + left.orEmpty().filter { it.second == null }.map { it.first.name to "Nothing else found" })
        }
        _lowesFind.value = _lowesFind.value?.let { ui -> ui.copy(result = ui.result?.let { r -> r.copy(candidates = r.candidates.filterNot { it.itemNumber == number }) }) }
    }

    fun closeQuoteLookup() {
        _quoteLookup.value = null
    }

    /** Puts the ticked items on the quote in one save. */
    fun useQuoteLookup() {
        val ui = _quoteLookup.value ?: return
        val rows = ui.rows ?: return
        _quoteLookup.value = null
        viewModelScope.launch {
            val changes = withContext(Dispatchers.Default) { repository.putLookupOnQuote(ui.estimateId, rows, System.currentTimeMillis()) }
            if (changes == null) {
                _snackbarEvents.tryEmit("This quote is locked, so nothing was changed.")
                return@launch
            }
            val noPrice = changes.lines.count { it.unitMaterialCost <= 0.0 }
            val left = rows.filter { it.use }.sumOf { it.lines.size } - changes.lines.size
            _snackbarEvents.tryEmit(
                "Updated ${changes.lines.size} line(s)." +
                    (if (noPrice > 0) " $noPrice still need a price." else "") +
                    if (left > 0) " $left changed during the search, so they were left alone." else ""
            )
            if (changes.save.isNotEmpty()) runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(changes.save) }
        }
    }

    /** Looks up the old and missing prices on one draft, and the Lowe's numbers the app couldn't get before. Prices still inside their 14 days are left alone. */
    fun refreshQuotePrices(estimateId: Long, doneMessage: String? = null) {
        if (batchRefreshJob?.isActive == true) {
            _snackbarEvents.tryEmit("Already looking up prices. Try again when it's done.")
            return
        }
        viewModelScope.launch {
            val estimate = repository.getEstimateById(estimateId) ?: return@launch
            if (!estimate.takesPriceBookUpdates) {
                _snackbarEvents.tryEmit("This quote is locked, so its prices stay as they are.")
                return@launch
            }
            val lines = repository.getLineItemsSnapshot(estimateId)
            val priceBook = repository.getPriceBookSnapshot()
            val now = System.currentTimeMillis()
            val (old, typeIn) = OldPrices.find(lines, priceBook, now, repository.googlePrices.marks.value).partition { it.canLookUp }
            val toLookUp = (old.map { it.line } + StoreNumbers.missing(lines, priceBook, now)).distinctBy { it.id }
            if (toLookUp.isEmpty()) {
                _snackbarEvents.tryEmit(
                    if (typeIn.isEmpty()) "Every price on this quote is current." else "${typeIn.size} item(s) need a price typed or fixed."
                )
                return@launch
            }
            if (!uiState.value.priceBookSync.isOnline) {
                _snackbarEvents.tryEmit("No signal. ${toLookUp.size} item(s) on this quote still need looking up.")
                return@launch
            }
            _lastBatchRefresh.value = null
            lookUpPrices(toLookUp)
            batchRefreshJob?.join()
            if (doneMessage != null && _lastBatchRefresh.value?.let { !it.wasCanceled && it.updatedCount > 0 } == true) _snackbarEvents.tryEmit(doneMessage)
        }
    }

    private fun resolveCurrentUserDisplayLabel(): String {
        val memberName = uiState.value.cloudSyncState.teamMembers
            .firstOrNull { !currentUserId.isNullOrBlank() && it.userId == currentUserId }
            ?.displayName
            ?.trim()
            .orEmpty()
        return memberName
            .ifBlank { userDisplayName.trim() }
            .ifBlank { userEmail.substringBefore("@").trim() }
            .ifBlank { "Team Member" }
    }

    private fun resolveCurrentActorUid(): String = currentUserId?.trim().orEmpty()

    // ------------------------------------------------------------------
    // Labor time tracking (actual hours on the job)
    // ------------------------------------------------------------------

    /** Every labor entry in the company workspace, newest first. */
    val changeOrders: StateFlow<List<ChangeOrderEntity>> = repository.allChangeOrders
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Extra work: files the change order form (pending), then starts the clock on it. */
    fun fileChangeOrderAndClockIn(estimateId: Long, title: String, reason: String) =
        createChangeOrder(estimateId, title, reason, items = emptyList(), onSaved = { co -> clockIn(estimateId, ChangeOrderClock.taskFor(co)) })

    /** By job: how many tenths of the bid's hours were used when somebody last said there's no extra work. */
    val noExtraWork: StateFlow<Map<Long, Int>> = repository.noExtraWork.answers

    fun saveNoExtraWork(alert: BidGuard.HoursAlert) = repository.noExtraWork.save(alert.estimateId, alert.tenthsUsed)

    val laborEntries: StateFlow<List<LaborEntryEntity>> = repository.observeLaborEntries()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** How each line's labor hours were figured, by line id. */
    val laborReasons: StateFlow<Map<Long, LaborReason>> = repository.laborReasons
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Man-hours the client is paying for on each job: its lines with the quote's cushion, plus approved change orders. */
    val paidLaborHoursByEstimate: StateFlow<Map<Long, Double>> =
        combine(repository.allLineItems, repository.allChangeOrders, repository.allEstimates) { lines, changeOrders, estimates ->
            val cushions = estimates.filter { !it.isTimeAndMaterials }.associate { it.id to it.hoursCushion }
            val charged = lines.map { l -> cushions[l.estimateId]?.let { l.copy(laborHours = it.charged(l.id, l.laborHours)) } ?: l }
            LaborInsightsCalculator.estimatedLabor(charged, changeOrders).groupBy { it.estimateId }.mapValues { (_, items) -> items.sumOf { it.laborHours } }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Estimated labor hours per estimate (sum of its line items' labor hours, without the cushion). */
    val estimatedLaborHoursByEstimate: StateFlow<Map<Long, Double>> =
        combine(repository.allLineItems, repository.allChangeOrders) { lines, changeOrders ->
            LaborInsightsCalculator.estimatedLabor(lines, changeOrders)
                .groupBy { it.estimateId }
                .mapValues { (_, items) -> items.sumOf { it.laborHours } }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Labor actual-vs-estimate patterns by trade category, from jobs marked Completed. */
    val laborInsights: StateFlow<LaborInsightsSummary> = combine(
        combine(repository.allLineItems, repository.allChangeOrders, LaborInsightsCalculator::estimatedLabor).flowOn(Dispatchers.Default),
        laborEntries,
        uiState.map { st ->
            st.allEstimateSummaries
                .filter { it.estimate.estimateStatus() == EstimateStatus.COMPLETED }
                .map { it.estimate.id }
                .toSet()
        }
    ) { lines, entries, completedIds ->
        val now = System.currentTimeMillis()
        LaborInsightsCalculator.calculate(
            completedJobIds = completedIds,
            lines = lines,
            actualHoursByJob = entries.filter { !it.isRunning }.groupBy { it.estimateId }
                .mapValues { (_, list) -> list.sumOf { it.hours(now) } }
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LaborInsightsSummary(0, 0.0, 0.0, emptyList()))

    /**
     * Fills a general labor number on every Price Book item that has none (see [LaborDefaults]). Labor that is
     * already set is never changed. Admin only.
     */
    fun fillMissingPriceBookLabor() {
        if (!requireAdminPermission("fill Price Book labor")) return
        viewModelScope.launch {
            val result = LaborDefaults.fillMissing(repository.getPriceBookSnapshot())
            if (result.filled.isEmpty()) {
                _snackbarEvents.tryEmit(
                    if (result.leftAtZero == 0) "Every Price Book item that needs labor already has it."
                    else "No general labor number fits the ${result.leftAtZero} item(s) without labor. Set those by hand."
                )
                return@launch
            }
            repository.upsertPriceBookItems(result.filled)
            runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(result.filled) }
            _snackbarEvents.tryEmit(
                "Filled a general labor number on ${result.filled.size} item(s), marked \"${LaborDefaults.ESTIMATE_TAG}\"." +
                    if (result.leftAtZero > 0) " ${result.leftAtZero} left at 0: set those by hand." else ""
            )
        }
    }

    /** Scales Price Book labor for every item in [category] by [ratio] (clamped 0.5x–2x). Admin only. */
    fun applyLaborInsight(category: String, ratio: Double) {
        if (!requireAdminPermission("adjust Price Book labor")) return
        val factor = LaborInsightsCalculator.safeAdjustment(ratio)
        viewModelScope.launch {
            val updated = repository.getPriceBookSnapshot()
                .filter { it.category.trim().equals(category.trim(), ignoreCase = true) && it.defaultLaborHrs > 0.0 }
                .map { it.copy(defaultLaborHrs = it.defaultLaborHrs * factor) }
            if (updated.isEmpty()) {
                _snackbarEvents.tryEmit("No $category items with labor in your Price Book to adjust.")
                return@launch
            }
            repository.upsertPriceBookItems(updated)
            runCatching { cloudSyncCoordinator?.pushPriceBookItemsNow(updated) }
            val pct = Math.round((factor - 1.0) * 100.0)
            _snackbarEvents.tryEmit("Adjusted labor on ${updated.size} $category item(s) by ${if (pct >= 0) "+" else ""}$pct%.")
        }
    }

    /** Who is logging time on this phone ("local" when not signed in to a company). */
    fun currentLaborWorkerUid(): String = resolveCurrentActorUid().ifBlank { "local" }

    private fun currentLaborWorkerName(): String =
        resolveCurrentUserDisplayLabel().ifBlank { "Me" }

    private fun clockJobTitle(estimateId: Long): String =
        EstimateEntity.offJob(estimateId)?.projectTitle ?: uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == estimateId }
            ?.estimate?.let { it.projectTitle.ifBlank { it.jobAddress } }.orEmpty()

    /** The punch this phone's owner went to lunch from; see [WorkerHours.atLunch]. */
    val lunchEntryId: StateFlow<Long> = repository.lunchBreak.entryId

    /** Punches out for lunch. Coming back is a new punch, so the time between is never counted. */
    fun startLunch() {
        val uid = currentLaborWorkerUid()
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val stopped = repository.getRunningLaborEntries(uid).map { it.clockedOutAt(now) }
            if (stopped.isEmpty()) return@launch
            // Written down first, so the lunch screen is there the moment the clock stops
            repository.lunchBreak.start(stopped.maxBy { it.startedAt }.id)
            stopped.forEach {
                repository.upsertLaborEntry(it)
                repository.cancelClockReminder(it.id)
                cloudSyncCoordinator?.pushLaborEntryNow(it)
            }
            _snackbarEvents.tryEmit("Lunch started. You're off the clock.")
        }
    }

    /** Starts the clock on [estimateId]; stops any other running entry for this person first. */
    fun clockIn(estimateId: Long, task: String = "") {
        val uid = currentLaborWorkerUid()
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.getRunningLaborEntries(uid).forEach { running ->
                val stopped = running.clockedOutAt(now)
                repository.upsertLaborEntry(stopped)
                repository.cancelClockReminder(stopped.id)
                cloudSyncCoordinator?.pushLaborEntryNow(stopped)
            }
            repository.lunchBreak.end()
            val entry = LaborEntryEntity(
                estimateId = estimateId,
                workerUid = uid,
                workerName = currentLaborWorkerName(),
                startedAt = now,
                note = task.trim().take(200),
                updatedAt = now
            )
            repository.upsertLaborEntry(entry)
            val jobTitle = clockJobTitle(estimateId)
            repository.scheduleClockReminder(entry, jobTitle)
            cloudSyncCoordinator?.pushLaborEntryNow(entry)
            _snackbarEvents.tryEmit(if (task.isBlank()) "Clock started." else "Clock started • ${task.trim()}.")
        }
    }

    /** Adds a time and material job that has no quote, already going, then hands back its id. */
    fun addTmJob(job: NewTmJob, onAdded: (Long) -> Unit = {}) {
        viewModelScope.launch { createTmJob(job)?.let(onAdded) }
    }

    /** Clocks into a new time and material job: adds it, then starts the clock on it. */
    fun clockInNewTmJob(job: NewTmJob, task: String = "") {
        viewModelScope.launch { createTmJob(job)?.let { clockIn(it, task) } }
    }

    /**
     * Makes the job Won / In Progress and opens it. Admins mark it T&M directly; for crew an admin's
     * phone does it from the "T&M – " title.
     */
    private suspend fun createTmJob(job: NewTmJob): Long? {
        val newId = repository.createNewEstimate(
            projectTitle = job.title,
            clientId = job.clientId,
            clientName = job.clientName.trim(),
            jobAddress = job.address.trim(),
            createdByName = resolveCurrentUserDisplayLabel(),
            createdByUid = resolveCurrentActorUid()
        )
        if (newId <= 0L) return null
        repository.updateEstimateStatus(
            estimateId = newId,
            status = EstimateStatus.WON_IN_PROGRESS,
            updatedByName = resolveCurrentUserDisplayLabel(),
            updatedByUid = resolveCurrentActorUid()
        )
        repository.setEstimateTimeAndMaterials(newId, true)
        if (uiState.value.cloudSyncState.isAdmin) cloudSyncCoordinator?.pushJobBillingNow(newId)
        _snackbarEvents.tryEmit("Added ${job.title}.")
        return newId
    }

    /**
     * Stops this person's running clock (on any job). [detail] (what was done / materials used) is
     * saved on the time entry after its task, so it syncs to the office and shows on reports.
     */
    fun clockOut(detail: String = "", breakMinutes: Int? = null) {
        val uid = currentLaborWorkerUid()
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val running = repository.getRunningLaborEntries(uid)
            if (running.isEmpty()) return@launch
            val stoppedEntries = running.map { r ->
                val note = if (detail.isBlank()) r.note else laborNote(laborTaskOf(r), detail)
                r.clockedOutAt(now, breakMinutes ?: r.breakMinutes).copy(note = note)
            }
            stoppedEntries.forEach { stopped ->
                repository.upsertLaborEntry(stopped)
                repository.cancelClockReminder(stopped.id)
                cloudSyncCoordinator?.pushLaborEntryNow(stopped)
            }
            val hrs = stoppedEntries.sumOf { it.hours(now) }
            _snackbarEvents.tryEmit("Clocked out • ${String.format(Locale.US, "%.2f", hrs)} hrs logged.")
        }
    }

    /** Adds hours after the fact (forgot to clock in). Ends at [endMs], starting [hours] earlier. */
    fun addManualLaborHours(estimateId: Long, hours: Double, endMs: Long = System.currentTimeMillis(), note: String = "") {
        if (!hours.isFinite() || hours <= 0.0 || hours > 24.0) {
            _snackbarEvents.tryEmit("Enter between 0 and 24 hours.")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val entry = LaborEntryEntity(
                estimateId = estimateId,
                workerUid = currentLaborWorkerUid(),
                workerName = currentLaborWorkerName(),
                startedAt = endMs - (hours * 3_600_000.0).toLong(),
                endedAt = endMs,
                note = note.trim().ifBlank { "Added manually" },
                updatedAt = now
            )
            repository.upsertLaborEntry(entry)
            cloudSyncCoordinator?.pushLaborEntryNow(entry)
            _snackbarEvents.tryEmit("Added ${String.format(Locale.US, "%.2f", hours)} hrs.")
        }
    }

    /** Office or yard time ([place]) for whoever's phone this is. It goes in ahead of a clock that's running, so the two don't sit on top of each other. */
    fun addOffJobTime(place: Long, minutes: Int, note: String) {
        viewModelScope.launch {
            val running = repository.getRunningLaborEntries(currentLaborWorkerUid()).minOfOrNull { it.startedAt }
            addManualLaborHours(place, minutes / 60.0, running ?: System.currentTimeMillis(), note)
        }
    }

    /** Changes what a time entry is for (your own entries, or anyone's for admins). Keeps any detail note. */
    fun setLaborEntryTask(entry: LaborEntryEntity, task: String) {
        val isMine = entry.workerUid == currentLaborWorkerUid()
        if (!isMine && !requireAdminPermission("change other people's time")) return
        viewModelScope.launch {
            val detail = entry.note.substringAfter(" — ", "").trim()
            val updated = entry.copy(note = laborNote(task, detail), updatedAt = System.currentTimeMillis())
            repository.upsertLaborEntry(updated)
            cloudSyncCoordinator?.pushLaborEntryNow(updated)
        }
    }

    /**
     * Corrects a punch: start/end times, unpaid lunch/break and note. Your own punches, or anyone's
     * for admins. [endMs] null keeps a running clock running; an end time on one clocks them out.
     */
    fun editLaborEntry(entry: LaborEntryEntity, startMs: Long, endMs: Long?, breakMinutes: Int, note: String, estimateId: Long = entry.estimateId) {
        val isMine = entry.workerUid == currentLaborWorkerUid()
        if (!isMine && !requireAdminPermission("edit other people's time")) return
        val now = System.currentTimeMillis()
        val problem = punchProblem(startMs, endMs, breakMinutes, now)
        if (problem != null) {
            _snackbarEvents.tryEmit(problem)
            return
        }
        viewModelScope.launch {
            val current = repository.getLaborEntry(entry.id)
            if (current == null || current.endedAt != entry.endedAt) {
                val who = if (isMine) "You" else entry.workerName.ifBlank { "They" }
                _snackbarEvents.tryEmit(
                    if (current != null && entry.isRunning) "Not saved. $who clocked out while this was open. Open it again to fix it."
                    else "Not saved. These hours changed while they were open. Open them again."
                )
                return@launch
            }
            val updated = entry.copy(
                estimateId = estimateId,
                startedAt = startMs,
                endedAt = endMs ?: entry.endedAt,
                breakMinutes = breakMinutes.coerceIn(0, 720),
                note = note.trim().take(500),
                updatedAt = now
            )
            repository.upsertLaborEntry(updated)
            // The "still on the clock" reminder is only for this phone's own clock
            if (isMine && entry.isRunning && !updated.isRunning) repository.cancelClockReminder(updated.id)
            if (isMine && updated.isRunning) {
                val jobTitle = clockJobTitle(updated.estimateId)
                repository.cancelClockReminder(updated.id)
                repository.scheduleClockReminder(updated, jobTitle)
            }
            cloudSyncCoordinator?.pushLaborEntryNow(updated)
            _snackbarEvents.tryEmit("Time updated • ${String.format(Locale.US, "%.2f", updated.hours(now))} hrs.")
        }
    }

    /** Adds a whole missed punch (forgot to clock in) with real start/end times. */
    fun addLaborPunch(estimateId: Long, startMs: Long, endMs: Long, breakMinutes: Int, note: String) {
        val now = System.currentTimeMillis()
        val problem = punchProblem(startMs, endMs, breakMinutes, now)
        if (problem != null) {
            _snackbarEvents.tryEmit(problem)
            return
        }
        viewModelScope.launch {
            val entry = LaborEntryEntity(
                estimateId = estimateId,
                workerUid = currentLaborWorkerUid(),
                workerName = currentLaborWorkerName(),
                startedAt = startMs,
                endedAt = endMs,
                note = note.trim().ifBlank { "Added manually" }.take(500),
                breakMinutes = breakMinutes.coerceIn(0, 720),
                updatedAt = now
            )
            repository.upsertLaborEntry(entry)
            cloudSyncCoordinator?.pushLaborEntryNow(entry)
            _snackbarEvents.tryEmit("Added ${String.format(Locale.US, "%.2f", entry.hours(now))} hrs.")
        }
    }

    /** Admins type in a day's hours for someone, account or not. [dayStartMs] is that day's midnight. Returns what's wrong, or null. */
    fun addWorkerHours(estimateId: Long, workerUid: String, workerName: String, dayStartMs: Long, hours: Double, note: String): String? {
        val isMine = workerUid == currentLaborWorkerUid()
        if (!isMine && !requireAdminPermission("add other people's time")) return "Only admins can add other people's time."
        val name = workerName.trim().take(120)
        if (name.isBlank()) return "Enter the worker's name."
        val now = System.currentTimeMillis()
        val (start, end) = WorkerHours.typedSpan(dayStartMs, hours, now)
            ?: return "That's more hours than the day has had so far."
        val entry = LaborEntryEntity(
            estimateId = estimateId,
            workerUid = workerUid,
            workerName = name,
            startedAt = start,
            endedAt = end,
            note = note.trim().ifBlank { WorkerHours.ADDED_NOTE }.take(500),
            updatedAt = now
        )
        viewModelScope.launch {
            repository.upsertLaborEntry(entry)
            if (!isMine) repository.unsentHours.add(entry.id)
            cloudSyncCoordinator?.pushLaborEntryNow(entry)
            _snackbarEvents.tryEmit("Added ${String.format(Locale.US, "%.2f", hours)} hrs for $name.")
        }
        return null
    }

    private fun punchProblem(startMs: Long, endMs: Long?, breakMinutes: Int, now: Long): String? = when {
        startMs > now + 60_000L -> "The start time can't be in the future."
        endMs != null && endMs <= startMs -> "Clock-out has to be after clock-in."
        endMs != null && endMs > now + 60_000L -> "The end time can't be in the future."
        endMs != null && endMs - startMs > 24L * 3_600_000L -> "One punch can't be longer than 24 hours — split it into two."
        endMs != null && breakMinutes * 60_000L >= endMs - startMs -> "The break is longer than the shift."
        else -> null
    }

    // ------------------------------------------------------------------
    // Daily log: every job worked in a day, with questions to answer before it can be sent
    // ------------------------------------------------------------------

    val dailyLogAnswers: StateFlow<Map<DailyLog.Key, String>> = repository.dailyLog.saved

    /** What the log fills in on its own, besides hours. Read only while the log is open. */
    val dailyLogSources: Flow<DailyLogSources> = combine(
        repository.allLineItems, repository.allReceipts, repository.allProjectPhotos, repository.allQuickNotes, repository.allVoiceMemos, ::DailyLogSources
    )

    /** Read only while Worker hours is open. */
    val jobPhotos: Flow<List<ProjectPhotoEntity>> = repository.allProjectPhotos

    fun saveDailyLogAnswer(key: DailyLog.Key, text: String) = repository.dailyLog.save(key, text)

    /** Today's weather at each job, one address at a time. A job it can't find just gets asked about instead. */
    suspend fun lookUpDailyLogWeather(day: String, jobIds: List<Long>) {
        val service = weatherService ?: return
        if (day != DailyLog.dayKey(System.currentTimeMillis()) || !uiState.value.priceBookSync.isOnline) return
        for (id in jobIds) {
            val key = DailyLog.Key(day, id, DailyLog.Question.WEATHER)
            val address = uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == id }?.estimate?.jobAddress?.trim().orEmpty()
            fun typed() = dailyLogAnswers.value[key]?.startsWith(DailyLog.LOOKED_UP) == false
            if (address.isBlank() || typed()) continue
            try {
                val today = service.fetch7DayForecastForAddress(address, areaHint = uiState.value.settings.formattedCityStateZip).days
                    .firstOrNull { it.dateIso == day } ?: continue
                if (!typed()) saveDailyLogAnswer(key, DailyLog.LOOKED_UP + DailyLog.weatherText(today))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Daily log weather failed", e)
            }
        }
    }

    /** Admins can remove a mistaken time entry. */
    fun deleteLaborEntry(entry: LaborEntryEntity) {
        if (!requireAdminPermission("delete time entries")) return
        viewModelScope.launch {
            repository.deleteLaborEntry(entry.id)
            cloudSyncCoordinator?.deleteLaborEntryNow(entry.id)
        }
    }

    private fun todayIsoDate(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    // ------------------------------------------------------------------
    // Calendar: job start dates, meetings and reminder notifications
    // ------------------------------------------------------------------

    val calendarEvents: StateFlow<List<CalendarEventEntity>> = repository.observeCalendarEvents()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** (default job start hour, default reminder lead minutes) for new job reminders. */
    val jobReminderDefaults: StateFlow<Pair<Int, Int>> = repository.jobReminderPrefsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 7 to 1440)

    init {
        // Keep this phone's notifications in step with jobs, meetings and who should be notified.
        viewModelScope.launch {
            combine(repository.allEstimates, repository.observeCalendarEvents(), repository.jobReminderPrefsFlow) { estimates, events, prefs ->
                CalendarPlanner.plan(estimates, events, currentLaborWorkerUid(), prefs.first)
            }
                .distinctUntilChanged()
                .collect { planned -> runCatching { repository.syncCalendarReminders(planned) } }
        }
    }

    /** Adds or updates a meeting / job reminder and syncs it to the team. */
    fun saveCalendarEvent(event: CalendarEventEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val saved = event.copy(
                title = event.title.trim().ifBlank { if (event.isJobReminder) "Job start" else "Meeting" },
                createdByName = event.createdByName.ifBlank { resolveCurrentUserDisplayLabel() },
                updatedAt = now
            )
            repository.upsertCalendarEvent(saved)
            cloudSyncCoordinator?.pushCalendarEventNow(saved)
            _snackbarEvents.tryEmit(
                when {
                    saved.isJobReminder -> if (saved.reminderMinutes >= 0) "Job reminder saved." else "Job start time saved."
                    saved.isWalkthrough -> "Walkthrough scheduled."
                    else -> "Meeting saved."
                }
            )
        }
    }

    fun deleteCalendarEvent(eventId: Long) {
        viewModelScope.launch {
            repository.deleteCalendarEvent(eventId)
            cloudSyncCoordinator?.deleteCalendarEventNow(eventId)
            _snackbarEvents.tryEmit("Removed from the calendar.")
        }
    }

    fun setJobReminderDefaults(startHour: Int, leadMinutes: Int) {
        viewModelScope.launch { repository.setJobReminderPrefs(startHour, leadMinutes) }
    }

    val clientsList: StateFlow<List<ClientEntity>> = repository.allClients
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * Walkthrough → estimate: opens the linked estimate, or creates a draft estimate filled in with the
     * walkthrough's client and address, links it to the walkthrough, and opens it.
     */
    fun startEstimateFromWalkthrough(event: CalendarEventEntity) {
        viewModelScope.launch { openOrCreateWalkthroughEstimate(event) }
    }

    /** Saves a new walkthrough, then starts its draft estimate (in that order, so the link isn't lost). */
    fun saveWalkthroughAndStartEstimate(event: CalendarEventEntity) {
        viewModelScope.launch {
            val saved = event.copy(
                createdByName = event.createdByName.ifBlank { resolveCurrentUserDisplayLabel() },
                updatedAt = System.currentTimeMillis()
            )
            repository.upsertCalendarEvent(saved)
            cloudSyncCoordinator?.pushCalendarEventNow(saved)
            openOrCreateWalkthroughEstimate(saved)
        }
    }

    private suspend fun openOrCreateWalkthroughEstimate(event: CalendarEventEntity) {
        run {
            val existing = event.estimateId.takeIf { it > 0L }
                ?.let { id -> uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == id } }
            if (existing != null) {
                switchEstimate(existing.estimate.id)
                selectTab(AppTab.ESTIMATE)
                return
            }
            val client = repository.allClients.first().firstOrNull { it.name.trim().equals(event.title.trim(), ignoreCase = true) }
            val address = event.location.trim().ifBlank { client?.address.orEmpty() }
            val newId = repository.createNewEstimate(
                projectTitle = if (address.isNotBlank()) "Walkthrough – $address".take(200) else "Walkthrough – ${event.title}".take(200),
                clientId = client?.id,
                clientName = client?.name ?: event.title.trim(),
                jobAddress = address,
                createdByName = resolveCurrentUserDisplayLabel(),
                createdByUid = resolveCurrentActorUid()
            )
            if (newId > 0L) {
                val linked = event.copy(estimateId = newId, updatedAt = System.currentTimeMillis())
                repository.upsertCalendarEvent(linked)
                cloudSyncCoordinator?.pushCalendarEventNow(linked)
                _pendingProjectDetailsEstimateId.value = newId
                selectTab(AppTab.ESTIMATE)
                _snackbarEvents.tryEmit("Draft estimate started for ${event.title.ifBlank { "this walkthrough" }}.")
            }
        }
    }

    /** The current user's id for the Notify pickers ("local" when not in a company). */
    fun calendarMyUid(): String = currentLaborWorkerUid()

    // ------------------------------------------------------------------
    // Saved invoices, T&M billing and crew cost (admins only)
    // ------------------------------------------------------------------

    val invoices: StateFlow<List<InvoiceEntity>> = repository.observeInvoices()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val crewCostPerHour: StateFlow<Double> = repository.crewCostPerHourFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0.0)

    /** Saves (or updates, same invoice # on the same job) a generated T&M invoice. Returns via callback. */
    fun saveTmInvoice(estimateId: Long, invoice: TmInvoice, onSaved: (InvoiceEntity) -> Unit = {}) {
        if (!requireAdminPermission("save invoices")) return
        viewModelScope.launch {
            val number = invoice.options.invoiceNumber.trim()
            val existing = repository.getAllInvoicesSnapshot()
                .firstOrNull { it.estimateId == estimateId && it.invoiceNumber.equals(number, ignoreCase = true) }
            val now = System.currentTimeMillis()
            val paid = maxOf(invoice.paymentsReceived.toDouble(), existing?.amountPaid ?: 0.0)
            val total = invoice.total.toDouble()
            val entity = InvoiceEntity(
                id = existing?.id ?: UniqueIds.next(),
                estimateId = estimateId,
                invoiceNumber = number,
                issuedAt = invoice.options.issuedAtMs,
                periodStartMs = invoice.options.periodStartMs,
                laborHours = invoice.laborHours,
                laborTotal = invoice.laborTotal.toDouble(),
                materialCost = invoice.materialCost.toDouble(),
                materialTotal = invoice.materialTotal.toDouble(),
                subtotal = invoice.subtotal.toDouble(),
                taxTotal = invoice.tax.toDouble(),
                total = total,
                amountPaid = paid,
                paidAt = if (total > 0.0 && paid >= total - 0.005) (existing?.paidAt ?: now) else null,
                notes = invoice.options.notes.trim(),
                createdByName = existing?.createdByName ?: resolveCurrentUserDisplayLabel(),
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            repository.upsertInvoice(entity)
            cloudSyncCoordinator?.pushInvoiceNow(entity)
            // With nothing quoted, an invoice from the T&M builder means the job is billed Time & Materials. A quoted job
            // keeps its bid: turning it into T&M here would drop the limit on what the client can be billed.
            val est = uiState.value.allEstimateSummaries.firstOrNull { it.estimate.id == estimateId }?.estimate
            val quoted = est != null && BidGuard.hasBid(est) && repository.getLineItemsSnapshot(estimateId).isNotEmpty()
            if (est != null && !est.isTimeAndMaterials && !quoted) {
                repository.setEstimateTimeAndMaterials(estimateId, true)
                cloudSyncCoordinator?.pushJobBillingNow(estimateId)
            }
            _snackbarEvents.tryEmit(
                if (quoted) "Invoice $number ${if (existing != null) "updated" else "saved"}. The P&L keeps using this job's quoted price."
                else if (existing != null) "Invoice $number updated — P&L refreshed." else "Invoice $number saved — now counted on the P&L."
            )
            onSaved(entity)
        }
    }

    fun recordInvoicePayment(invoiceId: Long, amount: Double) {
        if (!requireAdminPermission("record payments")) return
        if (!amount.isFinite() || amount <= 0.0) return
        viewModelScope.launch {
            val inv = repository.getInvoice(invoiceId) ?: return@launch
            val now = System.currentTimeMillis()
            val paid = minOf(inv.amountPaid + amount, inv.total)
            val updated = inv.copy(
                amountPaid = paid,
                paidAt = if (paid >= inv.total - 0.005) (inv.paidAt ?: now) else inv.paidAt,
                updatedAt = now
            )
            repository.upsertInvoice(updated)
            cloudSyncCoordinator?.pushInvoiceNow(updated)
            _snackbarEvents.tryEmit(
                if (updated.isPaid) "Invoice ${inv.invoiceNumber} marked paid."
                else "Payment recorded. Balance ${EstimateCalculator.formatCurrency(updated.balanceDue)}."
            )
        }
    }

    fun markInvoicePaid(invoiceId: Long) {
        if (!requireAdminPermission("record payments")) return
        viewModelScope.launch {
            val inv = repository.getInvoice(invoiceId) ?: return@launch
            val now = System.currentTimeMillis()
            val updated = inv.copy(amountPaid = inv.total, paidAt = inv.paidAt ?: now, updatedAt = now)
            repository.upsertInvoice(updated)
            cloudSyncCoordinator?.pushInvoiceNow(updated)
            _snackbarEvents.tryEmit("Invoice ${inv.invoiceNumber} marked paid.")
        }
    }

    fun markInvoiceUnpaid(invoiceId: Long) {
        if (!requireAdminPermission("record payments")) return
        viewModelScope.launch {
            val inv = repository.getInvoice(invoiceId) ?: return@launch
            val updated = inv.copy(amountPaid = 0.0, paidAt = null, updatedAt = System.currentTimeMillis())
            repository.upsertInvoice(updated)
            cloudSyncCoordinator?.pushInvoiceNow(updated)
        }
    }

    fun deleteInvoice(invoiceId: Long) {
        if (!requireAdminPermission("delete invoices")) return
        viewModelScope.launch {
            repository.deleteInvoice(invoiceId)
            cloudSyncCoordinator?.deleteInvoiceNow(invoiceId)
            _snackbarEvents.tryEmit("Invoice deleted.")
        }
    }

    fun setJobTimeAndMaterials(estimateId: Long, value: Boolean) {
        if (!requireAdminPermission("change billing type")) return
        viewModelScope.launch {
            repository.setEstimateTimeAndMaterials(estimateId, value)
            cloudSyncCoordinator?.pushJobBillingNow(estimateId)
        }
    }

    /** Close out (lock) or reopen an estimate. Synced to other admins through the billing collection. */
    fun setEstimateClosedOut(estimateId: Long, closed: Boolean) {
        if (!requireAdminPermission(if (closed) "close out estimates" else "reopen estimates")) return
        viewModelScope.launch {
            repository.setEstimateClosedOut(estimateId, closed)
            cloudSyncCoordinator?.pushJobBillingNow(estimateId)
            _snackbarEvents.tryEmit(if (closed) "Estimate closed out and locked." else "Estimate reopened for editing.")
        }
    }

    private val _pendingProjectDetailsEstimateId = MutableStateFlow<Long?>(null)
    /** Set right after "New Estimate" so the Estimate screen opens the project details window. */
    val pendingProjectDetailsEstimateId: StateFlow<Long?> = _pendingProjectDetailsEstimateId.asStateFlow()

    fun consumePendingProjectDetails() {
        _pendingProjectDetailsEstimateId.value = null
    }

    fun setCrewCostPerHour(costPerHour: Double) {
        if (!requireAdminPermission("set crew cost")) return
        if (!costPerHour.isFinite() || costPerHour < 0.0) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.setCrewCost(costPerHour, now)
            cloudSyncCoordinator?.pushCrewCostNow(costPerHour, now)
        }
    }

    fun applyScannedReceiptToPriceBook() {
        if (_receiptSyncStatus.value is ReceiptSyncStatus.Syncing) return
        val outcome = _pendingReceipt.value ?: return
        val selected = outcome.items.filter { it.selected }
        if (selected.isEmpty()) {
            dismissReceiptReview()
            return
        }
        val stateSnapshot = uiState.value
        val companyLabel = stateSnapshot.cloudSyncState.companyName
            .ifBlank { stateSnapshot.settings.contractorCompany }
            .ifBlank { "Company" }
        val vendorLabel = outcome.vendorName.trim().ifBlank { "Supply Receipt" }
        val totalAmount = outcome.selectedTotalAmount

        viewModelScope.launch {
            _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                stageLabel = "Updating shared Price Book catalog…",
                costBasisApplied = false,
                targetJobTitle = "Company Price Book",
                amount = totalAmount,
                actionLabel = "Price Book Only"
            )
            val priceBook = repository.getPriceBookSnapshot()
            val now = System.currentTimeMillis()
            val sourceLabel = (if (outcome.isPriceList) "Price list PDF: $vendorLabel" else "Receipt: $vendorLabel") +
                if (outcome.receiptDate.isNotBlank()) " (${outcome.receiptDate})" else ""

            val usedIds = priceBook.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toMutableSet()
            val toUpsert = selected.map { item ->
                val normalizedId = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
                val existing = priceBook.firstOrNull {
                    PriceBookIdNormalizer.normalize(it.lowes_item_number) == normalizedId
                }
                val resolvedId = existing?.lowes_item_number ?: PriceBookIdNormalizer.resolveOrGenerate(
                    raw = item.lowesItemNumber,
                    seed = "${item.category}|${item.itemName}",
                    existingIds = usedIds
                )
                usedIds.add(resolvedId)
                PriceBookItemEntity(
                    lowes_item_number = resolvedId,
                    itemName = existing?.itemName ?: item.itemName,
                    category = existing?.category ?: item.category,
                    unit = existing?.unit ?: item.unit,
                    unitCost = item.unitCost,
                    // Keep the contractor's own labor; otherwise use the AI's per-unit labor estimate
                    defaultLaborHrs = existing?.defaultLaborHrs?.takeIf { it > 0.0 } ?: item.laborHoursPerUnit,
                    lastUpdated = now,
                    sourceNote = sourceLabel
                )
            }
            repository.upsertPriceBookItems(toUpsert)
            propagatePriceBookUpdatesToDrafts(toUpsert)
            if (outcome.photoPath.isNotBlank()) {
                repository.deleteReceiptPhotoFile(outcome.photoPath)
            }

            val coordinator = cloudSyncCoordinator
            val isOnline = uiState.value.priceBookSync.isOnline
            if (coordinator != null && isOnline) {
                _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                    stageLabel = "Uploading ${toUpsert.size} price update(s) to $companyLabel Firestore workspace…",
                    costBasisApplied = true,
                    targetJobTitle = "Company Price Book",
                    amount = totalAmount,
                    actionLabel = "Price Book Only"
                )
                coordinator.pushPriceBookAndLineItemsNow(updatedPriceBookItems = toUpsert)
                    .onSuccess {
                        _receiptSyncStatus.value = ReceiptSyncStatus.SyncedToCloud(
                            companyName = companyLabel,
                            targetJobTitle = "Company Price Book",
                            vendorName = vendorLabel,
                            amount = totalAmount,
                            priceBookUpdatedCount = toUpsert.size,
                            appliedToCostBasis = false,
                            addedToEstimateQuote = false,
                            syncedAtMs = System.currentTimeMillis()
                        )
                        _snackbarEvents.tryEmit("Synced ${toUpsert.size} item(s) to $companyLabel Price Book ($vendorLabel).")
                    }
                    .onFailure { err ->
                        _receiptSyncStatus.value = ReceiptSyncStatus.SyncError(
                            message = err.localizedMessage ?: "Price Book updated locally; cloud sync will retry automatically.",
                            targetJobTitle = "Company Price Book",
                            vendorName = vendorLabel,
                            amount = totalAmount,
                            appliedToCostBasis = false
                        )
                    }
            } else {
                _receiptSyncStatus.value = ReceiptSyncStatus.SavedOffline(
                    companyName = companyLabel,
                    targetJobTitle = "Company Price Book",
                    vendorName = vendorLabel,
                    amount = totalAmount,
                    priceBookUpdatedCount = toUpsert.size,
                    appliedToCostBasis = false,
                    addedToEstimateQuote = false
                )
                _snackbarEvents.tryEmit("Saved ${toUpsert.size} item(s) to local Price Book — queued for cloud sync.")
            }
        }
    }

    fun applyScannedReceiptToEstimateAndPriceBook() {
        if (_receiptSyncStatus.value is ReceiptSyncStatus.Syncing) return
        val outcome = _pendingReceipt.value ?: return
        val selected = outcome.items.filter { it.selected }
        if (selected.isEmpty()) {
            dismissReceiptReview()
            return
        }
        val activeEst = uiState.value.activeEstimate
        if (activeEst == null) {
            applyScannedReceiptToPriceBook()
            return
        }
        if (isQuoteLocked(activeEst.id)) return
        val stateSnapshot = uiState.value
        val companyLabel = stateSnapshot.cloudSyncState.companyName
            .ifBlank { stateSnapshot.settings.contractorCompany }
            .ifBlank { "Company" }
        val targetJobTitle = activeEst.projectTitle.ifBlank { "Estimate #${activeEst.id}" }
        val vendorLabel = outcome.vendorName.trim().ifBlank { "Supply Receipt" }
        val totalAmount = outcome.selectedTotalAmount

        viewModelScope.launch {
            _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                stageLabel = "Adding items to estimate & updating shared Price Book…",
                costBasisApplied = false,
                targetJobTitle = targetJobTitle,
                amount = totalAmount,
                actionLabel = "Add to Estimate"
            )
            val priceBook = repository.getPriceBookSnapshot()
            val now = System.currentTimeMillis()
            val sourceLabel = (if (outcome.isPriceList) "Price list PDF: $vendorLabel" else "Receipt: $vendorLabel") +
                if (outcome.receiptDate.isNotBlank()) " (${outcome.receiptDate})" else ""

            val usedIds = priceBook.map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }.toMutableSet()
            val resolvedPairs = selected.map { item ->
                val normalizedId = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
                val existing = priceBook.firstOrNull {
                    PriceBookIdNormalizer.normalize(it.lowes_item_number) == normalizedId
                }
                val resolvedId = existing?.lowes_item_number ?: PriceBookIdNormalizer.resolveOrGenerate(
                    raw = item.lowesItemNumber,
                    seed = "${item.category}|${item.itemName}",
                    existingIds = usedIds
                )
                usedIds.add(resolvedId)
                val pbEntity = PriceBookItemEntity(
                    lowes_item_number = resolvedId,
                    itemName = existing?.itemName ?: item.itemName,
                    category = existing?.category ?: item.category,
                    unit = existing?.unit ?: item.unit,
                    unitCost = item.unitCost,
                    // Keep the contractor's own labor; otherwise use the AI's per-unit labor estimate
                    defaultLaborHrs = existing?.defaultLaborHrs?.takeIf { it > 0.0 } ?: item.laborHoursPerUnit,
                    lastUpdated = now,
                    sourceNote = sourceLabel
                )
                Triple(item, existing, pbEntity)
            }
            val toUpsert = resolvedPairs.map { it.third }
            repository.upsertPriceBookItems(toUpsert)

            val existingLines = repository.getLineItemsSnapshot(activeEst.id)
            val existingIdsBefore = existingLines.map { it.id }.toSet()
            var nextOrder = (existingLines.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val newLines = resolvedPairs.map { (item, existingPb, pbEntity) ->
                val qty = item.qty.coerceAtLeast(1.0)
                val unit = (existingPb?.unit ?: item.unit).ifBlank { "each" }
                val category = (existingPb?.category ?: item.category).ifBlank { "General" }
                val laborPerUnit = pbEntity.defaultLaborHrs
                EstimateLineItemEntity(
                    estimateId = activeEst.id,
                    category = category,
                    itemName = item.itemName,
                    qty = qty,
                    unit = unit,
                    wastePct = ConstructionCategories.defaultWastePct(category, unit, item.itemName),
                    unitMaterialCost = item.unitCost.coerceAtLeast(0.0),
                    laborHours = (laborPerUnit * qty).coerceAtLeast(0.0),
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = false,
                    verificationNote = "",
                    matchedSkuCode = pbEntity.lowes_item_number,
                    sortOrder = nextOrder++
                )
            }
            repository.addLineItems(newLines)
            repository.touchEstimateAttribution(
                estimateId = activeEst.id,
                updatedByName = resolveCurrentUserDisplayLabel(),
                updatedByUid = resolveCurrentActorUid()
            )
            val persistedNewLines = repository.getLineItemsSnapshot(activeEst.id)
                .filter { it.id !in existingIdsBefore }
            if (outcome.photoPath.isNotBlank()) {
                repository.deleteReceiptPhotoFile(outcome.photoPath)
            }

            val coordinator = cloudSyncCoordinator
            val isOnline = uiState.value.priceBookSync.isOnline
            if (coordinator != null && isOnline) {
                _receiptSyncStatus.value = ReceiptSyncStatus.Syncing(
                    stageLabel = "Uploading estimate items & prices to $companyLabel Firestore workspace…",
                    costBasisApplied = true,
                    targetJobTitle = targetJobTitle,
                    amount = totalAmount,
                    actionLabel = "Add to Estimate"
                )
                coordinator.pushPriceBookAndLineItemsNow(
                    updatedPriceBookItems = toUpsert,
                    addedLineItems = persistedNewLines
                )
                    .onSuccess {
                        _receiptSyncStatus.value = ReceiptSyncStatus.SyncedToCloud(
                            companyName = companyLabel,
                            targetJobTitle = targetJobTitle,
                            vendorName = vendorLabel,
                            amount = totalAmount,
                            priceBookUpdatedCount = toUpsert.size,
                            appliedToCostBasis = false,
                            addedToEstimateQuote = true,
                            syncedAtMs = System.currentTimeMillis()
                        )
                        _snackbarEvents.tryEmit(
                            "Added ${newLines.size} receipt item(s) to estimate & synced $companyLabel workspace."
                        )
                    }
                    .onFailure { err ->
                        _receiptSyncStatus.value = ReceiptSyncStatus.SyncError(
                            message = err.localizedMessage ?: "Items added to estimate locally; cloud sync will retry automatically.",
                            targetJobTitle = targetJobTitle,
                            vendorName = vendorLabel,
                            amount = totalAmount,
                            appliedToCostBasis = false
                        )
                    }
            } else {
                _receiptSyncStatus.value = ReceiptSyncStatus.SavedOffline(
                    companyName = companyLabel,
                    targetJobTitle = targetJobTitle,
                    vendorName = vendorLabel,
                    amount = totalAmount,
                    priceBookUpdatedCount = toUpsert.size,
                    appliedToCostBasis = false,
                    addedToEstimateQuote = true
                )
                _snackbarEvents.tryEmit(
                    "Added ${newLines.size} receipt item(s) to estimate locally — queued for cloud sync."
                )
            }
        }
    }

    fun dismissReceiptReview() {
        val currentStatus = _receiptSyncStatus.value
        val unusedPath = if (currentStatus is ReceiptSyncStatus.Ready) {
            _pendingReceipt.value?.photoPath.orEmpty()
        } else {
            ""
        }
        _pendingReceipt.value = null
        _receiptSyncStatus.value = ReceiptSyncStatus.Ready
        if (unusedPath.isNotBlank()) {
            viewModelScope.launch {
                repository.deleteReceiptPhotoFile(unusedPath)
            }
        }
    }

    fun dismissReceiptError() {
        _receiptScanAiState.value = AiTaskState.Idle
    }

    // --- Camera QR & Barcode Material Scanner ---

    fun openBarcodeScanner(destination: BarcodeScanDestination = BarcodeScanDestination.ESTIMATE_PREFERRED) {
        _barcodeDestination.value = destination
        _barcodeLookupAiState.value = AiTaskState.Idle
        _barcodeLookupSources.value = emptyList()
        _pendingBarcodeScan.value = null
        _isBarcodeScannerOpen.value = true
    }

    fun closeBarcodeScanner() {
        _isBarcodeScannerOpen.value = false
    }

    fun onBarcodeScanned(rawValue: String, formatLabel: String) {
        val cleaned = rawValue.trim()
        if (cleaned.isEmpty()) return
        _isBarcodeScannerOpen.value = false
        _barcodeLookupAiState.value = AiTaskState.Idle
        _barcodeLookupSources.value = emptyList()

        viewModelScope.launch {
            val priceBook = repository.getPriceBookSnapshot()
            val draft = BarcodeMaterialParser.buildDraftFromScan(
                rawValue = cleaned,
                formatLabel = formatLabel,
                priceBook = priceBook,
                destinationHint = _barcodeDestination.value
            )
            _pendingBarcodeScan.value = draft
            if (draft.matchedExistingItemId != null) {
                val badge = PriceBookIdNormalizer.displayBadge(draft.matchedExistingItemId)
                _snackbarEvents.tryEmit("Matched Price Book $badge.")
            }
        }
    }

    fun lookupPendingBarcodeOnline(currentDraft: BarcodeScanDraft) {
        if (!uiState.value.priceBookSync.isOnline) {
            _barcodeLookupAiState.value = AiTaskState.Error(
                "You're offline. Enter the material name and price below, or look it up once back online."
            )
            return
        }
        if (_barcodeLookupAiState.value is AiTaskState.Loading) return

        viewModelScope.launch {
            _barcodeLookupAiState.value = AiTaskState.Loading("Identifying product & retail price…")
            try {
                val result = aiService.identifyMaterialFromBarcode(
                    rawCode = currentDraft.rawCode,
                    formatLabel = currentDraft.formatLabel,
                    lowesItemHint = currentDraft.lowesItemNumber,
                    nameHint = currentDraft.itemName
                )
                val normalizedCategory = BarcodeMaterialParser.normalizeCategory(result.category, result.itemName)
                val normalizedUnit = BarcodeMaterialParser.normalizeUnit(result.unit, result.itemName, normalizedCategory)
                val resolvedItemNumber = when {
                    result.lowesItemNumber.isNotBlank() &&
                        (currentDraft.lowesItemNumber.isBlank() || PriceBookIdNormalizer.isCustomId(currentDraft.lowesItemNumber)) ->
                        result.lowesItemNumber
                    else -> currentDraft.lowesItemNumber.ifBlank { result.lowesItemNumber }
                }
                val updatedDraft = currentDraft.copy(
                    lowesItemNumber = resolvedItemNumber,
                    itemName = result.itemName,
                    category = normalizedCategory,
                    unit = normalizedUnit,
                    unitCost = if (result.unitCost > 0.0) result.unitCost else currentDraft.unitCost,
                    defaultLaborHrs = if (result.defaultLaborHrs > 0.0) result.defaultLaborHrs else currentDraft.defaultLaborHrs,
                    sourceHint = BarcodeMaterialParser.buildSourceNote(
                        rawCode = currentDraft.rawCode,
                        formatLabel = currentDraft.formatLabel,
                        aiSpec = result.standardSpec
                    ),
                    aiLookupApplied = true
                )
                _pendingBarcodeScan.value = updatedDraft
                _barcodeLookupSources.value = result.sources
                _barcodeLookupAiState.value = AiTaskState.Idle
                _snackbarEvents.tryEmit("Identified \"${result.itemName}\".")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Barcode online lookup error", e)
                _barcodeLookupAiState.value = AiTaskState.Error(
                    e.message ?: "Could not identify that barcode online."
                )
            }
        }
    }

    fun dismissBarcodeLookupError() {
        _barcodeLookupAiState.value = AiTaskState.Idle
    }

    fun dismissPendingBarcodeScan() {
        _pendingBarcodeScan.value = null
        _barcodeLookupAiState.value = AiTaskState.Idle
        _barcodeLookupSources.value = emptyList()
    }

    fun applyScannedBarcodeToPriceBook(draft: BarcodeScanDraft, scanAnother: Boolean = false) {
        viewModelScope.launch {
            val savedItem = upsertScannedDraftIntoPriceBook(draft)
            _pendingBarcodeScan.value = null
            _barcodeLookupAiState.value = AiTaskState.Idle
            _barcodeLookupSources.value = emptyList()
            _snackbarEvents.tryEmit("Saved ${savedItem.itemName} (${savedItem.displayBadge}) to Price Book.")
            if (scanAnother) {
                _isBarcodeScannerOpen.value = true
            }
        }
    }

    fun applyScannedBarcodeToEstimateAndPriceBook(draft: BarcodeScanDraft, scanAnother: Boolean = false) {
        val activeEst = uiState.value.activeEstimate
        if (activeEst == null) {
            applyScannedBarcodeToPriceBook(draft, scanAnother)
            return
        }
        if (isQuoteLocked(activeEst.id)) return
        viewModelScope.launch {
            val savedItem = upsertScannedDraftIntoPriceBook(draft)
            val qty = draft.qty.coerceAtLeast(1.0)
            val existingLines = repository.getLineItemsSnapshot(activeEst.id)
            val nextOrder = (existingLines.maxOfOrNull { it.sortOrder } ?: -1) + 1

            repository.addLineItem(
                EstimateLineItemEntity(
                    estimateId = activeEst.id,
                    category = savedItem.category,
                    itemName = savedItem.itemName,
                    qty = qty,
                    unit = savedItem.unit,
                    wastePct = ConstructionCategories.defaultWastePct(
                        savedItem.category,
                        savedItem.unit,
                        savedItem.itemName
                    ),
                    unitMaterialCost = savedItem.unitCost,
                    laborHours = (savedItem.defaultLaborHrs * qty).coerceAtLeast(0.0),
                    confidence = ConfidenceLevel.HIGH.wireValue,
                    needsVerification = savedItem.unitCost <= 0.0,
                    verificationNote = if (savedItem.unitCost <= 0.0) {
                        "Confirm unit price for scanned item ${savedItem.displayBadge}."
                    } else "",
                    matchedSkuCode = savedItem.lowes_item_number,
                    sortOrder = nextOrder
                )
            )
            repository.touchEstimateAttribution(
                estimateId = activeEst.id,
                updatedByName = resolveCurrentUserDisplayLabel(),
                updatedByUid = resolveCurrentActorUid()
            )

            _pendingBarcodeScan.value = null
            _barcodeLookupAiState.value = AiTaskState.Idle
            _barcodeLookupSources.value = emptyList()
            _snackbarEvents.tryEmit(
                "Added ${EstimateCalculator.formatDecimal(qty)} ${savedItem.unit} of ${savedItem.itemName} to estimate & Price Book."
            )
            if (scanAnother) {
                _isBarcodeScannerOpen.value = true
            }
        }
    }

    private suspend fun upsertScannedDraftIntoPriceBook(draft: BarcodeScanDraft): PriceBookItemEntity {
        val existingIds = repository.getPriceBookSnapshot()
            .map { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
            .toSet()
        val finalItemNumber = PriceBookIdNormalizer.resolveOrGenerate(
            raw = draft.lowesItemNumber.ifBlank { draft.rawCode },
            seed = "${draft.category}|${draft.itemName}|${draft.rawCode}",
            existingIds = existingIds
        )
        val finalName = draft.itemName.trim().ifBlank { "Scanned Material ($finalItemNumber)" }
        val finalCategory = draft.category.trim().ifBlank { "General" }
        val finalUnit = draft.unit.trim().ifBlank { "each" }
        val sourceNote = draft.sourceHint.ifBlank {
            BarcodeMaterialParser.buildSourceNote(draft.rawCode, draft.formatLabel)
        }
        val item = PriceBookItemEntity(
            lowes_item_number = finalItemNumber,
            itemName = finalName,
            category = finalCategory,
            unit = finalUnit,
            unitCost = draft.unitCost.coerceAtLeast(0.0),
            defaultLaborHrs = draft.defaultLaborHrs.coerceAtLeast(0.0),
            lastUpdated = System.currentTimeMillis(),
            sourceNote = sourceNote
        )
        repository.upsertPriceBookItem(item)
        propagatePriceBookUpdatesToDrafts(listOf(item))
        return item
    }

    // --- Tab 3: Global Settings, AI Proposal Scope Writer & Exports ---

    /**
     * AI Proposal Scope Writer: rewrites the job into a client-ready Scope of Work (prices unchanged).
     * Reads the estimate and its line items fresh from the database, so it can run right after the
     * AI adds or updates lines ([estimateId] defaults to the open estimate).
     */
    fun generateDetailedProposalScope(estimateId: Long? = null, extraNotes: String? = null, onWritten: (String) -> Unit = {}) {
        val state = uiState.value
        val targetId = estimateId ?: state.activeEstimate?.id ?: return
        // Written from the contractor's notes (not the line items) so the scope never turns into a parts list
        val moreNotes = (extraNotes ?: jobNotesForAi(targetId, includeScopeNotes = false)).trim()

        viewModelScope.launch {
            val current = repository.getAllEstimatesSnapshot().firstOrNull { it.id == targetId } ?: return@launch
            val lineItems = repository.getLineItemsSnapshot(targetId)
            if (current.scopeNotes.isBlank() && moreNotes.isBlank()) {
                _proposalScopeAiState.value = AiTaskState.Error(
                    "Add scope notes (tap the job name) or site notes first — the scope is written from your notes."
                )
                return@launch
            }
            _proposalScopeAiState.value = AiTaskState.Loading("Preparing scope details for Gemini…")
            try {
                val draft = aiService.arrangeDetailedProposalScope(
                    estimate = current,
                    lineItems = lineItems,
                    totalLaborHours = lineItems.sumOf { it.laborHours.coerceAtLeast(0.0) },
                    emergencyMultiplier = current.ratesFor(state.settings).safeEmergencyMultiplier,
                    contractorCompany = state.settings.contractorCompany,
                    extraNotes = moreNotes,
                    onProgress = { status -> _proposalScopeAiState.value = AiTaskState.Loading(status) }
                )
                val formatted = draft.toFormattedNarrative()
                if (formatted.isBlank()) {
                    _proposalScopeAiState.value = AiTaskState.Error("Gemini returned an empty scope narrative. Please retry.")
                    return@launch
                }

                val isGenericTitle = current.projectTitle.isBlank() ||
                    current.projectTitle.equals("New Field Walkthrough", ignoreCase = true) ||
                    current.projectTitle.equals("Untitled Estimate", ignoreCase = true)

                val updatedTitle = if (isGenericTitle && draft.polishedProjectTitle.isNotBlank()) {
                    draft.polishedProjectTitle
                } else {
                    current.projectTitle
                }

                // Re-read so edits made while the AI was writing aren't overwritten
                val latest = repository.getAllEstimatesSnapshot().firstOrNull { it.id == targetId } ?: current
                repository.updateEstimate(
                    latest.copy(
                        projectTitle = updatedTitle,
                        // Fingerprint of the items the scope was written from, so later edits show "out of date"
                        proposalScopeNarrative = com.example.domain.ScopeFreshness.stamp(formatted, lineItems),
                        lastUpdatedByName = resolveCurrentUserDisplayLabel(),
                        lastUpdatedByUid = resolveCurrentActorUid()
                    )
                )
                _proposalScopeAiState.value = AiTaskState.Idle
                onWritten(formatted)
                _snackbarEvents.tryEmit("Client-ready scope of work rewritten for the proposal.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Proposal scope arrangement error", e)
                _proposalScopeAiState.value = AiTaskState.Error(
                    e.message ?: "Failed to arrange detailed proposal scope."
                )
            }
        }
    }

    fun updateProposalScopeNarrative(narrative: String) {
        if (!requireAdminPermission("edit the proposal scope")) return
        val current = uiState.value.activeEstimate ?: return
        if (isQuoteLocked(current.id)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            // Saving by hand counts as reviewing the scope against the current line items
            val items = repository.getLineItemsSnapshot(current.id)
            repository.updateEstimate(
                current.copy(
                    proposalScopeNarrative = com.example.domain.ScopeFreshness.stamp(narrative.trim(), items),
                    lastUpdatedByName = actorName,
                    lastUpdatedByUid = actorUid
                )
            )
            _snackbarEvents.tryEmit("Updated proposal scope.")
        }
    }

    fun clearProposalScopeNarrative() {
        if (!requireAdminPermission("clear proposal scope")) return
        val current = uiState.value.activeEstimate ?: return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.updateEstimate(
                current.copy(
                    proposalScopeNarrative = "",
                    lastUpdatedByName = actorName,
                    lastUpdatedByUid = actorUid
                )
            )
            _snackbarEvents.tryEmit("Cleared detailed proposal scope.")
        }
    }

    fun dismissProposalScopeError() {
        _proposalScopeAiState.value = AiTaskState.Idle
    }

    fun updateSettings(settings: GlobalSettings) {
        if (!requireAdminPermission("update company rates and settings")) return
        viewModelScope.launch {
            repository.updateSettings(settings)
        }
    }

    fun saveBusinessProfile(
        businessName: String,
        phone: String,
        email: String,
        address: String,
        city: String,
        state: String,
        zipCode: String,
        licensesRaw: String,
        website: String
    ) {
        if (!requireAdminPermission("update business profile")) return
        viewModelScope.launch {
            val currentSettings = uiState.value.settings
            val previousZip = currentSettings.cleanZipCode
            val parsedLicenses = GlobalSettings.parseLicenseInput(licensesRaw)
            val updated = currentSettings.copy(
                contractorCompany = businessName.trim().ifBlank { currentSettings.contractorCompany },
                contractorPhone = phone.trim(),
                contractorEmail = email.trim(),
                contractorAddress = address.trim(),
                contractorCity = city.trim(),
                contractorState = state.trim(),
                contractorZip = zipCode.trim(),
                contractorLicenses = parsedLicenses,
                contractorWebsite = website.trim()
            )
            repository.updateSettings(updated)
            _snackbarEvents.tryEmit("Business Info saved & synced to company workspace.")

            // If ZIP changed and GPS isn't active, refresh Hub Weather automatically for the new ZIP
            val newZip = updated.cleanZipCode
            val hasGps = weatherService?.hasCoarseLocationPermission() == true
            if (newZip.isNotBlank() && newZip != previousZip && !hasGps && lastHubManualLocationQuery.isNullOrBlank()) {
                val weatherTarget = resolveBusinessWeatherFallback(updated)
                if (weatherTarget != null && uiState.value.priceBookSync.isOnline) {
                    refreshHubWeatherForManualLocation(
                        query = weatherTarget,
                        forceRefresh = true,
                        rememberAsManualOverride = false
                    )
                }
            }
        }
    }

    fun saveCompanyLogo(uri: Uri, tempFileToDelete: File? = null) {
        if (!requireAdminPermission("update company branding")) {
            runCatching { tempFileToDelete?.delete() }
            return
        }
        viewModelScope.launch {
            try {
                val currentSettings = uiState.value.settings
                val imported = repository.importCompanyLogoFromUri(
                    uri = uri,
                    previousPath = currentSettings.contractorLogoPath
                )
                if (imported != null) {
                    repository.updateSettings(
                        currentSettings.copy(
                            contractorLogoPath = imported.localPath,
                            contractorLogoDataUrl = imported.dataUrl
                        )
                    )
                    _snackbarEvents.tryEmit("Company logo saved & synced to proposals and PDFs.")
                } else {
                    _snackbarEvents.tryEmit("Could not process the selected logo image.")
                }
            } finally {
                runCatching { tempFileToDelete?.delete() }
            }
        }
    }

    fun removeCompanyLogo() {
        if (!requireAdminPermission("remove company logo")) return
        viewModelScope.launch {
            val currentSettings = uiState.value.settings
            if (currentSettings.contractorLogoPath.isNotBlank() || currentSettings.contractorLogoDataUrl.isNotBlank()) {
                if (currentSettings.contractorLogoPath.isNotBlank()) {
                    repository.deleteCompanyLogoFile(currentSettings.contractorLogoPath)
                }
                repository.updateSettings(
                    currentSettings.copy(
                        contractorLogoPath = "",
                        contractorLogoDataUrl = ""
                    )
                )
                _snackbarEvents.tryEmit("Removed company logo.")
            }
        }
    }

    fun toggleLineItemProposalVisibility(item: EstimateLineItemEntity) {
        viewModelScope.launch {
            repository.setLineItemHiddenInProposal(
                itemId = item.id,
                hidden = !item.hiddenInClientProposal
            )
        }
    }

    fun setAllLineItemsProposalVisibility(hidden: Boolean) {
        if (!requireAdminPermission("change proposal visibility")) return
        val current = uiState.value.activeEstimate ?: return
        viewModelScope.launch {
            repository.setAllLineItemsHiddenInProposal(
                estimateId = current.id,
                hidden = hidden
            )
            _snackbarEvents.tryEmit(
                if (hidden) {
                    "Hidden all detailed items from client proposal (rolled into grouped categories)."
                } else {
                    "Showing all detailed items on client proposal."
                }
            )
        }
    }

    fun buildActiveProposalCsv(): String? {
        val state = uiState.value
        val est = state.activeEstimate ?: return null
        return ProposalExporter.buildCsv(
            estimate = est,
            calculation = state.calculation,
            settings = state.quoteSettings,
            groupedView = state.proposalGroupedView,
            changeOrdersSummary = state.changeOrdersSummary
        )
    }

    // --- Mid-Job Change Orders ---

    fun createChangeOrder(
        estimateId: Long,
        title: String,
        reasonNote: String,
        items: List<ChangeOrderItem>,
        initialStatus: ChangeOrderStatus = ChangeOrderStatus.PENDING_APPROVAL,
        photoIds: List<String> = emptyList(),
        onSaved: (ChangeOrderEntity) -> Unit = {}
    ) {
        if (isClosedOutLocked(estimateId)) return
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            _snackbarEvents.tryEmit("Enter a title for this Change Order.")
            return
        }
        val isAdmin = uiState.value.cloudSyncState.isAdmin
        val effectiveStatus = if (isAdmin) initialStatus else ChangeOrderStatus.PENDING_APPROVAL
        val cleanItems = items.filter { it.itemName.isNotBlank() }
        val cleanReason = reasonNote.trim()
        val cleanPhotoIds = photoIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)

        if (effectiveStatus == ChangeOrderStatus.APPROVED && cleanItems.isEmpty()) {
            _snackbarEvents.tryEmit("Add at least one item before approving a Change Order.")
            return
        }
        if (isAdmin && cleanItems.isEmpty() && cleanReason.isBlank()) {
            _snackbarEvents.tryEmit("Add at least one Price Book/custom item or field reason.")
            return
        }
        if (!isAdmin && cleanReason.isBlank() && cleanItems.isEmpty() && cleanPhotoIds.isEmpty()) {
            _snackbarEvents.tryEmit("Add a description/reason, photo, or item to submit your Change Order Request.")
            return
        }
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            val existing = repository.getChangeOrdersForEstimate(estimateId)
            val coNumber = ChangeOrderCalculator.nextCoNumber(existing)
            val now = System.currentTimeMillis()
            val saved = repository.addChangeOrder(
                ChangeOrderEntity(
                    estimateId = estimateId,
                    coNumber = coNumber,
                    title = cleanTitle,
                    reasonNote = cleanReason,
                    status = effectiveStatus.wireValue,
                    itemsJson = ChangeOrderItem.encodeListToJson(cleanItems),
                    photoIdsJson = ChangeOrderEntity.encodePhotoIdsJson(cleanPhotoIds),
                    createdBy = actorName,
                    createdByUid = actorUid,
                    createdAt = now,
                    approvedAt = if (effectiveStatus == ChangeOrderStatus.APPROVED) now else null,
                    updatedAt = now
                )
            )
            repository.touchEstimateAttribution(estimateId, actorName, actorUid)
            cloudSyncCoordinator?.pushChangeOrderNow(saved)
            onSaved(saved)
            val msg = when {
                effectiveStatus == ChangeOrderStatus.APPROVED ->
                    "$coNumber approved — added ${cleanItems.size} item(s) to Shopping List, Revised Total & P&L."
                !isAdmin ->
                    "Submitted $coNumber Change Order Request for Admin review."
                else ->
                    "Created $coNumber as Pending Approval (original bid unchanged until approved)."
            }
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun updateChangeOrder(
        changeOrder: ChangeOrderEntity,
        title: String,
        reasonNote: String,
        items: List<ChangeOrderItem>,
        status: ChangeOrderStatus,
        photoIds: List<String> = changeOrder.photoIds()
    ) {
        if (isClosedOutLocked(changeOrder.estimateId)) return
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            _snackbarEvents.tryEmit("Change Order title cannot be blank.")
            return
        }
        val isAdmin = uiState.value.cloudSyncState.isAdmin
        val actorUid = resolveCurrentActorUid()
        if (!isAdmin) {
            if (!changeOrder.isPendingApproval || changeOrder.createdByUid != actorUid) {
                _snackbarEvents.tryEmit("Admin permission required to edit or approve this Change Order.")
                return
            }
        }
        val effectiveStatus = if (isAdmin) status else ChangeOrderStatus.PENDING_APPROVAL
        val cleanItems = items.filter { it.itemName.isNotBlank() }
        val cleanPhotoIds = photoIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
        if (effectiveStatus == ChangeOrderStatus.APPROVED && cleanItems.isEmpty()) {
            _snackbarEvents.tryEmit("Add at least one item before approving ${changeOrder.coNumber}.")
            return
        }
        val actorName = resolveCurrentUserDisplayLabel()
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = changeOrder.copy(
                title = cleanTitle,
                reasonNote = reasonNote.trim(),
                status = effectiveStatus.wireValue,
                itemsJson = ChangeOrderItem.encodeListToJson(cleanItems),
                photoIdsJson = ChangeOrderEntity.encodePhotoIdsJson(cleanPhotoIds),
                approvedAt = when {
                    effectiveStatus == ChangeOrderStatus.APPROVED -> changeOrder.approvedAt ?: now
                    else -> null
                },
                updatedAt = now
            )
            repository.updateChangeOrder(updated)
            repository.touchEstimateAttribution(updated.estimateId, actorName, actorUid)
            cloudSyncCoordinator?.pushChangeOrderNow(updated)
            val msg = if (effectiveStatus == ChangeOrderStatus.APPROVED) {
                "${updated.coNumber} approved & executed — ${cleanItems.size} item(s) rolled into Shopping List, Revised Total & P&L."
            } else {
                "Updated ${updated.coNumber} (${effectiveStatus.label})."
            }
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun toggleChangeOrderStatus(
        changeOrder: ChangeOrderEntity,
        newStatus: ChangeOrderStatus
    ) {
        if (!requireAdminPermission("approve or change Change Order status")) return
        if (changeOrder.statusEnum() == newStatus) return
        if (isClosedOutLocked(changeOrder.estimateId)) return
        if (newStatus == ChangeOrderStatus.APPROVED && changeOrder.parsedItems().isEmpty()) {
            _snackbarEvents.tryEmit("Review ${changeOrder.coNumber} and add priced items before approving.")
            return
        }
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            if (newStatus == ChangeOrderStatus.APPROVED) {
                // Approving locks in the hours clocked onto it so far
                val hours = ChangeOrderClock.hours(changeOrder, laborEntries.value, System.currentTimeMillis())
                val items = ChangeOrderClock.withClockedLabor(changeOrder.parsedItems(), hours)
                repository.updateChangeOrder(changeOrder.copy(itemsJson = ChangeOrderItem.encodeListToJson(items)))
            }
            val updated = repository.setChangeOrderStatus(changeOrder.id, newStatus) ?: return@launch
            repository.touchEstimateAttribution(updated.estimateId, actorName, actorUid)
            cloudSyncCoordinator?.pushChangeOrderNow(updated)
            val itemCount = updated.parsedItems().size
            val msg = if (newStatus == ChangeOrderStatus.APPROVED) {
                "${updated.coNumber} Approved — $itemCount item(s) rolled into Material Shopping List, Revised Contract Total & P&L."
            } else if (newStatus == ChangeOrderStatus.DECLINED) {
                "${updated.coNumber} declined. The crew will see it's a no."
            } else {
                "${updated.coNumber} moved to Pending Approval — removed from active totals & Shopping List."
            }
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun deleteChangeOrder(changeOrder: ChangeOrderEntity) {
        if (!requireAdminPermission("delete Change Orders")) return
        if (isClosedOutLocked(changeOrder.estimateId)) return
        val actorName = resolveCurrentUserDisplayLabel()
        val actorUid = resolveCurrentActorUid()
        viewModelScope.launch {
            repository.deleteChangeOrder(changeOrder.id)
            repository.touchEstimateAttribution(changeOrder.estimateId, actorName, actorUid)
            cloudSyncCoordinator?.deleteChangeOrderNow(changeOrder)
            _snackbarEvents.tryEmit("Deleted ${changeOrder.coNumber}.")
        }
    }

    private val _backup = MutableStateFlow<BackupState>(BackupState.Ready)
    val backup: StateFlow<BackupState> = _backup.asStateFlow()
    private var backupJob: Job? = null
    val lastBackupMs: Long get() = repository.backupHistory.lastMs
    val lastBackupFolder: String get() = repository.backupHistory.lastFolder

    /** [folder] = straight into a folder, such as a hard drive. Otherwise [to] is one zip file. */
    fun startBackup(to: Uri, folder: Boolean) {
        if (!requireAdminPermission("back up the company's records") || backupJob?.isActive == true) return
        _backup.value = BackupState.Working(0, 0)
        backupJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            try {
                val sync = cloudSyncStateFlow.value
                val warnings = mutableListOf<String>()
                if (cloudSyncCoordinator != null && sync.status != com.example.data.CloudSyncStatus.SYNCED) {
                    warnings += "The phone wasn't done syncing, so the newest changes from other phones may not be here."
                }
                val punches = if (cloudSyncRepository == null || companyId.isNullOrBlank()) sync.clockPunches
                else cloudSyncRepository.fetchAllClockPunches(companyId) ?: sync.clockPunches.also {
                    warnings += "The full list of clock-in locations couldn't be reached. Only the latest ones may be here."
                }
                val data = repository.backupData().copy(punches = punches, financials = sync.financialRecords, team = sync.teamMembers)
                val result = withContext(Dispatchers.IO) {
                    (if (folder) repository.openBackupFolder(to) else repository.openBackupZip(to)).use { sink ->
                        com.example.data.BackupWriter(repository::copyDatabase).write(data, sink, now, warnings) { done, total ->
                            _backup.value = BackupState.Working(done, total)
                        }
                    }
                }
                repository.backupHistory.lastMs = now
                if (folder) repository.backupHistory.lastFolder = to.toString()
                _backup.value = BackupState.Done(result, folder)
            } catch (e: Exception) {
                if (!folder) withContext(NonCancellable + Dispatchers.IO) { repository.deleteUnfinishedZip(to) }
                if (e is CancellationException) {
                    _backup.value = BackupState.Ready
                    throw e
                }
                Log.w("JobBackup", "Backup stopped", e)
                _backup.value = BackupState.Failed(folder, e.message.orEmpty())
            }
        }
    }

    fun stopBackup() { backupJob?.cancel() }

    fun clearBackupResult() { if (backupJob?.isActive != true) _backup.value = BackupState.Ready }

    fun notifyMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    private suspend fun propagatePriceBookUpdatesToDrafts(updatedBookItems: List<PriceBookItemEntity>) =
        repository.applyPriceBookUpdatesToDrafts(updatedBookItems)

    private fun computePriceBookSyncSummary(
        priceBook: List<PriceBookItemEntity>,
        oldOnQuote: Int,
        priceLookupAiState: AiTaskState,
        receiptScanAiState: AiTaskState,
        pendingReceiptReview: ReceiptScanOutcome?,
        isOnline: Boolean
    ): PriceBookSyncSummary {
        val totalSkus = priceBook.size
        val lastUpdatedMs = priceBook.maxOfOrNull { it.lastUpdated }
        val isActivelySyncing = priceLookupAiState is AiTaskState.Loading ||
            receiptScanAiState is AiTaskState.Loading

        return when {
            isActivelySyncing -> {
                val activeMsg = (priceLookupAiState as? AiTaskState.Loading)?.statusMessage
                    ?: (receiptScanAiState as? AiTaskState.Loading)?.statusMessage
                    ?: "Updating local Price Book…"
                PriceBookSyncSummary(
                    state = PriceBookSyncState.PENDING,
                    label = if (priceLookupAiState is AiTaskState.Loading) "Looking up prices" else "Pending",
                    detail = activeMsg,
                    isOnline = isOnline,
                    isActivelySyncing = true,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
            pendingReceiptReview != null -> {
                PriceBookSyncSummary(
                    state = PriceBookSyncState.PENDING,
                    label = "Pending",
                    detail = "${pendingReceiptReview.items.size} scanned receipt item(s) awaiting confirmation • $totalSkus items offline",
                    isOnline = isOnline,
                    isActivelySyncing = false,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
            !isOnline && oldOnQuote > 0 -> {
                PriceBookSyncSummary(
                    state = PriceBookSyncState.PENDING,
                    label = "Pending (Offline)",
                    detail = "Offline — $oldOnQuote item(s) on this quote waiting for signal • $totalSkus items cached locally",
                    isOnline = false,
                    isActivelySyncing = false,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
            priceLookupAiState is AiTaskState.Error -> {
                PriceBookSyncSummary(
                    state = PriceBookSyncState.NEEDS_REFRESH,
                    label = "Refresh Needed",
                    detail = "Last price refresh failed — tap Refresh to retry • $totalSkus items available offline",
                    isOnline = isOnline,
                    isActivelySyncing = false,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
            oldOnQuote > 0 -> {
                PriceBookSyncSummary(
                    state = PriceBookSyncState.NEEDS_REFRESH,
                    label = "Refresh Needed",
                    detail = "$oldOnQuote item(s) on this quote need a price or Lowe's # looked up",
                    isOnline = isOnline,
                    isActivelySyncing = false,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
            else -> {
                PriceBookSyncSummary(
                    state = PriceBookSyncState.SYNCED,
                    label = "Synced",
                    detail = if (isOnline) {
                        "$totalSkus items available offline"
                    } else {
                        "Offline mode — all $totalSkus items synced & ready locally"
                    },
                    isOnline = isOnline,
                    isActivelySyncing = false,
                    totalSkus = totalSkus,
                    oldOnQuote = oldOnQuote,
                    lastUpdatedMs = lastUpdatedMs
                )
            }
        }
    }

    private data class CoreDataBundle(
        val activeEstimate: EstimateEntity?,
        val summaries: List<EstimateListSummary>,
        val pendingChangeOrderRequests: List<PendingChangeOrderRequestSummary>,
        val lineItems: List<EstimateLineItemEntity>,
        val priceBook: List<PriceBookItemEntity>,
        val settings: GlobalSettings
    )

    private data class UiMetaBundle(
        val tab: AppTab,
        val scopeAiState: AiTaskState,
        val priceLookupAiState: AiTaskState,
        val receiptScanAiState: AiTaskState,
        val proposalGrouped: Boolean
    )

    private data class BarcodeScannerBundle(
        val isOpen: Boolean,
        val pendingDraft: BarcodeScanDraft?,
        val lookupAiState: AiTaskState,
        val lookupSources: List<GroundingSource>,
        val pendingCsvImport: PendingCsvImportState?
    )

    private data class FieldCaptureBundle(
        val quickNotes: List<OfflineQuickNoteEntity>,
        val voiceMemos: List<VoiceMemoEntity>,
        val voiceMemoAiState: AiTaskState,
        val transcribingMemoId: Long?,
        val barcode: BarcodeScannerBundle
    )

    private data class ReviewStagingBundle(
        val pendingReceipt: ReceiptScanOutcome?,
        val receiptSyncStatus: ReceiptSyncStatus,
        val pendingScopeReview: PendingScopeReviewSession?,
        val scopeModifyAiState: AiTaskState,
        val pendingScopeModification: PendingScopeModification?
    )

    private data class SyncMetaBundle(
        val lastBatchRefresh: BatchRefreshOutcome?,
        val pendingReceipt: ReceiptScanOutcome?,
        val receiptSyncStatus: ReceiptSyncStatus,
        val pendingScopeReview: PendingScopeReviewSession?,
        val scopeModifyAiState: AiTaskState,
        val pendingScopeModification: PendingScopeModification?,
        val proposalScopeAiState: AiTaskState,
        val isOnline: Boolean,
        val fieldCapture: FieldCaptureBundle
    )

    private data class PnlPrefsBundle(
        val targetMarginPct: Double,
        val sortMode: ActiveMarginSort,
        val costBasis: PnlCostBasis,
        val healthBandFilter: MarginHealthBand?
    )

    private data class PnlBundle(
        val statusFilter: PnlStatusFilter,
        val timeframeFilter: PnlTimeframeFilter,
        val costBasis: PnlCostBasis,
        val healthBandFilter: MarginHealthBand?,
        val summary: PnlDashboardSummary,
        val activeMarginHealth: ActiveMarginHealthSummary
    )

    private data class DirectoryAndTemplatesBundle(
        val clientsSummary: ClientsOverviewSummary,
        val templates: List<EstimateTemplateSummary>,
        val projectPhotos: List<ProjectPhotoEntity>,
        val activeJobReceipts: List<JobReceiptEntity>,
        val activeJobChangeOrders: List<ChangeOrderEntity>,
        val rawWeather: RawWeatherState,
        val cloudSync: CloudSyncUiState
    )

    class Factory(
        private val repository: JobSiteRepository,
        private val aiService: GeminiAiService,
        private val weatherService: WeatherService? = null,
        private val cloudSyncRepository: FirestoreCloudSyncRepository? = null,
        private val settingsStore: SettingsStore? = null,
        private val currentUserId: String? = null,
        private val companyId: String? = null,
        private val userRole: String = CompanyRoles.MEMBER,
        private val userDisplayName: String = "",
        private val userEmail: String = ""
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return JobSiteViewModel(
                repository = repository,
                aiService = aiService,
                weatherService = weatherService,
                cloudSyncRepository = cloudSyncRepository,
                settingsStore = settingsStore,
                currentUserId = currentUserId,
                companyId = companyId,
                userRole = userRole,
                userDisplayName = userDisplayName,
                userEmail = userEmail
            ) as T
        }
    }
}
