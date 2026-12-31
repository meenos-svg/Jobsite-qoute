package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale
import java.util.UUID

enum class ConfidenceLevel(val wireValue: String, val label: String) {
    HIGH("high", "High"),
    MEDIUM("medium", "Medium"),
    LOW("low", "Low");

    companion object {
        fun fromWire(value: String?): ConfidenceLevel = when (value?.trim()?.lowercase()) {
            "high" -> HIGH
            "low" -> LOW
            else -> MEDIUM
        }
    }
}

enum class EstimateStatus(val wireValue: String, val label: String, val shortLabel: String) {
    DRAFT("draft", "Draft", "Draft"),
    PROPOSAL_SENT("proposal_sent", "Proposal Sent", "Sent"),
    WON_IN_PROGRESS("won_in_progress", "Won / In Progress", "Won"),
    COMPLETED("completed", "Completed", "Done"),
    DENIED("denied", "Denied", "Denied");

    val isApprovedOrWon: Boolean
        get() = this == WON_IN_PROGRESS || this == COMPLETED

    val isOpenQuote: Boolean
        get() = this == DRAFT || this == PROPOSAL_SENT

    val isActiveJob: Boolean
        get() = this == WON_IN_PROGRESS

    val sortPriority: Int
        get() = when (this) {
            WON_IN_PROGRESS -> 0
            PROPOSAL_SENT -> 1
            DRAFT -> 2
            COMPLETED -> 3
            DENIED -> 4
        }

    companion object {
        val LIFECYCLE_PRIMARY: List<EstimateStatus> = listOf(
            DRAFT,
            PROPOSAL_SENT,
            WON_IN_PROGRESS,
            COMPLETED
        )

        fun fromWire(value: String?): EstimateStatus = when (value?.trim()?.lowercase()) {
            "draft" -> DRAFT
            "proposal_sent", "proposal sent", "sent", "pending" -> PROPOSAL_SENT
            "won_in_progress", "won / in progress", "won", "accepted", "approved", "in_progress", "active" -> WON_IN_PROGRESS
            "completed", "complete", "finished" -> COMPLETED
            "denied", "declined", "rejected", "expired" -> DENIED
            else -> DRAFT
        }
    }
}

enum class ScopeStatus(val wireValue: String, val label: String) {
    DRAFT("draft", "Draft"),
    IN_PROGRESS("in_progress", "In Progress"),
    FINALIZED("finalized", "Finalized Scope");

    companion object {
        fun fromWire(value: String?): ScopeStatus = when (value?.trim()?.lowercase()) {
            "finalized", "finalized_scope", "finalized scope", "approved" -> FINALIZED
            "in_progress", "in progress", "active" -> IN_PROGRESS
            else -> DRAFT
        }
    }
}

@Entity(tableName = "estimates")
data class EstimateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long? = null,
    val clientName: String = "",
    val jobAddress: String = "",
    val projectTitle: String = "",
    val scopeNotes: String = "",
    /** AI-arranged or contractor-edited detailed scope of work for the client proposal. */
    val proposalScopeNarrative: String = "",
    /** Pipe-delimited local file paths (up to 8 photos cached in internal app storage). */
    val photoPathsSerialized: String = "",
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val status: String = EstimateStatus.DRAFT.wireValue,
    val scopeStatus: String = ScopeStatus.DRAFT.wireValue,
    val lastUpdatedByName: String = "",
    val lastUpdatedByUid: String = "",
    /** Immutable JSON snapshot of the original approved_scope captured when the quote is marked Won. */
    val approvedScopeJson: String = "",
    /** Epoch ms when the quote was converted to an active field job and baseline scope was locked. */
    val approvedAtMs: Long? = null,
    /** JSON-serialized Job Milestones & Inspection Checklist items (empty falls back to 6 standard defaults). */
    val checklistJson: String = "",
    /** Optional scheduled / target start date (epoch ms at UTC midnight) for active field jobs. */
    val scheduledDateMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Billed as Time & Materials: the P&L uses invoiced amounts and clocked hours instead of the quote. */
    val isTimeAndMaterials: Boolean = false,
    /** Closed out = locked on purpose so nobody edits it by accident (admins can reopen). */
    val isClosedOut: Boolean = false,
    /** The quote's own labor rate, markups, tax and send day ([QuoteRates]); blank = the company's current rates. */
    val lockedRates: String = ""
) {
    val scheduled_date: Long?
        get() = scheduledDateMs

    fun estimateStatus(): EstimateStatus = EstimateStatus.fromWire(status)

    fun scopeStatusEnum(): ScopeStatus = ScopeStatus.fromWire(scopeStatus)

    fun approvedScopeSnapshot(): ApprovedScopeSnapshot? = ApprovedScopeSnapshot.fromJson(approvedScopeJson)

    fun checklistItems(): List<JobChecklistItem> = JobChecklistManager.parseOrDefault(checklistJson)

    fun checklistProgress(): JobChecklistProgress = JobChecklistManager.computeProgress(checklistItems())

    val hasLockedApprovedScope: Boolean
        get() = approvedScopeJson.isNotBlank()

    /** Office or yard time: hours that count but never go on a bill. */
    val isOffJob: Boolean
        get() = isOffJob(id)

    /** Only drafts follow the Price Book. Once a quote is sent, won or closed out its prices are locked. */
    val takesPriceBookUpdates: Boolean
        get() = !isClosedOut && !isArchived && estimateStatus() == EstimateStatus.DRAFT

    /** Sent, won and completed quotes are locked until an admin unlocks them. Hourly (T&M) jobs have no quote to lock. */
    val isQuoteLocked: Boolean
        get() = isClosedOut || (!isTimeAndMaterials && estimateStatus() in LOCKED_STATUSES)

    /** The draft uses its own labor rate, markups and tax instead of the company's (emergency work, a different job). */
    val hasOwnRates: Boolean
        get() = QuoteRates.isOwn(lockedRates)

    /**
     * The company settings with this quote's own rates. They are kept from the day it's sent (or won, or closed out),
     * so later company rate changes don't move its total. A draft follows the company unless it was given its own.
     */
    fun ratesFor(settings: GlobalSettings): GlobalSettings = when {
        isClosedOut || hasOwnRates -> QuoteRates.apply(lockedRates, settings).copy(plumbingLaborRate = QuoteRates.plumbing(lockedRates))
        isTimeAndMaterials -> settings
        // A quote from before there was a plumbing rate has none saved, and keeps charging one rate for everything
        estimateStatus() == EstimateStatus.DRAFT -> settings.copy(plumbingLaborRate = QuoteRates.plumbing(lockedRates))
        else -> QuoteRates.apply(lockedRates, settings).copy(plumbingLaborRate = QuoteRates.plumbing(lockedRates))
    }.copy(hoursCushion = if (isTimeAndMaterials) HoursCushion.NONE else hoursCushion)

    /** Saved with the quote even while its rates follow the company. A time and material job bills the hours worked, so it never uses one. */
    val hoursCushion: HoursCushion
        get() = QuoteRates.cushion(lockedRates)

    /** The moment a sent quote goes stale: 14 days from the day it was sent (last change, for quotes sent by older versions). */
    val expiresAtMs: Long
        get() = (QuoteRates.sentAtMs(lockedRates) ?: updatedAt) + PENDING_EXPIRY_MS

    /** Ran out its 14 days: it needs today's prices and has to be sent again. */
    fun isStaleQuote(nowMs: Long = System.currentTimeMillis()): Boolean =
        estimateStatus() == EstimateStatus.PROPOSAL_SENT && nowMs >= expiresAtMs

    /** Gets the OUTDATED stamp: past its 14 days, or already in the Expired folder (archived while still marked sent). */
    fun isOutdatedQuote(nowMs: Long = System.currentTimeMillis()): Boolean =
        estimateStatus() == EstimateStatus.PROPOSAL_SENT && (isArchived || isStaleQuote(nowMs))

    /** The day the P&L counts this job: when it was won, or when it was written if it isn't won yet. */
    val pnlDateMs: Long
        get() = approvedAtMs?.takeIf { it > 0L && estimateStatus().isApprovedOrWon } ?: createdAt

    /** Only quotes sent to a client expire (drafts never do). */
    fun isExpiredPending(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isArchived || estimateStatus() != EstimateStatus.PROPOSAL_SENT) return false
        return isStaleQuote(nowMs)
    }

    fun daysUntilPendingExpiry(nowMs: Long = System.currentTimeMillis()): Int? {
        if (isArchived || estimateStatus() != EstimateStatus.PROPOSAL_SENT) return null
        val remainingMs = expiresAtMs - nowMs
        if (remainingMs <= 0L) return 0
        return ((remainingMs + DAY_MS - 1L) / DAY_MS).toInt()
    }

    fun photoPaths(): List<String> =
        photoPathsSerialized.split("|").map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private val LOCKED_STATUSES = setOf(EstimateStatus.PROPOSAL_SENT, EstimateStatus.WON_IN_PROGRESS, EstimateStatus.COMPLETED)

        /** Title prefix for jobs started from the time clock for a client with no job (billed T&M). */
        const val TM_TITLE_PREFIX = "T&M – "

        /**
         * Meetings and shop time. One made-up job with a fixed number, so every phone and the office page mean the same one.
         * It's left out of every list that leads to a quote, a bill or the P&L; only the clock and the hours screens show it.
         * Never change the number: hours are saved under it. Web copy: OFF_JOB in web/js/hours.js.
         */
        const val OFFICE_ID = 999_999_999L

        /** Loading tools and materials at the yard. Works the same way as [OFFICE_ID]. */
        const val YARD_ID = 999_999_998L

        /** Fixed, because the cloud doesn't let a start date change once it's saved: two phones making it at once have to agree. */
        private const val OFFICE_SINCE_MS = 1_767_225_600_000L

        fun office() = offJob(OFFICE_ID, "Office")
        fun yard() = offJob(YARD_ID, "Yard")

        private fun offJob(id: Long, title: String) = EstimateEntity(
            id = id, projectTitle = title, status = EstimateStatus.WON_IN_PROGRESS.wireValue,
            approvedAtMs = OFFICE_SINCE_MS, createdAt = OFFICE_SINCE_MS, updatedAt = OFFICE_SINCE_MS
        )

        fun offJobs() = listOf(office(), yard())
        fun offJob(id: Long): EstimateEntity? = offJobs().firstOrNull { it.id == id }
        fun isOffJob(id: Long) = id == OFFICE_ID || id == YARD_ID

        /** Sent quotes are valid this long, then move to the Expired folder. */
        const val PENDING_EXPIRY_DAYS = 14L
        const val PENDING_EXPIRY_MS = PENDING_EXPIRY_DAYS * DAY_MS

        fun serializePhotoPaths(paths: List<String>): String =
            paths.map { it.trim() }.filter { it.isNotEmpty() }.take(8).joinToString("|")
    }
}

