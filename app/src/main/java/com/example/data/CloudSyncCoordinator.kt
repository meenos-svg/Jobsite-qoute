package com.example.data

import android.util.Log
import com.example.domain.OverheadReceipts
import com.example.domain.PnlDashboardSummary
import com.example.domain.ProfitLossCalculator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val SYNC_TAG = "CloudSyncCoordinator"

enum class CloudSyncStatus {
    INITIALIZING,
    SYNCING,
    SYNCED,
    OFFLINE,
    ERROR
}

data class CustomGeminiKeyUiState(
    val hasCustomKey: Boolean = false,
    val maskedKey: String = "",
    val lastTestStatus: String = CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
    val lastTestMessage: String = "",
    val lastTestedAtMs: Long = 0L,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val isClearing: Boolean = false
) {
    val isBusy: Boolean
        get() = isSaving || isTesting || isClearing
}

data class CloudSyncUiState(
    val status: CloudSyncStatus = CloudSyncStatus.INITIALIZING,
    val lastSyncedAtMs: Long? = null,
    val errorMessage: String? = null,
    val companyId: String = "",
    val companyName: String = "",
    val companyOwnerUid: String = "",
    val inviteCode: String = "",
    val currentUserId: String = "",
    val currentUserRole: String = CompanyRoles.MEMBER,
    val teamMembers: List<CloudCompanyMember> = emptyList(),
    /** Where the crew's clock-in page punches were made. Empty for crew. */
    val clockPunches: List<CloudClockPunch> = emptyList(),
    val isTeamActionInProgress: Boolean = false,
    val financialRecords: List<CloudCompanyFinancialRecord> = emptyList(),
    val monthlyOverheadCost: Double = 0.0,
    val overheadNotes: String = "",
    val syncedEstimatesCount: Int = 0,
    val syncedClientsCount: Int = 0,
    val syncedPriceBookCount: Int = 0,
    val syncedTemplatesCount: Int = 0,
    val syncedReceiptIds: Set<Long> = emptySet(),
    val activeCompanyJobsCount: Int = 0,
    val syncedActiveJobEstimateIds: Set<Long> = emptySet(),
    val dailyBatchRefreshUsed: Int = 0,
    val dailyBatchRefreshLimit: Int = DAILY_BATCH_REFRESH_LIMIT,
    val customGeminiKey: CustomGeminiKeyUiState = CustomGeminiKeyUiState()
) {
    val isAdmin: Boolean
        get() = currentUserRole == CompanyRoles.ADMIN

    val dailyBatchRefreshRemaining: Int
        get() = (dailyBatchRefreshLimit - dailyBatchRefreshUsed).coerceAtLeast(0)

    val isDailyBatchRefreshLimitReached: Boolean
        get() = dailyBatchRefreshUsed >= dailyBatchRefreshLimit
}

/**
 * Coordinates bidirectional offline-first Room <-> Firestore Cloud Sync scoped strictly to
 * [companyId] (`/companies/{companyId}/...`) so every linked team member shares the exact same
 * Jobs, Clients, Proposals, Price Book, Templates, P&L source data, and 15/day refresh quota.
 */
