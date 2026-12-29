package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface EstimateDao {
    @Query("SELECT * FROM estimates ORDER BY updatedAt DESC")
    fun observeAllEstimates(): Flow<List<EstimateEntity>>

    @Query("SELECT * FROM estimates WHERE id = :estimateId LIMIT 1")
    fun observeEstimateById(estimateId: Long): Flow<EstimateEntity?>

    @Query("SELECT * FROM estimates WHERE id = :estimateId LIMIT 1")
    suspend fun getEstimateById(estimateId: Long): EstimateEntity?

    @Query("SELECT COUNT(*) FROM estimates")
    suspend fun getEstimateCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEstimate(estimate: EstimateEntity): Long

    @Update
    suspend fun updateEstimate(estimate: EstimateEntity)

    @Query("UPDATE estimates SET isArchived = :archived, archivedAt = :archivedAt, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun setEstimateArchived(estimateId: Long, archived: Boolean, archivedAt: Long?, updatedAt: Long)

    @Query("UPDATE estimates SET status = :status, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun setEstimateStatus(estimateId: Long, status: String, updatedAt: Long)

    @Query("UPDATE estimates SET status = :status, lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun setEstimateStatusWithActor(
        estimateId: Long,
        status: String,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    @Query("UPDATE estimates SET scopeStatus = :scopeStatus, lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun setEstimateScopeStatus(
        estimateId: Long,
        scopeStatus: String,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    @Query("UPDATE estimates SET lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun touchEstimateAttribution(
        estimateId: Long,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    @Query("UPDATE estimates SET checklistJson = :checklistJson, lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun updateEstimateChecklist(
        estimateId: Long,
        checklistJson: String,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    @Query("UPDATE estimates SET scheduledDateMs = :scheduledDateMs, lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun updateEstimateScheduledDate(
        estimateId: Long,
        scheduledDateMs: Long?,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE estimates SET status = :status, scopeStatus = :scopeStatus, isArchived = 0, archivedAt = NULL, " +
            "approvedScopeJson = CASE WHEN approvedScopeJson = '' THEN :approvedScopeJson ELSE approvedScopeJson END, " +
            "approvedAtMs = COALESCE(approvedAtMs, :approvedAtMs), " +
            "lastUpdatedByName = :updatedByName, lastUpdatedByUid = :updatedByUid, updatedAt = :updatedAt " +
            "WHERE id = :estimateId"
    )
    suspend fun lockApprovedScopeAndStartJob(
        estimateId: Long,
        status: String,
        scopeStatus: String,
        approvedScopeJson: String,
        approvedAtMs: Long,
        updatedByName: String,
        updatedByUid: String,
        updatedAt: Long
    )

    /**
     * An expired sent quote keeps its status and moves to the Expired folder (archived + still 'sent'). [expiredAtMs] is
     * the moment it ran out, not when the app noticed: the calendar shows it on that day.
     */
    @Query("UPDATE estimates SET isArchived = 1, archivedAt = :expiredAtMs, status = 'proposal_sent', updatedAt = :nowMs WHERE id = :estimateId")
    suspend fun archiveExpiredQuote(estimateId: Long, expiredAtMs: Long, nowMs: Long)

    /** Doesn't touch updatedAt: the rates sync with the billing flags, so it never looks like a scope edit. */
    @Query("UPDATE estimates SET lockedRates = :rates WHERE id = :estimateId")
    suspend fun setLockedRates(estimateId: Long, rates: String)

    /** The first time a job counts as won (a job marked Completed without going through Won gets its date here). */
    @Query("UPDATE estimates SET approvedAtMs = COALESCE(approvedAtMs, :nowMs) WHERE id = :estimateId")
    suspend fun markWonAt(estimateId: Long, nowMs: Long)

    @Query("UPDATE estimates SET clientId = :clientId, clientName = :clientName, jobAddress = CASE WHEN jobAddress = '' THEN :fallbackAddress ELSE jobAddress END, updatedAt = :updatedAt WHERE id = :estimateId")
    suspend fun linkEstimateToClient(
        estimateId: Long,
        clientId: Long?,
        clientName: String,
        fallbackAddress: String,
        updatedAt: Long
    )

    @Query("UPDATE estimates SET clientName = :clientName, updatedAt = :updatedAt WHERE clientId = :clientId")
    suspend fun syncClientNameOnLinkedEstimates(clientId: Long, clientName: String, updatedAt: Long)

    @Query("UPDATE estimates SET clientId = NULL WHERE clientId = :clientId")
    suspend fun unlinkEstimatesForClient(clientId: Long)

    @Query("SELECT * FROM estimates")
    suspend fun getAllEstimatesSnapshot(): List<EstimateEntity>

    @Query("DELETE FROM estimates WHERE id = :estimateId")
    suspend fun deleteEstimateById(estimateId: Long)

    @Query("SELECT * FROM estimate_line_items WHERE estimateId = :estimateId ORDER BY sortOrder ASC, id ASC")
    fun observeLineItemsForEstimate(estimateId: Long): Flow<List<EstimateLineItemEntity>>

    @Query("SELECT * FROM estimate_line_items WHERE estimateId = :estimateId ORDER BY sortOrder ASC, id ASC")
    suspend fun getLineItemsForEstimate(estimateId: Long): List<EstimateLineItemEntity>

    @Query("SELECT * FROM estimate_line_items")
    fun observeAllLineItems(): Flow<List<EstimateLineItemEntity>>

    @Query("SELECT * FROM estimate_line_items ORDER BY estimateId ASC, sortOrder ASC, id ASC")
    suspend fun getAllLineItemsSnapshot(): List<EstimateLineItemEntity>

    @Query("DELETE FROM estimates")
    suspend fun deleteAllEstimates()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItem(item: EstimateLineItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItems(items: List<EstimateLineItemEntity>)

    @Update
    suspend fun updateLineItem(item: EstimateLineItemEntity)

    @Query("SELECT * FROM labor_reasons")
    fun observeLaborReasons(): Flow<List<LaborReasonEntity>>

    @Query("SELECT * FROM labor_reasons WHERE estimateId = :estimateId")
    suspend fun getLaborReasons(estimateId: Long): List<LaborReasonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLaborReasons(reasons: List<LaborReasonEntity>)

    @Query("SELECT estimateId FROM estimate_line_items WHERE id = :itemId LIMIT 1")
    suspend fun getEstimateIdForLineItem(itemId: Long): Long?

    @Query("DELETE FROM estimate_line_items WHERE id = :itemId")
    suspend fun deleteLineItemById(itemId: Long)

    @Query("UPDATE estimate_line_items SET hiddenInClientProposal = :hidden WHERE id = :itemId")
    suspend fun setLineItemHiddenInProposal(itemId: Long, hidden: Boolean)

    @Query("UPDATE estimate_line_items SET hiddenInClientProposal = :hidden WHERE estimateId = :estimateId")
    suspend fun setAllLineItemsHiddenInProposal(estimateId: Long, hidden: Boolean)

    @Query("DELETE FROM estimate_line_items WHERE estimateId = :estimateId")
    suspend fun deleteAllLineItemsForEstimate(estimateId: Long)

    @Query("SELECT * FROM offline_quick_notes ORDER BY createdAt ASC")
    fun observeAllQuickNotes(): Flow<List<OfflineQuickNoteEntity>>

    @Query("SELECT * FROM voice_memos ORDER BY createdAt ASC")
    fun observeAllVoiceMemos(): Flow<List<VoiceMemoEntity>>

    @Query("SELECT * FROM offline_quick_notes WHERE estimateId = :estimateId ORDER BY isConverted ASC, createdAt DESC")
    fun observeQuickNotesForEstimate(estimateId: Long): Flow<List<OfflineQuickNoteEntity>>

    @Query("SELECT * FROM offline_quick_notes WHERE estimateId = :estimateId AND isConverted = 0 ORDER BY createdAt ASC")
    suspend fun getPendingQuickNotesForEstimate(estimateId: Long): List<OfflineQuickNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickNote(note: OfflineQuickNoteEntity): Long

    @Query("DELETE FROM offline_quick_notes WHERE id = :noteId")
    suspend fun deleteQuickNoteById(noteId: Long)

    @Query("UPDATE offline_quick_notes SET isConverted = 1, convertedAt = :convertedAt WHERE id IN (:noteIds)")
    suspend fun markQuickNotesConverted(noteIds: List<Long>, convertedAt: Long)

    @Query("SELECT * FROM voice_memos WHERE estimateId = :estimateId ORDER BY createdAt DESC")
    fun observeVoiceMemosForEstimate(estimateId: Long): Flow<List<VoiceMemoEntity>>

    @Query("SELECT * FROM voice_memos WHERE estimateId = :estimateId ORDER BY createdAt DESC")
    suspend fun getVoiceMemosForEstimate(estimateId: Long): List<VoiceMemoEntity>

    @Query("SELECT * FROM voice_memos WHERE id = :memoId LIMIT 1")
    suspend fun getVoiceMemoById(memoId: Long): VoiceMemoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVoiceMemo(memo: VoiceMemoEntity): Long

    @Query("UPDATE voice_memos SET title = :title, transcript = :transcript, transcribedAt = :transcribedAt WHERE id = :memoId")
    suspend fun updateVoiceMemoTranscript(memoId: Long, title: String, transcript: String, transcribedAt: Long)

    @Query("UPDATE voice_memos SET addedToScope = 1 WHERE id = :memoId")
    suspend fun markVoiceMemoAddedToScope(memoId: Long)

    @Query("UPDATE voice_memos SET title = :title WHERE id = :memoId")
    suspend fun renameVoiceMemo(memoId: Long, title: String)

    @Query("DELETE FROM voice_memos WHERE id = :memoId")
    suspend fun deleteVoiceMemoById(memoId: Long)
}

@Dao
interface PriceBookDao {
    @Query("SELECT * FROM price_book_items ORDER BY category ASC, itemName ASC")
    fun observeAllItems(): Flow<List<PriceBookItemEntity>>

    @Query("SELECT * FROM price_book_items ORDER BY category ASC, itemName ASC")
    suspend fun getAllItems(): List<PriceBookItemEntity>

    @Query("SELECT COUNT(*) FROM price_book_items")
    suspend fun getCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: PriceBookItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<PriceBookItemEntity>)

    @Query("DELETE FROM price_book_items WHERE lowes_item_number = :lowesItemNumber")
    suspend fun deleteByLowesItemNumber(lowesItemNumber: String)

    @Query("DELETE FROM price_book_items")
    suspend fun deleteAllPriceBookItems()
}

@Dao
interface ClientDao {
    @Query("SELECT * FROM clients ORDER BY name COLLATE NOCASE ASC")
    fun observeAllClients(): Flow<List<ClientEntity>>

    @Query("SELECT * FROM clients ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllClients(): List<ClientEntity>

    @Query("SELECT * FROM clients WHERE id = :clientId LIMIT 1")
    suspend fun getClientById(clientId: Long): ClientEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClient(client: ClientEntity): Long

    @Update
    suspend fun updateClient(client: ClientEntity)

    @Query("DELETE FROM clients WHERE id = :clientId")
    suspend fun deleteClientById(clientId: Long)

    @Query("DELETE FROM clients")
    suspend fun deleteAllClients()
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM estimate_templates ORDER BY isStarter ASC, updatedAt DESC")
    fun observeAllTemplates(): Flow<List<EstimateTemplateEntity>>

    @Query("SELECT * FROM estimate_template_items ORDER BY sortOrder ASC, id ASC")
    fun observeAllTemplateItems(): Flow<List<EstimateTemplateItemEntity>>

    @Query("SELECT COUNT(*) FROM estimate_templates")
    suspend fun getTemplateCount(): Int

    @Query("SELECT * FROM estimate_templates WHERE id = :templateId LIMIT 1")
    suspend fun getTemplateById(templateId: Long): EstimateTemplateEntity?

    @Query("SELECT * FROM estimate_template_items WHERE templateId = :templateId ORDER BY sortOrder ASC, id ASC")
    suspend fun getTemplateItems(templateId: Long): List<EstimateTemplateItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: EstimateTemplateEntity): Long

    @Update
    suspend fun updateTemplate(template: EstimateTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplateItems(items: List<EstimateTemplateItemEntity>)

    @Query("DELETE FROM estimate_template_items WHERE templateId = :templateId")
    suspend fun deleteTemplateItemsForTemplate(templateId: Long)

    @Query("SELECT * FROM estimate_templates ORDER BY isStarter ASC, updatedAt DESC")
    suspend fun getAllTemplatesSnapshot(): List<EstimateTemplateEntity>

    @Query("SELECT * FROM estimate_template_items ORDER BY templateId ASC, sortOrder ASC, id ASC")
    suspend fun getAllTemplateItemsSnapshot(): List<EstimateTemplateItemEntity>

    @Query("DELETE FROM estimate_templates WHERE id = :templateId")
    suspend fun deleteTemplateById(templateId: Long)

    @Query("DELETE FROM estimate_templates")
    suspend fun deleteAllTemplates()
}

@Dao
interface ProjectPhotoDao {
    @Query("SELECT * FROM project_photos ORDER BY takenAt DESC, id DESC")
    fun observeAllPhotos(): Flow<List<ProjectPhotoEntity>>

    @Query("SELECT * FROM project_photos ORDER BY takenAt DESC, id DESC")
    suspend fun getAllPhotosSnapshot(): List<ProjectPhotoEntity>

    @Query("SELECT * FROM project_photos WHERE estimateId = :estimateId ORDER BY takenAt DESC, id DESC")
    fun observePhotosForEstimate(estimateId: Long): Flow<List<ProjectPhotoEntity>>

    @Query("SELECT * FROM project_photos WHERE estimateId = :estimateId ORDER BY takenAt DESC, id DESC")
    suspend fun getPhotosForEstimate(estimateId: Long): List<ProjectPhotoEntity>

    @Query("SELECT * FROM project_photos WHERE id = :photoId LIMIT 1")
    suspend fun getPhotoById(photoId: Long): ProjectPhotoEntity?

    @Query("SELECT * FROM project_photos WHERE remotePhotoId = :remotePhotoId LIMIT 1")
    suspend fun getPhotoByRemoteId(remotePhotoId: String): ProjectPhotoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhoto(photo: ProjectPhotoEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhotos(photos: List<ProjectPhotoEntity>)

    @Update
    suspend fun updatePhoto(photo: ProjectPhotoEntity)

    @Query("DELETE FROM project_photos WHERE id = :photoId")
    suspend fun deletePhotoById(photoId: Long)

    @Query("DELETE FROM project_photos")
    suspend fun deleteAllPhotos()
}

@Dao
interface JobReceiptDao {
    @Query("SELECT * FROM job_receipts ORDER BY createdAt DESC, id DESC")
    fun observeAllReceipts(): Flow<List<JobReceiptEntity>>

    @Query("SELECT * FROM job_receipts WHERE estimateId = :estimateId ORDER BY createdAt DESC, id DESC")
    fun observeReceiptsForEstimate(estimateId: Long): Flow<List<JobReceiptEntity>>

    @Query("SELECT * FROM job_receipts ORDER BY createdAt DESC, id DESC")
    suspend fun getAllReceiptsSnapshot(): List<JobReceiptEntity>

    @Query("SELECT * FROM job_receipts WHERE estimateId = :estimateId ORDER BY createdAt DESC, id DESC")
    suspend fun getReceiptsForEstimate(estimateId: Long): List<JobReceiptEntity>

    @Query("SELECT * FROM job_receipts WHERE id = :receiptId LIMIT 1")
    suspend fun getReceiptById(receiptId: Long): JobReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceipt(receipt: JobReceiptEntity): Long

    @Update
    suspend fun updateReceipt(receipt: JobReceiptEntity)

    @Query("DELETE FROM job_receipts WHERE id = :receiptId")
    suspend fun deleteReceiptById(receiptId: Long)

    @Query("DELETE FROM job_receipts")
    suspend fun deleteAllReceipts()
}

@Dao
interface LaborEntryDao {
    @Query("SELECT * FROM labor_entries ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<LaborEntryEntity>>

    @Query("SELECT * FROM labor_entries ORDER BY startedAt DESC")
    suspend fun getAllSnapshot(): List<LaborEntryEntity>

    @Query("SELECT * FROM labor_entries WHERE workerUid = :workerUid AND endedAt IS NULL ORDER BY startedAt DESC")
    suspend fun getRunningForWorker(workerUid: String): List<LaborEntryEntity>

    @Query("SELECT * FROM labor_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LaborEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: LaborEntryEntity)

    @Query("DELETE FROM labor_entries WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM labor_entries")
    suspend fun deleteAll()
}

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events ORDER BY startMs ASC")
    fun observeAll(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events")
    suspend fun getAllSnapshot(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: CalendarEventEntity)

    @Query("DELETE FROM calendar_events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM calendar_events")
    suspend fun deleteAll()
}

@Dao
interface InvoiceDao {
    @Query("SELECT * FROM invoices ORDER BY issuedAt DESC")
    fun observeAll(): Flow<List<InvoiceEntity>>

    @Query("SELECT * FROM invoices ORDER BY issuedAt DESC")
    suspend fun getAllSnapshot(): List<InvoiceEntity>

    @Query("SELECT * FROM invoices WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InvoiceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(invoice: InvoiceEntity)

    @Query("DELETE FROM invoices WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM invoices")
    suspend fun deleteAll()

    /** Changes only the billing flag (does not touch updatedAt, so it never looks like a scope edit). */
    @Query("UPDATE estimates SET isTimeAndMaterials = :value WHERE id = :estimateId")
    suspend fun setTimeAndMaterials(estimateId: Long, value: Boolean)

    @Query("UPDATE estimates SET isClosedOut = :value, lockedRates = :lockedRates WHERE id = :estimateId")
    suspend fun setClosedOut(estimateId: Long, value: Boolean, lockedRates: String)
}

@Dao
interface ChangeOrderDao {
    @Query("SELECT * FROM change_orders ORDER BY createdAt ASC, id ASC")
    fun observeAllChangeOrders(): Flow<List<ChangeOrderEntity>>

    @Query("SELECT * FROM change_orders WHERE estimateId = :estimateId ORDER BY createdAt ASC, id ASC")
    fun observeChangeOrdersForEstimate(estimateId: Long): Flow<List<ChangeOrderEntity>>

    @Query("SELECT * FROM change_orders ORDER BY createdAt ASC, id ASC")
    suspend fun getAllChangeOrdersSnapshot(): List<ChangeOrderEntity>

    @Query("SELECT * FROM change_orders WHERE estimateId = :estimateId ORDER BY createdAt ASC, id ASC")
    suspend fun getChangeOrdersForEstimate(estimateId: Long): List<ChangeOrderEntity>

    @Query("SELECT * FROM change_orders WHERE id = :changeOrderId LIMIT 1")
    suspend fun getChangeOrderById(changeOrderId: Long): ChangeOrderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChangeOrder(changeOrder: ChangeOrderEntity): Long

    @Update
    suspend fun updateChangeOrder(changeOrder: ChangeOrderEntity)

    @Query("DELETE FROM change_orders WHERE id = :changeOrderId")
    suspend fun deleteChangeOrderById(changeOrderId: Long)

    @Query("DELETE FROM change_orders")
    suspend fun deleteAllChangeOrders()
}

@Database(
    entities = [
        EstimateEntity::class,
        EstimateLineItemEntity::class,
        OfflineQuickNoteEntity::class,
        VoiceMemoEntity::class,
        ProjectPhotoEntity::class,
        JobReceiptEntity::class,
        ChangeOrderEntity::class,
        PriceBookItemEntity::class,
        ClientEntity::class,
        EstimateTemplateEntity::class,
        EstimateTemplateItemEntity::class,
        LaborEntryEntity::class,
        InvoiceEntity::class,
        CalendarEventEntity::class,
        LaborReasonEntity::class
    ],
    version = 27,
    exportSchema = false
)
abstract class JobSiteDatabase : RoomDatabase() {
    abstract fun estimateDao(): EstimateDao
    abstract fun priceBookDao(): PriceBookDao
    abstract fun clientDao(): ClientDao
    abstract fun templateDao(): TemplateDao
    abstract fun projectPhotoDao(): ProjectPhotoDao
    abstract fun jobReceiptDao(): JobReceiptDao
    abstract fun changeOrderDao(): ChangeOrderDao
    abstract fun laborEntryDao(): LaborEntryDao
    abstract fun invoiceDao(): InvoiceDao
    abstract fun calendarEventDao(): CalendarEventDao

    companion object {
        @Volatile
        private var INSTANCE: JobSiteDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN proposalScopeNarrative TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN archivedAt INTEGER"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_quick_notes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `noteText` TEXT NOT NULL,
                        `isConverted` INTEGER NOT NULL DEFAULT 0,
                        `convertedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_quick_notes_estimateId` ON `offline_quick_notes` (`estimateId`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN status TEXT NOT NULL DEFAULT 'pending'"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `clients` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL DEFAULT '',
                        `phone` TEXT NOT NULL DEFAULT '',
                        `email` TEXT NOT NULL DEFAULT '',
                        `address` TEXT NOT NULL DEFAULT '',
                        `notes` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN clientId INTEGER"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `voice_memos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL DEFAULT 0,
                        `transcript` TEXT NOT NULL DEFAULT '',
                        `transcribedAt` INTEGER,
                        `addedToScope` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_voice_memos_estimateId` ON `voice_memos` (`estimateId`)"
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimate_line_items ADD COLUMN hiddenInClientProposal INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimate_templates` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `category` TEXT NOT NULL DEFAULT 'Remodel',
                        `description` TEXT NOT NULL DEFAULT '',
                        `isStarter` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimate_template_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `templateId` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `qty` REAL NOT NULL,
                        `unit` TEXT NOT NULL,
                        `wastePct` REAL NOT NULL,
                        `unitMaterialCost` REAL NOT NULL,
                        `laborHours` REAL NOT NULL,
                        `matchedSkuCode` TEXT,
                        `needsVerification` INTEGER NOT NULL DEFAULT 0,
                        `verificationNote` TEXT NOT NULL DEFAULT '',
                        `hiddenInClientProposal` INTEGER NOT NULL DEFAULT 0,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`templateId`) REFERENCES `estimate_templates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_estimate_template_items_templateId` ON `estimate_template_items` (`templateId`)"
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_photos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `category` TEXT NOT NULL DEFAULT 'before',
                        `caption` TEXT NOT NULL DEFAULT '',
                        `takenAt` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_photos_estimateId` ON `project_photos` (`estimateId`)"
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE price_book_items ADD COLUMN lowesItemNumber TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `job_receipts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `vendorName` TEXT NOT NULL,
                        `receiptDate` TEXT NOT NULL DEFAULT '',
                        `totalAmount` REAL NOT NULL DEFAULT 0.0,
                        `itemCount` INTEGER NOT NULL DEFAULT 0,
                        `itemsSummary` TEXT NOT NULL DEFAULT '',
                        `notes` TEXT NOT NULL DEFAULT '',
                        `photoPath` TEXT NOT NULL DEFAULT '',
                        `loggedByName` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_job_receipts_estimateId` ON `job_receipts` (`estimateId`)"
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN scopeStatus TEXT NOT NULL DEFAULT 'draft'"
                )
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN lastUpdatedByName TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN lastUpdatedByUid TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN approvedScopeJson TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE estimates ADD COLUMN approvedAtMs INTEGER"
                )
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `change_orders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `coNumber` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `reasonNote` TEXT NOT NULL DEFAULT '',
                        `status` TEXT NOT NULL DEFAULT 'pending_approval',
                        `itemsJson` TEXT NOT NULL DEFAULT '[]',
                        `createdBy` TEXT NOT NULL DEFAULT '',
                        `createdByUid` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `approvedAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_change_orders_estimateId` ON `change_orders` (`estimateId`)"
                )
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE project_photos ADD COLUMN remotePhotoId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN lineItemId INTEGER")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN lineItemName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN uploadedByName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN uploadedByUid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN storagePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN downloadUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN thumbnailBase64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN widthPx INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN heightPx INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN sizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE project_photos ADD COLUMN syncStatus TEXT NOT NULL DEFAULT 'local_only'")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_photos_estimateId_lineItemId` ON `project_photos` (`estimateId`, `lineItemId`)"
                )
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE estimates ADD COLUMN checklistJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE estimates ADD COLUMN scheduledDateMs INTEGER")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE change_orders ADD COLUMN photoIdsJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `labor_entries` (
                        `id` INTEGER NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `workerUid` TEXT NOT NULL,
                        `workerName` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER,
                        `note` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_labor_entries_estimateId` ON `labor_entries` (`estimateId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_labor_entries_workerUid` ON `labor_entries` (`workerUid`)")
            }
        }

        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `labor_reasons` (
                        `lineItemId` INTEGER NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `steps` TEXT NOT NULL,
                        `hours` REAL NOT NULL,
                        `qty` REAL NOT NULL,
                        `fromPriceBook` INTEGER NOT NULL,
                        PRIMARY KEY(`lineItemId`),
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_labor_reasons_estimateId` ON `labor_reasons` (`estimateId`)")
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE estimates ADD COLUMN lockedRates TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE labor_entries ADD COLUMN breakMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `calendar_events` (
                        `id` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `startMs` INTEGER NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `location` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `reminderMinutes` INTEGER NOT NULL,
                        `notifyUids` TEXT NOT NULL,
                        `createdByName` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_events_startMs` ON `calendar_events` (`startMs`)")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE estimates ADD COLUMN isClosedOut INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE estimates ADD COLUMN isTimeAndMaterials INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `invoices` (
                        `id` INTEGER NOT NULL,
                        `estimateId` INTEGER NOT NULL,
                        `invoiceNumber` TEXT NOT NULL,
                        `issuedAt` INTEGER NOT NULL,
                        `periodStartMs` INTEGER,
                        `laborHours` REAL NOT NULL,
                        `laborTotal` REAL NOT NULL,
                        `materialCost` REAL NOT NULL,
                        `materialTotal` REAL NOT NULL,
                        `subtotal` REAL NOT NULL,
                        `taxTotal` REAL NOT NULL,
                        `total` REAL NOT NULL,
                        `amountPaid` REAL NOT NULL,
                        `paidAt` INTEGER,
                        `notes` TEXT NOT NULL,
                        `createdByName` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`estimateId`) REFERENCES `estimates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoices_estimateId` ON `invoices` (`estimateId`)")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `price_book_items_new` (
                        `lowes_item_number` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `unit` TEXT NOT NULL,
                        `unitCost` REAL NOT NULL,
                        `defaultLaborHrs` REAL NOT NULL,
                        `lastUpdated` INTEGER NOT NULL,
                        `sourceNote` TEXT NOT NULL,
                        PRIMARY KEY(`lowes_item_number`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `price_book_items_new` (
                        `lowes_item_number`,
                        `itemName`,
                        `category`,
                        `unit`,
                        `unitCost`,
                        `defaultLaborHrs`,
                        `lastUpdated`,
                        `sourceNote`
                    )
                    SELECT
                        CASE
                            WHEN TRIM(`lowesItemNumber`) != '' THEN TRIM(`lowesItemNumber`)
                            WHEN TRIM(`skuCode`) != '' THEN TRIM(`skuCode`)
                            ELSE 'CUSTOM-' || printf('%04X', ABS(rowid) % 65536)
                        END,
                        `itemName`,
                        `category`,
                        `unit`,
                        `unitCost`,
                        `defaultLaborHrs`,
                        `lastUpdated`,
                        `sourceNote`
                    FROM `price_book_items`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `price_book_items`")
                db.execSQL("ALTER TABLE `price_book_items_new` RENAME TO `price_book_items`")
            }
        }

        fun getInstance(context: Context): JobSiteDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JobSiteDatabase::class.java,
                    "jobsite_quote_db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24,
                        MIGRATION_24_25,
                        MIGRATION_25_26,
                        MIGRATION_26_27
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