@Entity(
    tableName = "estimate_line_items",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class EstimateLineItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val category: String,
    val itemName: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val unitMaterialCost: Double,
    val laborHours: Double,
    val confidence: String = ConfidenceLevel.MEDIUM.wireValue,
    val needsVerification: Boolean = false,
    val verificationNote: String = "",
    val matchedSkuCode: String? = null,
    val hiddenInClientProposal: Boolean = false,
    val sortOrder: Int = 0
) {
    /** Matched Price Book primary identifier (`lowes_item_number` or `CUSTOM-XXXX`). */
    val matchedLowesItemNumber: String?
        get() = matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }

    /** Store SKU / item number for the client's copy. Our own CUSTOM-XXXX codes mean nothing in a store, so they stay off. */
    val clientItemNumber: String?
        get() = matchedLowesItemNumber?.takeUnless { PriceBookIdNormalizer.isCustomId(it) }

    fun confidenceLevel(): ConfidenceLevel = ConfidenceLevel.fromWire(confidence)
}

/**
 * How a line's labor hours were figured ([com.example.domain.LaborReason]). Kept on this phone only: the published cloud
 * rules turn away a line with a field they don't know, and keeping it off the line keeps it off every client copy.
 */
@Entity(
    tableName = "labor_reasons",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class LaborReasonEntity(
    @PrimaryKey val lineItemId: Long,
    val estimateId: Long,
    val steps: String,
    val hours: Double,
    val qty: Double,
    val fromPriceBook: Boolean = false
) {
    fun reason() = com.example.domain.LaborReason(steps, hours, qty, fromPriceBook)

    companion object {
        fun of(line: EstimateLineItemEntity, r: com.example.domain.LaborReason) =
            LaborReasonEntity(line.id, line.estimateId, r.steps, r.hours, r.qty, r.fromPriceBook)
    }
}

@Entity(
    tableName = "offline_quick_notes",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class OfflineQuickNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val noteText: String,
    val isConverted: Boolean = false,
    val convertedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "voice_memos",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class VoiceMemoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val title: String,
    val filePath: String,
    val durationMs: Long = 0L,
    val transcript: String = "",
    val transcribedAt: Long? = null,
    val addedToScope: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isTranscribed: Boolean
        get() = transcript.isNotBlank()
}

enum class ProjectPhotoCategory(val wireValue: String, val label: String) {
    BEFORE("before", "Before"),
    DURING("during", "During"),
    AFTER("after", "After"),
    ISSUE("issue", "Issue / Punch");

    companion object {
        val ALL: List<ProjectPhotoCategory> = entries.toList()

        fun fromWire(value: String?): ProjectPhotoCategory = when (value?.trim()?.lowercase()) {
            "during", "progress", "in_progress", "in progress" -> DURING
            "after", "completed", "complete", "finished" -> AFTER
            "issue", "punch", "punch_list", "damage" -> ISSUE
            else -> BEFORE
        }
    }
}

enum class PhotoSyncStatus(val wireValue: String, val label: String) {
    LOCAL_ONLY("local_only", "Local"),
    UPLOADING("uploading", "Uploading…"),
    SYNCED("synced", "Cloud Storage"),
    STORAGE_PENDING("storage_pending", "Synced Preview"),
    ERROR("error", "Retry Sync");

    companion object {
        fun fromWire(value: String?): PhotoSyncStatus = when (value?.trim()?.lowercase()) {
            "uploading" -> UPLOADING
            "synced" -> SYNCED
            "storage_pending" -> STORAGE_PENDING
            "error" -> ERROR
            else -> LOCAL_ONLY
        }
    }
}

@Entity(
    tableName = "project_photos",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["estimateId"]),
        Index(value = ["estimateId", "lineItemId"])
    ]
)
data class ProjectPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val filePath: String,
    val category: String = ProjectPhotoCategory.BEFORE.wireValue,
    val caption: String = "",
    val takenAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
    val remotePhotoId: String = "",
    val lineItemId: Long? = null,
    val lineItemName: String = "",
    val uploadedByName: String = "",
    val uploadedByUid: String = "",
    val storagePath: String = "",
    val downloadUrl: String = "",
    val thumbnailBase64: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val sizeBytes: Long = 0L,
    val syncStatus: String = PhotoSyncStatus.LOCAL_ONLY.wireValue
) {
    fun photoCategory(): ProjectPhotoCategory = ProjectPhotoCategory.fromWire(category)
    fun photoSyncStatus(): PhotoSyncStatus = PhotoSyncStatus.fromWire(syncStatus)
    val isLineItemAttachment: Boolean
        get() = lineItemId != null
}

