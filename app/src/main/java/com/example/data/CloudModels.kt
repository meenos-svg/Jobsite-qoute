package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

const val DAILY_BATCH_REFRESH_LIMIT = 15

object CompanyRoles {
    const val NONE = "none"
    const val ADMIN = "admin"
    const val MEMBER = "member"
}

object CloudDocIds {
    private const val INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun generateCompanyId(): String {
        val raw = UUID.randomUUID().toString().replace("-", "").take(16)
        return "cmp_$raw"
    }

    fun generateInviteCode(): String = buildString(6) {
        repeat(6) {
            append(INVITE_ALPHABET[secureRandom.nextInt(INVITE_ALPHABET.length)])
        }
    }

    fun normalizeInviteCode(raw: String): String =
        raw.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")

    fun isValidInviteCode(code: String): Boolean =
        code.length == 6 && code.all { it in 'A'..'Z' || it in '0'..'9' }

    fun estimateDocId(localId: Long): String = "est_${localId.coerceAtLeast(1L)}"
    fun activeJobDocId(estimateLocalId: Long): String = "job_${estimateLocalId.coerceAtLeast(1L)}"
    fun lineItemDocId(localId: Long): String = "li_${localId.coerceAtLeast(1L)}"
    fun clientDocId(localId: Long): String = "cli_${localId.coerceAtLeast(1L)}"
    fun templateDocId(localId: Long): String = "tpl_${localId.coerceAtLeast(1L)}"
    fun templateItemDocId(localId: Long): String = "tpli_${localId.coerceAtLeast(1L)}"
    fun receiptDocId(localId: Long): String = "rec_${localId.coerceAtLeast(1L)}"
    fun changeOrderDocId(localId: Long): String = "co_${localId.coerceAtLeast(1L)}"
    fun laborEntryDocId(localId: Long): String = "lab_${localId.coerceAtLeast(1L)}"
    fun invoiceDocId(localId: Long): String = "inv_${localId.coerceAtLeast(1L)}"
    fun calendarEventDocId(localId: Long): String = "evt_${localId.coerceAtLeast(1L)}"
    fun jobBillingDocId(estimateLocalId: Long): String = "job_${estimateLocalId.coerceAtLeast(1L)}"
    const val BILLING_SETTINGS_DOC_ID: String = "settings"

    fun generateRemotePhotoId(): String {
        val raw = UUID.randomUUID().toString().replace("-", "").take(12)
        return "pho_$raw"
    }

    fun jobPhotoDocId(remotePhotoId: String, localId: Long): String {
        val cleaned = remotePhotoId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
        return if (cleaned.isNotBlank() && cleaned.length <= 120) cleaned else "pho_${localId.coerceAtLeast(1L)}"
    }

    fun priceBookDocId(lowesItemNumber: String): String {
        val normalized = PriceBookIdNormalizer.normalize(lowesItemNumber)
        return normalized.ifBlank { PriceBookIdNormalizer.generateCustomId() }
    }

    fun todayUtcDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(nowMs))
    }

    fun batchRefreshRateLimitDocId(dateKey: String = todayUtcDateKey()): String =
        "batch_refresh_${dateKey.trim()}"
}

private fun String.clampStr(maxLen: Int): String = if (length <= maxLen) this else take(maxLen)

private fun String.clampNonBlank(maxLen: Int, fallback: String): String =
    trim().ifBlank { fallback }.clampStr(maxLen)