class CloudSyncCoordinator(
    private val localRepository: JobSiteRepository,
    private val cloudRepository: FirestoreCloudSyncRepository,
    private val settingsStore: SettingsStore,
    private val currentUserId: String,
    private val companyId: String,
    private val initialUserRole: String,
    private val scope: CoroutineScope,
    private val onCustomApiKeyChanged: (String?) -> Unit = {}
) {
    private val _syncState = MutableStateFlow(
        CloudSyncUiState(
            companyId = companyId,
            currentUserId = currentUserId,
            currentUserRole = initialUserRole
        )
    )
    val syncState: StateFlow<CloudSyncUiState> = _syncState.asStateFlow()

    private val syncMutex = Mutex()
    private val activeJobs = mutableListOf<Job>()
    private var financialsListenerJob: Job? = null
    private var aiConfigListenerJob: Job? = null
    private var clockPunchesListenerJob: Job? = null

    @Volatile
    private var activeCustomApiKeyRaw: String? = null

    @Volatile
    private var isStopped = false

    /** How many cloud updates are being written to the phone right now. Uploads wait until it is back to 0. */
    private val remoteApplies = MutableStateFlow(0)

    /**
     * Uploads wait for cloud updates to finish landing instead of skipping: a change made in that moment used to be
     * dropped until the next edit. Callers read a fresh copy of the local data afterwards.
     */
    private suspend fun awaitRemoteChangesApplied() {
        remoteApplies.first { it == 0 }
    }

    /** Ends one cloud update after a short settle time, also when a newer update cancelled this one. */
    private suspend fun finishRemoteApply(settleMs: Long) = withContext(NonCancellable) {
        delay(settleMs)
        remoteApplies.update { it - 1 }
    }

    // Last-synced fingerprints for diff-based incremental uploads
    private var syncedEstimates: Map<Long, EstimateEntity> = emptyMap()
    private var syncedLineItems: Map<Long, EstimateLineItemEntity> = emptyMap()
    private var syncedClients: Map<Long, ClientEntity> = emptyMap()
    private var syncedPriceBook: Map<String, PriceBookItemEntity> = emptyMap()
    private var syncedTemplates: Map<Long, EstimateTemplateEntity> = emptyMap()
    private var syncedTemplateItems: Map<Long, EstimateTemplateItemEntity> = emptyMap()
    private var syncedReceipts: Map<Long, JobReceiptEntity> = emptyMap()
    private var syncedChangeOrders: Map<Long, ChangeOrderEntity> = emptyMap()
    private var syncedJobPhotoIds: Set<String> = emptySet()
    private var syncedSettings: GlobalSettings? = null
    private val photoStorageService = FirebaseJobPhotoStorageService()

    fun start() {
        if (currentUserId.isBlank() || companyId.isBlank()) return
        isStopped = false
        val bootstrapJob = scope.launch {
            try {
                reconcileWorkspaceSwitchIfNeeded()
                val initialOk = performBidirectionalSyncInternal()
                if (!isStopped) {
                    startRealtimeCloudListeners()
                    startLocalPushWatchers()
                    if (!initialOk) {
                        val online = runCatching { localRepository.isOnlineFlow.first() }.getOrDefault(true)
                        if (!online) {
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.OFFLINE,
                                    errorMessage = "Offline — changes stay saved on this device and will sync to your company workspace when online."
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(SYNC_TAG, "Cloud sync startup failed", e)
                _syncState.update {
                    it.copy(
                        status = CloudSyncStatus.ERROR,
                        errorMessage = friendlySyncError(e)
                    )
                }
            }
        }
        activeJobs.add(bootstrapJob)
    }

    fun syncNow() {
        if (isStopped || currentUserId.isBlank() || companyId.isBlank()) return
        val job = scope.launch {
            performBidirectionalSyncInternal()
        }
        activeJobs.add(job)
    }

    fun setTeamActionInProgress(inProgress: Boolean) {
        _syncState.update { it.copy(isTeamActionInProgress = inProgress) }
    }

    /**
     * Immediately cancels all Firestore snapshot listeners and local-push coroutines.
     * Call inside NonCancellable BEFORE Firebase.auth.signOut() or company switch to prevent PERMISSION_DENIED races.
     */
    fun stop() {
        isStopped = true
        financialsListenerJob?.cancel()
        financialsListenerJob = null
        aiConfigListenerJob?.cancel()
        aiConfigListenerJob = null
        clockPunchesListenerJob?.cancel()
        clockPunchesListenerJob = null
        activeCustomApiKeyRaw = null
        onCustomApiKeyChanged(null)
        activeJobs.forEach { it.cancel() }
        activeJobs.clear()
    }

    /**
     * Immediately uploads a newly logged job receipt (and any updated Price Book items)
     * to the company Firestore workspace under `/companies/{companyId}/receipts`, returning
     * once the server write completes so the receipt processing UI can show live sync confirmation.
     */
    suspend fun pushReceiptNow(
        receipt: JobReceiptEntity,
        updatedPriceBookItems: List<PriceBookItemEntity> = emptyList()
    ): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        if (receipt.estimateId !in syncedEstimates) {
            val parentEst = localRepository.getAllEstimatesSnapshot().firstOrNull { it.id == receipt.estimateId }
            if (parentEst != null) {
                val parentRes = cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                if (parentRes.isFailure) {
                    val err = parentRes.exceptionOrNull()!!
                    reportPushFailure(err)
                    return Result.failure(err)
                }
                syncedEstimates = syncedEstimates + (parentEst.id to parentEst)
            }
        }

        val receiptRes = cloudRepository.upsertReceipt(currentUserId, companyId, receipt)
        if (receiptRes.isFailure) {
            val err = receiptRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedReceipts = syncedReceipts + (receipt.id to receipt)

        var pbFailure: Throwable? = null
        updatedPriceBookItems.forEach { pb ->
            cloudRepository.upsertPriceBookItem(currentUserId, companyId, pb)
                .onSuccess { syncedPriceBook = syncedPriceBook + (pb.lowes_item_number to pb) }
                .onFailure { if (pbFailure == null) pbFailure = it }
        }

        if (pbFailure != null) {
            reportPushFailure(pbFailure)
            _syncState.update { it.copy(syncedReceiptIds = syncedReceipts.keys) }
            return Result.failure(pbFailure)
        }

        _syncState.update {
            it.copy(
                status = CloudSyncStatus.SYNCED,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null,
                syncedEstimatesCount = syncedEstimates.size,
                syncedPriceBookCount = syncedPriceBook.size,
                syncedReceiptIds = syncedReceipts.keys
            )
        }
        Result.success(Unit)
    }

    /**
     * Immediately batch-writes one or more Price Book items directly to
     * `companies/{companyId}/price_book/{lowes_item_number}` with `SetOptions.merge()`.
     * Returns the exact number of items written to Firestore, or the exact Firestore error.
     */
    suspend fun pushPriceBookItemsNow(
        items: List<PriceBookItemEntity>
    ): Result<Int> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (items.isEmpty()) return Result.success(0)
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        val normalizedItems = items.map { item ->
            val cleanId = PriceBookIdNormalizer.resolveOrGenerate(
                raw = item.lowes_item_number,
                seed = "${item.category}|${item.itemName}"
            )
            item.copy(lowes_item_number = cleanId)
        }
        val result = cloudRepository.upsertPriceBookItemsBatch(currentUserId, companyId, normalizedItems)
        result.onSuccess {
            val updatedMap = syncedPriceBook.toMutableMap()
            normalizedItems.forEach { pb -> updatedMap[pb.lowes_item_number] = pb }
            syncedPriceBook = updatedMap
            _syncState.update {
                it.copy(
                    status = CloudSyncStatus.SYNCED,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    errorMessage = null,
                    syncedPriceBookCount = syncedPriceBook.size
                )
            }
        }.onFailure { error ->
            reportPushFailure(error)
        }
        result
    }

    /**
     * Immediately uploads receipt-derived Price Book updates and optional estimate line items
     * to the company Firestore workspace so the receipt processing screen can confirm sync completion.
     */
    suspend fun pushPriceBookAndLineItemsNow(
        updatedPriceBookItems: List<PriceBookItemEntity>,
        addedLineItems: List<EstimateLineItemEntity> = emptyList()
    ): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        var firstFailure: Throwable? = null

        if (updatedPriceBookItems.isNotEmpty()) {
            val normalizedItems = updatedPriceBookItems.map { item ->
                val cleanId = PriceBookIdNormalizer.resolveOrGenerate(
                    raw = item.lowes_item_number,
                    seed = "${item.category}|${item.itemName}"
                )
                item.copy(lowes_item_number = cleanId)
            }
            cloudRepository.upsertPriceBookItemsBatch(currentUserId, companyId, normalizedItems)
                .onSuccess {
                    val updatedMap = syncedPriceBook.toMutableMap()
                    normalizedItems.forEach { pb -> updatedMap[pb.lowes_item_number] = pb }
                    syncedPriceBook = updatedMap
                }
                .onFailure { if (firstFailure == null) firstFailure = it }
        }

        if (addedLineItems.isNotEmpty()) {
            val localEsts = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
            addedLineItems.map { it.estimateId }.distinct().forEach { estId ->
                if (estId !in syncedEstimates) {
                    localEsts[estId]?.let { parentEst ->
                        cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                            .onSuccess { syncedEstimates = syncedEstimates + (estId to parentEst) }
                            .onFailure { if (firstFailure == null) firstFailure = it }
                    }
                }
            }
            addedLineItems.forEach { li ->
                if (li.estimateId in syncedEstimates) {
                    cloudRepository.upsertLineItem(currentUserId, companyId, li)
                        .onSuccess { syncedLineItems = syncedLineItems + (li.id to li) }
                        .onFailure { if (firstFailure == null) firstFailure = it }
                }
            }
        }

        if (firstFailure != null) {
            reportPushFailure(firstFailure)
            return Result.failure(firstFailure)
        }

        _syncState.update {
            it.copy(
                status = CloudSyncStatus.SYNCED,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null,
                syncedEstimatesCount = syncedEstimates.size,
                syncedPriceBookCount = syncedPriceBook.size
            )
        }
        Result.success(Unit)
    }

    /**
     * Immediately publishes a converted Won / In Progress job and its locked [ApprovedScopeSnapshot]
     * to BOTH `/companies/{companyId}/estimates/est_{id}` and `/companies/{companyId}/jobs/job_{id}`
     * so all linked crew members receive the active field scope and Material Shopping List right away.
     */
    suspend fun publishActiveJobNow(
        estimate: EstimateEntity,
        snapshot: ApprovedScopeSnapshot,
        currentLineItems: List<EstimateLineItemEntity>,
        priceBook: List<PriceBookItemEntity>
    ): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        val estRes = cloudRepository.upsertEstimate(currentUserId, companyId, estimate)
        if (estRes.isFailure) {
            val err = estRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedEstimates = syncedEstimates + (estimate.id to estimate)

        var lineFailure: Throwable? = null
        currentLineItems.forEach { li ->
            if (syncedLineItems[li.id] != li) {
                cloudRepository.upsertLineItem(currentUserId, companyId, li)
                    .onSuccess { syncedLineItems = syncedLineItems + (li.id to li) }
                    .onFailure { if (lineFailure == null) lineFailure = it }
            }
        }

        val approvedCos = localRepository.getChangeOrdersForEstimate(estimate.id).filter { it.isApproved }
        val jobRes = cloudRepository.upsertActiveCompanyJob(
            userId = currentUserId,
            companyId = companyId,
            estimate = estimate,
            snapshot = snapshot,
            currentLineItems = currentLineItems,
            priceBook = priceBook,
            approvedChangeOrders = approvedCos
        )
        if (jobRes.isFailure) {
            val err = jobRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        if (lineFailure != null) {
            reportPushFailure(lineFailure)
            return Result.failure(lineFailure)
        }

        _syncState.update { state ->
            val updatedIds = state.syncedActiveJobEstimateIds + estimate.id
            state.copy(
                status = CloudSyncStatus.SYNCED,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null,
                syncedEstimatesCount = syncedEstimates.size,
                syncedActiveJobEstimateIds = updatedIds,
                activeCompanyJobsCount = maxOf(state.activeCompanyJobsCount, updatedIds.size)
            )
        }
        Result.success(Unit)
    }

    /**
     * Immediately pushes a created/updated/toggled Change Order to `/companies/{companyId}/changeOrders`
     * and refreshes the active company job's Material Shopping List when the parent job is Won / In Progress.
     */
    suspend fun pushChangeOrderNow(changeOrder: ChangeOrderEntity): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        if (changeOrder.estimateId !in syncedEstimates) {
            val parentEst = localRepository.getAllEstimatesSnapshot().firstOrNull { it.id == changeOrder.estimateId }
            if (parentEst != null) {
                val parentRes = cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                if (parentRes.isFailure) {
                    val err = parentRes.exceptionOrNull()!!
                    reportPushFailure(err)
                    return Result.failure(err)
                }
                syncedEstimates = syncedEstimates + (parentEst.id to parentEst)
            }
        }

        val coRes = cloudRepository.upsertChangeOrder(currentUserId, companyId, changeOrder)
        if (coRes.isFailure) {
            val err = coRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedChangeOrders = syncedChangeOrders + (changeOrder.id to changeOrder)

        val jobRefreshErr = refreshActiveJobMaterialListIfNeeded(changeOrder.estimateId)
        if (jobRefreshErr != null) {
            reportPushFailure(jobRefreshErr)
            return Result.failure(jobRefreshErr)
        }

        markSyncedNow()
        Result.success(Unit)
    }

    /**
     * Immediately deletes a Change Order from `/companies/{companyId}/changeOrders` and updates the
     * active job's Material Shopping List if needed.
     */
    suspend fun deleteChangeOrderNow(changeOrder: ChangeOrderEntity): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        val delRes = cloudRepository.deleteChangeOrder(currentUserId, companyId, changeOrder.id)
        if (delRes.isFailure) {
            val err = delRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedChangeOrders = syncedChangeOrders - changeOrder.id

        val jobRefreshErr = refreshActiveJobMaterialListIfNeeded(changeOrder.estimateId)
        if (jobRefreshErr != null) {
            reportPushFailure(jobRefreshErr)
            return Result.failure(jobRefreshErr)
        }

        markSyncedNow()
        Result.success(Unit)
    }

    /**
     * Uploads a compressed job-site photo (max 1200px width, JPEG 0.75) to Firebase Storage at
     * `companies/{companyId}/jobs/{jobId}/photos/{photoId}.jpg` and syncs its metadata & field note
     * to Firestore under `/companies/{companyId}/jobPhotos/{photoId}` for live crew visibility.
     */
    suspend fun uploadAndSyncJobPhotoNow(photo: ProjectPhotoEntity): Result<ProjectPhotoEntity> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        val docId = CloudDocIds.jobPhotoDocId(photo.remotePhotoId, photo.id)
        val uploadOutcome = if (photo.downloadUrl.isBlank() && photo.filePath.isNotBlank()) {
            photoStorageService.uploadCompressedPhotoFile(
                companyId = companyId,
                estimateLocalId = photo.estimateId,
                photoDocId = docId,
                localFilePath = photo.filePath,
                uploadedByUid = photo.uploadedByUid.ifBlank { currentUserId },
                uploadedByName = photo.uploadedByName,
                lineItemLocalId = photo.lineItemId,
                caption = photo.caption
            )
        } else {
            PhotoStorageUploadOutcome(
                storagePath = photo.storagePath.ifBlank {
                    com.example.domain.JobPhotoCompressor.buildFirebaseStoragePath(companyId, photo.estimateId, docId)
                },
                downloadUrl = photo.downloadUrl.takeIf { it.isNotBlank() },
                uploadedToStorage = photo.downloadUrl.isNotBlank()
            )
        }

        val resolvedSyncStatus = when {
            uploadOutcome.uploadedToStorage && !uploadOutcome.downloadUrl.isNullOrBlank() ->
                PhotoSyncStatus.SYNCED.wireValue
            else ->
                PhotoSyncStatus.STORAGE_PENDING.wireValue
        }

        // A note typed while the picture was uploading wins over the one it started with
        val typed = localRepository.getProjectPhoto(photo.id) ?: photo
        val updatedPhoto = photo.copy(
            caption = typed.caption,
            category = typed.category,
            remotePhotoId = docId,
            storagePath = uploadOutcome.storagePath,
            downloadUrl = uploadOutcome.downloadUrl.orEmpty(),
            syncStatus = resolvedSyncStatus
        )
        localRepository.updateProjectPhoto(updatedPhoto)

        val fsRes = cloudRepository.upsertJobPhoto(currentUserId, companyId, updatedPhoto)
        if (fsRes.isFailure) {
            val failedLocal = (localRepository.getProjectPhoto(photo.id) ?: updatedPhoto).copy(syncStatus = PhotoSyncStatus.ERROR.wireValue)
            localRepository.updateProjectPhoto(failedLocal)
            val err = fsRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }

        syncedJobPhotoIds = syncedJobPhotoIds + docId
        markSyncedNow()
        Result.success(updatedPhoto)
    }

    suspend fun updateJobPhotoNow(photo: ProjectPhotoEntity): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val docId = CloudDocIds.jobPhotoDocId(photo.remotePhotoId, photo.id)
        // An upload may have finished while this waited its turn; keep the link it saved
        val latest = (localRepository.getProjectPhoto(photo.id) ?: photo).copy(caption = photo.caption, category = photo.category)
        val target = if (latest.remotePhotoId.isBlank()) latest.copy(remotePhotoId = docId) else latest
        val res = cloudRepository.upsertJobPhoto(currentUserId, companyId, target)
        if (res.isFailure) {
            val err = res.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedJobPhotoIds = syncedJobPhotoIds + docId
        markSyncedNow()
        Result.success(Unit)
    }

    /**
     * Re-files an uploaded photo under another estimate. Firestore rules keep a photo's estimate fixed,
     * so this creates a new photo doc (same stored image) for the target estimate and then removes the
     * old doc only — the image file is kept because the new doc points at it.
     * Returns the moved local photo; photos never uploaded are just re-pointed locally.
     */
    suspend fun moveJobPhotoNow(photo: ProjectPhotoEntity, targetEstimateId: Long): Result<ProjectPhotoEntity> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val oldDocId = photo.remotePhotoId
        val hasCloudCopy = oldDocId.isNotBlank() && (photo.downloadUrl.isNotBlank() || photo.storagePath.isNotBlank())
        val moved = photo.copy(
            estimateId = targetEstimateId,
            lineItemId = null,
            lineItemName = "",
            remotePhotoId = if (hasCloudCopy) CloudDocIds.generateRemotePhotoId() else ""
        )
        if (!hasCloudCopy) {
            localRepository.updateProjectPhoto(moved)
            return Result.success(moved)
        }
        val createRes = cloudRepository.upsertJobPhoto(currentUserId, companyId, moved)
        if (createRes.isFailure) {
            val err = createRes.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        localRepository.updateProjectPhoto(moved)
        syncedJobPhotoIds = syncedJobPhotoIds + moved.remotePhotoId
        val deleteRes = cloudRepository.deleteJobPhoto(currentUserId, companyId, oldDocId)
        if (deleteRes.isFailure) {
            Log.w(SYNC_TAG, "Moved photo but couldn't remove old cloud entry $oldDocId: ${deleteRes.exceptionOrNull()?.message}")
        } else {
            syncedJobPhotoIds = syncedJobPhotoIds - oldDocId
        }
        markSyncedNow()
        Result.success(moved)
    }

    @Volatile private var syncedLaborIds: Set<Long> = emptySet()

    /** Uploads a labor entry (start/stop/edit). Failures are logged quietly and retried on the next change. */
    suspend fun pushLaborEntryNow(entry: LaborEntryEntity): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.upsertLaborEntry(currentUserId, companyId, entry)
        if (res.isSuccess) {
            syncedLaborIds = syncedLaborIds + entry.id
            localRepository.unsentHours.remove(entry.id)
        } else Log.w(SYNC_TAG, "Labor entry ${entry.id} not synced yet: ${res.exceptionOrNull()?.message}")
        return res
    }

    suspend fun deleteLaborEntryNow(entryId: Long): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.deleteLaborEntry(currentUserId, companyId, entryId)
        if (res.isSuccess) syncedLaborIds = syncedLaborIds - entryId
        else Log.w(SYNC_TAG, "Labor entry $entryId delete not synced: ${res.exceptionOrNull()?.message}")
        return res
    }

    @Volatile private var syncedInvoiceIds: Set<Long> = emptySet()
    @Volatile private var syncedCalendarEventIds: Set<Long> = emptySet()

    /** Uploads a meeting/appointment. Failures are logged quietly and retried on the next change. */
    suspend fun pushCalendarEventNow(event: CalendarEventEntity): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.upsertCalendarEvent(currentUserId, companyId, event)
        if (res.isSuccess) syncedCalendarEventIds = syncedCalendarEventIds + event.id
        else Log.w(SYNC_TAG, "Calendar event ${event.id} not synced yet: ${res.exceptionOrNull()?.message}")
        return res
    }

    suspend fun deleteCalendarEventNow(eventId: Long): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.deleteCalendarEvent(currentUserId, companyId, eventId)
        if (res.isSuccess) syncedCalendarEventIds = syncedCalendarEventIds - eventId
        else Log.w(SYNC_TAG, "Calendar event $eventId delete not synced: ${res.exceptionOrNull()?.message}")
        return res
    }

    /** Uploads a saved invoice (admins only). Failures are logged quietly and retried on the next change. */
    suspend fun pushInvoiceNow(invoice: InvoiceEntity): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.upsertInvoice(currentUserId, companyId, invoice)
        if (res.isSuccess) syncedInvoiceIds = syncedInvoiceIds + invoice.id
        else Log.w(SYNC_TAG, "Invoice ${invoice.id} not synced yet: ${res.exceptionOrNull()?.message}")
        return res
    }

    suspend fun deleteInvoiceNow(invoiceId: Long): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.deleteInvoice(currentUserId, companyId, invoiceId)
        if (res.isSuccess) syncedInvoiceIds = syncedInvoiceIds - invoiceId
        else Log.w(SYNC_TAG, "Invoice $invoiceId delete not synced: ${res.exceptionOrNull()?.message}")
        return res
    }

    /** Uploads a job's T&M + closed-out flags, read from the phone's copy of the estimate. */
    suspend fun pushJobBillingNow(estimateId: Long): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val est = localRepository.getEstimate(estimateId)
            ?: return Result.failure(IllegalStateException("Estimate $estimateId not found."))
        val res = cloudRepository.upsertJobBilling(
            currentUserId, companyId, estimateId, est.isTimeAndMaterials, est.isClosedOut, est.lockedRates, System.currentTimeMillis()
        )
        if (res.isFailure) Log.w(SYNC_TAG, "Job billing $estimateId not synced: ${res.exceptionOrNull()?.message}")
        return res
    }

    suspend fun pushCrewCostNow(costPerHour: Double, updatedAtMs: Long): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val res = cloudRepository.upsertBillingSettings(currentUserId, companyId, costPerHour, updatedAtMs)
        if (res.isFailure) Log.w(SYNC_TAG, "Crew cost not synced: ${res.exceptionOrNull()?.message}")
        return res
    }

    suspend fun deleteJobPhotoNow(photo: ProjectPhotoEntity): Result<Unit> = syncMutex.withLock {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        val docId = photo.remotePhotoId.ifBlank { CloudDocIds.jobPhotoDocId("", photo.id) }
        if (photo.storagePath.isNotBlank()) {
            photoStorageService.deletePhoto(photo.storagePath)
        }
        val res = cloudRepository.deleteJobPhoto(currentUserId, companyId, docId)
        if (res.isFailure) {
            val err = res.exceptionOrNull()!!
            reportPushFailure(err)
            return Result.failure(err)
        }
        syncedJobPhotoIds = syncedJobPhotoIds - docId
        markSyncedNow()
        Result.success(Unit)
    }

    private suspend fun refreshActiveJobMaterialListIfNeeded(estimateId: Long): Throwable? {
        val parentEst = localRepository.getAllEstimatesSnapshot().firstOrNull { it.id == estimateId } ?: return null
        val snapshot = parentEst.approvedScopeSnapshot() ?: return null
        if (!parentEst.estimateStatus().isApprovedOrWon) return null
        val currentLines = localRepository.getLineItemsSnapshot(estimateId)
        val priceBook = localRepository.getPriceBookSnapshot()
        val approvedCos = localRepository.getChangeOrdersForEstimate(estimateId).filter { it.isApproved }
        return cloudRepository.upsertActiveCompanyJob(
            userId = currentUserId,
            companyId = companyId,
            estimate = parentEst,
            snapshot = snapshot,
            currentLineItems = currentLines,
            priceBook = priceBook,
            approvedChangeOrders = approvedCos
        ).exceptionOrNull()
    }

    /**
     * Persists the company's sensitive P&L summary & monthly overhead to `/companies/{companyId}/financials/pnl_summary`.
     * Strictly gated to `admin` users; Firestore Security Rules also reject non-admin writes.
     */
    suspend fun syncAdminFinancialSummary(
        summary: PnlDashboardSummary,
        targetMarginPct: Double,
        monthlyOverheadCost: Double,
        notes: String
    ): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (!_syncState.value.isAdmin) {
            return Result.failure(SecurityException("Only company admins can update private financial records."))
        }
        val cleanOverhead = monthlyOverheadCost.coerceAtLeast(0.0)
        val totalRev = summary.totalRevenue.toDouble().coerceAtLeast(0.0)
        val totalCost = summary.totalCosts.toDouble().coerceAtLeast(0.0)
        val netProfitAfterOverhead = summary.netProfit.toDouble() - cleanOverhead
        val record = CloudCompanyFinancialRecord(
            id = CloudCompanyFinancialRecord.FINANCIAL_SUMMARY_DOC_ID,
            companyId = companyId,
            recordType = CloudCompanyFinancialRecord.RECORD_TYPE_SUMMARY,
            title = "Company P&L & Overhead Summary",
            totalRevenue = totalRev,
            totalMaterialCost = totalCost,
            totalLaborCost = 0.0,
            monthlyOverheadCost = cleanOverhead,
            totalNetProfit = netProfitAfterOverhead,
            profitMarginPct = summary.profitMarginPct,
            targetMarginPct = targetMarginPct.coerceIn(0.0, 100.0),
            jobCount = summary.jobRows.size,
            lowMarginCount = summary.lowMarginCount,
            notes = notes.trim(),
            updatedByUid = currentUserId
        )
        val summarySaveResult = cloudRepository.upsertCompanyFinancialRecord(
            userId = currentUserId,
            companyId = companyId,
            docId = CloudCompanyFinancialRecord.FINANCIAL_SUMMARY_DOC_ID,
            record = record
        )
        if (summarySaveResult.isFailure) return summarySaveResult

        // Also record an Admin-only monthly snapshot under `/companies/{companyId}/financials/monthly_YYYY-MM`
        // so the Overhead vs. Profit Monthly Trend chart retains historical monthly overhead & profit figures.
        val ymKey = ProfitLossCalculator.currentYearMonthKey()
        val monthDocId = CloudCompanyFinancialRecord.monthlySnapshotDocId(ymKey)
        val currentMonthPoint = summary.allTimeMonthlySeries.firstOrNull { it.yearMonthKey == ymKey }
        val monthRev = (currentMonthPoint?.revenue?.toDouble() ?: 0.0).coerceAtLeast(0.0)
        val monthCost = (currentMonthPoint?.quotedCost?.toDouble() ?: 0.0).coerceAtLeast(0.0)
        val monthQuotedProfit = currentMonthPoint?.quotedNetProfit?.toDouble() ?: 0.0
        val monthNetAfterOverhead = monthQuotedProfit - cleanOverhead
        val monthMarginPct = if (monthRev > 0.0) {
            ((monthQuotedProfit / monthRev) * 100.0).coerceIn(-1000.0, 1000.0)
        } else {
            0.0
        }
        val monthlySnapshotRecord = CloudCompanyFinancialRecord(
            id = monthDocId,
            companyId = companyId,
            recordType = CloudCompanyFinancialRecord.RECORD_TYPE_OVERHEAD,
            title = "Monthly Overhead Snapshot ($ymKey)",
            totalRevenue = monthRev,
            totalMaterialCost = monthCost,
            totalLaborCost = 0.0,
            monthlyOverheadCost = cleanOverhead,
            totalNetProfit = monthNetAfterOverhead,
            profitMarginPct = monthMarginPct,
            targetMarginPct = targetMarginPct.coerceIn(0.0, 100.0),
            jobCount = currentMonthPoint?.jobCount ?: 0,
            lowMarginCount = 0,
            notes = notes.trim(),
            updatedByUid = currentUserId
        )
        val snapshotResult = cloudRepository.upsertCompanyFinancialRecord(
            userId = currentUserId,
            companyId = companyId,
            docId = monthDocId,
            record = monthlySnapshotRecord
        )
        if (snapshotResult.isFailure) {
            Log.w(SYNC_TAG, "Monthly overhead snapshot ($monthDocId) failed to sync", snapshotResult.exceptionOrNull())
        }

        _syncState.update { state ->
            val updatedRecords = state.financialRecords
                .filterNot { it.id == record.id || it.id == monthlySnapshotRecord.id } +
                listOf(record, monthlySnapshotRecord)
            state.copy(
                financialRecords = updatedRecords,
                monthlyOverheadCost = cleanOverhead,
                overheadNotes = notes.trim(),
                lastSyncedAtMs = System.currentTimeMillis()
            )
        }
        return Result.success(Unit)
    }

    /** Saves a purchase that isn't for any job. Shows up in [CloudSyncUiState.financialRecords] through the listener. */
    suspend fun addOverheadReceipt(record: CloudCompanyFinancialRecord): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (!_syncState.value.isAdmin) return Result.failure(SecurityException("Only company admins can log overhead."))
        return cloudRepository.upsertCompanyFinancialRecord(currentUserId, companyId, record.id, record)
    }

    suspend fun deleteOverheadReceipt(id: String): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (!_syncState.value.isAdmin) return Result.failure(SecurityException("Only company admins can remove overhead."))
        if (!id.startsWith(OverheadReceipts.ID_PREFIX)) return Result.failure(IllegalArgumentException("Not an overhead receipt."))
        return cloudRepository.deleteCompanyFinancialRecord(currentUserId, companyId, id)
    }

    /** Quiet on errors: until the updated Firestore rules are published, the collection is denied. */
    private fun updateClockPunchesListener(isAdmin: Boolean) {
        if (isStopped || (isAdmin && clockPunchesListenerJob?.isActive == true)) return
        clockPunchesListenerJob?.cancel()
        clockPunchesListenerJob = null
        if (!isAdmin) {
            _syncState.update { if (it.clockPunches.isEmpty()) it else it.copy(clockPunches = emptyList()) }
            return
        }
        clockPunchesListenerJob = scope.launch {
            cloudRepository.observeClockPunches(companyId)
                .catch { error -> Log.w(SYNC_TAG, "Clock-in locations unavailable: ${error.message}") }
                .collectLatest { punches -> if (!isStopped) _syncState.update { it.copy(clockPunches = punches) } }
        }
    }

    private fun updateAdminFinancialsListener(isAdmin: Boolean) {
        if (isStopped) return
        if (isAdmin) {
            if (financialsListenerJob?.isActive == true) return
            financialsListenerJob = scope.launch {
                cloudRepository.observeCompanyFinancials(currentUserId, companyId)
                    .catch { error ->
                        if (isFirestorePermissionDenied(error)) {
                            // Role was demoted concurrently; clear private financial cache silently
                            _syncState.update {
                                it.copy(
                                    financialRecords = emptyList(),
                                    monthlyOverheadCost = 0.0,
                                    overheadNotes = ""
                                )
                            }
                        } else {
                            handleListenerStreamError(error, "financials")
                        }
                    }
                    .collectLatest { records ->
                        if (isStopped || !_syncState.value.isAdmin) return@collectLatest
                        val summaryDoc = records.firstOrNull {
                            it.id == CloudCompanyFinancialRecord.FINANCIAL_SUMMARY_DOC_ID
                        } ?: records.firstOrNull {
                            it.recordType == CloudCompanyFinancialRecord.RECORD_TYPE_SUMMARY
                        } ?: records.firstOrNull { !OverheadReceipts.isReceipt(it) } // one receipt isn't the monthly figure
                        _syncState.update { state ->
                            state.copy(
                                financialRecords = records,
                                monthlyOverheadCost = summaryDoc?.monthlyOverheadCost ?: state.monthlyOverheadCost,
                                overheadNotes = summaryDoc?.notes ?: state.overheadNotes
                            )
                        }
                    }
            }
        } else {
            financialsListenerJob?.cancel()
            financialsListenerJob = null
            _syncState.update { state ->
                if (state.financialRecords.isEmpty() && state.monthlyOverheadCost == 0.0 && state.overheadNotes.isEmpty()) {
                    state
                } else {
                    state.copy(
                        financialRecords = emptyList(),
                        monthlyOverheadCost = 0.0,
                        overheadNotes = ""
                    )
                }
            }
        }
    }

    fun setCustomGeminiKeyBusy(
        isSaving: Boolean = false,
        isTesting: Boolean = false,
        isClearing: Boolean = false
    ) {
        _syncState.update { state ->
            state.copy(
                customGeminiKey = state.customGeminiKey.copy(
                    isSaving = isSaving,
                    isTesting = isTesting,
                    isClearing = isClearing
                )
            )
        }
    }

    /**
     * Validates and persists an Admin's custom Gemini API key (`AQ.` or `AIza`) to the strictly
     * Admin-restricted Firestore document `companies/{companyId}/private/ai_config` and refreshes
     * the local Admin device cache.
     */
    suspend fun saveCustomGeminiApiKey(rawKey: String): Result<String> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (!_syncState.value.isAdmin) {
            return Result.failure(SecurityException("Only Company Admins can configure a custom Gemini API key."))
        }
        val cleanKey = validateCustomGeminiApiKey(rawKey).getOrElse { return Result.failure(it) }
        val writeRes = cloudRepository.upsertPrivateAiConfig(
            userId = currentUserId,
            companyId = companyId,
            customApiKey = cleanKey,
            lastTestStatus = CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
            lastTestMessage = "",
            lastTestedAtMs = null
        )
        if (writeRes.isFailure) {
            return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Failed to save custom API key."))
        }
        activeCustomApiKeyRaw = cleanKey
        onCustomApiKeyChanged(cleanKey)
        settingsStore.saveCachedAdminGeminiConfig(
            uid = currentUserId,
            companyId = companyId,
            apiKey = cleanKey,
            testStatus = CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
            testMessage = "",
            testedAtMs = null
        )
        val masked = formatMaskedApiKey(cleanKey)
        _syncState.update { state ->
            state.copy(
                customGeminiKey = CustomGeminiKeyUiState(
                    hasCustomKey = true,
                    maskedKey = masked,
                    lastTestStatus = CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
                    lastTestMessage = "",
                    lastTestedAtMs = 0L
                )
            )
        }
        return Result.success(masked)
    }

    /**
     * Records the latest connectivity test result in UI state and, when testing the currently
     * saved custom key, persists the test status/message to `companies/{companyId}/private/ai_config`
     * and local Admin cache.
     */
    suspend fun recordCustomGeminiKeyTestResult(
        testedCandidateKey: String?,
        result: GeminiKeyTestResult
    ) {
        val status = if (result.success) {
            CloudCompanyPrivateAiConfig.TEST_STATUS_CONNECTED
        } else {
            CloudCompanyPrivateAiConfig.TEST_STATUS_ERROR
        }
        val cleanMsg = result.message.trim().take(500)
        val nowMs = System.currentTimeMillis()
        _syncState.update { state ->
            state.copy(
                customGeminiKey = state.customGeminiKey.copy(
                    lastTestStatus = status,
                    lastTestMessage = cleanMsg,
                    lastTestedAtMs = nowMs,
                    isTesting = false
                )
            )
        }

        val savedKey = activeCustomApiKeyRaw
        val testedSavedKey = !savedKey.isNullOrBlank() &&
            (testedCandidateKey.isNullOrBlank() || testedCandidateKey.trim() == savedKey)
        if (testedSavedKey && !isStopped && _syncState.value.isAdmin) {
            cloudRepository.upsertPrivateAiConfig(
                userId = currentUserId,
                companyId = companyId,
                customApiKey = savedKey,
                lastTestStatus = status,
                lastTestMessage = cleanMsg,
                lastTestedAtMs = nowMs
            )
            settingsStore.saveCachedAdminGeminiConfig(
                uid = currentUserId,
                companyId = companyId,
                apiKey = savedKey,
                testStatus = status,
                testMessage = cleanMsg,
                testedAtMs = nowMs
            )
        }
    }

    /**
     * Deletes the Admin-only custom Gemini API key document from Firestore, clears the local
     * Admin cache, and switches Gemini calls back to the built-in Firebase AI Logic default.
     */
    suspend fun clearCustomGeminiApiKey(): Result<Unit> {
        if (isStopped) return Result.failure(IllegalStateException("Cloud sync is not active."))
        if (!_syncState.value.isAdmin) {
            return Result.failure(SecurityException("Only Company Admins can clear the custom Gemini API key."))
        }
        val deleteRes = cloudRepository.deletePrivateAiConfig(currentUserId, companyId)
        if (deleteRes.isFailure) {
            return Result.failure(deleteRes.exceptionOrNull() ?: IllegalStateException("Failed to clear custom API key."))
        }
        activeCustomApiKeyRaw = null
        onCustomApiKeyChanged(null)
        settingsStore.clearCachedAdminGeminiConfig()
        _syncState.update { state ->
            state.copy(customGeminiKey = CustomGeminiKeyUiState())
        }
        return Result.success(Unit)
    }

    private fun updateAdminPrivateAiConfigListener(isAdmin: Boolean) {
        if (isStopped) return
        if (isAdmin) {
            if (aiConfigListenerJob?.isActive == true) return
            aiConfigListenerJob = scope.launch {
                // 1. Hydrate immediately from local Admin device cache for offline resilience
                val cached = runCatching {
                    settingsStore.getCachedAdminGeminiConfig(currentUserId, companyId)
                }.getOrNull()
                if (!isStopped && _syncState.value.isAdmin && cached != null && cached.apiKey.isNotBlank()) {
                    activeCustomApiKeyRaw = cached.apiKey
                    onCustomApiKeyChanged(cached.apiKey)
                    _syncState.update { state ->
                        state.copy(
                            customGeminiKey = state.customGeminiKey.copy(
                                hasCustomKey = true,
                                maskedKey = formatMaskedApiKey(cached.apiKey),
                                lastTestStatus = cached.testStatus,
                                lastTestMessage = cached.testMessage,
                                lastTestedAtMs = cached.testedAtMs ?: 0L
                            )
                        )
                    }
                }

                // 2. Observe Admin-only Firestore config document in real time
                cloudRepository.observePrivateAiConfig(currentUserId, companyId)
                    .catch { error ->
                        if (isFirestorePermissionDenied(error)) {
                            activeCustomApiKeyRaw = null
                            onCustomApiKeyChanged(null)
                            runCatching { settingsStore.clearCachedAdminGeminiConfig() }
                            _syncState.update { it.copy(customGeminiKey = CustomGeminiKeyUiState()) }
                        } else {
                            Log.w(SYNC_TAG, "Private AI config listener error (falling back to local cache if present)", error)
                        }
                    }
                    .collectLatest { remoteConfig ->
                        if (isStopped || !_syncState.value.isAdmin) return@collectLatest
                        val remoteKey = remoteConfig?.customApiKey?.trim().orEmpty()
                        if (remoteKey.isNotBlank()) {
                            activeCustomApiKeyRaw = remoteKey
                            onCustomApiKeyChanged(remoteKey)
                            runCatching {
                                settingsStore.saveCachedAdminGeminiConfig(
                                    uid = currentUserId,
                                    companyId = companyId,
                                    apiKey = remoteKey,
                                    testStatus = remoteConfig?.lastTestStatus ?: CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
                                    testMessage = remoteConfig?.lastTestMessage.orEmpty(),
                                    testedAtMs = remoteConfig?.lastTestedAtMs
                                )
                            }
                            _syncState.update { state ->
                                state.copy(
                                    customGeminiKey = state.customGeminiKey.copy(
                                        hasCustomKey = true,
                                        maskedKey = formatMaskedApiKey(remoteKey),
                                        lastTestStatus = remoteConfig?.lastTestStatus ?: CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
                                        lastTestMessage = remoteConfig?.lastTestMessage.orEmpty(),
                                        lastTestedAtMs = remoteConfig?.lastTestedAtMs ?: 0L
                                    )
                                )
                            }
                        } else {
                            activeCustomApiKeyRaw = null
                            onCustomApiKeyChanged(null)
                            runCatching { settingsStore.clearCachedAdminGeminiConfig() }
                            _syncState.update { state ->
                                val prev = state.customGeminiKey
                                state.copy(
                                    customGeminiKey = if (prev.hasCustomKey) {
                                        CustomGeminiKeyUiState(
                                            isSaving = prev.isSaving,
                                            isTesting = prev.isTesting,
                                            isClearing = prev.isClearing
                                        )
                                    } else {
                                        prev.copy(hasCustomKey = false, maskedKey = "")
                                    }
                                )
                            }
                        }
                    }
            }
        } else {
            aiConfigListenerJob?.cancel()
            aiConfigListenerJob = null
            activeCustomApiKeyRaw = null
            onCustomApiKeyChanged(null)
            scope.launch {
                runCatching { settingsStore.clearCachedAdminGeminiConfig() }
            }
            _syncState.update { state ->
                if (!state.customGeminiKey.hasCustomKey && state.customGeminiKey.lastTestMessage.isEmpty()) {
                    state
                } else {
                    state.copy(customGeminiKey = CustomGeminiKeyUiState())
                }
            }
        }
    }

    private suspend fun reconcileWorkspaceSwitchIfNeeded() {
        val previousUid = settingsStore.getLastSignedInUid()
        val previousCompanyId = settingsStore.getLastActiveCompanyId()
        val userChanged = !previousUid.isNullOrBlank() && previousUid != currentUserId
        val companyChanged = !previousCompanyId.isNullOrBlank() && previousCompanyId != companyId
        if (userChanged || companyChanged) {
            Log.d(SYNC_TAG, "Switching company workspace cache; clearing prior Room tables.")
            localRepository.clearLocalAccountCache()
            settingsStore.clearCachedAdminGeminiConfig()
            activeCustomApiKeyRaw = null
            onCustomApiKeyChanged(null)
        }
        settingsStore.setLastSignedInUid(currentUserId)
        settingsStore.setLastActiveCompanyId(companyId)
    }

    private suspend fun performBidirectionalSyncInternal(): Boolean = syncMutex.withLock {
        if (isStopped) return false
        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }

        var cloudResult = cloudRepository.fetchAllCompanyData(currentUserId, companyId)
        if (cloudResult.isFailure && isFirestorePermissionDenied(cloudResult.exceptionOrNull()!!)) {
            // Brief retry in case membership commit just landed on the backend
            delay(500L)
            if (!isStopped) {
                cloudResult = cloudRepository.fetchAllCompanyData(currentUserId, companyId)
            }
        }
        val cloudSnapshot = cloudResult.getOrElse { error ->
            val online = runCatching { localRepository.isOnlineFlow.first() }.getOrDefault(true)
            localRepository.ensureInitialized()
            _syncState.update {
                it.copy(
                    status = if (online) CloudSyncStatus.ERROR else CloudSyncStatus.OFFLINE,
                    errorMessage = if (online) friendlySyncError(error)
                    else "Offline — working from local company cache."
                )
            }
            return false
        }

        remoteApplies.update { it + 1 }
        try {
            val remoteCompany = cloudSnapshot.company
            val currentSettings = settingsStore.getCurrentSettingsSnapshot()
            val effectiveSettings = if (remoteCompany != null) {
                val resolvedLogoPath = if (remoteCompany.contractorLogoDataUrl.isNotBlank()) {
                    localRepository.materializeCompanyLogoFromDataUrl(
                        dataUrl = remoteCompany.contractorLogoDataUrl,
                        existingPath = currentSettings.contractorLogoPath
                    )
                } else if (currentSettings.contractorLogoDataUrl.isNotBlank()) {
                    // Remote explicitly cleared logo
                    localRepository.deleteCompanyLogoFile(currentSettings.contractorLogoPath)
                    ""
                } else {
                    currentSettings.contractorLogoPath
                }
                val merged = remoteCompany.toGlobalSettings(resolvedLogoPath)
                localRepository.updateSettings(merged)
                merged
            } else {
                currentSettings
            }

            // All cloud -> phone writes happen in ONE local transaction: much faster than a
            // separate disk write (and screen refresh) for every record.
            localRepository.runInTransaction {
                // Merge Cloud -> Local Room (newer timestamp wins; cloud records missing locally get inserted)
                val localClientsById = localRepository.getAllClientsSnapshot().associateBy { it.id }
                cloudSnapshot.clients.forEach { cloudClient ->
                    if (cloudClient.localId >= 1L) {
                        val local = localClientsById[cloudClient.localId]
                        if (local == null || cloudClient.clientUpdatedAtMs >= local.updatedAt) {
                            localRepository.upsertClientFromCloud(cloudClient.toLocalEntity())
                        }
                    }
                }

                val localPriceBookById = localRepository.getPriceBookSnapshot()
                    .associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
                cloudSnapshot.priceBook.forEach { cloudPb ->
                    val resolvedId = cloudPb.resolvedLowesItemNumber()
                    if (resolvedId.isNotBlank()) {
                        val local = localPriceBookById[resolvedId]
                        val remoteUpdatedMs = cloudPb.effectiveLastUpdatedMs()
                        if (local == null || remoteUpdatedMs >= local.lastUpdated) {
                            localRepository.upsertPriceBookItem(cloudPb.toLocalEntity())
                        }
                    }
                }

                val localTemplatesById = localRepository.getAllTemplatesSnapshot().associateBy { it.id }
                val localTemplateItemsById = localRepository.getAllTemplateItemsSnapshot().associateBy { it.id }
                cloudSnapshot.templates.forEach { cloudTpl ->
                    if (cloudTpl.localId >= 1L) {
                        val local = localTemplatesById[cloudTpl.localId]
                        if (local == null || cloudTpl.clientUpdatedAtMs >= local.updatedAt) {
                            localRepository.upsertTemplateFromCloud(cloudTpl.toLocalEntity())
                        }
                        cloudSnapshot.templateItemsByTemplateLocalId[cloudTpl.localId].orEmpty().forEach { item ->
                            if (item.localId >= 1L) {
                                val entity = item.toLocalEntity()
                                if (localTemplateItemsById[entity.id] != entity) {
                                    localRepository.upsertTemplateItemFromCloud(entity)
                                }
                            }
                        }
                    }
                }

                val localEstimatesById = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                val localLineItemsById = localRepository.getAllLineItemsSnapshot().associateBy { it.id }
                val unsentHere = localRepository.unsentLines.marks()
                cloudSnapshot.estimates.forEach { cloudEst ->
                    if (cloudEst.localId >= 1L) {
                        val local = localEstimatesById[cloudEst.localId]
                        if (local == null || cloudEst.clientUpdatedAtMs >= local.updatedAt) {
                            localRepository.upsertEstimateFromCloud(
                                cloudEst.toLocalEntity(existingLocalPhotoPaths = local?.photoPathsSerialized.orEmpty())
                            )
                        }
                        cloudSnapshot.lineItemsByEstimateLocalId[cloudEst.localId].orEmpty().forEach { li ->
                            if (li.localId >= 1L) {
                                val entity = li.toLocalEntity()
                                val local = localLineItemsById[entity.id]
                                // Skip rows already identical here, and rows changed or deleted here but not sent yet
                                if (local != entity && !LineSync.keepLocal(entity.id, local, unsentHere)) {
                                    localRepository.upsertLineItemFromCloud(entity)
                                }
                            }
                        }
                    }
                }

                // Merge job receipts & change orders AFTER estimates are present locally so foreign-key constraints are satisfied
                val mergedEstimateIds = localRepository.getAllEstimatesSnapshot().map { it.id }.toSet()
                val localReceiptsById = localRepository.getAllReceiptsSnapshot().associateBy { it.id }
                cloudSnapshot.receipts.forEach { cloudRec ->
                    if (cloudRec.localId >= 1L && cloudRec.estimateLocalId in mergedEstimateIds) {
                        val local = localReceiptsById[cloudRec.localId]
                        if (local == null || cloudRec.clientUpdatedAtMs >= local.updatedAt) {
                            localRepository.upsertReceiptFromCloud(
                                cloudRec.toLocalEntity(existingLocalPhotoPath = local?.photoPath.orEmpty())
                            )
                        }
                    }
                }

                val localChangeOrdersById = localRepository.getAllChangeOrdersSnapshot().associateBy { it.id }
                cloudSnapshot.changeOrders.forEach { cloudCo ->
                    if (cloudCo.localId >= 1L && cloudCo.estimateLocalId in mergedEstimateIds) {
                        val local = localChangeOrdersById[cloudCo.localId]
                        if (local == null || cloudCo.clientUpdatedAtMs >= local.updatedAt) {
                            localRepository.upsertChangeOrderFromCloud(cloudCo.toLocalEntity())
                        }
                    }
                }

                val localPhotosByRemote = localRepository.getAllProjectPhotosSnapshot()
                    .filter { it.remotePhotoId.isNotBlank() }
                    .associateBy { it.remotePhotoId }
                cloudSnapshot.jobPhotos.forEach { cloudPhoto ->
                    if (cloudPhoto.estimateLocalId in mergedEstimateIds) {
                        val docId = cloudPhoto.photoId.ifBlank { cloudPhoto.id }
                        val existingLocal = localPhotosByRemote[docId]
                        localRepository.upsertProjectPhotoFromCloud(
                            cloudPhoto.toLocalEntity(existingLocalFilePath = existingLocal?.filePath.orEmpty())
                        )
                    }
                }
            }

            // Ensure starter Price Book / Templates / Initial Estimate exist for brand-new companies
            localRepository.ensureInitialized()
            // Only an admin may delete Price Book items in the cloud, so the clean-up waits for one
            val isAdminHere = (cloudSnapshot.members.firstOrNull { it.userId == currentUserId }?.role ?: initialUserRole) == CompanyRoles.ADMIN
            val clearedNumbers = if (isAdminHere) localRepository.clearStarterNumbers() else emptySet()

            // Push Local -> Cloud for any records missing or newer locally
            var firstError: Throwable? = null

            // Records whose upload fails stay out of the baselines below. Otherwise the live listener would see them
            // missing from the cloud, take that as "a teammate deleted it", and delete them from this phone.
            val failedClientIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val failedTemplateItemIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val failedLineIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val failedReceiptIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val failedChangeOrderIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val failedPhotoDocIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

            val finalClients = localRepository.getAllClientsSnapshot()
            val cloudClientsById = cloudSnapshot.clients.associateBy { it.localId }
            forEachParallel(finalClients) { client ->
                val remote = cloudClientsById[client.id]
                if (remote == null || client.updatedAt > remote.clientUpdatedAtMs) {
                    cloudRepository.upsertClient(currentUserId, companyId, client)
                        .onFailure {
                            failedClientIds.add(client.id)
                            if (firstError == null) firstError = it
                        }
                }
            }

            val finalPriceBook = localRepository.getPriceBookSnapshot()
            val cloudPbById = cloudSnapshot.priceBook.associateBy { it.resolvedLowesItemNumber() }
            val priceBookToPush = finalPriceBook.filter { pb ->
                val remote = cloudPbById[PriceBookIdNormalizer.normalize(pb.lowes_item_number)]
                remote == null || pb.lastUpdated > remote.effectiveLastUpdatedMs()
            }
            val failedPriceBookIds = mutableSetOf<String>()
            if (priceBookToPush.isNotEmpty()) {
                cloudRepository.upsertPriceBookItemsBatch(currentUserId, companyId, priceBookToPush)
                    .onFailure {
                        failedPriceBookIds.addAll(priceBookToPush.map { pb -> pb.lowes_item_number })
                        if (firstError == null) firstError = it
                    }
            }
            // Deleted here, before the live listener starts, or its first read would put the old rows back
            if (failedPriceBookIds.isEmpty()) {
                clearedNumbers.filter { it in cloudPbById }.forEach { number ->
                    cloudRepository.deletePriceBookItem(currentUserId, companyId, number)
                        .onFailure { if (firstError == null) firstError = it }
                }
            }

            val finalTemplates = localRepository.getAllTemplatesSnapshot()
            val finalTemplateItems = localRepository.getAllTemplateItemsSnapshot()
            val cloudTemplatesById = cloudSnapshot.templates.associateBy { it.localId }
            val failedTemplateIds = mutableSetOf<Long>()
            finalTemplates.forEach { tpl ->
                val remote = cloudTemplatesById[tpl.id]
                if (remote == null || tpl.updatedAt > remote.clientUpdatedAtMs) {
                    cloudRepository.upsertTemplate(currentUserId, companyId, tpl)
                        .onFailure {
                            failedTemplateIds.add(tpl.id)
                            if (firstError == null) firstError = it
                        }
                }
            }
            val cloudTplItemIds = cloudSnapshot.templateItemsByTemplateLocalId.values
                .flatten()
                .map { it.templateLocalId to it.localId }
                .toSet()
            forEachParallel(finalTemplateItems) { item ->
                if (item.templateId !in failedTemplateIds && (item.templateId to item.id) !in cloudTplItemIds) {
                    cloudRepository.upsertTemplateItem(currentUserId, companyId, item)
                        .onFailure {
                            failedTemplateItemIds.add(item.id)
                            if (firstError == null) firstError = it
                        }
                }
            }

            val finalEstimates = localRepository.getAllEstimatesSnapshot()
            // Marks first, then the lines: an edit made in between is sent now and keeps its mark for the next upload
            val unsent = localRepository.unsentLines.marks()
            val finalLineItems = localRepository.getAllLineItemsSnapshot()
            val cloudEstById = cloudSnapshot.estimates.associateBy { it.localId }
            val failedEstimateIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            forEachParallel(finalEstimates) { est ->
                val remote = cloudEstById[est.id]
                if (remote == null || est.updatedAt > remote.clientUpdatedAtMs) {
                    cloudRepository.upsertEstimate(currentUserId, companyId, est)
                        .onFailure {
                            failedEstimateIds.add(est.id)
                            if (firstError == null) firstError = it
                        }
                }
            }
            val cloudLineItemIds = cloudSnapshot.lineItemsByEstimateLocalId.values
                .flatten()
                .map { it.estimateLocalId to it.localId }
                .toSet()
            forEachParallel(finalLineItems) { li ->
                val needsSending = (li.estimateId to li.id) !in cloudLineItemIds || li.id in unsent.changed
                if (li.estimateId !in failedEstimateIds && needsSending) {
                    cloudRepository.upsertLineItem(currentUserId, companyId, li)
                        .onFailure {
                            failedLineIds.add(li.id)
                            if (firstError == null) firstError = it
                        }
                }
            }
            // Lines deleted here before the cloud heard about it
            val linesOnPhone = finalLineItems.map { it.id }.toSet()
            val refusedDeletes: MutableSet<Long> = ConcurrentHashMap.newKeySet()
            val linesToDelete = unsent.deleted
                .filter { (id, d) -> id !in linesOnPhone && (d.first to id) in cloudLineItemIds }
                .map { (id, d) -> d.first to id }
            forEachParallel(linesToDelete) { (estimateId, lineId) ->
                cloudRepository.deleteLineItem(currentUserId, companyId, estimateId, lineId)
                    .onFailure {
                        // Not allowed to delete (crew): let the line come back. Anything else: try again later.
                        if (isFirestorePermissionDenied(it)) refusedDeletes.add(lineId) else failedLineIds.add(lineId)
                        if (firstError == null) firstError = it
                    }
            }
            finalLineItems.filter { it.estimateId in failedEstimateIds }.forEach { failedLineIds.add(it.id) }
            localRepository.unsentLines.clear(unsent.without(failedLineIds))
            val undeletedLines = cloudSnapshot.lineItemsByEstimateLocalId.values.flatten()
                .filter { it.localId in refusedDeletes || (it.localId in failedLineIds && it.localId !in linesOnPhone) }
                .map { it.toLocalEntity() }
            undeletedLines.filter { it.id in refusedDeletes }.forEach { localRepository.upsertLineItemFromCloud(it) }

            val finalReceipts = localRepository.getAllReceiptsSnapshot()
            val cloudReceiptsById = cloudSnapshot.receipts.associateBy { it.localId }
            forEachParallel(finalReceipts) { rec ->
                if (rec.estimateId !in failedEstimateIds) {
                    val remote = cloudReceiptsById[rec.id]
                    if (remote == null || rec.updatedAt > remote.clientUpdatedAtMs) {
                        cloudRepository.upsertReceipt(currentUserId, companyId, rec)
                            .onFailure {
                                failedReceiptIds.add(rec.id)
                                if (firstError == null) firstError = it
                            }
                    }
                }
            }

            val finalChangeOrders = localRepository.getAllChangeOrdersSnapshot()
            val cloudChangeOrdersById = cloudSnapshot.changeOrders.associateBy { it.localId }
            forEachParallel(finalChangeOrders) { co ->
                if (co.estimateId !in failedEstimateIds) {
                    val remote = cloudChangeOrdersById[co.id]
                    if (remote == null || co.updatedAt > remote.clientUpdatedAtMs) {
                        cloudRepository.upsertChangeOrder(currentUserId, companyId, co)
                            .onFailure {
                                failedChangeOrderIds.add(co.id)
                                if (firstError == null) firstError = it
                            }
                    }
                }
            }

            val finalPhotos = localRepository.getAllProjectPhotosSnapshot()
            val cloudPhotoIds = cloudSnapshot.jobPhotos
                .map { it.photoId.ifBlank { it.id } }
                .filter { it.isNotBlank() }
                .toSet()
            forEachParallel(finalPhotos, parallelism = 4) { photo ->
                if (photo.estimateId !in failedEstimateIds) {
                    val docId = CloudDocIds.jobPhotoDocId(photo.remotePhotoId, photo.id)
                    if (docId !in cloudPhotoIds) {
                        val storageRes = if (photo.downloadUrl.isBlank() && photo.filePath.isNotBlank()) {
                            photoStorageService.uploadCompressedPhotoFile(
                                companyId = companyId,
                                estimateLocalId = photo.estimateId,
                                photoDocId = docId,
                                localFilePath = photo.filePath,
                                uploadedByUid = photo.uploadedByUid.ifBlank { currentUserId },
                                uploadedByName = photo.uploadedByName,
                                lineItemLocalId = photo.lineItemId,
                                caption = photo.caption
                            )
                        } else null
                        val enriched = photo.copy(
                            remotePhotoId = docId,
                            storagePath = storageRes?.storagePath ?: photo.storagePath.ifBlank {
                                com.example.domain.JobPhotoCompressor.buildFirebaseStoragePath(companyId, photo.estimateId, docId)
                            },
                            downloadUrl = storageRes?.downloadUrl ?: photo.downloadUrl,
                            syncStatus = if (!storageRes?.downloadUrl.isNullOrBlank() || photo.downloadUrl.isNotBlank()) {
                                PhotoSyncStatus.SYNCED.wireValue
                            } else {
                                PhotoSyncStatus.STORAGE_PENDING.wireValue
                            }
                        )
                        localRepository.updateProjectPhoto(enriched)
                        cloudRepository.upsertJobPhoto(currentUserId, companyId, enriched)
                            .onFailure {
                                failedPhotoDocIds.add(docId)
                                if (firstError == null) firstError = it
                            }
                    }
                } else {
                    failedPhotoDocIds.add(CloudDocIds.jobPhotoDocId(photo.remotePhotoId, photo.id))
                }
            }

            // Record baseline snapshots for incremental diff watchers
            syncedSettings = effectiveSettings
            syncedClients = finalClients.filter { it.id !in failedClientIds }.associateBy { it.id }
            syncedPriceBook = finalPriceBook.filter { it.lowes_item_number !in failedPriceBookIds }.associateBy { it.lowes_item_number }
            syncedTemplates = finalTemplates.filter { it.id !in failedTemplateIds }.associateBy { it.id }
            syncedTemplateItems = finalTemplateItems
                .filter { it.id !in failedTemplateItemIds && it.templateId !in failedTemplateIds }.associateBy { it.id }
            syncedEstimates = finalEstimates.filter { it.id !in failedEstimateIds }.associateBy { it.id }
            // A line that couldn't be deleted in the cloud stays in the baseline, so the delete is tried again
            syncedLineItems = (finalLineItems.filter { it.id !in failedLineIds } + undeletedLines).associateBy { it.id }
            syncedReceipts = finalReceipts
                .filter { it.id !in failedReceiptIds && it.estimateId !in failedEstimateIds }.associateBy { it.id }
            syncedChangeOrders = finalChangeOrders
                .filter { it.id !in failedChangeOrderIds && it.estimateId !in failedEstimateIds }.associateBy { it.id }
            syncedJobPhotoIds = localRepository.getAllProjectPhotosSnapshot()
                .map { CloudDocIds.jobPhotoDocId(it.remotePhotoId, it.id) }
                .filter { it !in failedPhotoDocIds }
                .toSet()

            val resolvedRole = cloudSnapshot.members
                .firstOrNull { it.userId == currentUserId }
                ?.role
                ?: initialUserRole

            val existing = _syncState.value
            _syncState.value = CloudSyncUiState(
                status = if (firstError == null) CloudSyncStatus.SYNCED else CloudSyncStatus.ERROR,
                lastSyncedAtMs = if (firstError == null) System.currentTimeMillis() else existing.lastSyncedAtMs,
                errorMessage = firstError?.let { friendlySyncError(it) },
                companyId = companyId,
                companyName = remoteCompany?.name.orEmpty().ifBlank { effectiveSettings.contractorCompany },
                companyOwnerUid = remoteCompany?.ownerUid.orEmpty().ifBlank { existing.companyOwnerUid },
                inviteCode = remoteCompany?.inviteCode.orEmpty(),
                currentUserId = currentUserId,
                currentUserRole = resolvedRole,
                teamMembers = cloudSnapshot.members,
                isTeamActionInProgress = false,
                financialRecords = if (resolvedRole == CompanyRoles.ADMIN) existing.financialRecords else emptyList(),
                monthlyOverheadCost = if (resolvedRole == CompanyRoles.ADMIN) existing.monthlyOverheadCost else 0.0,
                overheadNotes = if (resolvedRole == CompanyRoles.ADMIN) existing.overheadNotes else "",
                syncedEstimatesCount = finalEstimates.size,
                syncedClientsCount = finalClients.size,
                syncedPriceBookCount = finalPriceBook.size,
                syncedTemplatesCount = finalTemplates.size,
                syncedReceiptIds = if (firstError == null) syncedReceipts.keys else existing.syncedReceiptIds,
                activeCompanyJobsCount = existing.activeCompanyJobsCount,
                syncedActiveJobEstimateIds = existing.syncedActiveJobEstimateIds,
                dailyBatchRefreshUsed = cloudSnapshot.dailyBatchRefreshUsed,
                dailyBatchRefreshLimit = DAILY_BATCH_REFRESH_LIMIT,
                customGeminiKey = if (resolvedRole == CompanyRoles.ADMIN) existing.customGeminiKey else CustomGeminiKeyUiState()
            )
            updateAdminFinancialsListener(resolvedRole == CompanyRoles.ADMIN)
            updateAdminPrivateAiConfigListener(resolvedRole == CompanyRoles.ADMIN)
            updateClockPunchesListener(resolvedRole == CompanyRoles.ADMIN)
            return firstError == null
        } finally {
            finishRemoteApply(250L)
        }
    }

    /** Sends uploads a few at a time instead of strictly one after another. */
    private suspend fun <T> forEachParallel(
        items: Iterable<T>,
        parallelism: Int = 8,
        block: suspend (T) -> Unit
    ) = coroutineScope {
        val permits = Semaphore(parallelism)
        items.map { item -> launch { permits.withPermit { block(item) } } }.joinAll()
    }

    private fun startRealtimeCloudListeners() {
        // 1. Company workspace metadata, invite code & shared quoting settings listener
        activeJobs.add(
            scope.launch {
                cloudRepository.observeCompanyWorkspace(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "company") }
                    .collectLatest { remoteCompany ->
                        if (isStopped || remoteCompany == null) return@collectLatest
                        _syncState.update {
                            it.copy(
                                companyName = remoteCompany.name,
                                companyOwnerUid = remoteCompany.ownerUid.ifBlank { it.companyOwnerUid },
                                inviteCode = remoteCompany.inviteCode
                            )
                        }
                        val current = settingsStore.getCurrentSettingsSnapshot()
                        val resolvedLogoPath = if (remoteCompany.contractorLogoDataUrl.isNotBlank()) {
                            localRepository.materializeCompanyLogoFromDataUrl(
                                dataUrl = remoteCompany.contractorLogoDataUrl,
                                existingPath = current.contractorLogoPath
                            )
                        } else if (current.contractorLogoDataUrl.isNotBlank()) {
                            localRepository.deleteCompanyLogoFile(current.contractorLogoPath)
                            ""
                        } else {
                            current.contractorLogoPath
                        }
                        val incoming = remoteCompany.toGlobalSettings(resolvedLogoPath)
                        if (incoming != current && incoming != syncedSettings) {
                            remoteApplies.update { it + 1 }
                            try {
                                syncedSettings = incoming
                                localRepository.updateSettings(incoming)
                                markSyncedNow()
                            } finally {
                                finishRemoteApply(150L)
                            }
                        }
                    }
            }
        )

        // 1b. Company team members real-time listener (also dynamically toggles admin financials access)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeCompanyMembers(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "members") }
                    .collectLatest { members ->
                        if (isStopped) return@collectLatest
                        val myRole = members.firstOrNull { it.userId == currentUserId }?.role
                        val effectiveRole = myRole ?: _syncState.value.currentUserRole
                        _syncState.update { state ->
                            state.copy(
                                teamMembers = members,
                                currentUserRole = effectiveRole
                            )
                        }
                        updateAdminFinancialsListener(effectiveRole == CompanyRoles.ADMIN)
                        updateAdminPrivateAiConfigListener(effectiveRole == CompanyRoles.ADMIN)
                        updateClockPunchesListener(effectiveRole == CompanyRoles.ADMIN)
                    }
            }
        )

        // 1c. Start admin-only private financials & private AI key listeners if currently an admin
        updateAdminFinancialsListener(_syncState.value.isAdmin)
        updateAdminPrivateAiConfigListener(_syncState.value.isAdmin)
        updateClockPunchesListener(_syncState.value.isAdmin)

        // 2. Estimates real-time listener (pulls child lineItems & reflects team edits/deletes)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeEstimates(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "estimates") }
                    .collectLatest { remoteEstimates ->
                        if (isStopped) return@collectLatest
                        val localMap = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                        val remoteIds = remoteEstimates.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        val membersByUid = _syncState.value.teamMembers.associateBy { it.userId }
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteEstimates.forEach { cloudEst ->
                                if (cloudEst.localId >= 1L) {
                                    val local = localMap[cloudEst.localId]
                                    if (local == null || cloudEst.clientUpdatedAtMs > local.updatedAt) {
                                        val fallbackActorName = cloudEst.updatedByName.ifBlank {
                                            membersByUid[cloudEst.updatedByUid]?.displayName.orEmpty()
                                        }
                                        val converted = cloudEst.toLocalEntity(local?.photoPathsSerialized.orEmpty())
                                            .let { entity ->
                                                if (entity.lastUpdatedByName.isBlank() && fallbackActorName.isNotBlank()) {
                                                    entity.copy(lastUpdatedByName = fallbackActorName)
                                                } else entity
                                            }
                                        localRepository.upsertEstimateFromCloud(converted)
                                        syncedEstimates = syncedEstimates + (converted.id to converted)
                                        cloudRepository.fetchLineItemsForEstimate(currentUserId, companyId, cloudEst.localId)
                                            .onSuccess { items ->
                                                reconcileRemoteLineItemsForEstimate(
                                                    estimateId = cloudEst.localId,
                                                    remoteItems = items
                                                )
                                            }
                                        changed = true
                                    }
                                }
                            }
                            // Remove locally only if previously synced and deleted by a teammate
                            val deletedRemotely = syncedEstimates.keys - remoteIds
                            deletedRemotely.forEach { removedId ->
                                localRepository.deleteEstimateFromCloud(removedId)
                                syncedEstimates = syncedEstimates - removedId
                                syncedLineItems = syncedLineItems.filterValues { it.estimateId != removedId }
                                changed = true
                            }
                            if (changed) {
                                _syncState.update {
                                    it.copy(
                                        status = CloudSyncStatus.SYNCED,
                                        lastSyncedAtMs = System.currentTimeMillis(),
                                        syncedEstimatesCount = remoteEstimates.size
                                    )
                                }
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 2b. Real-time line-items listener for the currently open job so any teammate's
        // line-item add/edit/delete appears immediately without waiting for manual refresh.
        activeJobs.add(
            scope.launch {
                @OptIn(ExperimentalCoroutinesApi::class)
                localRepository.activeEstimateIdFlow
                    .distinctUntilChanged()
                    .flatMapLatest { activeEstId ->
                        if (activeEstId == null || activeEstId < 1L) {
                            flowOf<Pair<Long, List<CloudLineItem>>?>(null)
                        } else {
                            cloudRepository.observeLineItemsForEstimate(currentUserId, companyId, activeEstId)
                                .catch { error -> handleListenerStreamError(error, "lineItems") }
                                .map { items -> activeEstId to items }
                        }
                    }
                    .collectLatest { payload ->
                        if (isStopped || payload == null) return@collectLatest
                        val (estId, remoteItems) = payload
                        syncMutex.withLock {
                            if (isStopped) return@withLock
                            val localEstExists = localRepository.getAllEstimatesSnapshot().any { it.id == estId }
                            if (!localEstExists) return@withLock
                            remoteApplies.update { it + 1 }
                            try {
                                val anyChanged = reconcileRemoteLineItemsForEstimate(
                                    estimateId = estId,
                                    remoteItems = remoteItems
                                )
                                if (anyChanged) {
                                    markSyncedNow()
                                }
                            } finally {
                                finishRemoteApply(120L)
                            }
                        }
                    }
            }
        )

        // 2c. Active Company Jobs (`/companies/{companyId}/jobs`) real-time listener so every
        // crew member immediately receives Won / In Progress jobs and their locked approved_scope.
        activeJobs.add(
            scope.launch {
                cloudRepository.observeActiveCompanyJobs(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "activeJobs") }
                    .collectLatest { remoteJobs ->
                        if (isStopped) return@collectLatest
                        val syncedIds = remoteJobs.mapNotNull { it.estimateLocalId.takeIf { id -> id >= 1L } }.toSet()
                        val inProgressCount = remoteJobs.count {
                            EstimateStatus.fromWire(it.status) == EstimateStatus.WON_IN_PROGRESS
                        }
                        val localMap = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteJobs.forEach { cloudJob ->
                                val estId = cloudJob.estimateLocalId
                                if (estId >= 1L) {
                                    val local = localMap[estId]
                                    val snapshot = ApprovedScopeSnapshot.fromFirestoreMap(cloudJob.approved_scope)
                                    if (local != null && snapshot != null) {
                                        val needsScopeLock = local.approvedScopeJson.isBlank()
                                        val remoteIsNewer = cloudJob.clientUpdatedAtMs > local.updatedAt
                                        if (needsScopeLock || remoteIsNewer) {
                                            val remoteStatus = EstimateStatus.fromWire(cloudJob.status)
                                            val remoteChecklist = if (cloudJob.checklistItems.isNotEmpty()) {
                                                val parsed = JobChecklistManager.fromFirestoreMaps(cloudJob.checklistItems)
                                                if (parsed.isNotEmpty()) JobChecklistManager.serialize(parsed) else ""
                                            } else ""
                                            val updated = local.copy(
                                                status = if (remoteIsNewer) remoteStatus.wireValue else local.status,
                                                scopeStatus = if (remoteIsNewer) {
                                                    ScopeStatus.fromWire(cloudJob.scopeStatus).wireValue
                                                } else local.scopeStatus,
                                                approvedScopeJson = local.approvedScopeJson.ifBlank { snapshot.toJson() },
                                                approvedAtMs = local.approvedAtMs ?: cloudJob.wonAtMs.takeIf { it > 0L } ?: snapshot.lockedAtMs,
                                                checklistJson = if (remoteIsNewer && remoteChecklist.isNotBlank()) {
                                                    remoteChecklist
                                                } else {
                                                    local.checklistJson.ifBlank { remoteChecklist }
                                                },
                                                scheduledDateMs = if (remoteIsNewer) {
                                                    cloudJob.resolvedScheduledDateMs()
                                                } else {
                                                    local.scheduledDateMs ?: cloudJob.resolvedScheduledDateMs()
                                                },
                                                lastUpdatedByName = cloudJob.updatedByName.ifBlank { local.lastUpdatedByName },
                                                lastUpdatedByUid = cloudJob.updatedByUid.ifBlank { local.lastUpdatedByUid },
                                                updatedAt = maxOf(local.updatedAt, cloudJob.clientUpdatedAtMs)
                                            )
                                            localRepository.upsertEstimateFromCloud(updated)
                                            syncedEstimates = syncedEstimates + (updated.id to updated)
                                            changed = true
                                        }
                                    }
                                }
                            }
                            _syncState.update { state ->
                                state.copy(
                                    status = if (changed) CloudSyncStatus.SYNCED else state.status,
                                    lastSyncedAtMs = if (changed) System.currentTimeMillis() else state.lastSyncedAtMs,
                                    activeCompanyJobsCount = inProgressCount,
                                    syncedActiveJobEstimateIds = syncedIds
                                )
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 3. Clients real-time listener
        activeJobs.add(
            scope.launch {
                cloudRepository.observeClients(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "clients") }
                    .collectLatest { remoteClients ->
                        if (isStopped) return@collectLatest
                        val localMap = localRepository.getAllClientsSnapshot().associateBy { it.id }
                        val remoteIds = remoteClients.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteClients.forEach { cloudClient ->
                                if (cloudClient.localId >= 1L) {
                                    val local = localMap[cloudClient.localId]
                                    if (local == null || cloudClient.clientUpdatedAtMs > local.updatedAt) {
                                        val converted = cloudClient.toLocalEntity()
                                        localRepository.upsertClientFromCloud(converted)
                                        syncedClients = syncedClients + (converted.id to converted)
                                        changed = true
                                    }
                                }
                            }
                            val deletedRemotely = syncedClients.keys - remoteIds
                            deletedRemotely.forEach { removedId ->
                                localRepository.deleteClientFromCloud(removedId)
                                syncedClients = syncedClients - removedId
                                changed = true
                            }
                            if (changed) {
                                _syncState.update {
                                    it.copy(
                                        status = CloudSyncStatus.SYNCED,
                                        lastSyncedAtMs = System.currentTimeMillis(),
                                        syncedClientsCount = remoteClients.size
                                    )
                                }
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 4. Company Shared Price Book real-time listener (companies/{companyId}/price_book)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeCompanyPriceBook(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "price_book") }
                    .collectLatest { remoteItems ->
                        if (isStopped) return@collectLatest
                        val localMap = localRepository.getPriceBookSnapshot()
                            .associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
                        val remoteIds = remoteItems
                            .mapNotNull { it.resolvedLowesItemNumber().takeIf { id -> id.isNotBlank() } }
                            .toSet()
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteItems.forEach { cloudPb ->
                                val resolvedId = cloudPb.resolvedLowesItemNumber()
                                if (resolvedId.isNotBlank()) {
                                    val local = localMap[resolvedId]
                                    val remoteUpdatedMs = cloudPb.effectiveLastUpdatedMs()
                                    val converted = cloudPb.toLocalEntity()
                                    val differsFromLocal = local == null ||
                                        remoteUpdatedMs > local.lastUpdated ||
                                        (remoteUpdatedMs == local.lastUpdated && local != converted)
                                    if (differsFromLocal) {
                                        localRepository.upsertPriceBookItem(converted)
                                        syncedPriceBook = syncedPriceBook + (converted.lowes_item_number to converted)
                                        changed = true
                                    }
                                }
                            }
                            val deletedIds = syncedPriceBook.keys - remoteIds
                            deletedIds.forEach { itemId ->
                                localRepository.deletePriceBookItemFromCloud(itemId)
                                syncedPriceBook = syncedPriceBook - itemId
                                changed = true
                            }
                            if (changed) {
                                _syncState.update {
                                    it.copy(
                                        status = CloudSyncStatus.SYNCED,
                                        lastSyncedAtMs = System.currentTimeMillis(),
                                        syncedPriceBookCount = remoteItems.size
                                    )
                                }
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 4b. Company Daily Batch Price Refresh Rate Limit real-time listener (15/day per companyId)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeDailyBatchRefreshCount(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "rateLimits") }
                    .collectLatest { usedCount ->
                        if (isStopped) return@collectLatest
                        _syncState.update {
                            it.copy(
                                dailyBatchRefreshUsed = usedCount,
                                dailyBatchRefreshLimit = DAILY_BATCH_REFRESH_LIMIT
                            )
                        }
                    }
            }
        )

        // 5. Templates real-time listener
        activeJobs.add(
            scope.launch {
                cloudRepository.observeTemplates(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "templates") }
                    .collectLatest { remoteTemplates ->
                        if (isStopped) return@collectLatest
                        val localMap = localRepository.getAllTemplatesSnapshot().associateBy { it.id }
                        val remoteIds = remoteTemplates.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        remoteApplies.update { it + 1 }
                        try {
                            remoteTemplates.forEach { cloudTpl ->
                                if (cloudTpl.localId >= 1L) {
                                    val local = localMap[cloudTpl.localId]
                                    if (local == null || cloudTpl.clientUpdatedAtMs > local.updatedAt) {
                                        val converted = cloudTpl.toLocalEntity()
                                        localRepository.upsertTemplateFromCloud(converted)
                                        syncedTemplates = syncedTemplates + (converted.id to converted)
                                        cloudRepository.fetchTemplateItems(currentUserId, companyId, cloudTpl.localId)
                                            .onSuccess { items ->
                                                items.forEach { item ->
                                                    if (item.localId >= 1L) {
                                                        val localItem = item.toLocalEntity()
                                                        localRepository.upsertTemplateItemFromCloud(localItem)
                                                        syncedTemplateItems = syncedTemplateItems + (localItem.id to localItem)
                                                    }
                                                }
                                            }
                                    }
                                }
                            }
                            val deletedRemotely = syncedTemplates.keys - remoteIds
                            deletedRemotely.forEach { removedId ->
                                localRepository.deleteTemplateFromCloud(removedId)
                                syncedTemplates = syncedTemplates - removedId
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 6. Company Job Receipts real-time listener (tracks actual spend across all team members)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeReceipts(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "receipts") }
                    .collectLatest { remoteReceipts ->
                        if (isStopped) return@collectLatest
                        val localEstIds = localRepository.getAllEstimatesSnapshot().map { it.id }.toSet()
                        val localMap = localRepository.getAllReceiptsSnapshot().associateBy { it.id }
                        val remoteIds = remoteReceipts.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteReceipts.forEach { cloudRec ->
                                if (cloudRec.localId >= 1L && cloudRec.estimateLocalId in localEstIds) {
                                    val local = localMap[cloudRec.localId]
                                    if (local == null || cloudRec.clientUpdatedAtMs > local.updatedAt) {
                                        val converted = cloudRec.toLocalEntity(
                                            existingLocalPhotoPath = local?.photoPath.orEmpty()
                                        )
                                        localRepository.upsertReceiptFromCloud(converted)
                                        syncedReceipts = syncedReceipts + (converted.id to converted)
                                        changed = true
                                    }
                                }
                            }
                            val deletedRemotely = syncedReceipts.keys - remoteIds
                            deletedRemotely.forEach { removedId ->
                                localRepository.deleteReceiptFromCloud(removedId)
                                syncedReceipts = syncedReceipts - removedId
                                changed = true
                            }
                            if (changed) {
                                _syncState.update {
                                    it.copy(
                                        status = CloudSyncStatus.SYNCED,
                                        lastSyncedAtMs = System.currentTimeMillis(),
                                        errorMessage = null,
                                        syncedReceiptIds = syncedReceipts.keys
                                    )
                                }
                            } else if (_syncState.value.syncedReceiptIds != syncedReceipts.keys) {
                                _syncState.update { it.copy(syncedReceiptIds = syncedReceipts.keys) }
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 6b. Labor time entries (actual hours). Errors are logged quietly: until the updated Firestore
        //     rules are published, the collection is denied and this must not flag the whole sync as broken.
        activeJobs.add(
            scope.launch {
                cloudRepository.observeLaborEntries(currentUserId, companyId)
                    .catch { error -> Log.w(SYNC_TAG, "Labor entries listener unavailable: ${error.message}") }
                    .collectLatest { remote ->
                        if (isStopped) return@collectLatest
                        val localById = localRepository.getAllLaborEntriesSnapshot().associateBy { it.id }
                        val remoteIds = remote.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        var waitingOnJob = emptyList<CloudLaborEntry>()
                        remote.forEach { cloud ->
                            if (cloud.localId < 1L) return@forEach
                            if (cloud.replaces(localById[cloud.localId])) {
                                if (localRepository.upsertLaborEntryFromCloud(cloud.toLocalEntity())) {
                                    syncedLaborIds = syncedLaborIds + cloud.localId
                                } else waitingOnJob = waitingOnJob + cloud
                            } else {
                                syncedLaborIds = syncedLaborIds + cloud.localId
                            }
                        }
                        (syncedLaborIds - remoteIds).forEach { removedId ->
                            localRepository.deleteLaborEntry(removedId)
                            syncedLaborIds = syncedLaborIds - removedId
                        }
                        // Catch up entries logged while offline or before the rules were published: this user's own, and
                        // hours typed in here for someone else
                        val typedForOthers = localRepository.unsentHours.ids()
                        localById.values
                            .filter {
                                it.id !in remoteIds && it.id !in syncedLaborIds &&
                                    (it.workerUid == currentUserId || it.id in typedForOthers)
                            }
                            .forEach { pushLaborEntryNow(it) }
                        // Somebody clocked into a job they just made, and the job isn't on this phone yet. Nothing else would
                        // bring the punch back until the next one, so look again. Hours on a deleted job never land.
                        var wait = 1_000L
                        while (waitingOnJob.isNotEmpty() && wait < 300_000L) {
                            delay(wait)
                            wait *= 2
                            val landed = waitingOnJob.filter { localRepository.upsertLaborEntryFromCloud(it.toLocalEntity()) }
                            syncedLaborIds = syncedLaborIds + landed.map { it.localId }
                            waitingOnJob = waitingOnJob - landed.toSet()
                        }
                    }
            }
        )

        // 6b2. Calendar meetings / appointments (everyone in the company). Until the updated rules are
        //      published this quietly fails and meetings stay on the phone that made them.
        activeJobs.add(
            scope.launch {
                cloudRepository.observeCalendarEvents(currentUserId, companyId)
                    .catch { error -> Log.w(SYNC_TAG, "Calendar listener unavailable: ${error.message}") }
                    .collectLatest { remote ->
                        if (isStopped) return@collectLatest
                        val localById = localRepository.getAllCalendarEventsSnapshot().associateBy { it.id }
                        val remoteIds = remote.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        remote.forEach { cloud ->
                            if (cloud.localId < 1L) return@forEach
                            val local = localById[cloud.localId]
                            if (local == null || cloud.clientUpdatedAtMs > local.updatedAt) {
                                localRepository.upsertCalendarEvent(cloud.toLocalEntity())
                            } else if (local.updatedAt > cloud.clientUpdatedAtMs) {
                                pushCalendarEventNow(local)
                            }
                            syncedCalendarEventIds = syncedCalendarEventIds + cloud.localId
                        }
                        (syncedCalendarEventIds - remoteIds).forEach { removedId ->
                            localRepository.deleteCalendarEvent(removedId)
                            syncedCalendarEventIds = syncedCalendarEventIds - removedId
                        }
                        localById.values
                            .filter { it.id !in remoteIds && it.id !in syncedCalendarEventIds }
                            .forEach { pushCalendarEventNow(it) }
                    }
            }
        )

        // 6c. Saved invoices + billing flags (admin-only). Crew can't read these, and until the updated
        //     rules are published nobody can, so errors are logged quietly instead of flagging the sync.
        if (_syncState.value.isAdmin) {
            activeJobs.add(
                scope.launch {
                    cloudRepository.observeInvoices(currentUserId, companyId)
                        .catch { error -> Log.w(SYNC_TAG, "Invoices listener unavailable: ${error.message}") }
                        .collectLatest { remote ->
                            if (isStopped) return@collectLatest
                            val localById = localRepository.getAllInvoicesSnapshot().associateBy { it.id }
                            val remoteIds = remote.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                            remote.forEach { cloud ->
                                if (cloud.localId < 1L) return@forEach
                                val local = localById[cloud.localId]
                                if (local == null || cloud.clientUpdatedAtMs > local.updatedAt) {
                                    if (localRepository.upsertInvoiceFromCloud(cloud.toLocalEntity())) {
                                        syncedInvoiceIds = syncedInvoiceIds + cloud.localId
                                    }
                                } else {
                                    syncedInvoiceIds = syncedInvoiceIds + cloud.localId
                                    if (local.updatedAt > cloud.clientUpdatedAtMs) pushInvoiceNow(local)
                                }
                            }
                            (syncedInvoiceIds - remoteIds).forEach { removedId ->
                                localRepository.deleteInvoice(removedId)
                                syncedInvoiceIds = syncedInvoiceIds - removedId
                            }
                            // Catch up invoices saved offline or before the rules were published
                            localById.values
                                .filter { it.id !in remoteIds && it.id !in syncedInvoiceIds }
                                .forEach { pushInvoiceNow(it) }
                        }
                }
            )
            activeJobs.add(
                scope.launch {
                    // Jobs a crew member started from the time clock ("T&M – client") are marked
                    // Time & Materials here, since only admins can write billing flags.
                    val tmTitledIds = localRepository.allEstimates
                        .map { list -> list.filter { it.projectTitle.startsWith(EstimateEntity.TM_TITLE_PREFIX) }.map { it.id }.toSet() }
                        .distinctUntilChanged()
                    cloudRepository.observeBilling(currentUserId, companyId)
                        .catch { error -> Log.w(SYNC_TAG, "Billing listener unavailable: ${error.message}") }
                        .combine(tmTitledIds) { remote, tmIds -> remote to tmIds }
                        .collectLatest { (remote, tmIds) ->
                            if (isStopped) return@collectLatest
                            val estimatesById = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                            val remoteJobIds = mutableSetOf<Long>()
                            remote.forEach { doc ->
                                if (doc.id == CloudDocIds.BILLING_SETTINGS_DOC_ID) {
                                    val (localCost, localUpdated) = localRepository.getCrewCost()
                                    if (doc.clientUpdatedAtMs > localUpdated) {
                                        localRepository.setCrewCost(doc.crewCostPerHour, doc.clientUpdatedAtMs)
                                    } else if (localUpdated > doc.clientUpdatedAtMs) {
                                        pushCrewCostNow(localCost, localUpdated)
                                    }
                                } else if (doc.estimateLocalId >= 1L) {
                                    remoteJobIds += doc.estimateLocalId
                                    val est = estimatesById[doc.estimateLocalId]
                                    if (est != null && est.isTimeAndMaterials != doc.timeAndMaterials) {
                                        localRepository.setEstimateTimeAndMaterials(est.id, doc.timeAndMaterials)
                                    }
                                    if (est != null) {
                                        val rates = QuoteRates.newer(local = est.lockedRates, cloud = doc.lockedRates)
                                        if (est.isClosedOut != doc.closedOut || est.lockedRates != rates) {
                                            localRepository.applyCloseOutFromCloud(est.id, doc.closedOut, rates)
                                        }
                                        // Sent or closed out offline, before rates were saved with it, or by an older app
                                        if (rates != doc.lockedRates) pushJobBillingNow(est.id)
                                    }
                                }
                            }
                            val autoTm = tmIds.filter { id -> id !in remoteJobIds && estimatesById[id]?.isTimeAndMaterials == false }
                            autoTm.forEach { localRepository.setEstimateTimeAndMaterials(it, true) }
                            // Push T&M / closed-out flags set on this phone that the cloud doesn't have yet
                            estimatesById.values
                                .filter { (it.isTimeAndMaterials || it.isClosedOut || it.lockedRates.isNotBlank() || it.id in autoTm) && it.id !in remoteJobIds }
                                .forEach { pushJobBillingNow(it.id) }
                            if (remote.none { it.id == CloudDocIds.BILLING_SETTINGS_DOC_ID }) {
                                val (localCost, localUpdated) = localRepository.getCrewCost()
                                if (localUpdated > 0L) pushCrewCostNow(localCost, localUpdated)
                            }
                        }
                }
            )
        }

        // 7. Company Change Orders real-time listener (mid-job extras synced across all team members)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeChangeOrders(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "changeOrders") }
                    .collectLatest { remoteCos ->
                        if (isStopped) return@collectLatest
                        val localEstIds = localRepository.getAllEstimatesSnapshot().map { it.id }.toSet()
                        val localMap = localRepository.getAllChangeOrdersSnapshot().associateBy { it.id }
                        val remoteIds = remoteCos.mapNotNull { it.localId.takeIf { id -> id >= 1L } }.toSet()
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remoteCos.forEach { cloudCo ->
                                if (cloudCo.localId >= 1L && cloudCo.estimateLocalId in localEstIds) {
                                    val local = localMap[cloudCo.localId]
                                    if (local == null || cloudCo.clientUpdatedAtMs > local.updatedAt) {
                                        val converted = cloudCo.toLocalEntity()
                                        localRepository.upsertChangeOrderFromCloud(converted)
                                        syncedChangeOrders = syncedChangeOrders + (converted.id to converted)
                                        changed = true
                                    }
                                }
                            }
                            val deletedRemotely = syncedChangeOrders.keys - remoteIds
                            deletedRemotely.forEach { removedId ->
                                localRepository.deleteChangeOrderFromCloud(removedId)
                                syncedChangeOrders = syncedChangeOrders - removedId
                                changed = true
                            }
                            if (changed) {
                                markSyncedNow()
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )

        // 8. Company Job-Site Photos real-time listener (shared crew gallery across estimators & field crew)
        activeJobs.add(
            scope.launch {
                cloudRepository.observeJobPhotos(currentUserId, companyId)
                    .catch { error -> handleListenerStreamError(error, "jobPhotos") }
                    .collectLatest { remotePhotos ->
                        if (isStopped) return@collectLatest
                        val localEstIds = localRepository.getAllEstimatesSnapshot().map { it.id }.toSet()
                        val localByRemote = localRepository.getAllProjectPhotosSnapshot()
                            .filter { it.remotePhotoId.isNotBlank() }
                            .associateBy { it.remotePhotoId }
                        val remoteIds = remotePhotos
                            .map { it.photoId.ifBlank { it.id } }
                            .filter { it.isNotBlank() }
                            .toSet()
                        var changed = false
                        remoteApplies.update { it + 1 }
                        try {
                            remotePhotos.forEach { cloudPhoto ->
                                val docId = cloudPhoto.photoId.ifBlank { cloudPhoto.id }
                                if (docId.isNotBlank() && cloudPhoto.estimateLocalId in localEstIds) {
                                    val existing = localByRemote[docId]
                                    val converted = cloudPhoto.toLocalEntity(existingLocalFilePath = existing?.filePath.orEmpty())
                                    if (existing == null ||
                                        existing.caption != converted.caption ||
                                        existing.category != converted.category ||
                                        existing.downloadUrl != converted.downloadUrl ||
                                        existing.syncStatus != converted.syncStatus
                                    ) {
                                        localRepository.upsertProjectPhotoFromCloud(converted)
                                        changed = true
                                    }
                                    syncedJobPhotoIds = syncedJobPhotoIds + docId
                                }
                            }
                            val deletedRemotely = syncedJobPhotoIds - remoteIds
                            deletedRemotely.forEach { removedRemoteId ->
                                localRepository.deleteProjectPhotoFromCloudByRemoteId(removedRemoteId)
                                syncedJobPhotoIds = syncedJobPhotoIds - removedRemoteId
                                changed = true
                            }
                            if (changed) {
                                markSyncedNow()
                            }
                        } finally {
                            finishRemoteApply(150L)
                        }
                    }
            }
        )
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun startLocalPushWatchers() {
        // Push Estimates diff
        activeJobs.add(
            scope.launch {
                localRepository.everyEstimate.debounce(650L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.everyEstimate.first()
                        val currentMap = list.associateBy { it.id }
                        val deletedIds = syncedEstimates.keys - currentMap.keys
                        val changed = currentMap.values.filter { syncedEstimates[it.id] != it }
                        if (deletedIds.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        val fallbackActorName = _syncState.value.teamMembers
                            .firstOrNull { it.userId == currentUserId }
                            ?.displayName
                            .orEmpty()
                        val priceBookSnapshot = if (changed.any { it.hasLockedApprovedScope && it.estimateStatus().isApprovedOrWon }) {
                            localRepository.getPriceBookSnapshot()
                        } else emptyList()
                        changed.forEach { est ->
                            val enriched = if (est.lastUpdatedByName.isBlank() && fallbackActorName.isNotBlank()) {
                                est.copy(lastUpdatedByName = fallbackActorName, lastUpdatedByUid = currentUserId)
                            } else {
                                est
                            }
                            cloudRepository.upsertEstimate(currentUserId, companyId, enriched)
                                .onFailure { if (failed == null) failed = it }
                            val lockedSnapshot = enriched.approvedScopeSnapshot()
                            if (lockedSnapshot != null && enriched.estimateStatus().isApprovedOrWon) {
                                val estLines = localRepository.getLineItemsSnapshot(enriched.id)
                                val approvedCos = localRepository.getChangeOrdersForEstimate(enriched.id).filter { it.isApproved }
                                cloudRepository.upsertActiveCompanyJob(
                                    userId = currentUserId,
                                    companyId = companyId,
                                    estimate = enriched,
                                    snapshot = lockedSnapshot,
                                    currentLineItems = estLines,
                                    priceBook = priceBookSnapshot,
                                    approvedChangeOrders = approvedCos
                                ).onFailure { if (failed == null) failed = it }
                            }
                        }
                        deletedIds.forEach { id ->
                            cloudRepository.deleteEstimate(currentUserId, companyId, id)
                                .onFailure { if (failed == null) failed = it }
                        }
                        if (failed == null) {
                            syncedEstimates = currentMap
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.SYNCED,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    errorMessage = null,
                                    syncedEstimatesCount = currentMap.size
                                )
                            }
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Line Items diff
        activeJobs.add(
            scope.launch {
                localRepository.allLineItems.debounce(650L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val unsent = localRepository.unsentLines.marks()
                        val list = localRepository.allLineItems.first()
                        val currentMap = list.associateBy { it.id }
                        val deleted = syncedLineItems.filterKeys { it !in currentMap }.values
                        val changed = currentMap.values.filter { syncedLineItems[it.id] != it }
                        if (deleted.isEmpty() && changed.isEmpty()) {
                            localRepository.unsentLines.clear(unsent.copy(deleted = emptyMap()))
                            return@withLock
                        }

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        val parentsNeeded = changed.map { it.estimateId }.distinct()
                        val localEsts = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                        parentsNeeded.forEach { estId ->
                            if (estId !in syncedEstimates) {
                                localEsts[estId]?.let { parentEst ->
                                    cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                                        .onSuccess { syncedEstimates = syncedEstimates + (estId to parentEst) }
                                        .onFailure { if (failed == null) failed = it }
                                }
                            }
                        }
                        changed.forEach { li ->
                            if (li.estimateId in syncedEstimates) {
                                cloudRepository.upsertLineItem(currentUserId, companyId, li)
                                    .onFailure { if (failed == null) failed = it }
                            }
                        }
                        val deletesDone = mutableSetOf<Long>()
                        deleted.forEach { oldLi ->
                            if (oldLi.estimateId in syncedEstimates) {
                                cloudRepository.deleteLineItem(currentUserId, companyId, oldLi.estimateId, oldLi.id)
                                    .onSuccess { deletesDone.add(oldLi.id) }
                                    .onFailure {
                                        // Not allowed to delete (crew): stop holding the line back
                                        if (isFirestorePermissionDenied(it)) deletesDone.add(oldLi.id)
                                        if (failed == null) failed = it
                                    }
                            }
                        }
                        localRepository.unsentLines.clear(
                            UnsentLines.Marks(deleted = unsent.deleted.filterKeys { it in deletesDone })
                        )
                        if (failed == null) {
                            localRepository.unsentLines.clear(unsent.copy(deleted = emptyMap()))
                            syncedLineItems = currentMap
                            markSyncedNow()
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Clients diff
        activeJobs.add(
            scope.launch {
                localRepository.allClients.debounce(650L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.allClients.first()
                        val currentMap = list.associateBy { it.id }
                        val deletedIds = syncedClients.keys - currentMap.keys
                        val changed = currentMap.values.filter { syncedClients[it.id] != it }
                        if (deletedIds.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        changed.forEach { c ->
                            cloudRepository.upsertClient(currentUserId, companyId, c)
                                .onFailure { if (failed == null) failed = it }
                        }
                        deletedIds.forEach { id ->
                            cloudRepository.deleteClient(currentUserId, companyId, id)
                                .onFailure { if (failed == null) failed = it }
                        }
                        if (failed == null) {
                            syncedClients = currentMap
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.SYNCED,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    errorMessage = null,
                                    syncedClientsCount = currentMap.size
                                )
                            }
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Company Price Book diff
        activeJobs.add(
            scope.launch {
                localRepository.priceBookItems.debounce(800L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.priceBookItems.first()
                        val currentMap = list.associateBy { it.lowes_item_number }
                        val deletedIds = syncedPriceBook.keys - currentMap.keys
                        val changed = currentMap.values.filter { syncedPriceBook[it.lowes_item_number] != it }
                        if (deletedIds.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        if (changed.isNotEmpty()) {
                            cloudRepository.upsertPriceBookItemsBatch(currentUserId, companyId, changed)
                                .onFailure { if (failed == null) failed = it }
                        }
                        deletedIds.forEach { itemId ->
                            cloudRepository.deletePriceBookItem(currentUserId, companyId, itemId)
                                .onFailure { if (failed == null) failed = it }
                        }
                        if (failed == null) {
                            syncedPriceBook = currentMap
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.SYNCED,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    errorMessage = null,
                                    syncedPriceBookCount = currentMap.size
                                )
                            }
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Templates diff
        activeJobs.add(
            scope.launch {
                localRepository.allTemplates.debounce(700L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.allTemplates.first()
                        val currentMap = list.associateBy { it.id }
                        val deletedIds = syncedTemplates.keys - currentMap.keys
                        val changed = currentMap.values.filter { syncedTemplates[it.id] != it }
                        if (deletedIds.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        changed.forEach { tpl ->
                            cloudRepository.upsertTemplate(currentUserId, companyId, tpl)
                                .onFailure { if (failed == null) failed = it }
                        }
                        deletedIds.forEach { id ->
                            cloudRepository.deleteTemplate(currentUserId, companyId, id)
                                .onFailure { if (failed == null) failed = it }
                        }
                        if (failed == null) {
                            syncedTemplates = currentMap
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.SYNCED,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    errorMessage = null,
                                    syncedTemplatesCount = currentMap.size
                                )
                            }
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Template Items diff
        activeJobs.add(
            scope.launch {
                localRepository.allTemplateItems.debounce(700L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.allTemplateItems.first()
                        val currentMap = list.associateBy { it.id }
                        val deleted = syncedTemplateItems.filterKeys { it !in currentMap }.values
                        val changed = currentMap.values.filter { syncedTemplateItems[it.id] != it }
                        if (deleted.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        val localTpls = localRepository.getAllTemplatesSnapshot().associateBy { it.id }
                        changed.map { it.templateId }.distinct().forEach { tplId ->
                            if (tplId !in syncedTemplates) {
                                localTpls[tplId]?.let { parent ->
                                    cloudRepository.upsertTemplate(currentUserId, companyId, parent)
                                        .onSuccess { syncedTemplates = syncedTemplates + (tplId to parent) }
                                        .onFailure { if (failed == null) failed = it }
                                }
                            }
                        }
                        changed.forEach { item ->
                            if (item.templateId in syncedTemplates) {
                                cloudRepository.upsertTemplateItem(currentUserId, companyId, item)
                                    .onFailure { if (failed == null) failed = it }
                            }
                        }
                        deleted.forEach { oldItem ->
                            if (oldItem.templateId in syncedTemplates) {
                                cloudRepository.deleteTemplateItem(currentUserId, companyId, oldItem.templateId, oldItem.id)
                                    .onFailure { if (failed == null) failed = it }
                            }
                        }
                        if (failed == null) {
                            syncedTemplateItems = currentMap
                            markSyncedNow()
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Shared Company Quoting Rates & Branding diff
        activeJobs.add(
            scope.launch {
                localRepository.settingsFlow.debounce(800L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val settings = localRepository.settingsFlow.first()
                        if (settings == syncedSettings) return@withLock
                        val isAdmin = _syncState.value.isAdmin
                        if (!isAdmin) {
                            syncedSettings = settings
                            return@withLock
                        }
                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        val fallbackName = _syncState.value.companyName.ifBlank { settings.contractorCompany }
                        cloudRepository.updateCompanySettings(
                            userId = currentUserId,
                            companyId = companyId,
                            fallbackCompanyName = fallbackName,
                            settings = settings,
                            isAdmin = true
                        )
                            .onSuccess {
                                syncedSettings = settings
                                markSyncedNow()
                            }
                            .onFailure { reportPushFailure(it) }
                    }
                }
            }
        )

        // Push Job Receipts diff
        activeJobs.add(
            scope.launch {
                localRepository.allReceipts.debounce(650L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.allReceipts.first()
                        val currentMap = list.associateBy { it.id }
                        val deletedIds = syncedReceipts.keys - currentMap.keys
                        val changed = currentMap.values.filter { syncedReceipts[it.id] != it }
                        if (deletedIds.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        val localEsts = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                        changed.map { it.estimateId }.distinct().forEach { estId ->
                            if (estId !in syncedEstimates) {
                                localEsts[estId]?.let { parentEst ->
                                    cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                                        .onSuccess { syncedEstimates = syncedEstimates + (estId to parentEst) }
                                        .onFailure { if (failed == null) failed = it }
                                }
                            }
                        }
                        changed.forEach { rec ->
                            cloudRepository.upsertReceipt(currentUserId, companyId, rec)
                                .onFailure { if (failed == null) failed = it }
                        }
                        deletedIds.forEach { id ->
                            cloudRepository.deleteReceipt(currentUserId, companyId, id)
                                .onFailure { if (failed == null) failed = it }
                        }
                        if (failed == null) {
                            syncedReceipts = currentMap
                            _syncState.update {
                                it.copy(
                                    status = CloudSyncStatus.SYNCED,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    errorMessage = null,
                                    syncedReceiptIds = currentMap.keys
                                )
                            }
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )

        // Push Change Orders diff & keep active job Material Shopping List synchronized
        activeJobs.add(
            scope.launch {
                localRepository.allChangeOrders.debounce(650L).collect {
                    if (isStopped) return@collect
                    syncMutex.withLock {
                        awaitRemoteChangesApplied()
                        if (isStopped) return@withLock
                        val list = localRepository.allChangeOrders.first()
                        val currentMap = list.associateBy { it.id }
                        val deleted = syncedChangeOrders.filterKeys { it !in currentMap }.values
                        val changed = currentMap.values.filter { syncedChangeOrders[it.id] != it }
                        if (deleted.isEmpty() && changed.isEmpty()) return@withLock

                        _syncState.update { it.copy(status = CloudSyncStatus.SYNCING, errorMessage = null) }
                        var failed: Throwable? = null
                        val localEsts = localRepository.getAllEstimatesSnapshot().associateBy { it.id }
                        val affectedEstimateIds = (changed.map { it.estimateId } + deleted.map { it.estimateId }).distinct()
                        changed.map { it.estimateId }.distinct().forEach { estId ->
                            if (estId !in syncedEstimates) {
                                localEsts[estId]?.let { parentEst ->
                                    cloudRepository.upsertEstimate(currentUserId, companyId, parentEst)
                                        .onSuccess { syncedEstimates = syncedEstimates + (estId to parentEst) }
                                        .onFailure { if (failed == null) failed = it }
                                }
                            }
                        }
                        changed.forEach { co ->
                            cloudRepository.upsertChangeOrder(currentUserId, companyId, co)
                                .onFailure { if (failed == null) failed = it }
                        }
                        deleted.forEach { oldCo ->
                            cloudRepository.deleteChangeOrder(currentUserId, companyId, oldCo.id)
                                .onFailure { if (failed == null) failed = it }
                        }
                        affectedEstimateIds.forEach { estId ->
                            val refreshErr = refreshActiveJobMaterialListIfNeeded(estId)
                            if (refreshErr != null && failed == null) failed = refreshErr
                        }
                        if (failed == null) {
                            syncedChangeOrders = currentMap
                            markSyncedNow()
                        } else {
                            reportPushFailure(failed)
                        }
                    }
                }
            }
        )
    }

    private fun handleListenerStreamError(error: Throwable, streamName: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(SYNC_TAG, "Cloud sync listener error ($streamName)", rootError)
        if (!isStopped) {
            _syncState.update {
                it.copy(
                    status = CloudSyncStatus.ERROR,
                    errorMessage = friendlySyncError(rootError)
                )
            }
        }
    }

    private suspend fun reconcileRemoteLineItemsForEstimate(
        estimateId: Long,
        remoteItems: List<CloudLineItem>
    ): Boolean {
        val unsent = localRepository.unsentLines.marks()
        val localExisting = localRepository.getLineItemsSnapshot(estimateId).associateBy { it.id }
        val remoteIds = mutableSetOf<Long>()
        var changed = false
        remoteItems.forEach { li ->
            if (li.localId >= 1L) {
                val localLi = li.toLocalEntity()
                remoteIds.add(localLi.id)
                // Newer here and still on its way up: keep it. The baseline below still takes the cloud copy, so the
                // difference gets sent.
                val existing = localExisting[localLi.id]
                if (existing != localLi && !LineSync.keepLocal(localLi.id, existing, unsent)) {
                    localRepository.upsertLineItemFromCloud(localLi)
                    changed = true
                }
                syncedLineItems = syncedLineItems + (localLi.id to localLi)
            }
        }
        val deletedLineIds = syncedLineItems.values
            .filter { it.estimateId == estimateId && it.id !in remoteIds }
            .map { it.id }
        deletedLineIds.forEach { removedLiId ->
            localRepository.deleteLineItemFromCloud(removedLiId)
            syncedLineItems = syncedLineItems - removedLiId
            changed = true
        }
        return changed
    }

    private fun markSyncedNow() {
        _syncState.update {
            it.copy(
                status = CloudSyncStatus.SYNCED,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null
            )
        }
    }

    private fun reportPushFailure(error: Throwable) {
        _syncState.update {
            it.copy(
                status = CloudSyncStatus.ERROR,
                errorMessage = friendlySyncError(error)
            )
        }
    }

    private fun friendlySyncError(error: Throwable): String {
        val root = extractRootFirestoreError(error)
        val msg = root.message.orEmpty()
        return when {
            msg.contains("Quota exceeded", ignoreCase = true) ->
                "Daily Firestore free-tier quota exceeded. Changes stay saved locally and quota resets tomorrow."
            msg.contains("UNAVAILABLE", ignoreCase = true) || msg.contains("offline", ignoreCase = true) ->
                "Unable to reach cloud right now. Changes remain saved locally."
            else -> root.localizedMessage ?: "Cloud sync encountered an error. Tap Sync Now to retry."
        }
    }
}