/**
 * One stretch of time a team member worked on a job. [endedAt] is null while they're on the clock.
 * Hours compare against the estimate's labor hours in P&L.
 */
/**
 * A calendar entry (synced under /companies/{id}/calendarEvents):
 * - kind "meeting": a meeting / site visit / appointment at [startMs].
 * - kind "walkthrough": an estimate walkthrough with a client ([title] = client, [location] = address);
 *   [estimateId] links the estimate once it's started.
 * - kind "job": reminder settings for a job's start. The DATE always comes from the job's scheduled
 *   date; only the time of day in [startMs] is used.
 * Only the people in [notifyUids] get a notification (on their own phones).
 */
@Entity(tableName = "calendar_events", indices = [Index(value = ["startMs"])])
data class CalendarEventEntity(
    @PrimaryKey val id: Long = UniqueIds.next(),
    val kind: String = KIND_MEETING,
    /** Linked job (0 = none). */
    val estimateId: Long = 0L,
    val title: String,
    val startMs: Long,
    val durationMinutes: Int = 60,
    val location: String = "",
    val notes: String = "",
    /** Minutes before the start to remind (-1 = no reminder). */
    val reminderMinutes: Int = 30,
    /** Comma-separated user ids of the people to notify. */
    val notifyUids: String = "",
    val createdByName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val endMs: Long get() = startMs + durationMinutes.coerceAtLeast(0) * 60_000L
    val isJobReminder: Boolean get() = kind == KIND_JOB
    val isWalkthrough: Boolean get() = kind == KIND_WALKTHROUGH
    val notifyUidList: List<String> get() = notifyUids.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun notifies(uid: String): Boolean = uid.isNotBlank() && uid in notifyUidList

    companion object {
        const val KIND_MEETING = "meeting"
        const val KIND_JOB = "job"
        const val KIND_WALKTHROUGH = "walkthrough"
        fun joinUids(uids: Collection<String>): String = uids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
    }
}

/** A saved Time & Materials invoice for a job (admin-only, synced under /companies/{id}/invoices). */
@Entity(
    tableName = "invoices",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class InvoiceEntity(
    @PrimaryKey val id: Long = UniqueIds.next(),
    val estimateId: Long,
    val invoiceNumber: String,
    val issuedAt: Long = System.currentTimeMillis(),
    val periodStartMs: Long? = null,
    val laborHours: Double = 0.0,
    val laborTotal: Double = 0.0,
    val materialCost: Double = 0.0,
    val materialTotal: Double = 0.0,
    /** Labor + materials, before sales tax. This is what the P&L counts as revenue. */
    val subtotal: Double = 0.0,
    val taxTotal: Double = 0.0,
    val total: Double = 0.0,
    /** Money collected toward this invoice so far. */
    val amountPaid: Double = 0.0,
    val paidAt: Long? = null,
    val notes: String = "",
    val createdByName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val balanceDue: Double get() = (total - amountPaid).coerceAtLeast(0.0)
    val isPaid: Boolean get() = total > 0.0 && amountPaid >= total - 0.005
}

@Entity(
    tableName = "labor_entries",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"]), Index(value = ["workerUid"])]
)
data class LaborEntryEntity(
    @PrimaryKey val id: Long = UniqueIds.next(),
    val estimateId: Long,
    val workerUid: String,
    val workerName: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Unpaid lunch / break taken out of this punch. */
    val breakMinutes: Int = 0
) {
    val isRunning: Boolean get() = endedAt == null

    /** Hours worked (minus breaks); a running entry counts up to [nowMs]. Capped at 24h per entry. */
    fun hours(nowMs: Long = System.currentTimeMillis()): Double {
        val end = endedAt ?: nowMs
        val elapsed = (end - startedAt).coerceAtLeast(0L) / 3_600_000.0
        return (elapsed - breakMinutes.coerceAtLeast(0) / 60.0).coerceIn(0.0, 24.0)
    }

    /** This punch stopped at [nowMs]. [breakMinutes] is for a lunch nobody punched. */
    fun clockedOutAt(nowMs: Long, breakMinutes: Int = this.breakMinutes): LaborEntryEntity =
        copy(endedAt = nowMs, breakMinutes = breakMinutes.coerceIn(0, 720), updatedAt = nowMs)

    companion object {
        /** What ticking "Took lunch" takes out. */
        const val LUNCH_MINUTES = 30
    }
}

@Entity(
    tableName = "job_receipts",
    foreignKeys = [
        ForeignKey(
            entity = EstimateEntity::class,
            parentColumns = ["id"],
            childColumns = ["estimateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["estimateId"])]
)
data class JobReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: Long,
    val vendorName: String,
    val receiptDate: String = "",
    val totalAmount: Double = 0.0,
    val itemCount: Int = 0,
    val itemsSummary: String = "",
    val notes: String = "",
    val photoPath: String = "",
    val loggedByName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "clients")
data class ClientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val companyName: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun initials(): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts.first().first()}${parts.last().first()}".uppercase()
        }
    }
}

/**
 * Canonical normalizer & fallback generator for Price Book primary identifiers (`lowes_item_number`).
 * - Always trims whitespace and preserves leading zeros (e.g. `"00142891"` stays `"00142891"`).
 * - Sanitizes only Firestore-disallowed path characters (`/`, whitespace, control chars).
 * - Generates unique `CUSTOM-XXXX` fallback IDs for custom or non-Lowe's materials.
 */
