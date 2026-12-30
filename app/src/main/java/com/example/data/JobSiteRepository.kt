package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.room.withTransaction
import com.example.domain.PriceBookMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.example.domain.JobPhotoCompressor
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

class JobSiteRepository(
    private val context: Context,
    private val database: JobSiteDatabase,
    private val settingsStore: SettingsStore
) {
    /** Line edits the cloud hasn't confirmed; cloud sync keeps these over its own older copy. */
    val unsentLines = UnsentLines(context)
    val noExtraWork = NoExtraWork(context)
    val unsentHours = UnsentHours(context)
    /** Punches made on the home screen widget that [PunchSender] hasn't got to the office yet. */
    val unsentWidgetPunches = UnsentHours(context, "unsent_widget_punches")
    val lunchBreak = LunchBreak(context)
    val notDuplicates = NotDuplicates(context)
    val googlePrices = GooglePrices(context)
    val numberChecks = NumberChecks(context)
    val hoursOkayed = HoursOkayed(context)
    val roomPace = RoomPaceStore(context)
    val keptLines = KeptLines(context)
    val dailyLog = DailyLogStore(context)
    val backupHistory = BackupHistory(context)

    private val estimateDao = database.estimateDao()
    private val priceBookDao = database.priceBookDao()
    private val clientDao = database.clientDao()
    private val templateDao = database.templateDao()
    private val projectPhotoDao = database.projectPhotoDao()
    private val jobReceiptDao = database.jobReceiptDao()
    private val laborEntryDao = database.laborEntryDao()
    private val invoiceDao = database.invoiceDao()
    private val calendarEventDao = database.calendarEventDao()
    private val changeOrderDao = database.changeOrderDao()

    /** With the Office job in it. Only cloud sync wants that: a job missing from its list is deleted for the whole company. */
    val everyEstimate: Flow<List<EstimateEntity>> = estimateDao.observeAllEstimates()
    val allEstimates: Flow<List<EstimateEntity>> = everyEstimate.map { list -> list.filterNot { it.isOffice } }.distinctUntilChanged()
    val allLineItems: Flow<List<EstimateLineItemEntity>> = estimateDao.observeAllLineItems()
    val allReceipts: Flow<List<JobReceiptEntity>> = jobReceiptDao.observeAllReceipts()
    val allChangeOrders: Flow<List<ChangeOrderEntity>> = changeOrderDao.observeAllChangeOrders()
    val allProjectPhotos: Flow<List<ProjectPhotoEntity>> = projectPhotoDao.observeAllPhotos()
    val allQuickNotes: Flow<List<OfflineQuickNoteEntity>> = estimateDao.observeAllQuickNotes()
    val allVoiceMemos: Flow<List<VoiceMemoEntity>> = estimateDao.observeAllVoiceMemos()
    val allClients: Flow<List<ClientEntity>> = clientDao.observeAllClients()
    val allTemplates: Flow<List<EstimateTemplateEntity>> = templateDao.observeAllTemplates()
    val allTemplateItems: Flow<List<EstimateTemplateItemEntity>> = templateDao.observeAllTemplateItems()
    val priceBookItems: Flow<List<PriceBookItemEntity>> = priceBookDao.observeAllItems()
    val settingsFlow: Flow<GlobalSettings> = settingsStore.settingsFlow
    val activeEstimateIdFlow: Flow<Long?> = settingsStore.activeEstimateIdFlow

    val isOnlineFlow: Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(true)
            close()
            return@callbackFlow
        }

        fun checkOnline(): Boolean = runCatching {
            val activeNet = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)

        trySend(checkOnline())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checkOnline())
            }

            override fun onLost(network: Network) {
                trySend(checkOnline())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }

        val registered = runCatching {
            cm.registerDefaultNetworkCallback(callback)
            true
        }.getOrDefault(false)

        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.distinctUntilChanged()

    fun observeEstimate(id: Long): Flow<EstimateEntity?> = estimateDao.observeEstimateById(id)

    fun observeLineItems(estimateId: Long): Flow<List<EstimateLineItemEntity>> =
        estimateDao.observeLineItemsForEstimate(estimateId)

    fun observeQuickNotes(estimateId: Long): Flow<List<OfflineQuickNoteEntity>> =
        estimateDao.observeQuickNotesForEstimate(estimateId)

    fun observeVoiceMemos(estimateId: Long): Flow<List<VoiceMemoEntity>> =
        estimateDao.observeVoiceMemosForEstimate(estimateId)

    fun observeProjectPhotos(estimateId: Long): Flow<List<ProjectPhotoEntity>> =
        projectPhotoDao.observePhotosForEstimate(estimateId)

    fun observeJobReceipts(estimateId: Long): Flow<List<JobReceiptEntity>> =
        jobReceiptDao.observeReceiptsForEstimate(estimateId)

    fun observeChangeOrders(estimateId: Long): Flow<List<ChangeOrderEntity>> =
        changeOrderDao.observeChangeOrdersForEstimate(estimateId)

    suspend fun ensureInitialized(): Long {
        if (priceBookDao.getCount() == 0) {
            priceBookDao.upsertItems(StarterPriceBook.defaultItems())
        }
        if (templateDao.getTemplateCount() == 0) {
            StarterEstimateTemplates.defaultSeeds().forEach { seed ->
                val templateId = templateDao.insertTemplate(seed.template)
                if (seed.items.isNotEmpty()) {
                    templateDao.insertTemplateItems(
                        seed.items.mapIndexed { idx, item ->
                            item.copy(id = 0, templateId = templateId, sortOrder = idx)
                        }
                    )
                }
            }
        }
        val count = estimateDao.getEstimateCount()
        if (count == 0) {
            val starterId = estimateDao.insertEstimate(
                EstimateEntity(
                    id = UniqueIds.next(),
                    clientName = "",
                    jobAddress = "",
                    projectTitle = "New Field Walkthrough",
                    scopeNotes = ""
                )
            )
            settingsStore.setActiveEstimateId(starterId)
            return starterId
        }
        return -1L
    }

    // --- Cloud Sync Local Cache Helpers ---

    suspend fun clearLocalAccountCache() {
        // Clear all company-scoped local cache tables when switching users or companies
        projectPhotoDao.deleteAllPhotos()
        changeOrderDao.deleteAllChangeOrders()
        jobReceiptDao.deleteAllReceipts()
        laborEntryDao.deleteAll()
        invoiceDao.deleteAll()
        calendarEventDao.deleteAll()
        estimateDao.deleteAllEstimates()
        clientDao.deleteAllClients()
        priceBookDao.deleteAllPriceBookItems()
        templateDao.deleteAllTemplates()
        settingsStore.clearActiveEstimateId()
        unsentLines.clearAll()
        noExtraWork.clearAll()
        unsentHours.clearAll()
        unsentWidgetPunches.clearAll()
        lunchBreak.end()
        notDuplicates.clearAll()
        googlePrices.clearAll()
        numberChecks.clearAll()
        hoursOkayed.clearAll()
        roomPace.clearAll()
        keptLines.clearAll()
        dailyLog.clearAll()
        backupHistory.clearAll()
        SentCopies.clearAll(context)
    }

    /** Everything saved on this phone. The view model adds what only the cloud has. */
    suspend fun backupData(): com.example.domain.BackupData = com.example.domain.BackupData(
        settings = settingsStore.getCurrentSettingsSnapshot(),
        jobs = estimateDao.getAllEstimatesSnapshot(),
        lines = estimateDao.getAllLineItemsSnapshot(),
        changeOrders = changeOrderDao.getAllChangeOrdersSnapshot(),
        receipts = jobReceiptDao.getAllReceiptsSnapshot(),
        photos = projectPhotoDao.getAllPhotosSnapshot(),
        labor = laborEntryDao.getAllSnapshot(),
        invoices = invoiceDao.getAllSnapshot(),
        quickNotes = estimateDao.observeAllQuickNotes().first(),
        voiceMemos = estimateDao.observeAllVoiceMemos().first(),
        dailyLog = dailyLog.saved.value,
        clients = clientDao.getAllClients(),
        priceBook = priceBookDao.getAllItems(),
        templates = templateDao.getAllTemplatesSnapshot(),
        templateItems = templateDao.getAllTemplateItemsSnapshot(),
        calendar = calendarEventDao.getAllSnapshot(),
        sentCopies = SentCopies.all(context),
        otherSettings = settingsStore.backupValues()
    )

    fun openBackupFolder(tree: Uri): BackupSink = FolderSink(context.contentResolver, tree)

    fun openBackupZip(file: Uri): BackupSink =
        ZipSink(context.contentResolver.openOutputStream(file, "wt") ?: throw java.io.IOException("Can't write to that file"))

    /** A zip that didn't finish can't be opened, so it doesn't stay looking like a backup. */
    fun deleteUnfinishedZip(file: Uri) {
        runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, file) }
    }

    /** Holds off saves while the file is copied, so the copy isn't half of one change and half of another. */
    fun copyDatabase(out: java.io.OutputStream) {
        val db = database.openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        db.beginTransaction()
        try {
            db.path?.let(::File)?.takeIf { it.exists() }?.inputStream()?.use { it.copyTo(out) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun getAllLineItemsSnapshot(): List<EstimateLineItemEntity> =
        estimateDao.getAllLineItemsSnapshot()

    suspend fun getAllReceiptsSnapshot(): List<JobReceiptEntity> =
        jobReceiptDao.getAllReceiptsSnapshot()

    suspend fun getAllChangeOrdersSnapshot(): List<ChangeOrderEntity> =
        changeOrderDao.getAllChangeOrdersSnapshot()

    suspend fun getAllProjectPhotosSnapshot(): List<ProjectPhotoEntity> =
        projectPhotoDao.getAllPhotosSnapshot()

    suspend fun getProjectPhoto(id: Long): ProjectPhotoEntity? = projectPhotoDao.getPhotoById(id)

    suspend fun getProjectPhotoByRemoteId(remotePhotoId: String): ProjectPhotoEntity? =
        projectPhotoDao.getPhotoByRemoteId(remotePhotoId)

    suspend fun upsertProjectPhotoFromCloud(entity: ProjectPhotoEntity): Long {
        val existingByRemote = if (entity.remotePhotoId.isNotBlank()) {
            projectPhotoDao.getPhotoByRemoteId(entity.remotePhotoId)
        } else null
        val existingById = if (entity.id > 0L) projectPhotoDao.getPhotoById(entity.id) else null
        val existing = existingByRemote ?: existingById
        val merged = if (existing != null) {
            entity.copy(
                id = existing.id,
                filePath = existing.filePath.ifBlank { entity.filePath },
                thumbnailBase64 = entity.thumbnailBase64.ifBlank { existing.thumbnailBase64 },
                downloadUrl = entity.downloadUrl.ifBlank { existing.downloadUrl },
                storagePath = entity.storagePath.ifBlank { existing.storagePath }
            )
        } else {
            entity
        }
        return projectPhotoDao.insertPhoto(merged)
    }

    suspend fun deleteProjectPhotoFromCloudByRemoteId(remotePhotoId: String) {
        val existing = projectPhotoDao.getPhotoByRemoteId(remotePhotoId) ?: return
        projectPhotoDao.deletePhotoById(existing.id)
        deleteGalleryPhotoFile(existing.filePath)
    }

    suspend fun getChangeOrdersForEstimate(estimateId: Long): List<ChangeOrderEntity> =
        changeOrderDao.getChangeOrdersForEstimate(estimateId)

    suspend fun getAllClientsSnapshot(): List<ClientEntity> =
        clientDao.getAllClients()

    suspend fun getAllTemplatesSnapshot(): List<EstimateTemplateEntity> =
        templateDao.getAllTemplatesSnapshot()

    suspend fun getAllTemplateItemsSnapshot(): List<EstimateTemplateItemEntity> =
        templateDao.getAllTemplateItemsSnapshot()

    suspend fun upsertEstimateFromCloud(entity: EstimateEntity) {
        val existing = estimateDao.getEstimateById(entity.id)
        val merged = if (existing != null) {
            val preservedApprovedJson = if (existing.approvedScopeJson.isNotBlank()) {
                existing.approvedScopeJson
            } else {
                entity.approvedScopeJson
            }
            val preservedApprovedAt = existing.approvedAtMs ?: entity.approvedAtMs
            entity.copy(
                photoPathsSerialized = existing.photoPathsSerialized,
                approvedScopeJson = preservedApprovedJson,
                approvedAtMs = preservedApprovedAt,
                // Billing mode syncs separately (admin-only); never reset it from an estimate update
                isTimeAndMaterials = existing.isTimeAndMaterials,
                isClosedOut = existing.isClosedOut,
                lockedRates = existing.lockedRates
            )
        } else {
            entity
        }
        if (existing != null) {
            estimateDao.updateEstimate(merged)
        } else {
            estimateDao.insertEstimate(merged)
        }
    }

    suspend fun upsertLineItemFromCloud(entity: EstimateLineItemEntity) {
        if (estimateDao.getEstimateById(entity.estimateId) != null) {
            estimateDao.insertLineItem(entity)
        }
    }

    /** Runs many local writes as one database transaction (one disk flush, one UI refresh). */
    suspend fun <R> runInTransaction(block: suspend () -> R): R = database.withTransaction { block() }

    suspend fun upsertClientFromCloud(entity: ClientEntity) {
        clientDao.insertClient(entity)
    }

    suspend fun upsertTemplateFromCloud(entity: EstimateTemplateEntity) {
        val existing = templateDao.getTemplateById(entity.id)
        if (existing != null) {
            templateDao.updateTemplate(entity)
        } else {
            templateDao.insertTemplate(entity)
        }
    }

    suspend fun upsertTemplateItemFromCloud(entity: EstimateTemplateItemEntity) {
        if (templateDao.getTemplateById(entity.templateId) != null) {
            templateDao.insertTemplateItems(listOf(entity))
        }
    }

    suspend fun deleteEstimateFromCloud(estimateId: Long) {
        estimateDao.deleteEstimateById(estimateId)
    }

    suspend fun deleteLineItemFromCloud(itemId: Long) {
        estimateDao.deleteLineItemById(itemId)
    }

    suspend fun deleteClientFromCloud(clientId: Long) {
        estimateDao.unlinkEstimatesForClient(clientId)
        clientDao.deleteClientById(clientId)
    }

    suspend fun deletePriceBookItemFromCloud(lowesItemNumber: String) {
        priceBookDao.deleteByLowesItemNumber(lowesItemNumber)
    }

    suspend fun deleteTemplateFromCloud(templateId: Long) {
        templateDao.deleteTemplateById(templateId)
    }

    suspend fun upsertReceiptFromCloud(entity: JobReceiptEntity) {
        if (estimateDao.getEstimateById(entity.estimateId) == null) return
        val existing = jobReceiptDao.getReceiptById(entity.id)
        val merged = if (existing != null) {
            entity.copy(photoPath = existing.photoPath)
        } else {
            entity
        }
        if (existing != null) {
            jobReceiptDao.updateReceipt(merged)
        } else {
            jobReceiptDao.insertReceipt(merged)
        }
    }

    suspend fun deleteReceiptFromCloud(receiptId: Long) {
        val existing = jobReceiptDao.getReceiptById(receiptId)
        jobReceiptDao.deleteReceiptById(receiptId)
        if (existing != null && existing.photoPath.isNotBlank()) {
            deleteReceiptPhotoFile(existing.photoPath)
        }
    }

    suspend fun addJobReceipt(receipt: JobReceiptEntity): Long {
        val now = System.currentTimeMillis()
        val id = jobReceiptDao.insertReceipt(
            receipt.copy(
                id = UniqueIds.orNew(receipt.id),
                createdAt = if (receipt.createdAt > 0L) receipt.createdAt else now,
                updatedAt = now
            )
        )
        return id
    }

    suspend fun deleteJobReceipt(receiptId: Long) {
        val existing = jobReceiptDao.getReceiptById(receiptId)
        jobReceiptDao.deleteReceiptById(receiptId)
        if (existing != null && existing.photoPath.isNotBlank()) {
            deleteReceiptPhotoFile(existing.photoPath)
        }
    }

    // --- Mid-Job Change Orders ---

    suspend fun upsertChangeOrderFromCloud(entity: ChangeOrderEntity) {
        if (estimateDao.getEstimateById(entity.estimateId) == null) return
        val existing = changeOrderDao.getChangeOrderById(entity.id)
        if (existing != null) {
            changeOrderDao.updateChangeOrder(entity)
        } else {
            changeOrderDao.insertChangeOrder(entity)
        }
    }

    suspend fun deleteChangeOrderFromCloud(changeOrderId: Long) {
        changeOrderDao.deleteChangeOrderById(changeOrderId)
    }

    suspend fun addChangeOrder(changeOrder: ChangeOrderEntity): ChangeOrderEntity {
        val now = System.currentTimeMillis()
        val created = if (changeOrder.createdAt > 0L) changeOrder.createdAt else now
        val approvedAt = if (changeOrder.isApproved) (changeOrder.approvedAt ?: now) else null
        val toInsert = changeOrder.copy(
            id = UniqueIds.orNew(changeOrder.id),
            createdAt = created,
            approvedAt = approvedAt,
            updatedAt = now
        )
        val id = changeOrderDao.insertChangeOrder(toInsert)
        return toInsert.copy(id = id)
    }

    suspend fun updateChangeOrder(changeOrder: ChangeOrderEntity): ChangeOrderEntity {
        val now = System.currentTimeMillis()
        val approvedAt = if (changeOrder.isApproved) (changeOrder.approvedAt ?: now) else null
        val updated = changeOrder.copy(
            approvedAt = approvedAt,
            updatedAt = now
        )
        changeOrderDao.updateChangeOrder(updated)
        return updated
    }

    suspend fun setChangeOrderStatus(
        changeOrderId: Long,
        newStatus: ChangeOrderStatus
    ): ChangeOrderEntity? {
        val existing = changeOrderDao.getChangeOrderById(changeOrderId) ?: return null
        val now = System.currentTimeMillis()
        val updated = existing.copy(
            status = newStatus.wireValue,
            approvedAt = if (newStatus == ChangeOrderStatus.APPROVED) now else null,
            updatedAt = now
        )
        changeOrderDao.updateChangeOrder(updated)
        return updated
    }

    suspend fun deleteChangeOrder(changeOrderId: Long) {
        changeOrderDao.deleteChangeOrderById(changeOrderId)
    }

    suspend fun createNewEstimate(
        projectTitle: String = "Untitled Estimate",
        clientId: Long? = null,
        clientName: String = "",
        jobAddress: String = "",
        createdByName: String = "",
        createdByUid: String = ""
    ): Long {
        val now = System.currentTimeMillis()
        // Jobs started from the clock are time and material
        val hourly = projectTitle.startsWith(EstimateEntity.TM_TITLE_PREFIX)
        val cushion = settingsStore.hoursCushionPctFlow.first()
        val id = estimateDao.insertEstimate(
            EstimateEntity(
                id = UniqueIds.next(),
                lockedRates = if (hourly) "" else QuoteRates.lock(
                    settingsStore.getCurrentSettingsSnapshot().copy(hoursCushion = HoursCushion(cushion)), null, own = false, nowMs = now
                ),
                clientId = clientId,
                clientName = clientName,
                jobAddress = jobAddress,
                projectTitle = projectTitle,
                scopeNotes = "",
                scopeStatus = ScopeStatus.DRAFT.wireValue,
                lastUpdatedByName = createdByName.trim(),
                lastUpdatedByUid = createdByUid.trim(),
                createdAt = now,
                updatedAt = now
            )
        )
        settingsStore.setActiveEstimateId(id)
        return id
    }

    suspend fun duplicateEstimate(
        sourceId: Long,
        createdByName: String = "",
        createdByUid: String = ""
    ): Long? {
        val source = estimateDao.getEstimateById(sourceId) ?: return null
        val sourceLines = estimateDao.getLineItemsForEstimate(sourceId)
        val now = System.currentTimeMillis()
        val newTitle = if (source.projectTitle.isBlank()) "Copied Estimate" else "${source.projectTitle} (Copy)"
        val newId = estimateDao.insertEstimate(
            source.copy(
                id = UniqueIds.next(),
                projectTitle = newTitle,
                isArchived = false,
                archivedAt = null,
                status = EstimateStatus.DRAFT.wireValue,
                scopeStatus = ScopeStatus.DRAFT.wireValue,
                approvedScopeJson = "",
                approvedAtMs = null,
                scheduledDateMs = null,
                isClosedOut = false,
                // A new quote, so it gets today's rates, plumbing's too
                lockedRates = QuoteRates.lock(settingsStore.getCurrentSettingsSnapshot(), null, own = false, nowMs = now),
                isTimeAndMaterials = false,
                lastUpdatedByName = createdByName.trim(),
                lastUpdatedByUid = createdByUid.trim(),
                createdAt = now,
                updatedAt = now
            )
        )
        val copies = sourceLines.map { it.copy(id = UniqueIds.next(), estimateId = newId) }
        // The copy costs what the original does, so it keeps that cushion or goes without
        source.hoursCushion.takeIf { it != HoursCushion.NONE && !source.isTimeAndMaterials }?.let { cushion ->
            val newIds = sourceLines.map { it.id }.zip(copies.map { it.id }).toMap()
            setHoursCushion(newId) { cushion.copy(handSet = cushion.handSet.mapNotNull { (id, h) -> newIds[id]?.let { it to h } }.toMap()) }
        }
        if (sourceLines.isNotEmpty()) {
            estimateDao.insertLineItems(copies)
            unsentLines.markChanged(copies.map { it.id })
            // The copy has the same hours, so it keeps how they were figured
            val copyOf = sourceLines.map { it.id }.zip(copies).toMap()
            saveLaborReasons(estimateDao.getLaborReasons(sourceId).mapNotNull { r -> copyOf[r.lineItemId]?.let { LaborReasonEntity.of(it, r.reason()) } })
        }
        settingsStore.setActiveEstimateId(newId)
        return newId
    }

    suspend fun setActiveEstimate(id: Long) {
        settingsStore.setActiveEstimateId(id)
    }

    suspend fun updateEstimate(estimate: EstimateEntity) {
        estimateDao.updateEstimate(estimate.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateEstimateStatus(
        estimateId: Long,
        status: EstimateStatus,
        updatedByName: String = "",
        updatedByUid: String = ""
    ) {
        val now = System.currentTimeMillis()
        lockRatesFor(estimateId, status, now)
        if (status.isApprovedOrWon) estimateDao.markWonAt(estimateId, now)
        if (updatedByName.isNotBlank() || updatedByUid.isNotBlank()) {
            estimateDao.setEstimateStatusWithActor(
                estimateId = estimateId,
                status = status.wireValue,
                updatedByName = updatedByName.trim(),
                updatedByUid = updatedByUid.trim(),
                updatedAt = now
            )
        } else {
            estimateDao.setEstimateStatus(
                estimateId = estimateId,
                status = status.wireValue,
                updatedAt = now
            )
        }
    }

    /**
     * Saves the rates a quote carries into [newStatus]. Sending stamps the day (the 14 days count from it); a quote won
     * later keeps the rates it was sent at, and one won straight from a draft keeps the rates of that day.
     */
    private suspend fun lockRatesFor(estimateId: Long, newStatus: EstimateStatus, now: Long) {
        val est = estimateDao.getEstimateById(estimateId) ?: return
        if (est.isClosedOut || est.isTimeAndMaterials) return
        // Marking an already sent quote Sent again doesn't restart its 14 days
        if (newStatus == est.estimateStatus() && est.lockedRates.isNotBlank()) return
        val rates = est.ratesFor(settingsStore.getCurrentSettingsSnapshot())
        val sentAt = QuoteRates.sentAtMs(est.lockedRates)
        when {
            newStatus == EstimateStatus.PROPOSAL_SENT ->
                estimateDao.setLockedRates(estimateId, QuoteRates.lock(rates, now, est.hasOwnRates, now))
            newStatus.isApprovedOrWon && (est.lockedRates.isBlank() || est.estimateStatus() == EstimateStatus.DRAFT) ->
                estimateDao.setLockedRates(estimateId, QuoteRates.lock(rates, sentAt, est.hasOwnRates, now))
        }
    }

    /** Gives one quote its own rates ([own] null = back to the company's), so the company's and other quotes don't move. */
    suspend fun setQuoteOwnRates(estimateId: Long, own: GlobalSettings?) {
        val now = System.currentTimeMillis()
        val est = estimateDao.getEstimateById(estimateId) ?: return
        val rates = (own ?: settingsStore.getCurrentSettingsSnapshot()).copy(hoursCushion = est.hoursCushion)
        estimateDao.setLockedRates(estimateId, QuoteRates.lock(rates, QuoteRates.sentAtMs(est.lockedRates), own != null, now))
    }

    /** Changes what one quote charges for plumbing and leaves its other rates as they are. */
    suspend fun setPlumbingRate(estimateId: Long, rate: Double?) {
        val est = estimateDao.getEstimateById(estimateId) ?: return
        val rates = est.ratesFor(settingsStore.getCurrentSettingsSnapshot()).copy(plumbingLaborRate = rate, hoursCushion = est.hoursCushion)
        estimateDao.setLockedRates(estimateId, QuoteRates.lock(rates, QuoteRates.sentAtMs(est.lockedRates), est.hasOwnRates, System.currentTimeMillis()))
    }

    val keptOldRateFlow: Flow<Boolean> = settingsStore.keptOldRateFlow

    suspend fun keepOldRate() = settingsStore.keepOldRate()

    /**
     * Moves the company to [rate] an hour. Drafts already written keep what they charge now; ones with nothing on them yet
     * start fresh on the new rates. Returns the quotes it touched, to send to the other phones.
     */
    suspend fun switchCompanyRate(rate: Double): List<Long> {
        val company = settingsStore.getCurrentSettingsSnapshot()
        val drafts = estimateDao.getAllEstimatesSnapshot().filter {
            it.estimateStatus() == EstimateStatus.DRAFT && !it.isTimeAndMaterials && !it.isClosedOut && !it.hasOwnRates
        }
        drafts.forEach { est ->
            if (estimateDao.getLineItemsForEstimate(est.id).isNotEmpty()) setQuoteOwnRates(est.id, est.ratesFor(company))
            else setPlumbingRate(est.id, company.plumbingLaborRate)
        }
        updateSettings(company.copy(hourlyLaborRate = rate))
        return drafts.map { it.id }
    }

    val hoursCushionPctFlow: Flow<Double> = settingsStore.hoursCushionPctFlow

    suspend fun setHoursCushionPct(pct: Double) = settingsStore.setHoursCushionPct(pct)

    /** Changes one quote's hours cushion and leaves its rates as they are. False when that changed nothing. */
    suspend fun setHoursCushion(estimateId: Long, change: (HoursCushion) -> HoursCushion): Boolean {
        val est = estimateDao.getEstimateById(estimateId) ?: return false
        val cushion = change(est.hoursCushion)
        if (cushion == est.hoursCushion) return false
        val rates = est.ratesFor(settingsStore.getCurrentSettingsSnapshot()).copy(hoursCushion = cushion)
        estimateDao.setLockedRates(estimateId, QuoteRates.lock(rates, QuoteRates.sentAtMs(est.lockedRates), est.hasOwnRates, System.currentTimeMillis()))
        return true
    }

    suspend fun updateEstimateScopeStatus(
        estimateId: Long,
        scopeStatus: ScopeStatus,
        updatedByName: String = "",
        updatedByUid: String = ""
    ) {
        estimateDao.setEstimateScopeStatus(
            estimateId = estimateId,
            scopeStatus = scopeStatus.wireValue,
            updatedByName = updatedByName.trim(),
            updatedByUid = updatedByUid.trim(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun touchEstimateAttribution(
        estimateId: Long,
        updatedByName: String,
        updatedByUid: String
    ) {
        estimateDao.touchEstimateAttribution(
            estimateId = estimateId,
            updatedByName = updatedByName.trim(),
            updatedByUid = updatedByUid.trim(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateEstimateChecklist(
        estimateId: Long,
        items: List<JobChecklistItem>,
        updatedByName: String = "",
        updatedByUid: String = ""
    ) {
        estimateDao.updateEstimateChecklist(
            estimateId = estimateId,
            checklistJson = JobChecklistManager.serialize(items),
            updatedByName = updatedByName.trim(),
            updatedByUid = updatedByUid.trim(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateEstimateScheduledDate(
        estimateId: Long,
        scheduledDateMs: Long?,
        updatedByName: String = "",
        updatedByUid: String = ""
    ) {
        estimateDao.updateEstimateScheduledDate(
            estimateId = estimateId,
            scheduledDateMs = scheduledDateMs?.takeIf { it >= 0L },
            updatedByName = updatedByName.trim(),
            updatedByUid = updatedByUid.trim(),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun getEstimateById(estimateId: Long): EstimateEntity? =
        estimateDao.getEstimateById(estimateId)

    /**
     * Converts a Draft / Proposal Sent quote into an active `Won / In Progress` job,
     * locking the immutable baseline `approved_scope` snapshot (only if not already locked)
     * and returning the persisted EstimateEntity.
     */
    suspend fun convertQuoteToActiveJob(
        estimateId: Long,
        snapshot: ApprovedScopeSnapshot,
        updatedByName: String,
        updatedByUid: String
    ): EstimateEntity? {
        val now = System.currentTimeMillis()
        lockRatesFor(estimateId, EstimateStatus.WON_IN_PROGRESS, now)
        estimateDao.lockApprovedScopeAndStartJob(
            estimateId = estimateId,
            status = EstimateStatus.WON_IN_PROGRESS.wireValue,
            scopeStatus = ScopeStatus.FINALIZED.wireValue,
            approvedScopeJson = snapshot.toJson(),
            approvedAtMs = snapshot.lockedAtMs.takeIf { it > 0L } ?: now,
            updatedByName = updatedByName.trim(),
            updatedByUid = updatedByUid.trim(),
            updatedAt = now
        )
        return estimateDao.getEstimateById(estimateId)
    }

    suspend fun archiveEstimate(estimateId: Long) {
        val now = System.currentTimeMillis()
        estimateDao.setEstimateArchived(
            estimateId = estimateId,
            archived = true,
            archivedAt = now,
            updatedAt = now
        )
    }

    /**
     * Brings a quote back from the archive. A stale one (sent more than 14 days ago) comes back as a draft with today's
     * Price Book prices and rates, because it has to be sent again; returns true for those.
     */
    suspend fun unarchiveEstimate(estimateId: Long): Boolean {
        val now = System.currentTimeMillis()
        // Quotes an older version moved to Expired have no send day saved, so they count as stale
        val stale = estimateDao.getEstimateById(estimateId)?.let {
            !it.isClosedOut && it.isArchived && it.estimateStatus() == EstimateStatus.PROPOSAL_SENT &&
                (it.isStaleQuote(now) || QuoteRates.sentAtMs(it.lockedRates) == null)
        } == true
        estimateDao.setEstimateArchived(
            estimateId = estimateId,
            archived = false,
            archivedAt = null,
            updatedAt = now
        )
        if (stale) {
            updateEstimateStatus(estimateId, EstimateStatus.DRAFT)
            applyPriceBookUpdates(estimateId, getPriceBookSnapshot())
        }
        return stale
    }

    suspend fun archiveExpiredPendingEstimates(nowMs: Long = System.currentTimeMillis()): Int {
        saveMissingQuoteRates()
        val expired = estimateDao.getAllEstimatesSnapshot().filter { it.isExpiredPending(nowMs) }
        expired.forEach { estimateDao.archiveExpiredQuote(it.id, it.expiresAtMs, nowMs) }
        return expired.size
    }

    suspend fun getAllEstimatesSnapshot(): List<EstimateEntity> =
        estimateDao.getAllEstimatesSnapshot()

    suspend fun deleteEstimate(estimateId: Long) {
        val existing = estimateDao.getEstimateById(estimateId)
        val memos = estimateDao.getVoiceMemosForEstimate(estimateId)
        val galleryPhotos = projectPhotoDao.getPhotosForEstimate(estimateId)
        estimateDao.deleteEstimateById(estimateId)
        // Clean up cached photo files. A duplicated quote shares its photos with the original, so keep any still in use.
        existing?.photoPaths()?.forEach { path -> deleteCachedPhotoFileIfUnused(path) }
        memos.forEach { memo ->
            deleteVoiceMemoFile(memo.filePath)
        }
        galleryPhotos.forEach { photo ->
            deleteGalleryPhotoFile(photo.filePath)
        }
    }

    suspend fun addLineItem(item: EstimateLineItemEntity): Long {
        val line = item.copy(id = UniqueIds.orNew(item.id))
        return estimateDao.insertLineItem(line).also { unsentLines.markChanged(listOf(line.id)) }
    }

    suspend fun addLineItems(items: List<EstimateLineItemEntity>) {
        val lines = items.map { it.copy(id = UniqueIds.orNew(it.id)) }
        estimateDao.insertLineItems(lines)
        unsentLines.markChanged(lines.map { it.id })
    }

    /** How each line's labor hours were figured, by line. */
    val laborReasons: Flow<Map<Long, com.example.domain.LaborReason>> =
        estimateDao.observeLaborReasons().map { all -> all.associate { it.lineItemId to it.reason() } }

    suspend fun saveLaborReasons(reasons: List<LaborReasonEntity>) {
        if (reasons.isNotEmpty()) estimateDao.insertLaborReasons(reasons)
    }

    suspend fun updateLineItem(item: EstimateLineItemEntity) {
        estimateDao.updateLineItem(item)
        unsentLines.markChanged(listOf(item.id))
    }

    /** Carries new Price Book costs onto every draft. */
    suspend fun applyPriceBookUpdatesToDrafts(updatedBookItems: List<PriceBookItemEntity>) {
        if (updatedBookItems.isEmpty()) return
        estimateDao.getAllEstimatesSnapshot().filter { it.takesPriceBookUpdates }
            .forEach { applyPriceBookUpdates(it.id, updatedBookItems) }
    }

    /**
     * Carries new Price Book costs onto a draft's linked or unpriced lines. Sent, won and closed-out quotes are locked,
     * so they keep the prices they have.
     */
    suspend fun applyPriceBookUpdates(estimateId: Long, updatedBookItems: List<PriceBookItemEntity>) {
        val estimate = estimateDao.getEstimateById(estimateId) ?: return
        if (!estimate.takesPriceBookUpdates) return
        for (line in getLineItemsSnapshot(estimateId)) {
            val googleDate = GooglePrices.dateOf(line, googlePrices.marks.value)
            // A line with a store number only takes that number's price, never one from an item with a similar name
            val hasStoreNumber = line.clientItemNumber != null
            val match = if (hasStoreNumber) PriceBookMatcher.findByNumber(line.matchedSkuCode, updatedBookItems) else PriceBookMatcher.findBestMatch(
                itemName = line.itemName,
                category = line.category,
                skuHint = line.matchedSkuCode,
                priceBook = updatedBookItems
            )
            // Google's price is newer than what the Price Book had, so an older Price Book price doesn't undo it
            if (googleDate != null && match != null && match.lastUpdated <= googleDate) continue
            if (match != null && match.unitCost > 0.0 && com.example.domain.UnitPrice.canTake(line, match) && (line.unitMaterialCost <= 0.0 || hasStoreNumber || line.matchedSkuCode == match.lowes_item_number)) {
                // Saving a line that didn't change would still redraw every screen
                val updated = line.copy(unitMaterialCost = match.unitCost, matchedSkuCode = match.lowes_item_number)
                if (updated != line) updateLineItem(updated)
            }
        }
    }

    /** "Still good": the line's price was checked today, and so was its number. Returns what changed in the Price Book. */
    suspend fun priceStillGood(line: EstimateLineItemEntity, nowMs: Long): PriceBookItemEntity? = database.withTransaction {
        val item = com.example.domain.NumberCheck.priceChecked(line, getPriceBookSnapshot(), nowMs)
        if (item != null) {
            numberChecks.confirmFor(line.clientItemNumber, line.itemName)
            googlePrices.remove(line)
            upsertPriceBookItem(item)
            applyPriceBookUpdatesToDrafts(listOf(item))
        }
        item
    }

    /** "Wrong number": takes the number off the line, and off the Price Book item when it's the same product. */
    suspend fun takeNumberOff(line: EstimateLineItemEntity): com.example.domain.StoreNumbers.RefreshChanges? = database.withTransaction {
        val (updated, book) = com.example.domain.NumberCheck.takenOff(line, getPriceBookSnapshot())
        numberChecks.wrongFor(line.clientItemNumber, line.itemName)
        googlePrices.remove(line)
        if (book != null) {
            upsertPriceBookItems(book.save)
            renumberPriceBookItems(book.renumbered)
        }
        updateLineItem(updated)
        book
    }

    /** Marks a number a search came up with, unless the Price Book already has it from a person. Call before saving the item. */
    suspend fun noteSearchNumber(number: String?) {
        val book = com.example.domain.PriceBookMatcher.findByNumber(number, getPriceBookSnapshot())
        if (book == null || com.example.domain.NumberCheck.unchecked(book, numberChecks.marks.value)) numberChecks.fromSearch(number)
    }

    /** An item saved again under the same number: one that needed checking still does. */
    suspend fun noteSearchNumberKept(number: String) {
        val book = getPriceBookSnapshot().firstOrNull { it.lowes_item_number == number } ?: return
        if (com.example.domain.NumberCheck.unchecked(book, numberChecks.marks.value)) numberChecks.fromSearch(number)
    }

    /** Saves what a price search changed. The new note would hide that a person put the number in, so that's kept first. */
    suspend fun upsertLookedUp(items: List<PriceBookItemEntity>) {
        val book = getPriceBookSnapshot().associateBy { it.lowes_item_number }
        numberChecks.confirm(items.mapNotNull { book[it.lowes_item_number] }.filterNot { com.example.domain.NumberCheck.unchecked(it, numberChecks.marks.value) }.map { it.lowes_item_number })
        upsertPriceBookItems(items)
    }

    /** Puts looked-over lookup results on a draft in one go. Null when the quote is locked or gone. */
    suspend fun putLookupOnQuote(estimateId: Long, rows: List<com.example.domain.QuoteLookup.Row>, nowMs: Long): com.example.domain.QuoteLookup.Changes? =
        database.withTransaction {
            if (estimateDao.getEstimateById(estimateId)?.takesPriceBookUpdates != true) return@withTransaction null
            val changes = com.example.domain.QuoteLookup.apply(rows, getLineItemsSnapshot(estimateId), getPriceBookSnapshot(), nowMs)
            changes.lines.forEach { line -> noteSearchNumber(rows.firstOrNull { r -> r.lines.any { it.id == line.id } }?.takeIf { it.choice.title.isNotBlank() }?.choice?.itemNumber) }
            upsertLookedUp(changes.save)
            renumberPriceBookItems(changes.renumbered)
            applyPriceBookUpdatesToDrafts(changes.save)
            // Last, so nothing above can put the old price back
            changes.lines.forEach { updateLineItem(it) }
            googlePrices.add(changes.fromGoogle, nowMs)
            changes
        }

    /** Moves Price Book items from their CUSTOM-XXXX code to the Lowe's Item # found for them, on every draft that has them. */
    suspend fun renumberPriceBookItems(newNumbers: Map<String, String>) {
        if (newNumbers.isEmpty()) return
        estimateDao.getAllEstimatesSnapshot().filter { it.takesPriceBookUpdates }.forEach { estimate ->
            getLineItemsSnapshot(estimate.id).forEach { line ->
                newNumbers[PriceBookIdNormalizer.normalize(line.matchedSkuCode)]?.let { updateLineItem(line.copy(matchedSkuCode = it)) }
            }
        }
        newNumbers.keys.forEach { priceBookDao.deleteByLowesItemNumber(it) }
    }

    /** Takes the never-checked Lowe's numbers off untouched starter items, in the Price Book and on drafts. Returns the numbers removed. */
    suspend fun clearStarterNumbers(): Set<String> = database.withTransaction {
        val changes = com.example.domain.StoreNumbers.clearStarterNumbers(getPriceBookSnapshot())
        upsertPriceBookItems(changes.save)
        renumberPriceBookItems(changes.renumbered)
        changes.renumbered.keys
    }

    suspend fun getEstimateIdForLineItem(itemId: Long): Long? = estimateDao.getEstimateIdForLineItem(itemId)

    suspend fun deleteLineItem(itemId: Long) {
        val estimateId = estimateDao.getEstimateIdForLineItem(itemId)
        estimateDao.deleteLineItemById(itemId)
        if (estimateId != null) unsentLines.markDeleted(estimateId, listOf(itemId))
    }

    suspend fun setLineItemHiddenInProposal(itemId: Long, hidden: Boolean) {
        estimateDao.setLineItemHiddenInProposal(itemId, hidden)
        unsentLines.markChanged(listOf(itemId))
    }

    suspend fun setAllLineItemsHiddenInProposal(estimateId: Long, hidden: Boolean) {
        estimateDao.setAllLineItemsHiddenInProposal(estimateId, hidden)
        unsentLines.markChanged(estimateDao.getLineItemsForEstimate(estimateId).map { it.id })
    }

    /** Swaps all of a quote's lines in one step, so the app closing halfway can't leave the quote empty. */
    suspend fun replaceEstimateLineItems(estimateId: Long, newItems: List<EstimateLineItemEntity>) {
        val lines = newItems.map { it.copy(id = UniqueIds.orNew(it.id)) }
        val oldIds = database.withTransaction {
            val old = estimateDao.getLineItemsForEstimate(estimateId).map { it.id }
            estimateDao.deleteAllLineItemsForEstimate(estimateId)
            if (lines.isNotEmpty()) estimateDao.insertLineItems(lines)
            old
        }
        unsentLines.markDeleted(estimateId, oldIds)
        unsentLines.markChanged(lines.map { it.id })
    }

    // --- Estimate Templates ---

    suspend fun saveEstimateTemplate(
        name: String,
        category: String,
        description: String,
        items: List<EstimateTemplateItemEntity>
    ): Long {
        val now = System.currentTimeMillis()
        val templateId = templateDao.insertTemplate(
            EstimateTemplateEntity(
                name = name.trim(),
                category = category.trim().ifBlank { "Custom" },
                description = description.trim(),
                isStarter = false,
                createdAt = now,
                updatedAt = now
            )
        )
        if (items.isNotEmpty()) {
            templateDao.insertTemplateItems(
                items.mapIndexed { idx, item ->
                    item.copy(id = 0, templateId = templateId, sortOrder = idx)
                }
            )
        }
        return templateId
    }

    suspend fun updateEstimateTemplateMetadata(
        template: EstimateTemplateEntity,
        newName: String,
        newCategory: String,
        newDescription: String
    ) {
        templateDao.updateTemplate(
            template.copy(
                name = newName.trim().ifBlank { template.name },
                category = newCategory.trim().ifBlank { template.category },
                description = newDescription.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteEstimateTemplate(templateId: Long) {
        templateDao.deleteTemplateById(templateId)
    }

    suspend fun getTemplateWithItems(templateId: Long): Pair<EstimateTemplateEntity, List<EstimateTemplateItemEntity>>? {
        val template = templateDao.getTemplateById(templateId) ?: return null
        val items = templateDao.getTemplateItems(templateId)
        return template to items
    }

    suspend fun getPendingQuickNotes(estimateId: Long): List<OfflineQuickNoteEntity> =
        estimateDao.getPendingQuickNotesForEstimate(estimateId)

    suspend fun addQuickNote(estimateId: Long, noteText: String): Long =
        estimateDao.insertQuickNote(
            OfflineQuickNoteEntity(
                estimateId = estimateId,
                noteText = noteText.trim(),
                createdAt = System.currentTimeMillis()
            )
        )

    suspend fun deleteQuickNote(noteId: Long) = estimateDao.deleteQuickNoteById(noteId)

    suspend fun markQuickNotesConverted(noteIds: List<Long>) {
        if (noteIds.isNotEmpty()) {
            estimateDao.markQuickNotesConverted(noteIds, System.currentTimeMillis())
        }
    }

    // --- Project Voice Memos ---

    fun createVoiceMemoOutputFile(): File {
        val dir = File(context.filesDir, "voice_memos").apply { mkdirs() }
        return File(dir, "memo_${UUID.randomUUID()}.m4a")
    }

    suspend fun addVoiceMemo(
        estimateId: Long,
        title: String,
        filePath: String,
        durationMs: Long
    ): Long = estimateDao.insertVoiceMemo(
        VoiceMemoEntity(
            estimateId = estimateId,
            title = title.trim().ifBlank { "Onsite Voice Memo" },
            filePath = filePath,
            durationMs = durationMs.coerceAtLeast(0L),
            createdAt = System.currentTimeMillis()
        )
    )

    suspend fun getVoiceMemoById(memoId: Long): VoiceMemoEntity? =
        estimateDao.getVoiceMemoById(memoId)

    suspend fun updateVoiceMemoTranscript(memoId: Long, title: String, transcript: String) {
        estimateDao.updateVoiceMemoTranscript(
            memoId = memoId,
            title = title.trim().ifBlank { "Onsite Voice Memo" },
            transcript = transcript.trim(),
            transcribedAt = System.currentTimeMillis()
        )
    }

    suspend fun markVoiceMemoAddedToScope(memoId: Long) {
        estimateDao.markVoiceMemoAddedToScope(memoId)
    }

    suspend fun renameVoiceMemo(memoId: Long, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isNotEmpty()) {
            estimateDao.renameVoiceMemo(memoId, trimmed)
        }
    }

    suspend fun deleteVoiceMemo(memo: VoiceMemoEntity) {
        estimateDao.deleteVoiceMemoById(memo.id)
        deleteVoiceMemoFile(memo.filePath)
    }

    fun deleteVoiceMemoFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists() && file.parentFile?.name == "voice_memos") {
                file.delete()
            }
        }
    }

    suspend fun readVoiceMemoBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.exists() || !file.isFile) return@runCatching null
            // Keep inline audio payload comfortably under Gemini's 20MB cap
            if (file.length() <= 0L || file.length() > 18L * 1024L * 1024L) return@runCatching null
            file.readBytes()
        }.getOrNull()
    }

    // --- Project Photo Gallery ---

    suspend fun importGalleryPhotosFromUris(
        estimateId: Long,
        uris: List<Uri>,
        category: ProjectPhotoCategory,
        caption: String = "",
        lineItemId: Long? = null,
        lineItemName: String = "",
        uploadedByName: String = "",
        uploadedByUid: String = ""
    ): List<ProjectPhotoEntity> = withContext(Dispatchers.IO) {
        val existing = projectPhotoDao.getPhotosForEstimate(estimateId)
        var nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val cleanCaption = caption.trim()
        val cleanLineItemName = lineItemName.trim()
        val cleanUploaderName = uploadedByName.trim()
        val cleanUploaderUid = uploadedByUid.trim()
        val now = System.currentTimeMillis()
        val saved = mutableListOf<ProjectPhotoEntity>()

        uris.forEachIndexed { idx, uri ->
            val remotePhotoId = CloudDocIds.generateRemotePhotoId()
            val compressed = JobPhotoCompressor.compressAndSaveFromUri(
                context = context,
                uri = uri,
                estimateId = estimateId,
                remotePhotoId = remotePhotoId
            )

            if (compressed != null) {
                val entity = ProjectPhotoEntity(
                    estimateId = estimateId,
                    filePath = compressed.localFilePath,
                    category = category.wireValue,
                    caption = cleanCaption,
                    takenAt = now + idx,
                    sortOrder = nextSort++,
                    remotePhotoId = remotePhotoId,
                    lineItemId = lineItemId,
                    lineItemName = cleanLineItemName,
                    uploadedByName = cleanUploaderName,
                    uploadedByUid = cleanUploaderUid,
                    storagePath = "",
                    downloadUrl = "",
                    thumbnailBase64 = compressed.thumbnailBase64,
                    widthPx = compressed.widthPx,
                    heightPx = compressed.heightPx,
                    sizeBytes = compressed.sizeBytes,
                    syncStatus = PhotoSyncStatus.UPLOADING.wireValue
                )
                val insertedId = projectPhotoDao.insertPhoto(entity)
                saved.add(entity.copy(id = insertedId))
            }
        }
        saved
    }

    suspend fun updateProjectPhoto(photo: ProjectPhotoEntity) {
        projectPhotoDao.updatePhoto(photo)
    }

    suspend fun deleteProjectPhoto(photo: ProjectPhotoEntity) {
        projectPhotoDao.deletePhotoById(photo.id)
        deleteGalleryPhotoFile(photo.filePath)
    }

    fun deleteGalleryPhotoFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists() && file.parentFile?.name == "project_gallery_photos") {
                file.delete()
            }
        }
    }

    suspend fun getLineItemsSnapshot(estimateId: Long): List<EstimateLineItemEntity> =
        estimateDao.getLineItemsForEstimate(estimateId)

    suspend fun getPriceBookSnapshot(): List<PriceBookItemEntity> = priceBookDao.getAllItems()

    suspend fun upsertPriceBookItem(item: PriceBookItemEntity) = priceBookDao.upsertItem(item)

    suspend fun upsertPriceBookItems(items: List<PriceBookItemEntity>) = priceBookDao.upsertItems(items)

    suspend fun deletePriceBookItem(lowesItemNumber: String) =
        priceBookDao.deleteByLowesItemNumber(lowesItemNumber)

    // --- Client Management ---

    suspend fun saveClient(client: ClientEntity): Long {
        val now = System.currentTimeMillis()
        val trimmedName = client.name.trim()
        return if (client.id == 0L) {
            val newId = clientDao.insertClient(
                client.copy(
                    id = UniqueIds.next(),
                    name = trimmedName,
                    companyName = client.companyName.trim(),
                    phone = client.phone.trim(),
                    email = client.email.trim(),
                    address = client.address.trim(),
                    notes = client.notes.trim(),
                    createdAt = now,
                    updatedAt = now
                )
            )
            // Auto-link any existing unlinked estimates with a matching client name
            val estimates = estimateDao.getAllEstimatesSnapshot()
            estimates
                .filter { it.clientId == null && it.clientName.trim().equals(trimmedName, ignoreCase = true) }
                .forEach { est ->
                    estimateDao.linkEstimateToClient(
                        estimateId = est.id,
                        clientId = newId,
                        clientName = trimmedName,
                        fallbackAddress = client.address.trim(),
                        updatedAt = est.updatedAt
                    )
                }
            newId
        } else {
            clientDao.updateClient(
                client.copy(
                    name = trimmedName,
                    companyName = client.companyName.trim(),
                    phone = client.phone.trim(),
                    email = client.email.trim(),
                    address = client.address.trim(),
                    notes = client.notes.trim(),
                    updatedAt = now
                )
            )
            estimateDao.syncClientNameOnLinkedEstimates(
                clientId = client.id,
                clientName = trimmedName,
                updatedAt = now
            )
            client.id
        }
    }

    suspend fun deleteClient(clientId: Long) {
        estimateDao.unlinkEstimatesForClient(clientId)
        clientDao.deleteClientById(clientId)
    }

    suspend fun linkEstimateToClient(estimateId: Long, client: ClientEntity) {
        estimateDao.linkEstimateToClient(
            estimateId = estimateId,
            clientId = client.id,
            clientName = client.name,
            fallbackAddress = client.address,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun importMissingClientsFromEstimates(): Int {
        val existingClients = clientDao.getAllClients()
        val existingNames = existingClients.map { it.name.trim().lowercase() }.toMutableSet()
        val estimates = estimateDao.getAllEstimatesSnapshot()
        var imported = 0
        val now = System.currentTimeMillis()

        estimates
            .filter { it.clientId == null && it.clientName.isNotBlank() }
            .groupBy { it.clientName.trim().lowercase() }
            .forEach { (normName, matchingEstimates) ->
                if (normName !in existingNames) {
                    val sample = matchingEstimates.first()
                    val cleanName = sample.clientName.trim()
                    val bestAddress = matchingEstimates.firstOrNull { it.jobAddress.isNotBlank() }?.jobAddress.orEmpty()
                    val newClientId = clientDao.insertClient(
                        ClientEntity(
                            id = UniqueIds.next(),
                            name = cleanName,
                            address = bestAddress,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    matchingEstimates.forEach { est ->
                        estimateDao.linkEstimateToClient(
                            estimateId = est.id,
                            clientId = newClientId,
                            clientName = cleanName,
                            fallbackAddress = bestAddress,
                            updatedAt = est.updatedAt
                        )
                    }
                    existingNames.add(normName)
                    imported++
                }
            }
        return imported
    }

    suspend fun updateSettings(settings: GlobalSettings) {
        keepLockedQuoteRates(settings)
        settingsStore.updateSettings(settings)
    }

    /** Call before saving [incoming]: locked quotes from before rates were saved with them keep the rates they show now. */
    suspend fun keepLockedQuoteRates(incoming: GlobalSettings) {
        if (QuoteRates.encode(settingsStore.getCurrentSettingsSnapshot()) != QuoteRates.encode(incoming)) saveMissingQuoteRates()
    }

    private suspend fun saveMissingQuoteRates() {
        val current = settingsStore.getCurrentSettingsSnapshot()
        // Still on the starting rates = the company's may not have come down to this phone yet
        if (QuoteRates.encode(current) == QuoteRates.encode(GlobalSettings())) return
        estimateDao.getAllEstimatesSnapshot().filter { it.isQuoteLocked && it.lockedRates.isBlank() }.forEach {
            // Saved at 0, so a copy another phone saved on purpose always wins over this one
            val sentAt = it.updatedAt.takeIf { _ -> it.estimateStatus() == EstimateStatus.PROPOSAL_SENT }
            estimateDao.setLockedRates(it.id, QuoteRates.lock(current.copy(plumbingLaborRate = null), sentAt, own = false, nowMs = 0L))
        }
    }

    /**
     * Copies selected Photo Picker URIs into app-internal storage downscaled to <=1024px on the
     * longest side at 0.75 JPEG quality (capped <= ~250 KB per photo).
     */
    suspend fun importPhotosToLocalCache(uris: List<Uri>, maxToKeep: Int): List<String> =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "jobsite_photos").apply { mkdirs() }
            uris.take(maxToKeep).mapNotNull { uri ->
                runCatching {
                    val bitmap = decodeScaledBitmapFromUri(uri, maxDimension = JobPhotoCompressor.MAX_LONGEST_SIDE_PX)
                        ?: return@runCatching null
                    val jpegBytes = JobPhotoCompressor.compressBitmapToJpegUnderLimit(
                        bitmap = bitmap,
                        initialQuality = JobPhotoCompressor.JPEG_QUALITY,
                        maxBytes = JobPhotoCompressor.MAX_TARGET_BYTES_PER_PHOTO
                    )
                    bitmap.recycle()
                    val outFile = File(dir, "photo_${UUID.randomUUID()}.jpg")
                    FileOutputStream(outFile).use { fos ->
                        fos.write(jpegBytes)
                    }
                    outFile.absolutePath
                }.getOrNull()
            }
        }

    suspend fun loadCompressedPhotoBytesForAi(paths: List<String>): List<ByteArray> =
        withContext(Dispatchers.IO) {
            paths.take(8).mapNotNull { path ->
                JobPhotoCompressor.compressFileForAi(path)
            }
        }

    /**
     * Loads and compresses up to [maxPhotos] jobsite photos from the unified Project Photo Gallery
     * (plus any legacy walkthrough paths) to <=1024px longest side, 0.75 JPEG quality, and <= ~250 KB
     * per photo. Handles local files, cloud-synced Firebase Storage download URLs, and Base64
     * thumbnail fallbacks so crew-uploaded photos work seamlessly on any device.
     */
    suspend fun loadCompressedGalleryPhotosForAi(
        galleryPhotos: List<ProjectPhotoEntity>,
        legacyPaths: List<String> = emptyList(),
        maxPhotos: Int = 8
    ): List<ByteArray> = withContext(Dispatchers.IO) {
        val result = mutableListOf<ByteArray>()
        val seenPaths = mutableSetOf<String>()

        for (photo in galleryPhotos) {
            if (result.size >= maxPhotos) break
            val localPath = photo.filePath.trim()
            if (localPath.isNotEmpty()) {
                seenPaths.add(localPath)
                val fromLocal = JobPhotoCompressor.compressFileForAi(localPath)
                if (fromLocal != null && fromLocal.isNotEmpty()) {
                    result.add(fromLocal)
                    continue
                }
            }

            if (photo.downloadUrl.isNotBlank()) {
                val downloaded = runCatching {
                    val conn = (java.net.URL(photo.downloadUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        requestMethod = "GET"
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { it.readBytes() }
                        } else null
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
                val compressedRemote = downloaded?.let { JobPhotoCompressor.compressBytesForAi(it) }
                if (compressedRemote != null && compressedRemote.isNotEmpty()) {
                    result.add(compressedRemote)
                    continue
                }
            }

            if (photo.thumbnailBase64.isNotBlank()) {
                val decodedThumb = runCatching {
                    android.util.Base64.decode(photo.thumbnailBase64, android.util.Base64.DEFAULT)
                }.getOrNull()
                val compressedThumb = decodedThumb?.let { JobPhotoCompressor.compressBytesForAi(it) }
                if (compressedThumb != null && compressedThumb.isNotEmpty()) {
                    result.add(compressedThumb)
                }
            }
        }

        for (legacyPath in legacyPaths) {
            if (result.size >= maxPhotos) break
            val clean = legacyPath.trim()
            if (clean.isEmpty() || !seenPaths.add(clean)) continue
            val compressed = JobPhotoCompressor.compressFileForAi(clean)
            if (compressed != null && compressed.isNotEmpty()) {
                result.add(compressed)
            }
        }

        result
    }

    /** Reads a PDF picked by the user; returns null if unreadable or over [maxBytes]. */
    // --- Stale quote banners closed on this phone ---
    private val staleBannerPrefs by lazy { context.getSharedPreferences("jobsite_auto_refresh", Context.MODE_PRIVATE) }
    fun closedStaleQuoteBanners(): Set<String> = staleBannerPrefs.getStringSet("closed_stale_banners", emptySet()).orEmpty().toSet()
    fun closeStaleQuoteBanner(key: String) {
        staleBannerPrefs.edit().putStringSet("closed_stale_banners", closedStaleQuoteBanners() + key).apply()
    }

    // --- Labor time entries (actual hours on the job) ---
    fun observeLaborEntries(): Flow<List<LaborEntryEntity>> = laborEntryDao.observeAll()
    suspend fun getAllLaborEntriesSnapshot(): List<LaborEntryEntity> = laborEntryDao.getAllSnapshot()
    suspend fun getRunningLaborEntries(workerUid: String): List<LaborEntryEntity> = laborEntryDao.getRunningForWorker(workerUid)
    suspend fun getLaborEntry(id: Long): LaborEntryEntity? = laborEntryDao.getById(id)
    suspend fun upsertLaborEntry(entry: LaborEntryEntity) {
        // The first office punch makes the Office job
        if (entry.estimateId == EstimateEntity.OFFICE_ID && estimateDao.getEstimateById(EstimateEntity.OFFICE_ID) == null) {
            estimateDao.insertEstimate(EstimateEntity.office())
        }
        laborEntryDao.upsert(entry)
    }
    fun scheduleClockReminder(entry: LaborEntryEntity, jobTitle: String) =
        ClockReminders.schedule(context, entry.id, jobTitle, entry.startedAt)
    fun cancelClockReminder(entryId: Long) = ClockReminders.cancel(context, entryId)
    suspend fun deleteLaborEntry(id: Long) {
        laborEntryDao.deleteById(id)
        unsentHours.remove(id)
    }

    /** Remote entries can arrive before their estimate; skip those until the estimate syncs. */
    suspend fun upsertLaborEntryFromCloud(entry: LaborEntryEntity): Boolean =
        if (estimateDao.getEstimateById(entry.estimateId) != null) {
            laborEntryDao.upsert(entry); true
        } else false

    // --- Calendar: meetings / appointments + job reminder preferences ---
    fun observeCalendarEvents(): Flow<List<CalendarEventEntity>> = calendarEventDao.observeAll()
    suspend fun getAllCalendarEventsSnapshot(): List<CalendarEventEntity> = calendarEventDao.getAllSnapshot()
    suspend fun upsertCalendarEvent(event: CalendarEventEntity) = calendarEventDao.upsert(event)
    suspend fun deleteCalendarEvent(id: Long) = calendarEventDao.deleteById(id)
    fun syncCalendarReminders(reminders: List<com.example.domain.PlannedReminder>) = CalendarReminders.sync(context, reminders)
    val jobReminderPrefsFlow: Flow<Pair<Int, Int>> = settingsStore.jobReminderPrefsFlow
    suspend fun setJobReminderPrefs(startHour: Int, leadMinutes: Int) = settingsStore.setJobReminderPrefs(startHour, leadMinutes)

    // --- Invoices & billing (Time & Materials) ---
    fun observeInvoices(): Flow<List<InvoiceEntity>> = invoiceDao.observeAll()
    suspend fun getAllInvoicesSnapshot(): List<InvoiceEntity> = invoiceDao.getAllSnapshot()
    suspend fun getInvoice(id: Long): InvoiceEntity? = invoiceDao.getById(id)
    suspend fun upsertInvoice(invoice: InvoiceEntity) = invoiceDao.upsert(invoice)
    suspend fun deleteInvoice(id: Long) = invoiceDao.deleteById(id)

    /** Remote invoices can arrive before their estimate; skip those until the estimate syncs. */
    suspend fun upsertInvoiceFromCloud(invoice: InvoiceEntity): Boolean =
        if (estimateDao.getEstimateById(invoice.estimateId) != null) {
            invoiceDao.upsert(invoice); true
        } else false

    suspend fun setEstimateTimeAndMaterials(estimateId: Long, value: Boolean) =
        invoiceDao.setTimeAndMaterials(estimateId, value)

    /**
     * Closing out saves the rates the quote has right now with it. Reopened, a draft goes back to the company's current
     * rates; a sent or won quote keeps the ones it was sent at.
     */
    suspend fun setEstimateClosedOut(estimateId: Long, value: Boolean) {
        val est = estimateDao.getEstimateById(estimateId) ?: return
        val now = System.currentTimeMillis()
        val rates = QuoteRates.lock(
            est.ratesFor(settingsStore.getCurrentSettingsSnapshot()).copy(hoursCushion = est.hoursCushion), QuoteRates.sentAtMs(est.lockedRates), est.hasOwnRates, now
        )
        invoiceDao.setClosedOut(estimateId, value, rates)
    }

    suspend fun applyCloseOutFromCloud(estimateId: Long, closedOut: Boolean, lockedRates: String) =
        invoiceDao.setClosedOut(estimateId, closedOut, lockedRates)

    suspend fun getEstimate(estimateId: Long): EstimateEntity? = estimateDao.getEstimateById(estimateId)

    val crewCostPerHourFlow: Flow<Double> = settingsStore.crewCostPerHourFlow
    val targetMarginPctFlow: Flow<Double> = settingsStore.targetMarginPctFlow
    suspend fun setTargetMarginPct(pct: Double) = settingsStore.setTargetMarginPct(pct)
    suspend fun getCrewCost(): Pair<Double, Long> = settingsStore.getCrewCost()
    suspend fun setCrewCost(costPerHour: Double, updatedAt: Long) = settingsStore.setCrewCost(costPerHour, updatedAt)

    suspend fun loadPdfBytes(uri: Uri, maxBytes: Int = 15 * 1024 * 1024): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) return@runCatching null
                    out.write(buffer, 0, read)
                }
                out.toByteArray().takeIf { bytes ->
                    // PDF files start with "%PDF"
                    bytes.size > 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
                        bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte()
                }
            }
        }.getOrNull()
    }

    suspend fun loadCompressedReceiptBytes(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeScaledBitmapFromUri(uri, maxDimension = 1280)
                ?: return@runCatching null
            val out = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            bitmap.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    /** Deletes a quote's photo file unless another quote (a duplicate shares the same files) still shows it. */
    suspend fun deleteCachedPhotoFileIfUnused(path: String) {
        if (estimateDao.getAllEstimatesSnapshot().none { path in it.photoPaths() }) deleteCachedPhotoFile(path)
    }

    fun deleteCachedPhotoFile(path: String) {
        runCatching {
            val file = File(path)
            if (file.exists() && file.parentFile?.name == "jobsite_photos") {
                file.delete()
            }
        }
    }

    /**
     * Imports a picked or camera-captured company logo, compresses client-side to max 600px width,
     * saves a local offline cache file, and returns both the local path and a compact data URL
     * (<= 220KB) for syncing under `companies/{companyId}` in Firestore.
     */
    suspend fun importCompanyLogoFromUri(uri: Uri, previousPath: String): ImportedCompanyLogo? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = decodeScaledBitmapFromUri(uri, maxDimension = 600) ?: return@runCatching null
                val dir = File(context.filesDir, "company_branding").apply { mkdirs() }

                // Prefer compact PNG when transparency fits comfortably under 150KB; otherwise JPEG
                val pngStream = java.io.ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngStream)
                val pngBytes = pngStream.toByteArray()

                val usePng = pngBytes.size <= 150_000
                val encodedBytes: ByteArray
                val mimeType: String
                val ext: String
                if (usePng) {
                    encodedBytes = pngBytes
                    mimeType = "image/png"
                    ext = "png"
                } else {
                    var jpegBytes = ByteArray(0)
                    var quality = 82
                    while (quality >= 45) {
                        val jpgStream = java.io.ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpgStream)
                        jpegBytes = jpgStream.toByteArray()
                        if (jpegBytes.size <= 150_000) break
                        quality -= 12
                    }
                    encodedBytes = jpegBytes
                    mimeType = "image/jpeg"
                    ext = "jpg"
                }
                bitmap.recycle()

                val outFile = File(dir, "company_logo_${UUID.randomUUID()}.$ext")
                FileOutputStream(outFile).use { fos ->
                    fos.write(encodedBytes)
                }
                if (previousPath.isNotBlank() && previousPath != outFile.absolutePath) {
                    deleteCompanyLogoFile(previousPath)
                }
                val base64 = android.util.Base64.encodeToString(encodedBytes, android.util.Base64.NO_WRAP)
                val dataUrl = "data:$mimeType;base64,$base64"
                ImportedCompanyLogo(
                    localPath = outFile.absolutePath,
                    dataUrl = if (dataUrl.length <= 240_000) dataUrl else ""
                )
            }.getOrNull()
        }

    /**
     * Decodes a synced company logo data URL from Firestore into local offline storage so
     * Proposal previews and PDF exports render identically across all team devices.
     */
    suspend fun materializeCompanyLogoFromDataUrl(dataUrl: String, existingPath: String): String =
        withContext(Dispatchers.IO) {
            val clean = dataUrl.trim()
            if (clean.isBlank()) {
                return@withContext ""
            }
            val commaIdx = clean.indexOf(',')
            val base64Part = if (commaIdx >= 0) clean.substring(commaIdx + 1) else clean
            val isPng = clean.startsWith("data:image/png", ignoreCase = true)
            val ext = if (isPng) "png" else "jpg"
            val hash = clean.hashCode().toUInt().toString(16)
            val dir = File(context.filesDir, "company_branding").apply { mkdirs() }
            val targetFile = File(dir, "company_logo_synced_$hash.$ext")
            if (targetFile.exists() && targetFile.length() > 0L) {
                return@withContext targetFile.absolutePath
            }
            runCatching {
                val bytes = android.util.Base64.decode(base64Part, android.util.Base64.DEFAULT)
                if (bytes.isEmpty()) return@runCatching existingPath
                FileOutputStream(targetFile).use { fos -> fos.write(bytes) }
                if (existingPath.isNotBlank() && existingPath != targetFile.absolutePath) {
                    deleteCompanyLogoFile(existingPath)
                }
                targetFile.absolutePath
            }.getOrDefault(existingPath)
        }

    fun deleteCompanyLogoFile(path: String) {
        runCatching {
            val file = File(path)
            if (file.exists() && file.parentFile?.name == "company_branding") {
                file.delete()
            }
        }
    }

    suspend fun saveReceiptPhotoBytes(jpegBytes: ByteArray): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "job_receipts").apply { mkdirs() }
            val outFile = File(dir, "receipt_${UUID.randomUUID()}.jpg")
            FileOutputStream(outFile).use { fos ->
                fos.write(jpegBytes)
            }
            outFile.absolutePath
        }.getOrNull()
    }

    fun deleteReceiptPhotoFile(path: String) {
        runCatching {
            val file = File(path)
            if (file.exists() && file.parentFile?.name == "job_receipts") {
                file.delete()
            }
        }
    }

    suspend fun exportPriceBookJson(): String = withContext(Dispatchers.Default) {
        val items = priceBookDao.getAllItems()
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("lowes_item_number", item.lowes_item_number)
                    put("item_name", item.itemName)
                    put("category", item.category)
                    put("unit", item.unit)
                    put("unit_cost", item.unitCost)
                    put("default_labor_hrs", item.defaultLaborHrs)
                    put("last_updated", item.lastUpdated)
                    put("source_note", item.sourceNote)
                }
            )
        }
        JSONObject().apply {
            put("app", "JobSite Quote")
            put("version", 2)
            put("exported_at", System.currentTimeMillis())
            put("items", array)
        }.toString(2)
    }

    suspend fun importPriceBookJson(rawJson: String): Int = withContext(Dispatchers.Default) {
        val trimmed = rawJson.trim()
        val array: JSONArray = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("items")
                ?: throw IllegalArgumentException("JSON must contain an 'items' array.")
        }

        val existingIds = priceBookDao.getAllItems().map { it.lowes_item_number }.toMutableSet()
        val parsed = buildList {
            val now = System.currentTimeMillis()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val name = obj.optString("item_name", "").trim()
                    .ifBlank { obj.optString("itemName", "").trim() }
                    .ifBlank { obj.optString("name", "").trim() }
                if (name.isBlank()) continue
                val rawPrimary = obj.optString("lowes_item_number", "").trim()
                    .ifBlank { obj.optString("lowesItemNumber", "").trim() }
                    .ifBlank { obj.optString("lowes_item_no", "").trim() }
                    .ifBlank { obj.optString("sku_code", "").trim() }
                    .ifBlank { obj.optString("skuCode", "").trim() }
                    .ifBlank { obj.optString("sku", "").trim() }
                val category = obj.optString("category", "General").ifBlank { "General" }
                val finalId = PriceBookIdNormalizer.resolveOrGenerate(
                    raw = rawPrimary,
                    seed = "$category|$name",
                    existingIds = existingIds
                )
                existingIds.add(finalId)
                add(
                    PriceBookItemEntity(
                        lowes_item_number = finalId,
                        itemName = name,
                        category = category,
                        unit = obj.optString("unit", "each").ifBlank { "each" },
                        unitCost = obj.optDouble("unit_cost", Double.NaN).let {
                            if (it.isNaN()) obj.optDouble("unit_price", 0.0) else it
                        }.let { if (it.isNaN() || it.isInfinite()) 0.0 else it.coerceAtLeast(0.0) },
                        defaultLaborHrs = obj.optDouble("default_labor_hrs", 0.0)
                            .let { if (it.isNaN() || it.isInfinite()) 0.0 else it.coerceAtLeast(0.0) },
                        lastUpdated = obj.optLong("last_updated", now).takeIf { it > 0L } ?: now,
                        sourceNote = obj.optString("source_note", "Imported JSON").ifBlank { "Imported JSON" }
                    )
                )
            }
        }
        if (parsed.isNotEmpty()) {
            priceBookDao.upsertItems(parsed)
        }
        parsed.size
    }

    private fun decodeScaledBitmapFromUri(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    private fun decodeScaledBitmapFromFile(file: File, maxDimension: Int): Bitmap? {
        if (!file.exists()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while (largest / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }
}