private fun Double.clampFinite(minVal: Double, maxVal: Double): Double =
    if (isNaN() || isInfinite()) minVal else coerceIn(minVal, maxVal)

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val companyId: String? = null,
    val role: String = CompanyRoles.NONE,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isLinkedToCompany: Boolean
        get() = !companyId.isNullOrBlank() && (role == CompanyRoles.ADMIN || role == CompanyRoles.MEMBER)

    val isAdmin: Boolean
        get() = isLinkedToCompany && role == CompanyRoles.ADMIN

    companion object {
        fun createMap(
            userId: String,
            displayName: String,
            email: String,
            companyId: String? = null,
            role: String = CompanyRoles.NONE
        ): Map<String, Any?> = mapOf(
            "userId" to userId.clampStr(128),
            "displayName" to displayName.trim().clampStr(120),
            "email" to email.trim().clampStr(200),
            "companyId" to companyId?.trim()?.takeIf { it.isNotBlank() }?.clampStr(128),
            "role" to if (companyId.isNullOrBlank()) CompanyRoles.NONE else role,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun linkPreservingCreatedAtMap(
            userId: String,
            displayName: String,
            email: String,
            companyId: String,
            role: String,
            existingCreatedAt: Timestamp
        ): Map<String, Any> = mapOf(
            "userId" to userId.clampStr(128),
            "displayName" to displayName.trim().clampStr(120),
            "email" to email.trim().clampStr(200),
            "companyId" to companyId.trim().clampStr(128),
            "role" to role,
            "createdAt" to existingCreatedAt,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateIdentityMap(
            displayName: String,
            email: String
        ): Map<String, Any> = mapOf(
            "displayName" to displayName.trim().clampStr(120),
            "email" to email.trim().clampStr(200),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun clearCompanyMap(): Map<String, Any?> = mapOf(
            "companyId" to null,
            "role" to CompanyRoles.NONE,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateRoleMap(newRole: String): Map<String, Any> = mapOf(
            "role" to newRole,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudCompanyWorkspace(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val ownerUid: String = "",
    val contractorPhone: String = "",
    val contractorEmail: String = "",
    val contractorAddress: String = "",
    val contractorCity: String = "",
    val contractorState: String = "",
    val contractorZip: String = "",
    val contractorWebsite: String = "",
    val contractorLogoDataUrl: String = "",
    val contractorLicenses: List<String> = emptyList(),
    val hourlyLaborRate: Double = 85.0,
    val emergencyRateMultiplier: Double = 1.0,
    val materialMarkupPct: Double = 15.0,
    val laborMarkupPct: Double = 10.0,
    val taxRatePct: Double = 8.25,
    val taxMaterialsOnly: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toGlobalSettings(existingLogoPath: String): GlobalSettings = GlobalSettings(
        hourlyLaborRate = hourlyLaborRate.clampFinite(0.0, 10000.0),
        emergencyRateMultiplier = emergencyRateMultiplier.clampFinite(1.0, 10.0),
        materialMarkupPct = materialMarkupPct.clampFinite(0.0, 500.0),
        laborMarkupPct = laborMarkupPct.clampFinite(0.0, 500.0),
        taxRatePct = taxRatePct.clampFinite(0.0, 50.0),
        taxMaterialsOnly = taxMaterialsOnly,
        contractorCompany = name,
        contractorLicenses = contractorLicenses.map { it.trim() }.filter { it.isNotBlank() }.take(10),
        contractorPhone = contractorPhone,
        contractorEmail = contractorEmail,
        contractorAddress = contractorAddress,
        contractorCity = contractorCity,
        contractorState = contractorState,
        contractorZip = contractorZip,
        contractorWebsite = contractorWebsite,
        contractorLogoPath = existingLogoPath,
        contractorLogoDataUrl = contractorLogoDataUrl
    )

    companion object {
        fun createMap(
            companyId: String,
            companyName: String,
            inviteCode: String,
            ownerUid: String,
            settings: GlobalSettings
        ): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "name" to companyName.clampNonBlank(160, "My Construction Co."),
            "inviteCode" to inviteCode.trim().uppercase(Locale.US),
            "ownerUid" to ownerUid.clampStr(128),
            "contractorPhone" to settings.contractorPhone.trim().clampStr(40),
            "contractorEmail" to settings.contractorEmail.trim().clampStr(200),
            "contractorAddress" to settings.contractorAddress.trim().clampStr(200),
            "contractorCity" to settings.contractorCity.trim().clampStr(100),
            "contractorState" to settings.contractorState.trim().clampStr(60),
            "contractorZip" to settings.contractorZip.trim().clampStr(20),
            "contractorWebsite" to settings.contractorWebsite.trim().clampStr(200),
            "contractorLogoDataUrl" to settings.contractorLogoDataUrl.trim().clampStr(250_000),
            "contractorLicenses" to settings.cleanLicenses.take(10).map { it.clampStr(80) },
            "hourlyLaborRate" to settings.hourlyLaborRate.clampFinite(0.0, 10000.0),
            "emergencyRateMultiplier" to settings.safeEmergencyMultiplier.clampFinite(1.0, 10.0),
            "materialMarkupPct" to settings.materialMarkupPct.clampFinite(0.0, 500.0),
            "laborMarkupPct" to settings.laborMarkupPct.clampFinite(0.0, 500.0),
            "taxRatePct" to settings.taxRatePct.clampFinite(0.0, 50.0),
            "taxMaterialsOnly" to settings.taxMaterialsOnly,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateSettingsMap(
            fallbackCompanyName: String,
            settings: GlobalSettings
        ): Map<String, Any> = mapOf(
            "name" to settings.contractorCompany.clampNonBlank(160, fallbackCompanyName.ifBlank { "My Construction Co." }),
            "contractorPhone" to settings.contractorPhone.trim().clampStr(40),
            "contractorEmail" to settings.contractorEmail.trim().clampStr(200),
            "contractorAddress" to settings.contractorAddress.trim().clampStr(200),
            "contractorCity" to settings.contractorCity.trim().clampStr(100),
            "contractorState" to settings.contractorState.trim().clampStr(60),
            "contractorZip" to settings.contractorZip.trim().clampStr(20),
            "contractorWebsite" to settings.contractorWebsite.trim().clampStr(200),
            "contractorLogoDataUrl" to settings.contractorLogoDataUrl.trim().clampStr(250_000),
            "contractorLicenses" to settings.cleanLicenses.take(10).map { it.clampStr(80) },
            "hourlyLaborRate" to settings.hourlyLaborRate.clampFinite(0.0, 10000.0),
            "emergencyRateMultiplier" to settings.safeEmergencyMultiplier.clampFinite(1.0, 10.0),
            "materialMarkupPct" to settings.materialMarkupPct.clampFinite(0.0, 500.0),
            "laborMarkupPct" to settings.laborMarkupPct.clampFinite(0.0, 500.0),
            "taxRatePct" to settings.taxRatePct.clampFinite(0.0, 50.0),
            "taxMaterialsOnly" to settings.taxMaterialsOnly,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateOperationalSettingsMap(
            fallbackCompanyName: String,
            settings: GlobalSettings
        ): Map<String, Any> = mapOf(
            "name" to settings.contractorCompany.clampNonBlank(160, fallbackCompanyName.ifBlank { "My Construction Co." }),
            "contractorPhone" to settings.contractorPhone.trim().clampStr(40),
            "contractorEmail" to settings.contractorEmail.trim().clampStr(200),
            "contractorAddress" to settings.contractorAddress.trim().clampStr(200),
            "contractorCity" to settings.contractorCity.trim().clampStr(100),
            "contractorState" to settings.contractorState.trim().clampStr(60),
            "contractorZip" to settings.contractorZip.trim().clampStr(20),
            "contractorWebsite" to settings.contractorWebsite.trim().clampStr(200),
            "contractorLogoDataUrl" to settings.contractorLogoDataUrl.trim().clampStr(250_000),
            "contractorLicenses" to settings.cleanLicenses.take(10).map { it.clampStr(80) },
            "hourlyLaborRate" to settings.hourlyLaborRate.clampFinite(0.0, 10000.0),
            "emergencyRateMultiplier" to settings.safeEmergencyMultiplier.clampFinite(1.0, 10.0),
            "taxRatePct" to settings.taxRatePct.clampFinite(0.0, 50.0),
            "taxMaterialsOnly" to settings.taxMaterialsOnly,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateInviteCodeMap(newInviteCode: String): Map<String, Any> = mapOf(
            "inviteCode" to newInviteCode.trim().uppercase(Locale.US),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudCompanyInvite(
    @DocumentId val id: String = "",
    val inviteCode: String = "",
    val companyId: String = "",
    val companyName: String = "",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    companion object {
        fun createMap(
            inviteCode: String,
            companyId: String,
            companyName: String,
            createdByUid: String
        ): Map<String, Any> = mapOf(
            "inviteCode" to inviteCode.trim().uppercase(Locale.US),
            "companyId" to companyId.clampStr(128),
            "companyName" to companyName.clampNonBlank(160, "My Construction Co."),
            "createdByUid" to createdByUid.clampStr(128),
            "createdAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudCompanyMember(
    @DocumentId val id: String = "",
    val userId: String = "",
    val companyId: String = "",
    val displayName: String = "",
    val email: String = "",
    val role: String = CompanyRoles.MEMBER,
    val inviteCodeUsed: String = "",
    @ServerTimestamp val joinedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isAdmin: Boolean
        get() = role == CompanyRoles.ADMIN

    companion object {
        fun createMap(
            userId: String,
            companyId: String,
            displayName: String,
            email: String,
            role: String,
            inviteCodeUsed: String
        ): Map<String, Any> = mapOf(
            "userId" to userId.clampStr(128),
            "companyId" to companyId.clampStr(128),
            "displayName" to displayName.trim().clampStr(120),
            "email" to email.trim().clampStr(200),
            "role" to role,
            "inviteCodeUsed" to inviteCodeUsed.trim().uppercase(Locale.US),
            "joinedAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateIdentityMap(displayName: String, email: String): Map<String, Any> = mapOf(
            "displayName" to displayName.trim().clampStr(120),
            "email" to email.trim().clampStr(200),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateRoleMap(newRole: String): Map<String, Any> = mapOf(
            "role" to newRole,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudEstimate(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val updatedByName: String = "",
    val localId: Long = 0L,
    val clientLocalId: Long? = null,
    val clientName: String = "",
    val jobAddress: String = "",
    val projectTitle: String = "",
    val scopeNotes: String = "",
    val proposalScopeNarrative: String = "",
    val archived: Boolean = false,
    val archivedAtMs: Long? = null,
    val status: String = EstimateStatus.DRAFT.wireValue,
    val scopeStatus: String = ScopeStatus.DRAFT.wireValue,
    val approvedScopeJson: String = "",
    val approvedAtMs: Long? = null,
    val checklistJson: String = "",
    val checklistItems: List<Map<String, Any?>> = emptyList(),
    val scheduled_date: Long? = null,
    val scheduledDateMs: Long? = null,
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedScheduledDateMs(): Long? =
        (scheduled_date ?: scheduledDateMs)?.takeIf { it >= 0L }

    fun toLocalEntity(existingLocalPhotoPaths: String = ""): EstimateEntity {
        val createdMs = createdAt?.toDate()?.time ?: clientUpdatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val updatedMs = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: createdMs
        val resolvedChecklistJson = when {
            checklistItems.isNotEmpty() -> {
                val parsed = JobChecklistManager.fromFirestoreMaps(checklistItems)
                if (parsed.isNotEmpty()) JobChecklistManager.serialize(parsed) else checklistJson
            }
            else -> checklistJson
        }
        return EstimateEntity(
            id = localId.coerceAtLeast(1L),
            clientId = clientLocalId?.takeIf { it >= 1L },
            clientName = clientName,
            jobAddress = jobAddress,
            projectTitle = projectTitle,
            scopeNotes = scopeNotes,
            proposalScopeNarrative = proposalScopeNarrative,
            photoPathsSerialized = existingLocalPhotoPaths,
            isArchived = archived,
            archivedAt = archivedAtMs?.takeIf { it >= 0L },
            status = EstimateStatus.fromWire(status).wireValue,
            scopeStatus = ScopeStatus.fromWire(scopeStatus).wireValue,
            lastUpdatedByName = updatedByName,
            lastUpdatedByUid = updatedByUid,
            approvedScopeJson = approvedScopeJson,
            approvedAtMs = approvedAtMs?.takeIf { it >= 0L },
            checklistJson = resolvedChecklistJson,
            scheduledDateMs = resolvedScheduledDateMs(),
            createdAt = createdMs,
            updatedAt = updatedMs
        )
    }

    companion object {
        fun createMap(companyId: String, updatedByUid: String, entity: EstimateEntity): Map<String, Any> {
            val checklistList = entity.checklistItems()
            val serializedChecklist = JobChecklistManager.serialize(checklistList)
            val base = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedByName" to entity.lastUpdatedByName.trim().clampStr(120),
                "localId" to entity.id.coerceAtLeast(1L),
                "clientLocalId" to entity.clientId?.takeIf { it >= 1L },
                "clientName" to entity.clientName.clampStr(200),
                "jobAddress" to entity.jobAddress.clampStr(300),
                "projectTitle" to entity.projectTitle.clampStr(200),
                "scopeNotes" to entity.scopeNotes.clampStr(10000),
                "proposalScopeNarrative" to entity.proposalScopeNarrative.clampStr(25000),
                "archived" to entity.isArchived,
                "archivedAtMs" to entity.archivedAt?.coerceAtLeast(0L),
                "status" to EstimateStatus.fromWire(entity.status).wireValue,
                "scopeStatus" to ScopeStatus.fromWire(entity.scopeStatus).wireValue,
                "approvedScopeJson" to entity.approvedScopeJson.clampStr(100000),
                "approvedAtMs" to entity.approvedAtMs?.coerceAtLeast(0L),
                "checklistJson" to serializedChecklist.clampStr(50000),
                "checklistItems" to JobChecklistManager.toFirestoreMaps(checklistList),
                "scheduled_date" to entity.scheduledDateMs?.takeIf { it >= 0L },
                "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return base.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(updatedByUid: String, entity: EstimateEntity): Map<String, Any> {
            val checklistList = entity.checklistItems()
            val serializedChecklist = JobChecklistManager.serialize(checklistList)
            val map = mutableMapOf<String, Any>(
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedByName" to entity.lastUpdatedByName.trim().clampStr(120),
                "clientLocalId" to (entity.clientId?.takeIf { it >= 1L } ?: FieldValue.delete()),
                "clientName" to entity.clientName.clampStr(200),
                "jobAddress" to entity.jobAddress.clampStr(300),
                "projectTitle" to entity.projectTitle.clampStr(200),
                "scopeNotes" to entity.scopeNotes.clampStr(10000),
                "proposalScopeNarrative" to entity.proposalScopeNarrative.clampStr(25000),
                "archived" to entity.isArchived,
                "archivedAtMs" to (entity.archivedAt?.coerceAtLeast(0L) ?: FieldValue.delete()),
                "status" to EstimateStatus.fromWire(entity.status).wireValue,
                "scopeStatus" to ScopeStatus.fromWire(entity.scopeStatus).wireValue,
                "checklistJson" to serializedChecklist.clampStr(50000),
                "checklistItems" to JobChecklistManager.toFirestoreMaps(checklistList),
                "scheduled_date" to (entity.scheduledDateMs?.takeIf { it >= 0L } ?: FieldValue.delete()),
                "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (entity.approvedScopeJson.isNotBlank()) {
                map["approvedScopeJson"] = entity.approvedScopeJson.clampStr(100000)
            }
            entity.approvedAtMs?.takeIf { it >= 0L }?.let { lockedAt ->
                map["approvedAtMs"] = lockedAt
            }
            return map
        }
    }
}

/**
 * Active field job record stored under `/companies/{companyId}/jobs/{jobId}` when a quote is
 * converted via "Mark Quote Won -> Start Job". Carries an immutable `approved_scope` baseline
 * snapshot and the crew-ready `materialShoppingList` so all linked team members see it in real time.
 */
@Keep
@IgnoreExtraProperties
data class CloudActiveJob(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val estimateLocalId: Long = 0L,
    val updatedByUid: String = "",
    val updatedByName: String = "",
    val status: String = EstimateStatus.WON_IN_PROGRESS.wireValue,
    val scopeStatus: String = ScopeStatus.FINALIZED.wireValue,
    val projectTitle: String = "",
    val clientName: String = "",
    val jobAddress: String = "",
    val scopeNotes: String = "",
    val proposalScopeNarrative: String = "",
    val wonAtMs: Long = 0L,
    val scheduled_date: Long? = null,
    val scheduledDateMs: Long? = null,
    val clientUpdatedAtMs: Long = 0L,
    val approved_scope: Map<String, Any?> = emptyMap(),
    val materialShoppingList: List<Map<String, Any?>> = emptyList(),
    val checklistItems: List<Map<String, Any?>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedScheduledDateMs(): Long? =
        (scheduled_date ?: scheduledDateMs)?.takeIf { it >= 0L }

    fun parsedApprovedScope(): ApprovedScopeSnapshot? =
        ApprovedScopeSnapshot.fromFirestoreMap(approved_scope)

    companion object {
        fun buildMaterialShoppingList(
            snapshot: ApprovedScopeSnapshot,
            currentLineItems: List<EstimateLineItemEntity> = emptyList(),
            priceBook: List<PriceBookItemEntity> = emptyList(),
            approvedChangeOrders: List<ChangeOrderEntity> = emptyList()
        ): List<Map<String, Any>> {
            val pbById = priceBook.associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
            val baseList: List<Map<String, Any>> = if (currentLineItems.isNotEmpty()) {
                currentLineItems.filterNot { com.example.domain.HouseCleaning.cleanerBuys(it.itemName) }.take(400).map { item ->
                    val wasteMult = 1.0 + (item.wastePct.coerceAtLeast(0.0) / 100.0)
                    val orderQty = kotlin.math.ceil(item.qty.coerceAtLeast(0.0) * wasteMult)
                    val normalizedRef = PriceBookIdNormalizer.normalize(item.matchedSkuCode)
                    val lowesNum = normalizedRef.takeIf { it.isNotBlank() }?.let { pbById[it]?.lowes_item_number ?: it }.orEmpty()
                    val row = mutableMapOf<String, Any?>(
                        "category" to item.category.clampNonBlank(80, "General"),
                        "itemName" to item.itemName.clampNonBlank(200, "Material"),
                        "orderQty" to orderQty.clampFinite(0.0, 1_000_000.0),
                        "unit" to item.unit.clampNonBlank(40, "each"),
                        "wastePct" to item.wastePct.clampFinite(0.0, 200.0),
                        "laborHours" to item.laborHours.clampFinite(0.0, 100_000.0),
                        "matchedSkuCode" to lowesNum.takeIf { it.isNotBlank() }?.clampStr(80),
                        "lowesItemNumber" to lowesNum.trim().clampStr(80),
                        "needsVerification" to item.needsVerification,
                        "verificationNote" to item.verificationNote.trim().clampStr(500)
                    )
                    @Suppress("UNCHECKED_CAST")
                    row.filterValues { it != null } as Map<String, Any>
                }
            } else {
                snapshot.items.filterNot { com.example.domain.HouseCleaning.cleanerBuys(it.itemName) }.take(400).map { item ->
                    val resolvedLowes = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
                        .ifBlank { PriceBookIdNormalizer.normalize(item.matchedSkuCode) }
                    val row = mutableMapOf<String, Any?>(
                        "category" to item.category.clampNonBlank(80, "General"),
                        "itemName" to item.itemName.clampNonBlank(200, "Material"),
                        "orderQty" to item.billedQty.clampFinite(0.0, 1_000_000.0),
                        "unit" to item.unit.clampNonBlank(40, "each"),
                        "wastePct" to item.wastePct.clampFinite(0.0, 200.0),
                        "laborHours" to item.laborHours.clampFinite(0.0, 100_000.0),
                        "matchedSkuCode" to resolvedLowes.takeIf { it.isNotBlank() }?.clampStr(80),
                        "lowesItemNumber" to resolvedLowes.clampStr(80),
                        "needsVerification" to item.needsVerification,
                        "verificationNote" to item.verificationNote.trim().clampStr(500)
                    )
                    @Suppress("UNCHECKED_CAST")
                    row.filterValues { it != null } as Map<String, Any>
                }
            }

            val coList: List<Map<String, Any>> = buildList {
                approvedChangeOrders
                    .filter { it.isApproved }
                    .forEach { co ->
                        co.items().forEach { item ->
                            val wasteMult = 1.0 + (item.wastePct.coerceAtLeast(0.0) / 100.0)
                            val orderQty = kotlin.math.ceil(item.qty.coerceAtLeast(0.0) * wasteMult)
                            val normalizedRef = PriceBookIdNormalizer.normalize(item.lowesItemNumber)
                                .ifBlank { PriceBookIdNormalizer.normalize(item.matchedSkuCode) }
                            val lowesNum = normalizedRef.takeIf { it.isNotBlank() }?.let { pbById[it]?.lowes_item_number ?: it }.orEmpty()
                            val row = mutableMapOf<String, Any?>(
                                "category" to item.category.clampNonBlank(80, "General"),
                                "itemName" to item.itemName.clampNonBlank(200, "Change Order Item"),
                                "orderQty" to orderQty.clampFinite(0.0, 1_000_000.0),
                                "unit" to item.unit.clampNonBlank(40, "each"),
                                "wastePct" to item.wastePct.clampFinite(0.0, 200.0),
                                "laborHours" to item.laborHours.clampFinite(0.0, 100_000.0),
                                "matchedSkuCode" to lowesNum.takeIf { it.isNotBlank() }?.clampStr(80),
                                "lowesItemNumber" to lowesNum.trim().clampStr(80),
                                "changeOrderNumber" to co.coNumber.trim().clampStr(30),
                                "needsVerification" to false,
                                "verificationNote" to ""
                            )
                            @Suppress("UNCHECKED_CAST")
                            add(row.filterValues { it != null } as Map<String, Any>)
                        }
                    }
            }

            return (baseList + coList).take(500)
        }

        fun createMap(
            companyId: String,
            updatedByUid: String,
            entity: EstimateEntity,
            snapshot: ApprovedScopeSnapshot,
            currentLineItems: List<EstimateLineItemEntity> = emptyList(),
            priceBook: List<PriceBookItemEntity> = emptyList(),
            approvedChangeOrders: List<ChangeOrderEntity> = emptyList()
        ): Map<String, Any> {
            val resolvedStatus = when (val st = entity.estimateStatus()) {
                EstimateStatus.COMPLETED -> EstimateStatus.COMPLETED.wireValue
                else -> EstimateStatus.WON_IN_PROGRESS.wireValue
            }
            val wonAt = (entity.approvedAtMs ?: snapshot.lockedAtMs).coerceAtLeast(0L)
            val base = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "estimateLocalId" to entity.id.coerceAtLeast(1L),
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedByName" to entity.lastUpdatedByName.trim().clampStr(120),
                "status" to resolvedStatus,
                "scopeStatus" to ScopeStatus.fromWire(entity.scopeStatus).wireValue,
                "projectTitle" to entity.projectTitle.clampNonBlank(200, "Active Job #${entity.id}"),
                "clientName" to entity.clientName.clampStr(200),
                "jobAddress" to entity.jobAddress.clampStr(300),
                "scopeNotes" to entity.scopeNotes.clampStr(10000),
                "proposalScopeNarrative" to entity.proposalScopeNarrative.clampStr(25000),
                "wonAtMs" to wonAt,
                "scheduled_date" to entity.scheduledDateMs?.takeIf { it >= 0L },
                "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
                "approved_scope" to snapshot.toFirestoreMap(),
                "materialShoppingList" to buildMaterialShoppingList(
                    snapshot = snapshot,
                    currentLineItems = currentLineItems,
                    priceBook = priceBook,
                    approvedChangeOrders = approvedChangeOrders
                ),
                "checklistItems" to JobChecklistManager.toFirestoreMaps(entity.checklistItems()),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return base.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(
            updatedByUid: String,
            entity: EstimateEntity,
            snapshot: ApprovedScopeSnapshot,
            currentLineItems: List<EstimateLineItemEntity> = emptyList(),
            priceBook: List<PriceBookItemEntity> = emptyList(),
            approvedChangeOrders: List<ChangeOrderEntity> = emptyList()
        ): Map<String, Any> {
            val resolvedStatus = when (entity.estimateStatus()) {
                EstimateStatus.COMPLETED -> EstimateStatus.COMPLETED.wireValue
                else -> EstimateStatus.WON_IN_PROGRESS.wireValue
            }
            return mapOf(
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedByName" to entity.lastUpdatedByName.trim().clampStr(120),
                "status" to resolvedStatus,
                "scopeStatus" to ScopeStatus.fromWire(entity.scopeStatus).wireValue,
                "projectTitle" to entity.projectTitle.clampNonBlank(200, "Active Job #${entity.id}"),
                "clientName" to entity.clientName.clampStr(200),
                "jobAddress" to entity.jobAddress.clampStr(300),
                "scopeNotes" to entity.scopeNotes.clampStr(10000),
                "proposalScopeNarrative" to entity.proposalScopeNarrative.clampStr(25000),
                "scheduled_date" to (entity.scheduledDateMs?.takeIf { it >= 0L } ?: FieldValue.delete()),
                "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
                "materialShoppingList" to buildMaterialShoppingList(
                    snapshot = snapshot,
                    currentLineItems = currentLineItems,
                    priceBook = priceBook,
                    approvedChangeOrders = approvedChangeOrders
                ),
                "checklistItems" to JobChecklistManager.toFirestoreMaps(entity.checklistItems()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CloudLineItem(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val estimateLocalId: Long = 0L,
    val localId: Long = 0L,
    val category: String = "General",
    val itemName: String = "",
    val qty: Double = 0.0,
    val unit: String = "each",
    val wastePct: Double = 0.0,
    val unitMaterialCost: Double = 0.0,
    val laborHours: Double = 0.0,
    val confidence: String = ConfidenceLevel.MEDIUM.wireValue,
    val needsVerification: Boolean = false,
    val verificationNote: String = "",
    val matchedSkuCode: String? = null,
    val hiddenInClientProposal: Boolean = false,
    val sortOrder: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): EstimateLineItemEntity = EstimateLineItemEntity(
        id = localId.coerceAtLeast(1L),
        estimateId = estimateLocalId.coerceAtLeast(1L),
        category = category.ifBlank { "General" },
        itemName = itemName.ifBlank { "Line Item" },
        qty = qty.clampFinite(0.0, 1_000_000.0),
        unit = unit.ifBlank { "each" },
        wastePct = wastePct.clampFinite(0.0, 200.0),
        unitMaterialCost = unitMaterialCost.clampFinite(0.0, 10_000_000.0),
        laborHours = laborHours.clampFinite(0.0, 100_000.0),
        confidence = ConfidenceLevel.fromWire(confidence).wireValue,
        needsVerification = needsVerification,
        verificationNote = verificationNote,
        matchedSkuCode = matchedSkuCode?.takeIf { it.isNotBlank() },
        hiddenInClientProposal = hiddenInClientProposal,
        sortOrder = sortOrder.coerceIn(0, 10000)
    )

    companion object {
        fun createMap(companyId: String, updatedByUid: String, entity: EstimateLineItemEntity): Map<String, Any> {
            val base = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "updatedByUid" to updatedByUid.clampStr(128),
                "estimateLocalId" to entity.estimateId.coerceAtLeast(1L),
                "localId" to entity.id.coerceAtLeast(1L),
                "category" to entity.category.clampNonBlank(80, "General"),
                "itemName" to entity.itemName.clampNonBlank(200, "Line Item"),
                "qty" to entity.qty.clampFinite(0.0, 1_000_000.0),
                "unit" to entity.unit.clampNonBlank(40, "each"),
                "wastePct" to entity.wastePct.clampFinite(0.0, 200.0),
                "unitMaterialCost" to entity.unitMaterialCost.clampFinite(0.0, 10_000_000.0),
                "laborHours" to entity.laborHours.clampFinite(0.0, 100_000.0),
                "confidence" to ConfidenceLevel.fromWire(entity.confidence).wireValue,
                "needsVerification" to entity.needsVerification,
                "verificationNote" to entity.verificationNote.clampStr(500),
                "matchedSkuCode" to entity.matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.clampStr(80),
                "hiddenInClientProposal" to entity.hiddenInClientProposal,
                "sortOrder" to entity.sortOrder.coerceIn(0, 10000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return base.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(updatedByUid: String, entity: EstimateLineItemEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "category" to entity.category.clampNonBlank(80, "General"),
            "itemName" to entity.itemName.clampNonBlank(200, "Line Item"),
            "qty" to entity.qty.clampFinite(0.0, 1_000_000.0),
            "unit" to entity.unit.clampNonBlank(40, "each"),
            "wastePct" to entity.wastePct.clampFinite(0.0, 200.0),
            "unitMaterialCost" to entity.unitMaterialCost.clampFinite(0.0, 10_000_000.0),
            "laborHours" to entity.laborHours.clampFinite(0.0, 100_000.0),
            "confidence" to ConfidenceLevel.fromWire(entity.confidence).wireValue,
            "needsVerification" to entity.needsVerification,
            "verificationNote" to entity.verificationNote.clampStr(500),
            "matchedSkuCode" to (entity.matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.clampStr(80)
                ?: FieldValue.delete()),
            "hiddenInClientProposal" to entity.hiddenInClientProposal,
            "sortOrder" to entity.sortOrder.coerceIn(0, 10000),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudClient(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val name: String = "",
    val companyName: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val notes: String = "",
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): ClientEntity {
        val createdMs = createdAt?.toDate()?.time ?: clientUpdatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val updatedMs = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: createdMs
        return ClientEntity(
            id = localId.coerceAtLeast(1L),
            name = name.ifBlank { "Client" },
            companyName = companyName,
            phone = phone,
            email = email,
            address = address,
            notes = notes,
            createdAt = createdMs,
            updatedAt = updatedMs
        )
    }

    companion object {
        fun createMap(companyId: String, updatedByUid: String, entity: ClientEntity): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "updatedByUid" to updatedByUid.clampStr(128),
            "localId" to entity.id.coerceAtLeast(1L),
            "name" to entity.name.clampNonBlank(150, "Client"),
            "companyName" to entity.companyName.clampStr(150),
            "phone" to entity.phone.clampStr(40),
            "email" to entity.email.clampStr(200),
            "address" to entity.address.clampStr(300),
            "notes" to entity.notes.clampStr(5000),
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateMap(updatedByUid: String, entity: ClientEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "name" to entity.name.clampNonBlank(150, "Client"),
            "companyName" to entity.companyName.clampStr(150),
            "phone" to entity.phone.clampStr(40),
            "email" to entity.email.clampStr(200),
            "address" to entity.address.clampStr(300),
            "notes" to entity.notes.clampStr(5000),
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudCompanyPriceBookItem(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val lowes_item_number: String = "",
    // Backward-compatible read aliases for legacy Firestore documents; always normalized to lowes_item_number on save.
    val lowesItemNumber: String = "",
    val lowes_item_no: String = "",
    val skuCode: String = "",
    val itemName: String = "",
    val category: String = "General",
    val unit: String = "each",
    val unit_price: Double = 0.0,
    val defaultLaborHrs: Double = 0.0,
    @ServerTimestamp val last_updated: Timestamp? = null,
    val lastUpdatedMs: Long = 0L,
    val sourceNote: String = "",
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    /**
     * Resolves the canonical primary item ID (`lowes_item_number`), preserving leading zeros
     * and gracefully accepting legacy `lowesItemNumber`, `lowes_item_no`, `skuCode`, or doc ID.
     */
    fun resolvedLowesItemNumber(): String =
        PriceBookIdNormalizer.normalize(lowes_item_number)
            .ifBlank { PriceBookIdNormalizer.normalize(lowesItemNumber) }
            .ifBlank { PriceBookIdNormalizer.normalize(lowes_item_no) }
            .ifBlank { PriceBookIdNormalizer.normalize(skuCode) }
            .ifBlank { PriceBookIdNormalizer.normalize(id.removePrefix("sku_")) }

    fun effectiveLastUpdatedMs(): Long {
        val serverMs = last_updated?.toDate()?.time ?: updatedAt?.toDate()?.time ?: 0L
        return maxOf(lastUpdatedMs, serverMs).takeIf { it > 0L } ?: System.currentTimeMillis()
    }

    fun toLocalEntity(): PriceBookItemEntity {
        val resolvedId = resolvedLowesItemNumber().ifBlank {
            PriceBookIdNormalizer.generateCustomId(seed = "$category|$itemName")
        }
        return PriceBookItemEntity(
            lowes_item_number = resolvedId,
            itemName = itemName.ifBlank { "Material" },
            category = category.ifBlank { "General" },
            unit = unit.ifBlank { "each" },
            unitCost = unit_price.clampFinite(0.0, 10_000_000.0),
            defaultLaborHrs = defaultLaborHrs.clampFinite(0.0, 10_000.0),
            lastUpdated = effectiveLastUpdatedMs(),
            sourceNote = sourceNote
        )
    }

    companion object {
        fun mergeMap(
            companyId: String,
            updatedByUid: String,
            entity: PriceBookItemEntity,
            includeCreatedAt: Boolean
        ): Map<String, Any> {
            val normalizedId = PriceBookIdNormalizer.resolveOrGenerate(
                raw = entity.lowes_item_number,
                seed = "${entity.category}|${entity.itemName}"
            )
            val payload = linkedMapOf<String, Any>(
                "companyId" to companyId.clampStr(128),
                "lowes_item_number" to normalizedId.clampStr(80),
                "itemName" to entity.itemName.clampNonBlank(200, "Material"),
                "category" to entity.category.clampNonBlank(80, "General"),
                "unit" to entity.unit.clampNonBlank(40, "each"),
                "unit_price" to entity.unitCost.clampFinite(0.0, 10_000_000.0),
                "defaultLaborHrs" to entity.defaultLaborHrs.clampFinite(0.0, 10_000.0),
                "last_updated" to FieldValue.serverTimestamp(),
                "lastUpdatedMs" to entity.lastUpdated.coerceAtLeast(0L),
                "sourceNote" to entity.sourceNote.clampStr(200),
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (includeCreatedAt) {
                payload["createdAt"] = FieldValue.serverTimestamp()
            }
            return payload
        }

        fun createMap(companyId: String, updatedByUid: String, entity: PriceBookItemEntity): Map<String, Any> =
            mergeMap(companyId = companyId, updatedByUid = updatedByUid, entity = entity, includeCreatedAt = true)

        fun updateMap(companyId: String, updatedByUid: String, entity: PriceBookItemEntity): Map<String, Any> =
            mergeMap(companyId = companyId, updatedByUid = updatedByUid, entity = entity, includeCreatedAt = false)
    }
}

@Keep
@IgnoreExtraProperties
data class CloudCompanyRateLimit(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val dateKey: String = "",
    val batchRefreshCount: Int = 0,
    val lastTriggeredByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        fun createMap(companyId: String, triggeredByUid: String, dateKey: String): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "dateKey" to dateKey.trim().clampStr(10),
            "batchRefreshCount" to 1,
            "lastTriggeredByUid" to triggeredByUid.clampStr(128),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun incrementMap(triggeredByUid: String, nextCount: Int): Map<String, Any> = mapOf(
            "batchRefreshCount" to nextCount.coerceIn(1, DAILY_BATCH_REFRESH_LIMIT),
            "lastTriggeredByUid" to triggeredByUid.clampStr(128),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudTemplate(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val name: String = "",
    val category: String = "Remodel",
    val description: String = "",
    val starter: Boolean = false,
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): EstimateTemplateEntity {
        val createdMs = createdAt?.toDate()?.time ?: clientUpdatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val updatedMs = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: createdMs
        return EstimateTemplateEntity(
            id = localId.coerceAtLeast(1L),
            name = name.ifBlank { "Template" },
            category = category.ifBlank { "Remodel" },
            description = description,
            isStarter = starter,
            createdAt = createdMs,
            updatedAt = updatedMs
        )
    }

    companion object {
        fun createMap(companyId: String, updatedByUid: String, entity: EstimateTemplateEntity): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "updatedByUid" to updatedByUid.clampStr(128),
            "localId" to entity.id.coerceAtLeast(1L),
            "name" to entity.name.clampNonBlank(150, "Template"),
            "category" to entity.category.clampNonBlank(80, "Remodel"),
            "description" to entity.description.clampStr(2000),
            "starter" to entity.isStarter,
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateMap(updatedByUid: String, entity: EstimateTemplateEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "name" to entity.name.clampNonBlank(150, "Template"),
            "category" to entity.category.clampNonBlank(80, "Remodel"),
            "description" to entity.description.clampStr(2000),
            "starter" to entity.isStarter,
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

@Keep
@IgnoreExtraProperties
data class CloudTemplateItem(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val templateLocalId: Long = 0L,
    val localId: Long = 0L,
    val category: String = "General",
    val itemName: String = "",
    val qty: Double = 0.0,
    val unit: String = "each",
    val wastePct: Double = 0.0,
    val unitMaterialCost: Double = 0.0,
    val laborHours: Double = 0.0,
    val matchedSkuCode: String? = null,
    val needsVerification: Boolean = false,
    val verificationNote: String = "",
    val hiddenInClientProposal: Boolean = false,
    val sortOrder: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): EstimateTemplateItemEntity = EstimateTemplateItemEntity(
        id = localId.coerceAtLeast(1L),
        templateId = templateLocalId.coerceAtLeast(1L),
        category = category.ifBlank { "General" },
        itemName = itemName.ifBlank { "Item" },
        qty = qty.clampFinite(0.0, 1_000_000.0),
        unit = unit.ifBlank { "each" },
        wastePct = wastePct.clampFinite(0.0, 200.0),
        unitMaterialCost = unitMaterialCost.clampFinite(0.0, 10_000_000.0),
        laborHours = laborHours.clampFinite(0.0, 100_000.0),
        matchedSkuCode = matchedSkuCode?.takeIf { it.isNotBlank() },
        needsVerification = needsVerification,
        verificationNote = verificationNote,
        hiddenInClientProposal = hiddenInClientProposal,
        sortOrder = sortOrder.coerceIn(0, 10000)
    )

    companion object {
        fun createMap(companyId: String, updatedByUid: String, entity: EstimateTemplateItemEntity): Map<String, Any> {
            val base = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "updatedByUid" to updatedByUid.clampStr(128),
                "templateLocalId" to entity.templateId.coerceAtLeast(1L),
                "localId" to entity.id.coerceAtLeast(1L),
                "category" to entity.category.clampNonBlank(80, "General"),
                "itemName" to entity.itemName.clampNonBlank(200, "Item"),
                "qty" to entity.qty.clampFinite(0.0, 1_000_000.0),
                "unit" to entity.unit.clampNonBlank(40, "each"),
                "wastePct" to entity.wastePct.clampFinite(0.0, 200.0),
                "unitMaterialCost" to entity.unitMaterialCost.clampFinite(0.0, 10_000_000.0),
                "laborHours" to entity.laborHours.clampFinite(0.0, 100_000.0),
                "matchedSkuCode" to entity.matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.clampStr(80),
                "needsVerification" to entity.needsVerification,
                "verificationNote" to entity.verificationNote.clampStr(500),
                "hiddenInClientProposal" to entity.hiddenInClientProposal,
                "sortOrder" to entity.sortOrder.coerceIn(0, 10000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return base.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(updatedByUid: String, entity: EstimateTemplateItemEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "category" to entity.category.clampNonBlank(80, "General"),
            "itemName" to entity.itemName.clampNonBlank(200, "Item"),
            "qty" to entity.qty.clampFinite(0.0, 1_000_000.0),
            "unit" to entity.unit.clampNonBlank(40, "each"),
            "wastePct" to entity.wastePct.clampFinite(0.0, 200.0),
            "unitMaterialCost" to entity.unitMaterialCost.clampFinite(0.0, 10_000_000.0),
            "laborHours" to entity.laborHours.clampFinite(0.0, 100_000.0),
            "matchedSkuCode" to (entity.matchedSkuCode?.trim()?.takeIf { it.isNotBlank() }?.clampStr(80)
                ?: FieldValue.delete()),
            "needsVerification" to entity.needsVerification,
            "verificationNote" to entity.verificationNote.clampStr(500),
            "hiddenInClientProposal" to entity.hiddenInClientProposal,
            "sortOrder" to entity.sortOrder.coerceIn(0, 10000),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Admin-only sensitive financial analytics, overhead & P&L record stored under
 * `/companies/{companyId}/financials/{financialId}`.
 * Firestore Security Rules restrict all reads and writes exclusively to users with `role == 'admin'`.
 */
@Keep
@IgnoreExtraProperties
data class CloudCompanyFinancialRecord(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val recordType: String = RECORD_TYPE_SUMMARY,
    val title: String = "Company P&L & Overhead Summary",
    val totalRevenue: Double = 0.0,
    val totalMaterialCost: Double = 0.0,
    val totalLaborCost: Double = 0.0,
    val monthlyOverheadCost: Double = 0.0,
    val totalNetProfit: Double = 0.0,
    val profitMarginPct: Double = 0.0,
    val targetMarginPct: Double = 25.0,
    val jobCount: Int = 0,
    val lowMarginCount: Int = 0,
    val notes: String = "",
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun extractMonthlySnapshotYearMonth(): String? {
        if (!id.startsWith(MONTHLY_SNAPSHOT_PREFIX)) return null
        val ym = id.removePrefix(MONTHLY_SNAPSHOT_PREFIX)
        return ym.takeIf { YEAR_MONTH_REGEX.matches(it) }
    }

    fun toSavedMonthlyOverheadSnapshot(): com.example.domain.SavedMonthlyOverheadSnapshot? {
        val ym = extractMonthlySnapshotYearMonth() ?: return null
        val overhead = java.math.BigDecimal.valueOf(monthlyOverheadCost.coerceAtLeast(0.0))
            .setScale(2, java.math.RoundingMode.HALF_UP)
        val netAfter = java.math.BigDecimal.valueOf(totalNetProfit)
            .setScale(2, java.math.RoundingMode.HALF_UP)
        val grossProfit = netAfter.add(overhead)
            .setScale(2, java.math.RoundingMode.HALF_UP)
        return com.example.domain.SavedMonthlyOverheadSnapshot(
            yearMonthKey = ym,
            quotedProfit = grossProfit,
            monthlyOverhead = overhead,
            netAfterOverhead = netAfter,
            jobCount = jobCount.coerceAtLeast(0)
        )
    }

    companion object {
        const val FINANCIAL_SUMMARY_DOC_ID = "pnl_summary"
        const val MONTHLY_SNAPSHOT_PREFIX = "monthly_"
        const val RECORD_TYPE_SUMMARY = "summary"
        const val RECORD_TYPE_OVERHEAD = "overhead"
        const val RECORD_TYPE_JOB_MARGIN = "job_margin"

        private val YEAR_MONTH_REGEX = Regex("^\\d{4}-\\d{2}$")

        fun monthlySnapshotDocId(yearMonthKey: String): String =
            "${MONTHLY_SNAPSHOT_PREFIX}${yearMonthKey.trim()}"

        fun createMap(
            companyId: String,
            updatedByUid: String,
            record: CloudCompanyFinancialRecord
        ): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "recordType" to record.recordType.ifBlank { RECORD_TYPE_SUMMARY },
            "title" to record.title.clampNonBlank(160, "Company P&L & Overhead Summary"),
            "totalRevenue" to record.totalRevenue.clampFinite(0.0, 1_000_000_000.0),
            "totalMaterialCost" to record.totalMaterialCost.clampFinite(0.0, 1_000_000_000.0),
            "totalLaborCost" to record.totalLaborCost.clampFinite(0.0, 1_000_000_000.0),
            "monthlyOverheadCost" to record.monthlyOverheadCost.clampFinite(0.0, 100_000_000.0),
            "totalNetProfit" to record.totalNetProfit.clampFinite(-1_000_000_000.0, 1_000_000_000.0),
            "profitMarginPct" to record.profitMarginPct.clampFinite(-1000.0, 1000.0),
            "targetMarginPct" to record.targetMarginPct.clampFinite(0.0, 100.0),
            "jobCount" to record.jobCount.coerceIn(0, 1_000_000),
            "lowMarginCount" to record.lowMarginCount.coerceIn(0, 1_000_000),
            "notes" to record.notes.trim().clampStr(5000),
            "updatedByUid" to updatedByUid.clampStr(128),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateMap(
            updatedByUid: String,
            record: CloudCompanyFinancialRecord
        ): Map<String, Any> = mapOf(
            "title" to record.title.clampNonBlank(160, "Company P&L & Overhead Summary"),
            "totalRevenue" to record.totalRevenue.clampFinite(0.0, 1_000_000_000.0),
            "totalMaterialCost" to record.totalMaterialCost.clampFinite(0.0, 1_000_000_000.0),
            "totalLaborCost" to record.totalLaborCost.clampFinite(0.0, 1_000_000_000.0),
            "monthlyOverheadCost" to record.monthlyOverheadCost.clampFinite(0.0, 100_000_000.0),
            "totalNetProfit" to record.totalNetProfit.clampFinite(-1_000_000_000.0, 1_000_000_000.0),
            "profitMarginPct" to record.profitMarginPct.clampFinite(-1000.0, 1000.0),
            "targetMarginPct" to record.targetMarginPct.clampFinite(0.0, 100.0),
            "jobCount" to record.jobCount.coerceIn(0, 1_000_000),
            "lowMarginCount" to record.lowMarginCount.coerceIn(0, 1_000_000),
            "notes" to record.notes.trim().clampStr(5000),
            "updatedByUid" to updatedByUid.clampStr(128),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Company-scoped internal job receipt / actual material spend record stored under
 * `/companies/{companyId}/receipts/{receiptId}`.
 * Readable and writable by all company members; never shown on client-facing Proposals.
 */
@Keep
@IgnoreExtraProperties
data class CloudJobReceipt(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val estimateLocalId: Long = 0L,
    val vendorName: String = "",
    val receiptDate: String = "",
    val totalAmount: Double = 0.0,
    val itemCount: Int = 0,
    val itemsSummary: String = "",
    val notes: String = "",
    val loggedByName: String = "",
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(existingLocalPhotoPath: String = ""): JobReceiptEntity {
        val createdMs = createdAt?.toDate()?.time ?: clientUpdatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val updatedMs = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: createdMs
        return JobReceiptEntity(
            id = localId.coerceAtLeast(1L),
            estimateId = estimateLocalId.coerceAtLeast(1L),
            vendorName = vendorName.ifBlank { "Supply Receipt" },
            receiptDate = receiptDate,
            totalAmount = totalAmount.clampFinite(0.0, 10_000_000.0),
            itemCount = itemCount.coerceIn(0, 1000),
            itemsSummary = itemsSummary,
            notes = notes,
            photoPath = existingLocalPhotoPath,
            loggedByName = loggedByName,
            createdAt = createdMs,
            updatedAt = updatedMs
        )
    }

    companion object {
        fun createMap(
            companyId: String,
            updatedByUid: String,
            entity: JobReceiptEntity
        ): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "updatedByUid" to updatedByUid.clampStr(128),
            "localId" to entity.id.coerceAtLeast(1L),
            "estimateLocalId" to entity.estimateId.coerceAtLeast(1L),
            "vendorName" to entity.vendorName.clampNonBlank(160, "Supply Receipt"),
            "receiptDate" to entity.receiptDate.trim().clampStr(40),
            "totalAmount" to entity.totalAmount.clampFinite(0.0, 10_000_000.0),
            "itemCount" to entity.itemCount.coerceIn(0, 1000),
            "itemsSummary" to entity.itemsSummary.trim().clampStr(4000),
            "notes" to entity.notes.trim().clampStr(2000),
            "loggedByName" to entity.loggedByName.trim().clampStr(120),
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun updateMap(
            updatedByUid: String,
            entity: JobReceiptEntity
        ): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "estimateLocalId" to entity.estimateId.coerceAtLeast(1L),
            "vendorName" to entity.vendorName.clampNonBlank(160, "Supply Receipt"),
            "receiptDate" to entity.receiptDate.trim().clampStr(40),
            "totalAmount" to entity.totalAmount.clampFinite(0.0, 10_000_000.0),
            "itemCount" to entity.itemCount.coerceIn(0, 1000),
            "itemsSummary" to entity.itemsSummary.trim().clampStr(4000),
            "notes" to entity.notes.trim().clampStr(2000),
            "loggedByName" to entity.loggedByName.trim().clampStr(120),
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * One stretch of work time on a job, stored under `/companies/{companyId}/laborEntries/{lab_<id>}`.
 * `endedAtMs` is 0 while the worker is still on the clock.
 */
data class CloudLaborEntry(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val estimateLocalId: Long = 0L,
    val workerUid: String = "",
    val workerName: String = "",
    val startedAtMs: Long = 0L,
    val endedAtMs: Long = 0L,
    val note: String = "",
    val breakMinutes: Long = 0L,
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): LaborEntryEntity = LaborEntryEntity(
        breakMinutes = breakMinutes.coerceIn(0L, 720L).toInt(),
        id = localId.coerceAtLeast(1L),
        estimateId = estimateLocalId.coerceAtLeast(1L),
        workerUid = workerUid,
        workerName = workerName,
        startedAt = startedAtMs,
        endedAt = endedAtMs.takeIf { it > 0L },
        note = note,
        updatedAt = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: startedAtMs
    )

    /**
     * Whether this replaces what's on the phone. Nothing puts a finished punch back on the clock, so a clock-out always
     * counts, even when the phone it came from has its time set behind this one.
     */
    fun replaces(local: LaborEntryEntity?): Boolean =
        local == null || clientUpdatedAtMs > local.updatedAt || (local.isRunning && endedAtMs > 0L)

    companion object {
        private fun common(updatedByUid: String, e: LaborEntryEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "estimateLocalId" to e.estimateId.coerceAtLeast(1L),
            "workerName" to e.workerName.trim().clampStr(120),
            "startedAtMs" to e.startedAt.coerceAtLeast(0L),
            "endedAtMs" to (e.endedAt ?: 0L).coerceAtLeast(0L),
            "note" to e.note.trim().clampStr(500),
            "clientUpdatedAtMs" to e.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        // breakMinutes is only sent when there is a break (and removed when cleared), so punches
        // without a break keep syncing even before the updated Firestore rules are published.
        fun createMap(companyId: String, updatedByUid: String, e: LaborEntryEntity): Map<String, Any> =
            common(updatedByUid, e) + mapOf(
                "companyId" to companyId.clampStr(128),
                "localId" to e.id.coerceAtLeast(1L),
                "workerUid" to e.workerUid.clampStr(128),
                "createdAt" to FieldValue.serverTimestamp()
            ) + (if (e.breakMinutes > 0) mapOf("breakMinutes" to e.breakMinutes.coerceIn(0, 720).toLong()) else emptyMap())

        // A punch still running here says nothing about its end. The worker may have clocked out on their own phone a
        // moment ago, and sending 0 would put them back on the clock.
        fun updateMap(updatedByUid: String, e: LaborEntryEntity): Map<String, Any> =
            (if (e.isRunning) common(updatedByUid, e) - "endedAtMs" else common(updatedByUid, e)) + mapOf(
                "breakMinutes" to (if (e.breakMinutes > 0) e.breakMinutes.coerceIn(0, 720).toLong() else FieldValue.delete())
            )
    }
}

/**
 * When and where a punch on the crew's clock-in page was made: `/companies/{companyId}/clockPunches/{lab_<id>_in|out}`.
 * Workers write their own and nobody can change one. Only admins can read them; the phone app never writes them.
 */
data class CloudClockPunch(
    @DocumentId val id: String = "",
    val workerUid: String = "",
    val laborLocalId: Long = 0L,
    val estimateLocalId: Long = 0L,
    val kind: String = "",
    val atMs: Long = 0L,
    val gps: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val address: String = "",
    val jobMiles: Double? = null,
    val reason: String = "",
    /** The server's time, so a phone with its clock turned back shows up. */
    val createdAt: Timestamp? = null
) {
    companion object {
        /** Two or three months for a crew of five. */
        const val LIMIT = 1000
    }
}

private fun Double.safeMoney(): Double = if (isFinite()) coerceIn(0.0, 100_000_000.0) else 0.0

/** Meeting / appointment, stored under `/companies/{companyId}/calendarEvents/{evt_<id>}` (all members). */
data class CloudCalendarEvent(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val kind: String = CalendarEventEntity.KIND_MEETING,
    val estimateLocalId: Long = 0L,
    val title: String = "",
    val startMs: Long = 0L,
    val durationMinutes: Long = 60L,
    val location: String = "",
    val notes: String = "",
    val reminderMinutes: Long = 30L,
    val notifyUids: List<String> = emptyList(),
    val createdByName: String = "",
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): CalendarEventEntity = CalendarEventEntity(
        id = localId.coerceAtLeast(1L),
        kind = when (kind) {
            CalendarEventEntity.KIND_JOB, CalendarEventEntity.KIND_WALKTHROUGH -> kind
            else -> CalendarEventEntity.KIND_MEETING
        },
        notifyUids = CalendarEventEntity.joinUids(notifyUids),
        estimateId = estimateLocalId.coerceAtLeast(0L),
        title = title,
        startMs = startMs,
        durationMinutes = durationMinutes.coerceIn(0L, 10080L).toInt(),
        location = location,
        notes = notes,
        reminderMinutes = reminderMinutes.coerceIn(-1L, 10080L).toInt(),
        createdByName = createdByName,
        createdAt = createdAt?.toDate()?.time ?: startMs,
        updatedAt = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: startMs
    )

    companion object {
        private fun common(updatedByUid: String, e: CalendarEventEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "kind" to when (e.kind) {
                CalendarEventEntity.KIND_JOB, CalendarEventEntity.KIND_WALKTHROUGH -> e.kind
                else -> CalendarEventEntity.KIND_MEETING
            },
            "notifyUids" to e.notifyUidList.take(50).map { it.clampStr(128) },
            "estimateLocalId" to e.estimateId.coerceAtLeast(0L),
            "title" to e.title.trim().ifBlank { "Meeting" }.clampStr(200),
            "startMs" to e.startMs.coerceAtLeast(0L),
            "durationMinutes" to e.durationMinutes.coerceIn(0, 10080).toLong(),
            "location" to e.location.trim().clampStr(300),
            "notes" to e.notes.trim().clampStr(2000),
            "reminderMinutes" to e.reminderMinutes.coerceIn(-1, 10080).toLong(),
            "createdByName" to e.createdByName.trim().clampStr(120),
            "clientUpdatedAtMs" to e.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun createMap(companyId: String, updatedByUid: String, e: CalendarEventEntity): Map<String, Any> =
            common(updatedByUid, e) + mapOf(
                "companyId" to companyId.clampStr(128),
                "localId" to e.id.coerceAtLeast(1L),
                "createdAt" to FieldValue.serverTimestamp()
            )

        fun updateMap(updatedByUid: String, e: CalendarEventEntity): Map<String, Any> = common(updatedByUid, e)
    }
}

/** Saved T&M invoice, stored under `/companies/{companyId}/invoices/{inv_<id>}` (admins only). */
data class CloudInvoice(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val estimateLocalId: Long = 0L,
    val invoiceNumber: String = "",
    val issuedAtMs: Long = 0L,
    val periodStartMs: Long = 0L,
    val laborHours: Double = 0.0,
    val laborTotal: Double = 0.0,
    val materialCost: Double = 0.0,
    val materialTotal: Double = 0.0,
    val subtotal: Double = 0.0,
    val taxTotal: Double = 0.0,
    val total: Double = 0.0,
    val amountPaid: Double = 0.0,
    val paidAtMs: Long = 0L,
    val notes: String = "",
    val createdByName: String = "",
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): InvoiceEntity = InvoiceEntity(
        id = localId.coerceAtLeast(1L),
        estimateId = estimateLocalId.coerceAtLeast(1L),
        invoiceNumber = invoiceNumber,
        issuedAt = issuedAtMs,
        periodStartMs = periodStartMs.takeIf { it > 0L },
        laborHours = laborHours,
        laborTotal = laborTotal,
        materialCost = materialCost,
        materialTotal = materialTotal,
        subtotal = subtotal,
        taxTotal = taxTotal,
        total = total,
        amountPaid = amountPaid,
        paidAt = paidAtMs.takeIf { it > 0L },
        notes = notes,
        createdByName = createdByName,
        createdAt = createdAt?.toDate()?.time ?: issuedAtMs,
        updatedAt = clientUpdatedAtMs.takeIf { it > 0L } ?: updatedAt?.toDate()?.time ?: issuedAtMs
    )

    companion object {
        private fun common(updatedByUid: String, e: InvoiceEntity): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "estimateLocalId" to e.estimateId.coerceAtLeast(1L),
            "invoiceNumber" to e.invoiceNumber.trim().clampStr(40),
            "issuedAtMs" to e.issuedAt.coerceAtLeast(0L),
            "periodStartMs" to (e.periodStartMs ?: 0L).coerceAtLeast(0L),
            "laborHours" to e.laborHours.safeMoney(),
            "laborTotal" to e.laborTotal.safeMoney(),
            "materialCost" to e.materialCost.safeMoney(),
            "materialTotal" to e.materialTotal.safeMoney(),
            "subtotal" to e.subtotal.safeMoney(),
            "taxTotal" to e.taxTotal.safeMoney(),
            "total" to e.total.safeMoney(),
            "amountPaid" to e.amountPaid.safeMoney(),
            "paidAtMs" to (e.paidAt ?: 0L).coerceAtLeast(0L),
            "notes" to e.notes.trim().clampStr(1000),
            "createdByName" to e.createdByName.trim().clampStr(120),
            "clientUpdatedAtMs" to e.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun createMap(companyId: String, updatedByUid: String, e: InvoiceEntity): Map<String, Any> =
            common(updatedByUid, e) + mapOf(
                "companyId" to companyId.clampStr(128),
                "localId" to e.id.coerceAtLeast(1L),
                "createdAt" to FieldValue.serverTimestamp()
            )

        fun updateMap(updatedByUid: String, e: InvoiceEntity): Map<String, Any> = common(updatedByUid, e)
    }
}

/**
 * Admin-only billing info under `/companies/{companyId}/billing/{docId}`:
 * `job_<estimateId>` marks a job as Time & Materials and/or closed out; `settings` holds the crew cost per hour.
 */
data class CloudBilling(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val estimateLocalId: Long = 0L,
    val timeAndMaterials: Boolean = false,
    val closedOut: Boolean = false,
    val lockedRates: String = "",
    val crewCostPerHour: Double = 0.0,
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        fun jobMap(companyId: String, updatedByUid: String, estimateId: Long, timeAndMaterials: Boolean, closedOut: Boolean, lockedRates: String, updatedAtMs: Long): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "updatedByUid" to updatedByUid.clampStr(128),
            "estimateLocalId" to estimateId.coerceAtLeast(1L),
            "timeAndMaterials" to timeAndMaterials,
            "closedOut" to closedOut,
            "lockedRates" to lockedRates.clampStr(5000),
            "crewCostPerHour" to 0.0,
            "clientUpdatedAtMs" to updatedAtMs.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        fun settingsMap(companyId: String, updatedByUid: String, crewCostPerHour: Double, updatedAtMs: Long): Map<String, Any> = mapOf(
            "companyId" to companyId.clampStr(128),
            "updatedByUid" to updatedByUid.clampStr(128),
            "estimateLocalId" to 0L,
            "timeAndMaterials" to false,
            "closedOut" to false,
            "crewCostPerHour" to crewCostPerHour.safeMoney(),
            "clientUpdatedAtMs" to updatedAtMs.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Company-scoped mid-job Change Order stored under `/companies/{companyId}/changeOrders/{changeOrderId}`.
 * Tracked separately from the original locked `approved_scope` so pending extras never alter the
 * active total until toggled to `approved`.
 */
@Keep
@IgnoreExtraProperties
data class CloudChangeOrder(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val updatedByUid: String = "",
    val localId: Long = 0L,
    val estimateLocalId: Long = 0L,
    val co_number: String = "CO-1",
    val title: String = "",
    val reason_note: String = "",
    val status: String = ChangeOrderStatus.PENDING_APPROVAL.wireValue,
    val items: List<Map<String, Any?>> = emptyList(),
    val photo_ids: List<String> = emptyList(),
    val created_by: String = "",
    val created_by_uid: String = "",
    val created_at_ms: Long = 0L,
    val approved_at_ms: Long? = null,
    val clientUpdatedAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(): ChangeOrderEntity {
        val createdMs = created_at_ms.takeIf { it > 0L }
            ?: createdAt?.toDate()?.time
            ?: clientUpdatedAtMs.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val updatedMs = clientUpdatedAtMs.takeIf { it > 0L }
            ?: updatedAt?.toDate()?.time
            ?: createdMs
        val parsedItems = items.map { ChangeOrderItem.fromFirestoreMap(it) }
        return ChangeOrderEntity(
            id = localId.coerceAtLeast(1L),
            estimateId = estimateLocalId.coerceAtLeast(1L),
            coNumber = co_number.trim().ifBlank { "CO-1" },
            title = title.trim().ifBlank { "Change Order" },
            reasonNote = reason_note,
            status = ChangeOrderStatus.fromWire(status).wireValue,
            itemsJson = ChangeOrderItem.encodeListToJson(parsedItems),
            photoIdsJson = ChangeOrderEntity.encodePhotoIdsJson(photo_ids),
            createdBy = created_by,
            createdByUid = created_by_uid,
            createdAt = createdMs,
            approvedAt = approved_at_ms?.takeIf { it >= 0L },
            updatedAt = updatedMs
        )
    }

    companion object {
        fun createMap(
            companyId: String,
            updatedByUid: String,
            entity: ChangeOrderEntity
        ): Map<String, Any> {
            val base = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "updatedByUid" to updatedByUid.clampStr(128),
                "localId" to entity.id.coerceAtLeast(1L),
                "estimateLocalId" to entity.estimateId.coerceAtLeast(1L),
                "co_number" to entity.coNumber.clampNonBlank(30, "CO-1"),
                "title" to entity.title.clampNonBlank(200, "Change Order"),
                "reason_note" to entity.reasonNote.trim().clampStr(4000),
                "status" to ChangeOrderStatus.fromWire(entity.status).wireValue,
                "items" to entity.items().take(200).map { it.toFirestoreMap() },
                "photo_ids" to entity.photoIds().take(12).map { it.clampStr(128) },
                "created_by" to entity.createdBy.trim().clampStr(120),
                "created_by_uid" to entity.createdByUid.trim().ifBlank { updatedByUid }.clampStr(128),
                "created_at_ms" to entity.createdAt.coerceAtLeast(0L),
                "approved_at_ms" to entity.approvedAt?.coerceAtLeast(0L),
                "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return base.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(
            updatedByUid: String,
            entity: ChangeOrderEntity
        ): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "title" to entity.title.clampNonBlank(200, "Change Order"),
            "reason_note" to entity.reasonNote.trim().clampStr(4000),
            "status" to ChangeOrderStatus.fromWire(entity.status).wireValue,
            "items" to entity.items().take(200).map { it.toFirestoreMap() },
            "photo_ids" to entity.photoIds().take(12).map { it.clampStr(128) },
            "approved_at_ms" to (entity.approvedAt?.coerceAtLeast(0L) ?: FieldValue.delete()),
            "clientUpdatedAtMs" to entity.updatedAt.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Company-scoped Job-Site Photo attachment stored under `/companies/{companyId}/jobPhotos/{photoId}`,
 * referencing the compressed JPEG uploaded to Firebase Storage at
 * `companies/{companyId}/jobs/{jobId}/photos/{photoId}.jpg`.
 */
@Keep
@IgnoreExtraProperties
data class CloudJobPhoto(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val photoId: String = "",
    val updatedByUid: String = "",
    val estimateLocalId: Long = 0L,
    val lineItemLocalId: Long? = null,
    val lineItemName: String = "",
    val category: String = ProjectPhotoCategory.BEFORE.wireValue,
    val caption: String = "",
    val storagePath: String = "",
    val downloadUrl: String = "",
    val thumbnailBase64: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val sizeBytes: Long = 0L,
    val uploadedByUid: String = "",
    val uploadedByName: String = "",
    val takenAtMs: Long = 0L,
    val sortOrder: Int = 0,
    val syncStatus: String = PhotoSyncStatus.SYNCED.wireValue,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toLocalEntity(existingLocalFilePath: String = ""): ProjectPhotoEntity {
        val resolvedTakenAt = takenAtMs.takeIf { it > 0L }
            ?: createdAt?.toDate()?.time
            ?: System.currentTimeMillis()
        val resolvedRemoteId = photoId.ifBlank { id }
        val resolvedSyncStatus = when {
            downloadUrl.isNotBlank() -> PhotoSyncStatus.SYNCED.wireValue
            syncStatus == PhotoSyncStatus.STORAGE_PENDING.wireValue -> PhotoSyncStatus.STORAGE_PENDING.wireValue
            thumbnailBase64.isNotBlank() -> PhotoSyncStatus.STORAGE_PENDING.wireValue
            else -> PhotoSyncStatus.fromWire(syncStatus).wireValue
        }
        return ProjectPhotoEntity(
            id = 0L,
            estimateId = estimateLocalId.coerceAtLeast(1L),
            filePath = existingLocalFilePath,
            category = ProjectPhotoCategory.fromWire(category).wireValue,
            caption = caption,
            takenAt = resolvedTakenAt,
            sortOrder = sortOrder.coerceAtLeast(0),
            remotePhotoId = resolvedRemoteId,
            lineItemId = lineItemLocalId?.takeIf { it > 0L },
            lineItemName = lineItemName,
            uploadedByName = uploadedByName,
            uploadedByUid = uploadedByUid,
            storagePath = storagePath,
            downloadUrl = downloadUrl,
            thumbnailBase64 = thumbnailBase64,
            widthPx = widthPx.coerceAtLeast(0),
            heightPx = heightPx.coerceAtLeast(0),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            syncStatus = resolvedSyncStatus
        )
    }

    companion object {
        fun createMap(
            companyId: String,
            updatedByUid: String,
            photoDocId: String,
            entity: ProjectPhotoEntity
        ): Map<String, Any> {
            val resolvedStoragePath = entity.storagePath.ifBlank {
                "companies/${companyId.clampStr(128)}/jobs/${CloudDocIds.activeJobDocId(entity.estimateId)}/photos/$photoDocId.jpg"
            }
            val map = mutableMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "photoId" to photoDocId.clampStr(128),
                "updatedByUid" to updatedByUid.clampStr(128),
                "estimateLocalId" to entity.estimateId.coerceAtLeast(1L),
                "lineItemLocalId" to entity.lineItemId?.takeIf { it >= 1L },
                "lineItemName" to entity.lineItemName.trim().clampStr(200),
                "category" to ProjectPhotoCategory.fromWire(entity.category).wireValue,
                "caption" to entity.caption.trim().clampStr(1000),
                "storagePath" to resolvedStoragePath.clampStr(400),
                "downloadUrl" to entity.downloadUrl.trim().clampStr(2000),
                "thumbnailBase64" to entity.thumbnailBase64.clampStr(80_000),
                "widthPx" to entity.widthPx.coerceIn(0, 10_000),
                "heightPx" to entity.heightPx.coerceIn(0, 10_000),
                "sizeBytes" to entity.sizeBytes.coerceIn(0L, 20_000_000L),
                "uploadedByUid" to entity.uploadedByUid.trim().ifBlank { updatedByUid }.clampStr(128),
                "uploadedByName" to entity.uploadedByName.trim().clampStr(120),
                "takenAtMs" to entity.takenAt.coerceAtLeast(0L),
                "sortOrder" to entity.sortOrder.coerceIn(0, 10_000),
                "syncStatus" to PhotoSyncStatus.fromWire(entity.syncStatus).wireValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return map.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(
            updatedByUid: String,
            entity: ProjectPhotoEntity
        ): Map<String, Any> = mapOf(
            "updatedByUid" to updatedByUid.clampStr(128),
            "category" to ProjectPhotoCategory.fromWire(entity.category).wireValue,
            "caption" to entity.caption.trim().clampStr(1000),
            "downloadUrl" to entity.downloadUrl.trim().clampStr(2000),
            "syncStatus" to PhotoSyncStatus.fromWire(entity.syncStatus).wireValue,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }
}

/**
 * Validates an Admin-supplied Gemini API key (accepts both modern `AQ.` and legacy `AIza` formats).
 */
fun validateCustomGeminiApiKey(rawKey: String?): Result<String> {
    val trimmed = rawKey?.trim().orEmpty()
    if (trimmed.isBlank()) {
        return Result.failure(IllegalArgumentException("Enter a Gemini API key starting with AQ. or AIza."))
    }
    if (trimmed.any { it.isWhitespace() }) {
        return Result.failure(IllegalArgumentException("API key cannot contain spaces or line breaks."))
    }
    if (!trimmed.startsWith("AQ.") && !trimmed.startsWith("AIza")) {
        return Result.failure(IllegalArgumentException("Gemini API keys must start with \"AQ.\" or \"AIza\"."))
    }
    if (trimmed.length < 10) {
        return Result.failure(IllegalArgumentException("API key appears incomplete (too short)."))
    }
    if (trimmed.length > 256) {
        return Result.failure(IllegalArgumentException("API key exceeds maximum length (256 characters)."))
    }
    return Result.success(trimmed)
}

/**
 * Admin-only Firestore document at `companies/{companyId}/private/ai_config`.
 * Strictly unreadable and unwritable by non-admin Crew members.
 */
@Keep
@IgnoreExtraProperties
data class CloudCompanyPrivateAiConfig(
    @DocumentId val id: String = "",
    val companyId: String = "",
    val customApiKey: String = "",
    val keyHintLast4: String = "",
    val lastTestStatus: String = TEST_STATUS_UNTESTED,
    val lastTestMessage: String = "",
    val lastTestedAtMs: Long? = null,
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val COLLECTION_NAME = "private"
        const val DOC_ID = "ai_config"
        const val TEST_STATUS_UNTESTED = "untested"
        const val TEST_STATUS_CONNECTED = "connected"
        const val TEST_STATUS_ERROR = "error"

        fun normalizeTestStatus(raw: String): String = when (raw.trim().lowercase()) {
            TEST_STATUS_CONNECTED -> TEST_STATUS_CONNECTED
            TEST_STATUS_ERROR -> TEST_STATUS_ERROR
            else -> TEST_STATUS_UNTESTED
        }

        fun createMap(
            companyId: String,
            updatedByUid: String,
            customApiKey: String,
            lastTestStatus: String = TEST_STATUS_UNTESTED,
            lastTestMessage: String = "",
            lastTestedAtMs: Long? = null
        ): Map<String, Any> {
            val cleanKey = customApiKey.trim().clampStr(256)
            val hint = cleanKey.takeLast(4).padStart(4, '*')
            val map = linkedMapOf<String, Any?>(
                "companyId" to companyId.clampStr(128),
                "customApiKey" to cleanKey,
                "keyHintLast4" to hint,
                "lastTestStatus" to normalizeTestStatus(lastTestStatus),
                "lastTestMessage" to lastTestMessage.trim().clampStr(500),
                "lastTestedAtMs" to lastTestedAtMs?.coerceAtLeast(0L),
                "updatedByUid" to updatedByUid.clampStr(128),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return map.filterValues { it != null } as Map<String, Any>
        }

        fun updateMap(
            updatedByUid: String,
            customApiKey: String,
            lastTestStatus: String,
            lastTestMessage: String,
            lastTestedAtMs: Long?
        ): Map<String, Any> {
            val cleanKey = customApiKey.trim().clampStr(256)
            val hint = cleanKey.takeLast(4).padStart(4, '*')
            val map = linkedMapOf<String, Any?>(
                "customApiKey" to cleanKey,
                "keyHintLast4" to hint,
                "lastTestStatus" to normalizeTestStatus(lastTestStatus),
                "lastTestMessage" to lastTestMessage.trim().clampStr(500),
                "lastTestedAtMs" to lastTestedAtMs?.coerceAtLeast(0L),
                "updatedByUid" to updatedByUid.clampStr(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            return map.filterValues { it != null } as Map<String, Any>
        }
    }
}