object PriceBookIdNormalizer {
    private const val CUSTOM_PREFIX = "CUSTOM-"
    private const val MAX_LENGTH = 80

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var cleaned = raw.trim()
        // Strip accidental "Lowe's #" or leading "#" prefixes if pasted from labels/badges
        cleaned = cleaned.replace(Regex("^(?i)lowe'?s\\s*#?\\s*"), "")
            .trimStart('#')
            .trim()
        // Sanitize Firestore-disallowed document ID characters while preserving leading zeros
        cleaned = cleaned
            .replace("/", "-")
            .replace(".", "-")
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^A-Za-z0-9_\\-]"), "")
            .trim('-')
        if (cleaned.isEmpty()) return ""
        if (cleaned.startsWith(CUSTOM_PREFIX, ignoreCase = true)) {
            cleaned = cleaned.uppercase(Locale.US)
        }
        return if (cleaned.length <= MAX_LENGTH) cleaned else cleaned.take(MAX_LENGTH)
    }

    /** The same store item, even when one side dropped the leading zeros ("142891" and "00142891"). */
    fun sameNumber(a: String?, b: String?): Boolean {
        fun key(raw: String?) = normalize(raw).uppercase(Locale.US).let { id -> if (id.all { it.isDigit() }) id.trimStart('0') else id }
        return key(a).isNotEmpty() && key(a) == key(b)
    }

    fun isCustomId(id: String?): Boolean =
        id?.trim()?.startsWith(CUSTOM_PREFIX, ignoreCase = true) == true

    /**
     * Generates a unique `CUSTOM-XXXX` fallback ID (4 uppercase hex characters).
     * When [seed] is non-blank, derives a deterministic starting code and avoids collisions with [existingIds].
     */
    fun generateCustomId(
        seed: String = "",
        existingIds: Set<String> = emptySet()
    ): String {
        val taken = existingIds.map { it.trim().uppercase(Locale.US) }.toSet()
        val trimmedSeed = seed.trim()
        if (trimmedSeed.isNotEmpty()) {
            var attempt = 0
            while (attempt < 64) {
                val input = if (attempt == 0) trimmedSeed.lowercase(Locale.US) else "${trimmedSeed.lowercase(Locale.US)}#$attempt"
                val hash = fnv1a32(input) and 0xFFFFu
                val candidate = "$CUSTOM_PREFIX${hash.toString(16).uppercase(Locale.US).padStart(4, '0')}"
                if (candidate !in taken) return candidate
                attempt++
            }
        }
        repeat(64) {
            val hex = UUID.randomUUID().toString().replace("-", "").take(4).uppercase(Locale.US)
            val candidate = "$CUSTOM_PREFIX$hex"
            if (candidate !in taken) return candidate
        }
        val fallback = (System.currentTimeMillis() and 0xFFFFL).toString(16).uppercase(Locale.US).padStart(4, '0')
        return "$CUSTOM_PREFIX$fallback"
    }

    fun resolveOrGenerate(
        raw: String?,
        seed: String = "",
        existingIds: Set<String> = emptySet()
    ): String {
        val normalized = normalize(raw)
        return normalized.ifBlank { generateCustomId(seed = seed, existingIds = existingIds) }
    }

    fun displayBadge(id: String?): String {
        val clean = normalize(id)
        if (clean.isEmpty()) return ""
        return if (isCustomId(clean)) clean else "Lowe's #$clean"
    }

    private fun fnv1a32(value: String): UInt {
        var hash = 0x811c9dc5u
        for (ch in value) {
            hash = hash xor ch.code.toUInt()
            hash *= 0x01000193u
        }
        return hash
    }
}

@Entity(tableName = "price_book_items")
data class PriceBookItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "lowes_item_number")
    val lowes_item_number: String,
    val itemName: String,
    val category: String,
    val unit: String,
    val unitCost: Double,
    val defaultLaborHrs: Double,
    val lastUpdated: Long = System.currentTimeMillis(),
    val sourceNote: String = "Starter Price Book"
) {
    /** True when this item uses an auto-generated `CUSTOM-XXXX` fallback ID instead of a Lowe's Item #. */
    val isCustomItemId: Boolean
        get() = PriceBookIdNormalizer.isCustomId(lowes_item_number)

    /** Display-ready badge label (`Lowe's #00142891` or `CUSTOM-4F2A`). */
    val displayBadge: String
        get() = PriceBookIdNormalizer.displayBadge(lowes_item_number)

    /** Prices are trusted for [PRICE_FRESH_DAYS] days, then flagged for a refresh. */
    fun isStale(nowMs: Long = System.currentTimeMillis()): Boolean {
        val freshWindowMs = PRICE_FRESH_DAYS * 24L * 60L * 60L * 1000L
        return unitCost <= 0.0 || StarterPriceBook.NEVER_CHECKED in sourceNote || com.example.domain.OldPrices.NO_LOWES_PRICE in sourceNote || (nowMs - lastUpdated) > freshWindowMs
    }

    companion object {
        /** How long a Price Book price is considered current before the app asks for a refresh. */
        const val PRICE_FRESH_DAYS = 14L
    }
}

@Entity(tableName = "estimate_templates")
data class EstimateTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String = "Remodel",
    val description: String = "",
    val isStarter: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "estimate_template_items",
    foreignKeys = [
        ForeignKey(
            entity = EstimateTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["templateId"])]
)
data class EstimateTemplateItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val templateId: Long,
    val category: String,
    val itemName: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val unitMaterialCost: Double,
    val laborHours: Double,
    val matchedSkuCode: String? = null,
    val needsVerification: Boolean = false,
    val verificationNote: String = "",
    val hiddenInClientProposal: Boolean = false,
    val sortOrder: Int = 0
)

data class GlobalSettings(
    val hourlyLaborRate: Double = 85.0,
    val emergencyRateMultiplier: Double = 1.0,
    val materialMarkupPct: Double = 15.0,
    val laborMarkupPct: Double = 10.0,
    val taxRatePct: Double = 8.25,
    val taxMaterialsOnly: Boolean = true,
    val contractorCompany: String = "Apex Field Builders LLC",
    val contractorLicenses: List<String> = listOf("LIC #GC-40892"),
    val contractorPhone: String = "(555) 234-8910",
    val contractorEmail: String = "quotes@apexfieldbuilders.example",
    val contractorAddress: String = "",
    val contractorCity: String = "",
    val contractorState: String = "",
    val contractorZip: String = "",
    val contractorWebsite: String = "",
    val contractorLogoPath: String = "",
    val contractorLogoDataUrl: String = "",
    /** Belongs to one quote, never to the company: [EstimateEntity.ratesFor] puts it in and [SettingsStore] doesn't save it. */
    val hoursCushion: HoursCushion = HoursCushion.NONE,
    /**
     * What an hour of plumbing is charged at (see PlumbingRate); null = the same as any other work. Saved with each quote.
     * On the company settings it's what new quotes start with, kept on this phone.
     */
    val plumbingLaborRate: Double? = null
) {
    val cleanLicenses: List<String>
        get() = contractorLicenses.map { it.trim() }.filter { it.isNotBlank() }

    val formattedLicenses: String
        get() = cleanLicenses.joinToString(" • ")

    val singleLineLicenses: String
        get() = cleanLicenses.joinToString(", ")

    val cleanZipCode: String
        get() = contractorZip.trim()

    val formattedCityStateZip: String
        get() {
            val city = contractorCity.trim()
            val state = contractorState.trim()
            val zip = contractorZip.trim()
            val stateZip = listOf(state, zip).filter { it.isNotBlank() }.joinToString(" ")
            return listOf(city, stateZip).filter { it.isNotBlank() }.joinToString(", ")
        }

    val formattedAddress: String
        get() = listOf(contractorAddress.trim(), formattedCityStateZip)
            .filter { it.isNotBlank() }
            .joinToString(", ")

    val safeEmergencyMultiplier: Double
        get() = if (emergencyRateMultiplier.isNaN() || emergencyRateMultiplier.isInfinite()) {
            1.0
        } else {
            emergencyRateMultiplier.coerceAtLeast(1.0)
        }

    val effectiveHourlyLaborRate: Double
        get() = hourlyLaborRate.coerceAtLeast(0.0) * safeEmergencyMultiplier

    companion object {
        /**
         * Parses single-line or multi-line license strings (e.g.,
         * "MHIC 137356, MD 118502, PA PA161294, WV WV060862") into up to 10 clean entries.
         */
        fun parseLicenseInput(raw: String): List<String> =
            raw.split(",", ";", "\n")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(10)
    }
}

/**
 * Extra man-hours a bid is charged on top of what the work should take. The lines keep the real hours, so what the crew
 * clocks is compared with those. [handSet] = hours the contractor raised or said are right, by line id; they get nothing
 * on top. An entry only counts while the line still has those hours.
 */
data class HoursCushion(val pct: Double = 0.0, val handSet: Map<Long, Double> = emptyMap()) {
    fun skips(lineId: Long, hours: Double): Boolean = handSet[lineId]?.let { kotlin.math.abs(it - hours) < 0.005 } == true

    /** What a line with [hours] is charged at, rounded to what gets printed so hours times rate is the price. */
    fun charged(lineId: Long, hours: Double): Double {
        if (pct <= 0.0 || !hours.isFinite() || hours <= 0.0 || skips(lineId, hours)) return hours
        val times = java.math.BigDecimal.ONE.add(java.math.BigDecimal.valueOf(pct).divide(java.math.BigDecimal(100), 6, java.math.RoundingMode.HALF_UP))
        return java.math.BigDecimal.valueOf(hours).multiply(times).setScale(2, java.math.RoundingMode.HALF_UP).toDouble()
    }

    companion object {
        val NONE = HoursCushion()
        const val STARTING_PCT = 10.0
        const val MAX_PCT = 100.0
    }
}

/**
 * The rates that turn a quote's lines into a total, saved with the quote as
 * "rate|emergency|material %|labor %|tax %|materials only|sent at|own|saved at".
 * Quotes closed out before the last three were added have only the first six.
 * An hours cushion rides on the last part, "saved at~10~line:hours,line:hours": older app versions refuse a tenth part
 * and would lose the quote's rates with it. The plumbing rate rides in that list too, as "p:92.0": older versions skip
 * anything there that isn't a line's number.
 */
object QuoteRates {
    fun encode(s: GlobalSettings): String = listOf(
        s.hourlyLaborRate, s.safeEmergencyMultiplier, s.materialMarkupPct, s.laborMarkupPct, s.taxRatePct, s.taxMaterialsOnly
    ).joinToString("|")

    /** [sentAtMs] null = never sent. [own] = the contractor gave this quote its own rates. */
    fun lock(s: GlobalSettings, sentAtMs: Long?, own: Boolean, nowMs: Long): String =
        "${encode(s)}|${sentAtMs ?: 0L}|$own|$nowMs" + s.hoursCushion.let { c ->
            val entries = c.handSet.entries.map { "${it.key}:${it.value}" } + listOfNotNull(s.plumbingLaborRate?.let { "p:$it" })
            if (c == HoursCushion.NONE && entries.isEmpty()) "" else "~${c.pct}~" + entries.joinToString(",")
        }

    /** The quote's own plumbing rate, null when it charges one rate for everything. */
    fun plumbing(rates: String): Double? = part(rates, 8)?.split("~")?.takeIf { it.size == 3 }?.get(2)?.split(",")
        ?.firstOrNull { it.startsWith("p:") }?.removePrefix("p:")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

    fun cushion(rates: String): HoursCushion {
        val parts = part(rates, 8)?.split("~")?.takeIf { it.size == 3 } ?: return HoursCushion.NONE
        val pct = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return HoursCushion.NONE
        val handSet = parts[2].split(",").mapNotNull { entry ->
            val (id, hours) = entry.split(":").takeIf { it.size == 2 } ?: return@mapNotNull null
            (id.toLongOrNull() ?: return@mapNotNull null) to (hours.toDoubleOrNull() ?: return@mapNotNull null)
        }.toMap()
        return HoursCushion(pct.coerceIn(0.0, HoursCushion.MAX_PCT), handSet)
    }

    /** [settings] with the saved rates put in; unreadable or blank rates leave it as it is. */
    fun apply(rates: String, settings: GlobalSettings): GlobalSettings {
        val parts = rates.split("|")
        val numbers = parts.take(5).mapNotNull { it.toDoubleOrNull()?.takeIf { n -> n.isFinite() && n >= 0.0 } }
        val materialsOnly = parts.getOrNull(5)?.toBooleanStrictOrNull()
        if ((parts.size != 6 && parts.size != 9) || numbers.size != 5 || materialsOnly == null) return settings
        return settings.copy(
            hourlyLaborRate = numbers[0], emergencyRateMultiplier = numbers[1], materialMarkupPct = numbers[2],
            laborMarkupPct = numbers[3], taxRatePct = numbers[4], taxMaterialsOnly = materialsOnly
        )
    }

    fun sentAtMs(rates: String): Long? = part(rates, 6)?.toLongOrNull()?.takeIf { it > 0L }

    fun isOwn(rates: String): Boolean = part(rates, 7) == "true"

    fun savedAtMs(rates: String): Long = part(rates, 8)?.substringBefore("~")?.toLongOrNull() ?: 0L

    /** The phone's copy and the cloud's copy of one quote's rates: a blank never wipes a saved one, else the newer wins. */
    fun newer(local: String, cloud: String): String = when {
        cloud.isBlank() -> local
        local.isBlank() -> cloud
        savedAtMs(local) > savedAtMs(cloud) -> local
        else -> cloud
    }

    private fun part(rates: String, index: Int): String? = rates.split("|").takeIf { it.size == 9 }?.get(index)
}

data class ImportedCompanyLogo(
    val localPath: String,
    val dataUrl: String
)

data class ExtractedLineItem(
    val category: String,
    val itemName: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val laborHours: Double,
    val confidence: ConfidenceLevel,
    val needsVerification: Boolean,
    val verificationNote: String,
    val matchedLowesItemNumber: String? = null,
    /** AI's typical US retail price per unit (fallback when not in the Price Book). */
    val estimatedUnitCost: Double = 0.0,
    /** True for pure labor lines (demo, install, haul-away) with no material to buy. */
    val isLaborOnly: Boolean = false,
    /** The AI's math for [laborHours], like "34 studs x 5 min + 20 min layout". */
    val laborMath: String = ""
)

/** Optional upgrade the AI suggests after a takeoff (e.g. shower niche, grab bar). */
data class AddOnSuggestion(
    val itemName: String,
    val category: String,
    val qty: Double,
    val unit: String,
    val laborHours: Double,
    val estimatedUnitCost: Double,
    val reason: String,
    val laborMath: String = ""
)

data class PriceLookupRequest(
    val lowesItemNumber: String,
    val itemName: String,
    val category: String,
    val unit: String
)

data class PriceLookupResult(
    val lowesItemNumber: String,
    val itemName: String,
    val unitCost: Double,
    val standardSpec: String,
    val unit: String,
    val defaultLaborHrs: Double?,
    val discoveredLowesItemNumber: String = "",
    /** Lowe's items that could be this one, for the contractor to pick from. Only filled when they were asked for. */
    val choices: List<com.example.domain.LowesCandidate> = emptyList()
)

data class GroundingSource(
    val title: String,
    val uri: String
)

data class BatchRefreshSkippedItem(
    val lowesItemNumber: String,
    val itemName: String,
    val reason: String
)

data class BatchRefreshOutcome(
    val updatedCount: Int,
    val requestedCount: Int,
    val results: List<PriceLookupResult>,
    val searchQueries: List<String>,
    val sources: List<GroundingSource>,
    val skippedItems: List<BatchRefreshSkippedItem> = emptyList(),
    val wasCanceled: Boolean = false
) {
    val skippedCount: Int
        get() = skippedItems.size
}

data class ScannedReceiptItem(
    val lowesItemNumber: String,
    val itemName: String,
    val category: String,
    val qty: Double,
    val unit: String,
    val unitCost: Double,
    val matchedExistingItemId: String? = null,
    val selected: Boolean = true,
    /** AI estimate of professional install labor hours for ONE unit (0 for consumables/unknown). */
    val laborHoursPerUnit: Double = 0.0,
    /** What it is and what it's for, for somebody who doesn't know materials. */
    val plainWords: String = ""
)

data class ReceiptScanOutcome(
    val vendorName: String,
    val receiptDate: String,
    val items: List<ScannedReceiptItem>,
    val photoPath: String = "",
    /** True for a supplier price list / quote PDF: items go to the Price Book only, never a job expense. */
    val isPriceList: Boolean = false,
    /** What was really paid, read off the receipt: after discounts, with tax. 0 when it couldn't be read. */
    val paidTotal: Double = 0.0,
    /** One plain sentence on what the whole receipt was for. */
    val summary: String = ""
) {
    val selectedTotalAmount: Double
        get() = items.filter { it.selected }.sumOf { (it.qty.coerceAtLeast(0.0) * it.unitCost.coerceAtLeast(0.0)) }

    /** The ticked items' share of what was really paid, so a discount or tax is spread over all of them. */
    val selectedPaidAmount: Double
        get() {
            val all = items.sumOf { it.qty.coerceAtLeast(0.0) * it.unitCost.coerceAtLeast(0.0) }
            if (!(paidTotal > 0.0) || !(all > 0.0)) return selectedTotalAmount
            return Math.round(paidTotal * (selectedTotalAmount / all) * 100.0) / 100.0
        }
}

data class ProposalScopePhase(
    val phaseTitle: String,
    val summary: String,
    val tasks: List<String>,
    /** AI estimate of working days for this phase (0 = not given). */
    val workingDays: Double = 0.0
)

data class ProposalScopeDraft(
    val polishedProjectTitle: String,
    val projectOverview: String,
    val phases: List<ProposalScopePhase>,
    val siteProtectionAndCleanup: String,
    val estimatedScheduleNote: String,
    val assumptionsAndExclusions: List<String>,
    /** Floor for the timeline total, from labor hours (see ProposalTimeline). */
    val minimumWorkingDays: Int = 0
) {
    fun toFormattedNarrative(): String = buildString {
        if (projectOverview.isNotBlank()) {
            appendLine("PROJECT OVERVIEW")
            appendLine(projectOverview.trim())
            appendLine()
        }
        if (phases.isNotEmpty()) {
            appendLine("PHASED SCOPE OF WORK")
            phases.forEachIndexed { index, phase ->
                val title = phase.phaseTitle.trim().ifBlank { "Phase ${index + 1}" }
                appendLine(title)
                if (phase.summary.isNotBlank()) {
                    appendLine(phase.summary.trim())
                }
                phase.tasks.filter { it.isNotBlank() }.forEach { task ->
                    appendLine("• ${task.trim()}")
                }
                appendLine()
            }
        }
        if (siteProtectionAndCleanup.isNotBlank()) {
            appendLine("SITE PROTECTION & CLEANUP")
            appendLine(siteProtectionAndCleanup.trim())
            appendLine()
        }
        val timelineLines = com.example.domain.ProposalTimeline.lines(phases, minimumWorkingDays)
        if (timelineLines.isNotEmpty() || estimatedScheduleNote.isNotBlank()) {
            appendLine("ESTIMATED TIMELINE")
            timelineLines.forEach { appendLine(it) }
            if (estimatedScheduleNote.isNotBlank()) appendLine(estimatedScheduleNote.trim())
            appendLine()
        }
        val cleanExclusions = assumptionsAndExclusions.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanExclusions.isNotEmpty()) {
            appendLine("STANDARD ASSUMPTIONS & EXCLUSIONS")
            cleanExclusions.forEach { excl ->
                appendLine("• $excl")
            }
        }
    }.trim()
}

data class VoiceMemoTranscriptionResult(
    val suggestedTitle: String,
    val transcript: String
)

enum class BarcodeScanDestination {
    ESTIMATE_PREFERRED,
    PRICE_BOOK_PREFERRED
}

data class BarcodeScanDraft(
    val rawCode: String,
    val formatLabel: String,
    val lowesItemNumber: String,
    val itemName: String,
    val category: String,
    val unit: String,
    val unitCost: Double,
    val defaultLaborHrs: Double,
    val qty: Double = 1.0,
    val matchedExistingItemId: String? = null,
    val sourceHint: String = "",
    val destinationHint: BarcodeScanDestination = BarcodeScanDestination.ESTIMATE_PREFERRED,
    val aiLookupApplied: Boolean = false
)

data class BarcodeLookupResult(
    val lowesItemNumber: String,
    val itemName: String,
    val category: String,
    val unit: String,
    val unitCost: Double,
    val defaultLaborHrs: Double,
    val standardSpec: String,
    val sources: List<GroundingSource> = emptyList()
)

/**
 * One item found by the "AI Find" add-item flow. [store] says where the price came from;
 * Lowe's is always searched first. [lowesItemNumber] is blank when Lowe's doesn't carry it.
 */
data class AiItemLookupResult(
    val store: com.example.domain.RetailStore,
    val lowesItemNumber: String,
    val itemName: String,
    val category: String,
    val unit: String,
    val unitCost: Double,
    val defaultLaborHrs: Double,
    val standardSpec: String,
    val productUrl: String,
    val sources: List<GroundingSource> = emptyList(),
    /** True when Lowe's was searched and didn't have it, so another store was used. */
    val lowesMissed: Boolean = false
)

object ConstructionCategories {
    /**
     * Every category an item can be filed under, in the order the pickers show them. "Framing" stays first (it is
     * the default in several forms) and "General" stays last. Categories are saved as plain text, so adding one here
     * never breaks items that already exist.
     */
    val ALL = listOf(
        "Framing",
        "Decking",
        "Fencing",
        "Concrete",
        "Drywall",
        "Fasteners",
        "Hardware",
        "Trim",
        "Doors & Windows",
        "Cabinets",
        "Flooring",
        "Tile",
        "Painting",
        "Bath & Shower",
        "Roofing",
        "Siding",
        "Insulation",
        "Electrical",
        "Plumbing",
        "Landscaping",
        "Demo",
        "General"
    )

    val UNITS = listOf(
        "sq ft",
        "ln ft",
        "board",
        "sheet",
        "each",
        "box",
        "bag",
        "bucket",
        "roll",
        "bundle",
        "sq yd",
        "cu yd",
        "gal",
        "tube",
        "hour"
    )

    fun normalizeCategory(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return "General"
        return ALL.firstOrNull { it.equals(trimmed, ignoreCase = true) } ?: trimmed
    }

    fun defaultWastePct(category: String, unit: String, itemName: String): Double {
        val hay = "$category $unit $itemName".lowercase()
        val isHardware = hay.contains("fastener") ||
            hay.contains("screw") ||
            hay.contains("nail") ||
            hay.contains("hanger") ||
            hay.contains("bracket") ||
            hay.contains("bolt") ||
            hay.contains("anchor") ||
            hay.contains("hardware") ||
            hay.contains("box") ||
            hay.contains("bucket") ||
            hay.contains("each") && (hay.contains("post base") || hay.contains("joist"))
        if (isHardware) return 0.0

        val isLumberOrSheet = hay.contains("framing") ||
            hay.contains("decking") ||
            hay.contains("drywall") ||
            hay.contains("trim") ||
            hay.contains("lumber") ||
            hay.contains("stud") ||
            hay.contains("joist") ||
            hay.contains("plywood") ||
            hay.contains("osb") ||
            hay.contains("sheet") ||
            hay.contains("board") ||
            hay.contains("sq ft") ||
            hay.contains("ln ft")
        return if (isLumberOrSheet) 10.0 else 0.0
    }
}

object StarterPriceBook {
    /** Saved on a starter item until its price is looked up or typed in. The note says so, because syncing resets the date. */
    const val NEVER_CHECKED = "Came with the app, never checked"

    /** The starter items a new account gets. They have no Lowe's Item # until one is looked up. */
    fun defaultItems(nowMs: Long = System.currentTimeMillis()): List<PriceBookItemEntity> =
        shippedItems(nowMs).map { cleared(it, PriceBookIdNormalizer.generateCustomId(seed = "${it.category}|${it.itemName}")) }

    /** The same item and price under [id], marked as never checked. */
    fun cleared(item: PriceBookItemEntity, id: String): PriceBookItemEntity = item.copy(lowes_item_number = id, sourceNote = NEVER_CHECKED)

    /** True for a starter item exactly as it shipped: nobody typed over it, imported it or looked it up since. */
    fun isUntouched(item: PriceBookItemEntity): Boolean =
        item.sourceNote.startsWith("Starter Catalog") &&
            shippedItems(0L).any { it.lowes_item_number == item.lowes_item_number && it.itemName == item.itemName && it.unitCost == item.unitCost }

    /** True when [number] is only the one this starter item shipped with, which was never checked at Lowe's. */
    fun isShippedNumber(number: String?, itemName: String): Boolean =
        shippedItems(0L).any { it.itemName.equals(itemName.trim(), ignoreCase = true) && PriceBookIdNormalizer.sameNumber(it.lowes_item_number, number) }

    /** What older versions of the app put in every new Price Book. The numbers were never checked, so they're only used to find them. */
    private fun shippedItems(nowMs: Long): List<PriceBookItemEntity> {
        val recentMs = nowMs - (3L * 24 * 60 * 60 * 1000)
        val staleMs = nowMs - (45L * 24 * 60 * 60 * 1000)
        return listOf(
            // Framing
            PriceBookItemEntity("00006014", "2x4x8 Kiln-Dried SPF Framing Stud", "Framing", "board", 3.85, 0.15, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00006070", "2x6x12 #2 Prime Framing Lumber", "Framing", "board", 9.40, 0.25, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00142573", "2x8x12 Pressure-Treated Joist", "Framing", "board", 16.95, 0.35, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00142581", "2x10x12 Pressure-Treated Rim/Ledger", "Framing", "board", 22.50, 0.45, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00012212", "7/16 in. x 4x8 OSB Structural Sheathing", "Framing", "sheet", 16.40, 0.40, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00012242", "3/4 in. x 4x8 T&G Plywood Subfloor", "Framing", "sheet", 44.50, 0.55, staleMs, "Starter Catalog (Stale)"),

            // Decking
            PriceBookItemEntity("00142891", "5/4x6x12 Pressure-Treated Deck Board", "Decking", "board", 13.75, 0.22, recentMs, "Starter Catalog"),
            PriceBookItemEntity("01068255", "1x6x12 Grooved Composite Deck Board", "Decking", "board", 36.50, 0.30, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00142552", "4x4x8 Pressure-Treated Ground-Contact Post", "Decking", "board", 14.25, 0.65, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00142565", "6x6x8 Pressure-Treated Structural Post", "Decking", "board", 32.80, 0.90, staleMs, "Starter Catalog (Stale)"),
            PriceBookItemEntity("00816438", "6 ft. Composite Deck Railing Kit w/ Balusters", "Decking", "each", 94.00, 1.25, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00010385", "80 lb. High-Strength Concrete Mix Bag", "Decking", "bag", 6.85, 0.25, recentMs, "Starter Catalog"),

            // Drywall
            PriceBookItemEntity("00011730", "1/2 in. x 4x8 Standard Gypsum Drywall", "Drywall", "sheet", 14.95, 0.60, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00011748", "5/8 in. x 4x8 Type X Fire-Rated Drywall", "Drywall", "sheet", 17.85, 0.70, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00011761", "1/2 in. x 4x8 Mold-Resistant Greenboard", "Drywall", "sheet", 18.60, 0.65, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00011785", "All-Purpose Joint Compound (4.5 Gal Bucket)", "Drywall", "bucket", 21.50, 1.50, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00011801", "Paper Drywall Joint Tape (250 ft. Roll)", "Drywall", "roll", 4.95, 0.25, recentMs, "Starter Catalog"),

            // Fasteners
            PriceBookItemEntity("00072015", "3-1/4 in. Framing Nails (2,000 ct. Box)", "Fasteners", "box", 54.00, 0.0, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00258110", "#9 x 3-1/8 in. Exterior Coated Deck Screws (5 lb)", "Fasteners", "box", 34.50, 0.0, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00063782", "#6 x 1-5/8 in. Coarse Drywall Screws (5 lb)", "Fasteners", "box", 24.90, 0.0, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00065066", "2x8 Galvanized Face-Mount Joist Hanger", "Fasteners", "each", 2.45, 0.08, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00065112", "6x6 Adjustable Galvanized Post Base", "Fasteners", "each", 28.50, 0.25, staleMs, "Starter Catalog (Stale)"),

            // Trim
            PriceBookItemEntity("00024726", "5-1/4 in. Primed MDF Colonial Baseboard", "Trim", "ln ft", 2.15, 0.08, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00024698", "3-1/4 in. Primed Pine Door & Window Casing", "Trim", "ln ft", 1.95, 0.09, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00071845", "Paintable Acrylic Latex Painter's Caulk (10 oz)", "Trim", "tube", 4.45, 0.15, recentMs, "Starter Catalog"),
            PriceBookItemEntity("00072290", "18-Gauge 2 in. Brad Nails (1,000 ct. Box)", "Trim", "box", 9.75, 0.0, recentMs, "Starter Catalog")
        )
    }
}

data class StarterTemplateSeed(
    val template: EstimateTemplateEntity,
    val items: List<EstimateTemplateItemEntity>
)

object StarterEstimateTemplates {
    val TEMPLATE_CATEGORIES = listOf(
        "Remodel",
        "Decking",
        "Framing",
        "Drywall & Trim",
        "Roofing",
        "Electrical & Plumbing",
        "Custom"
    )

    fun defaultSeeds(nowMs: Long = System.currentTimeMillis()): List<StarterTemplateSeed> = listOf(
        StarterTemplateSeed(
            template = EstimateTemplateEntity(
                name = "Standard Bathroom Remodel",
                category = "Remodel",
                description = "Full 5x8 guest bath refresh: selective demo, moisture-resistant drywall, subfloor prep, plumbing fixture trim-out, baseboard, and caulking.",
                isStarter = true,
                createdAt = nowMs,
                updatedAt = nowMs
            ),
            items = listOf(
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Demo",
                    itemName = "Selective Bathroom Demolition & Debris Haul-Off",
                    qty = 1.0,
                    unit = "each",
                    wastePct = 0.0,
                    unitMaterialCost = 145.00,
                    laborHours = 6.0,
                    needsVerification = true,
                    verificationNote = "Verify hidden subfloor or wet-wall framing condition after demo.",
                    sortOrder = 0
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Framing",
                    itemName = "3/4 in. x 4x8 T&G Plywood Subfloor",
                    qty = 2.0,
                    unit = "sheet",
                    wastePct = 10.0,
                    unitMaterialCost = 44.50,
                    laborHours = 2.5,
                    sortOrder = 1
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Drywall",
                    itemName = "1/2 in. x 4x8 Mold-Resistant Greenboard",
                    qty = 6.0,
                    unit = "sheet",
                    wastePct = 10.0,
                    unitMaterialCost = 18.60,
                    laborHours = 4.5,
                    sortOrder = 2
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Drywall",
                    itemName = "All-Purpose Joint Compound (4.5 Gal Bucket)",
                    qty = 1.0,
                    unit = "bucket",
                    wastePct = 0.0,
                    unitMaterialCost = 21.50,
                    laborHours = 3.0,
                    sortOrder = 3
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Plumbing",
                    itemName = "Vanity, Faucet & Toilet Supply/Drain Trim-Out Kit",
                    qty = 1.0,
                    unit = "each",
                    wastePct = 0.0,
                    unitMaterialCost = 185.00,
                    laborHours = 5.0,
                    needsVerification = true,
                    verificationNote = "Confirm client-supplied vanity, faucet, and toilet selections.",
                    sortOrder = 4
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Electrical",
                    itemName = "GFCI Outlet, Exhaust Fan Duct & Vanity Light Trim-Out",
                    qty = 1.0,
                    unit = "each",
                    wastePct = 0.0,
                    unitMaterialCost = 160.00,
                    laborHours = 3.5,
                    sortOrder = 5
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "5-1/4 in. Primed MDF Colonial Baseboard",
                    qty = 28.0,
                    unit = "ln ft",
                    wastePct = 10.0,
                    unitMaterialCost = 2.15,
                    laborHours = 2.25,
                    sortOrder = 6
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "Paintable Acrylic Latex Painter's Caulk (10 oz)",
                    qty = 3.0,
                    unit = "tube",
                    wastePct = 0.0,
                    unitMaterialCost = 4.45,
                    laborHours = 0.75,
                    sortOrder = 7
                )
            )
        ),
        StarterTemplateSeed(
            template = EstimateTemplateEntity(
                name = "Deck Framing (12x16)",
                category = "Decking",
                description = "Standard 12x16 pressure-treated backyard deck structure: footings, 6x6 posts, 2x10 ledger/rim, 2x8 joists at 16 in. OC, galvanized hardware, and 5/4x6 decking.",
                isStarter = true,
                createdAt = nowMs - 1000L,
                updatedAt = nowMs - 1000L
            ),
            items = listOf(
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Decking",
                    itemName = "80 lb. High-Strength Concrete Mix Bag",
                    qty = 12.0,
                    unit = "bag",
                    wastePct = 0.0,
                    unitMaterialCost = 6.85,
                    laborHours = 4.0,
                    needsVerification = true,
                    verificationNote = "Verify frost-line footing depth with local building inspector.",
                    sortOrder = 0
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Decking",
                    itemName = "6x6x8 Pressure-Treated Structural Post",
                    qty = 4.0,
                    unit = "board",
                    wastePct = 10.0,
                    unitMaterialCost = 32.80,
                    laborHours = 3.6,
                    sortOrder = 1
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Fasteners",
                    itemName = "6x6 Adjustable Galvanized Post Base",
                    qty = 4.0,
                    unit = "each",
                    wastePct = 0.0,
                    unitMaterialCost = 28.50,
                    laborHours = 1.0,
                    sortOrder = 2
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Framing",
                    itemName = "2x10x12 Pressure-Treated Rim/Ledger",
                    qty = 6.0,
                    unit = "board",
                    wastePct = 10.0,
                    unitMaterialCost = 22.50,
                    laborHours = 3.0,
                    sortOrder = 3
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Framing",
                    itemName = "2x8x12 Pressure-Treated Joist",
                    qty = 14.0,
                    unit = "board",
                    wastePct = 10.0,
                    unitMaterialCost = 16.95,
                    laborHours = 5.0,
                    sortOrder = 4
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Fasteners",
                    itemName = "2x8 Galvanized Face-Mount Joist Hanger",
                    qty = 28.0,
                    unit = "each",
                    wastePct = 0.0,
                    unitMaterialCost = 2.45,
                    laborHours = 2.25,
                    sortOrder = 5
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Decking",
                    itemName = "5/4x6x12 Pressure-Treated Deck Board",
                    qty = 34.0,
                    unit = "board",
                    wastePct = 10.0,
                    unitMaterialCost = 13.75,
                    laborHours = 7.5,
                    sortOrder = 6
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Fasteners",
                    itemName = "#9 x 3-1/8 in. Exterior Coated Deck Screws (5 lb)",
                    qty = 2.0,
                    unit = "box",
                    wastePct = 0.0,
                    unitMaterialCost = 34.50,
                    laborHours = 0.0,
                    sortOrder = 7
                )
            )
        ),
        StarterTemplateSeed(
            template = EstimateTemplateEntity(
                name = "Interior Room Drywall & Trim",
                category = "Drywall & Trim",
                description = "Standard 12x14 room hang, tape, mud, sand, plus colonial baseboard, door/window casing, and painter's caulk prep.",
                isStarter = true,
                createdAt = nowMs - 2000L,
                updatedAt = nowMs - 2000L
            ),
            items = listOf(
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Drywall",
                    itemName = "1/2 in. x 4x8 Standard Gypsum Drywall",
                    qty = 18.0,
                    unit = "sheet",
                    wastePct = 10.0,
                    unitMaterialCost = 14.95,
                    laborHours = 10.5,
                    sortOrder = 0
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Drywall",
                    itemName = "All-Purpose Joint Compound (4.5 Gal Bucket)",
                    qty = 2.0,
                    unit = "bucket",
                    wastePct = 0.0,
                    unitMaterialCost = 21.50,
                    laborHours = 5.0,
                    sortOrder = 1
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Drywall",
                    itemName = "Paper Drywall Joint Tape (250 ft. Roll)",
                    qty = 2.0,
                    unit = "roll",
                    wastePct = 0.0,
                    unitMaterialCost = 4.95,
                    laborHours = 1.0,
                    sortOrder = 2
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Fasteners",
                    itemName = "#6 x 1-5/8 in. Coarse Drywall Screws (5 lb)",
                    qty = 1.0,
                    unit = "box",
                    wastePct = 0.0,
                    unitMaterialCost = 24.90,
                    laborHours = 0.0,
                    sortOrder = 3
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "5-1/4 in. Primed MDF Colonial Baseboard",
                    qty = 52.0,
                    unit = "ln ft",
                    wastePct = 10.0,
                    unitMaterialCost = 2.15,
                    laborHours = 4.0,
                    sortOrder = 4
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "3-1/4 in. Primed Pine Door & Window Casing",
                    qty = 48.0,
                    unit = "ln ft",
                    wastePct = 10.0,
                    unitMaterialCost = 1.95,
                    laborHours = 4.25,
                    sortOrder = 5
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "18-Gauge 2 in. Brad Nails (1,000 ct. Box)",
                    qty = 1.0,
                    unit = "box",
                    wastePct = 0.0,
                    unitMaterialCost = 9.75,
                    laborHours = 0.0,
                    sortOrder = 6
                ),
                EstimateTemplateItemEntity(
                    templateId = 0,
                    category = "Trim",
                    itemName = "Paintable Acrylic Latex Painter's Caulk (10 oz)",
                    qty = 3.0,
                    unit = "tube",
                    wastePct = 0.0,
                    unitMaterialCost = 4.45,
                    laborHours = 0.75,
                    sortOrder = 7
                )
            )
        )
    )
}
