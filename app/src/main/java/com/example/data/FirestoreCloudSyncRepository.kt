package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

sealed interface BatchRefreshQuotaResult {
    data class Allowed(val usedToday: Int, val dailyLimit: Int) : BatchRefreshQuotaResult {
        val remainingToday: Int get() = (dailyLimit - usedToday).coerceAtLeast(0)
    }

    data class LimitReached(val usedToday: Int, val dailyLimit: Int) : BatchRefreshQuotaResult
}

data class CloudCompanySnapshot(
    val company: CloudCompanyWorkspace?,
    val members: List<CloudCompanyMember>,
    val estimates: List<CloudEstimate>,
    val lineItemsByEstimateLocalId: Map<Long, List<CloudLineItem>>,
    val clients: List<CloudClient>,
    val priceBook: List<CloudCompanyPriceBookItem>,
    val templates: List<CloudTemplate>,
    val templateItemsByTemplateLocalId: Map<Long, List<CloudTemplateItem>>,
    val receipts: List<CloudJobReceipt> = emptyList(),
    val changeOrders: List<CloudChangeOrder> = emptyList(),
    val jobPhotos: List<CloudJobPhoto> = emptyList(),
    val dailyBatchRefreshUsed: Int = 0
)

class FirestoreCloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    // Convenience constructor resolving the provisioned named Firestore database ID
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        if (expectedUid != null) {
            check(uid == expectedUid) {
                "Signed-in user changed; refusing cross-user Firestore operation."
            }
        }
        return uid
    }

    private fun userDoc(uid: String): DocumentReference =
        db.collection("users").document(uid)

    private fun inviteDoc(inviteCode: String): DocumentReference =
        db.collection("companyInvites").document(inviteCode)

    private fun companyDoc(companyId: String): DocumentReference =
        db.collection("companies").document(companyId)

    private fun membersCol(companyId: String) =
        companyDoc(companyId).collection("members")

    private fun estimatesCol(companyId: String) =
        companyDoc(companyId).collection("estimates")

    private fun lineItemsCol(companyId: String, estimateLocalId: Long) =
        estimatesCol(companyId).document(CloudDocIds.estimateDocId(estimateLocalId)).collection("lineItems")

    private fun clientsCol(companyId: String) =
        companyDoc(companyId).collection("clients")

    private fun companyPriceBookCol(companyId: String) =
        companyDoc(companyId).collection("price_book")

    private fun rateLimitsCol(companyId: String) =
        companyDoc(companyId).collection("rateLimits")

    private fun templatesCol(companyId: String) =
        companyDoc(companyId).collection("templates")

    private fun templateItemsCol(companyId: String, templateLocalId: Long) =
        templatesCol(companyId).document(CloudDocIds.templateDocId(templateLocalId)).collection("items")

    private fun financialsCol(companyId: String) =
        companyDoc(companyId).collection("financials")

    private fun receiptsCol(companyId: String) =
        companyDoc(companyId).collection("receipts")

    private fun laborEntriesCol(companyId: String) =
        companyDoc(companyId).collection("laborEntries")

    private fun invoicesCol(companyId: String) =
        companyDoc(companyId).collection("invoices")

    private fun calendarEventsCol(companyId: String) =
        companyDoc(companyId).collection("calendarEvents")

    private fun billingCol(companyId: String) =
        companyDoc(companyId).collection("billing")

    private fun jobsCol(companyId: String) =
        companyDoc(companyId).collection("jobs")

    private fun changeOrdersCol(companyId: String) =
        companyDoc(companyId).collection("changeOrders")

    private fun jobPhotosCol(companyId: String) =
        companyDoc(companyId).collection("jobPhotos")

    private fun privateAiConfigDoc(companyId: String) =
        companyDoc(companyId)
            .collection(CloudCompanyPrivateAiConfig.COLLECTION_NAME)
            .document(CloudCompanyPrivateAiConfig.DOC_ID)

    // --- User Profile & Company Onboarding / Team Management ---

    fun observeUserProfile(userId: String): Flow<CloudUserProfile?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid"
        emitAll(
            userDoc(uid)
                // Wait for server ACK on create/join batches (ignore optimistic hasPendingWrites)
                // so company-scoped reads/writes never race ahead of server membership commit.
                .snapshots(MetadataChanges.INCLUDE)
                .filter { snap -> !snap.metadata.hasPendingWrites() }
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(CloudUserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.GET, path)
                    throw error
                }
        )
    }

    suspend fun createCompanyWorkspace(
        userId: String,
        displayName: String,
        email: String,
        companyName: String,
        initialSettings: GlobalSettings
    ): Result<CloudCompanyWorkspace> {
        val cleanName = companyName.trim()
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a company name to create your workspace."))
        }
        var currentPath = "companies"
        return try {
            val uid = requireUserId(userId)
            val companyId = CloudDocIds.generateCompanyId()

            // Pick a collision-free 6-character uppercase invite code
            var inviteCode: String? = null
            repeat(6) {
                val candidate = CloudDocIds.generateInviteCode()
                currentPath = "companyInvites/$candidate"
                val snap = inviteDoc(candidate).get().await()
                if (!snap.exists()) {
                    inviteCode = candidate
                    return@repeat
                }
            }
            val finalCode = inviteCode
                ?: return Result.failure(IllegalStateException("Could not generate a unique invite code. Please try again."))

            currentPath = "users/$uid"
            val existingUserSnap = userDoc(uid).get().await()
            val existingCreatedAt = existingUserSnap.getTimestamp("createdAt")

            val effectiveSettings = initialSettings.copy(
                contractorCompany = cleanName,
                contractorEmail = if (initialSettings.contractorEmail.isBlank() || initialSettings.contractorEmail.endsWith(".example")) {
                    email
                } else {
                    initialSettings.contractorEmail
                }
            )

            currentPath = "companies/$companyId"
            val batch = db.batch()
            batch.set(
                companyDoc(companyId),
                CloudCompanyWorkspace.createMap(
                    companyId = companyId,
                    companyName = cleanName,
                    inviteCode = finalCode,
                    ownerUid = uid,
                    settings = effectiveSettings
                )
            )
            batch.set(
                inviteDoc(finalCode),
                CloudCompanyInvite.createMap(
                    inviteCode = finalCode,
                    companyId = companyId,
                    companyName = cleanName,
                    createdByUid = uid
                )
            )
            batch.set(
                membersCol(companyId).document(uid),
                CloudCompanyMember.createMap(
                    userId = uid,
                    companyId = companyId,
                    displayName = displayName,
                    email = email,
                    role = CompanyRoles.ADMIN,
                    inviteCodeUsed = finalCode
                )
            )
            if (existingUserSnap.exists() && existingCreatedAt != null) {
                batch.set(
                    userDoc(uid),
                    CloudUserProfile.linkPreservingCreatedAtMap(
                        userId = uid,
                        displayName = displayName,
                        email = email,
                        companyId = companyId,
                        role = CompanyRoles.ADMIN,
                        existingCreatedAt = existingCreatedAt
                    )
                )
            } else {
                batch.set(
                    userDoc(uid),
                    CloudUserProfile.createMap(
                        userId = uid,
                        displayName = displayName,
                        email = email,
                        companyId = companyId,
                        role = CompanyRoles.ADMIN
                    )
                )
            }
            batch.commit().await()

            Result.success(
                CloudCompanyWorkspace(
                    id = companyId,
                    companyId = companyId,
                    name = cleanName,
                    inviteCode = finalCode,
                    ownerUid = uid,
                    contractorPhone = effectiveSettings.contractorPhone,
                    contractorEmail = effectiveSettings.contractorEmail,
                    contractorLicenses = effectiveSettings.cleanLicenses,
                    hourlyLaborRate = effectiveSettings.hourlyLaborRate,
                    emergencyRateMultiplier = effectiveSettings.safeEmergencyMultiplier,
                    materialMarkupPct = effectiveSettings.materialMarkupPct,
                    laborMarkupPct = effectiveSettings.laborMarkupPct,
                    taxRatePct = effectiveSettings.taxRatePct,
                    taxMaterialsOnly = effectiveSettings.taxMaterialsOnly
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun joinCompanyByInviteCode(
        userId: String,
        displayName: String,
        email: String,
        rawInviteCode: String
    ): Result<CloudCompanyInvite> {
        val code = CloudDocIds.normalizeInviteCode(rawInviteCode)
        if (!CloudDocIds.isValidInviteCode(code)) {
            return Result.failure(IllegalArgumentException("Enter a valid 6-character invite code (letters & numbers)."))
        }
        var currentPath = "companyInvites/$code"
        return try {
            val uid = requireUserId(userId)

            val inviteSnap = inviteDoc(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(
                    IllegalArgumentException("Invite code \"$code\" was not found. Ask your company admin for the latest 6-character code.")
                )
            }
            val invite = inviteSnap.toObject(CloudCompanyInvite::class.java)
                ?: return Result.failure(IllegalStateException("Invite record could not be read."))

            val companyId = invite.companyId.trim()
            if (companyId.isBlank()) {
                return Result.failure(IllegalStateException("Invite code is missing a linked company."))
            }

            currentPath = "users/$uid"
            val existingUserSnap = userDoc(uid).get().await()
            val existingCreatedAt = existingUserSnap.getTimestamp("createdAt")

            currentPath = "companies/$companyId/members/$uid"
            val batch = db.batch()
            batch.set(
                membersCol(companyId).document(uid),
                CloudCompanyMember.createMap(
                    userId = uid,
                    companyId = companyId,
                    displayName = displayName,
                    email = email,
                    role = CompanyRoles.MEMBER,
                    inviteCodeUsed = code
                )
            )
            if (existingUserSnap.exists() && existingCreatedAt != null) {
                batch.set(
                    userDoc(uid),
                    CloudUserProfile.linkPreservingCreatedAtMap(
                        userId = uid,
                        displayName = displayName,
                        email = email,
                        companyId = companyId,
                        role = CompanyRoles.MEMBER,
                        existingCreatedAt = existingCreatedAt
                    )
                )
            } else {
                batch.set(
                    userDoc(uid),
                    CloudUserProfile.createMap(
                        userId = uid,
                        displayName = displayName,
                        email = email,
                        companyId = companyId,
                        role = CompanyRoles.MEMBER
                    )
                )
            }
            batch.commit().await()

            Result.success(invite)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            val root = extractRootFirestoreError(e)
            if (root.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true) {
                Result.failure(
                    IllegalArgumentException("This invite code is no longer active. Ask your admin for the latest code.")
                )
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun regenerateInviteCode(
        userId: String,
        companyId: String,
        currentInviteCode: String,
        companyName: String
    ): Result<String> {
        var currentPath = "companies/$companyId"
        return try {
            val uid = requireUserId(userId)

            var newCode: String? = null
            repeat(6) {
                val candidate = CloudDocIds.generateInviteCode()
                if (candidate != currentInviteCode) {
                    currentPath = "companyInvites/$candidate"
                    val snap = inviteDoc(candidate).get().await()
                    if (!snap.exists()) {
                        newCode = candidate
                        return@repeat
                    }
                }
            }
            val finalCode = newCode
                ?: return Result.failure(IllegalStateException("Could not generate a unique invite code. Try again."))

            currentPath = "companies/$companyId"
            val batch = db.batch()
            batch.set(
                inviteDoc(finalCode),
                CloudCompanyInvite.createMap(
                    inviteCode = finalCode,
                    companyId = companyId,
                    companyName = companyName.ifBlank { "My Construction Co." },
                    createdByUid = uid
                )
            )
            batch.update(
                companyDoc(companyId),
                CloudCompanyWorkspace.updateInviteCodeMap(finalCode)
            )
            if (CloudDocIds.isValidInviteCode(currentInviteCode) && currentInviteCode != finalCode) {
                batch.delete(inviteDoc(currentInviteCode))
            }
            batch.commit().await()

            Result.success(finalCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun removeCompanyMember(
        adminUserId: String,
        companyId: String,
        targetUserId: String
    ): Result<Unit> {
        val path = "companies/$companyId/members/$targetUserId"
        return try {
            val uid = requireUserId(adminUserId)
            if (uid == targetUserId) {
                return Result.failure(IllegalArgumentException("You cannot remove yourself as company admin."))
            }
            val batch = db.batch()
            batch.delete(membersCol(companyId).document(targetUserId))
            batch.update(userDoc(targetUserId), CloudUserProfile.clearCompanyMap())
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCompanyMemberRole(
        adminUserId: String,
        companyId: String,
        targetUserId: String,
        newRole: String
    ): Result<Unit> {
        val path = "companies/$companyId/members/$targetUserId"
        return try {
            val uid = requireUserId(adminUserId)
            if (uid == targetUserId) {
                return Result.failure(IllegalArgumentException("You cannot change your own role."))
            }
            if (newRole != CompanyRoles.ADMIN && newRole != CompanyRoles.MEMBER) {
                return Result.failure(IllegalArgumentException("Invalid role: $newRole"))
            }
            val batch = db.batch()
            batch.update(
                membersCol(companyId).document(targetUserId),
                CloudCompanyMember.updateRoleMap(newRole)
            )
            batch.update(
                userDoc(targetUserId),
                CloudUserProfile.updateRoleMap(newRole)
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- Company-Scoped Real-Time Snapshot Observation Flows ---

    fun observeCompanyWorkspace(userId: String, companyId: String): Flow<CloudCompanyWorkspace?> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId"
        emitAll(
            companyDoc(companyId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(CloudCompanyWorkspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.GET, path)
                    throw error
                }
        )
    }

    fun observeCompanyMembers(userId: String, companyId: String): Flow<List<CloudCompanyMember>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/members"
        emitAll(
            membersCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudCompanyMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareByDescending<CloudCompanyMember> { it.isAdmin }
                                .thenBy { it.displayName.lowercase() }
                                .thenBy { it.email.lowercase() }
                        )
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeEstimates(userId: String, companyId: String): Flow<List<CloudEstimate>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/estimates"
        emitAll(
            estimatesCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudEstimate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeClients(userId: String, companyId: String): Flow<List<CloudClient>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/clients"
        emitAll(
            clientsCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudClient::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeCompanyPriceBook(userId: String, companyId: String): Flow<List<CloudCompanyPriceBookItem>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/price_book"
        emitAll(
            companyPriceBookCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudCompanyPriceBookItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeDailyBatchRefreshCount(
        userId: String,
        companyId: String,
        dateKey: String = CloudDocIds.todayUtcDateKey()
    ): Flow<Int> = flow {
        val uid = requireUserId(userId)
        val docId = CloudDocIds.batchRefreshRateLimitDocId(dateKey)
        val path = "companies/$companyId/rateLimits/$docId"
        emitAll(
            rateLimitsCol(companyId).document(docId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) 0
                    else (snap.getLong("batchRefreshCount") ?: 0L).toInt().coerceAtLeast(0)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.GET, path)
                    throw error
                }
        )
    }

    fun observeTemplates(userId: String, companyId: String): Flow<List<CloudTemplate>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/templates"
        emitAll(
            templatesCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudTemplate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Admin-only real-time listener for `/companies/{companyId}/financials`.
     * Callers MUST only attach this flow when the current user has `role == 'admin'`.
     */
    fun observeCompanyFinancials(userId: String, companyId: String): Flow<List<CloudCompanyFinancialRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/financials"
        emitAll(
            financialsCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        CloudCompanyFinancialRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Admin-only real-time listener for `/companies/{companyId}/private/ai_config`.
     * Callers MUST only attach this flow when the current user has `role == 'admin'`.
     */
    fun observePrivateAiConfig(userId: String, companyId: String): Flow<CloudCompanyPrivateAiConfig?> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/${CloudCompanyPrivateAiConfig.COLLECTION_NAME}/${CloudCompanyPrivateAiConfig.DOC_ID}"
        emitAll(
            privateAiConfigDoc(companyId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(
                        CloudCompanyPrivateAiConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.GET, path)
                    throw error
                }
        )
    }

    fun observeReceipts(userId: String, companyId: String): Flow<List<CloudJobReceipt>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/receipts"
        emitAll(
            receiptsCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudJobReceipt::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Real-time Firestore listener (`onSnapshot`) for `/companies/{companyId}/jobs` so all linked
     * crew members immediately see Won / In Progress field jobs, locked `approved_scope` baselines,
     * and Material Shopping Lists.
     */
    fun observeActiveCompanyJobs(userId: String, companyId: String): Flow<List<CloudActiveJob>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/jobs"
        emitAll(
            jobsCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudActiveJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareBy<CloudActiveJob> { EstimateStatus.fromWire(it.status).sortPriority }
                                .thenByDescending { it.wonAtMs }
                                .thenByDescending { it.clientUpdatedAtMs }
                        )
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Real-time Firestore listener (`onSnapshot`) for `/companies/{companyId}/changeOrders` so all
     * linked team members see mid-job Change Orders and approvals immediately.
     */
    fun observeChangeOrders(userId: String, companyId: String): Flow<List<CloudChangeOrder>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/changeOrders"
        emitAll(
            changeOrdersCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudChangeOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.created_at_ms }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Real-time Firestore listener (`onSnapshot`) for `/companies/{companyId}/jobPhotos` so all
     * linked estimators and field crew members share job-site & line-item photo galleries live.
     */
    fun observeJobPhotos(userId: String, companyId: String): Flow<List<CloudJobPhoto>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/jobPhotos"
        emitAll(
            jobPhotosCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudJobPhoto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.takenAtMs }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /**
     * Real-time Firestore listener (`onSnapshot`) for a job's line items so any teammate
     * adding, editing, or deleting a line item immediately updates on every crew member's phone.
     */
    fun observeLineItemsForEstimate(
        userId: String,
        companyId: String,
        estimateLocalId: Long
    ): Flow<List<CloudLineItem>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/estimates/${CloudDocIds.estimateDocId(estimateLocalId)}/lineItems"
        emitAll(
            lineItemsCol(companyId, estimateLocalId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudLineItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    private fun handleFlowError(
        error: Throwable,
        uid: String,
        operationType: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    // --- One-Shot Fetch for Initial / Manual Sync ---

    /** Tags a failed read with the Firestore path it was reading, for clearer error reports. */
    private class FetchStepFailure(val path: String, cause: Exception) : Exception(cause.message, cause)

    private suspend fun <T> fetchStep(path: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: FetchStepFailure) {
        throw e
    } catch (e: Exception) {
        throw FetchStepFailure(path, e)
    }

    /**
     * Downloads the whole company workspace. All collections (and every estimate's / template's
     * line items) are requested at the same time instead of one after another, which is what made
     * the first sync slow on companies with many jobs.
     */
    suspend fun fetchAllCompanyData(userId: String, companyId: String): Result<CloudCompanySnapshot> {
        return try {
            requireUserId(userId)
            val base = "companies/$companyId"
            coroutineScope {
                val companyAsync = async {
                    fetchStep(base) {
                        val snap = companyDoc(companyId).get().await()
                        if (snap.exists()) {
                            snap.toObject(CloudCompanyWorkspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        } else null
                    }
                }
                val membersAsync = async {
                    fetchStep("$base/members") {
                        membersCol(companyId).get().await()
                            .toObjects(CloudCompanyMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedWith(
                                compareByDescending<CloudCompanyMember> { it.isAdmin }
                                    .thenBy { it.displayName.lowercase() }
                                    .thenBy { it.email.lowercase() }
                            )
                    }
                }
                // Estimates first, then all of their line items in parallel
                val estimatesWithItemsAsync = async {
                    val estimates = fetchStep("$base/estimates") {
                        estimatesCol(companyId).get().await()
                            .toObjects(CloudEstimate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    val itemLists = estimates.filter { it.localId >= 1L }.map { est ->
                        async {
                            val path = "$base/estimates/${CloudDocIds.estimateDocId(est.localId)}/lineItems"
                            est.localId to fetchStep(path) {
                                lineItemsCol(companyId, est.localId).get().await()
                                    .toObjects(CloudLineItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            }
                        }
                    }.awaitAll()
                    estimates to itemLists.toMap()
                }
                val clientsAsync = async {
                    fetchStep("$base/clients") {
                        clientsCol(companyId).get().await()
                            .toObjects(CloudClient::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                val priceBookAsync = async {
                    fetchStep("$base/price_book") {
                        companyPriceBookCol(companyId).get().await()
                            .toObjects(CloudCompanyPriceBookItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                val templatesWithItemsAsync = async {
                    val templates = fetchStep("$base/templates") {
                        templatesCol(companyId).get().await()
                            .toObjects(CloudTemplate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                    val itemLists = templates.filter { it.localId >= 1L }.map { tpl ->
                        async {
                            val path = "$base/templates/${CloudDocIds.templateDocId(tpl.localId)}/items"
                            tpl.localId to fetchStep(path) {
                                templateItemsCol(companyId, tpl.localId).get().await()
                                    .toObjects(CloudTemplateItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            }
                        }
                    }.awaitAll()
                    templates to itemLists.toMap()
                }
                val receiptsAsync = async {
                    fetchStep("$base/receipts") {
                        receiptsCol(companyId).get().await()
                            .toObjects(CloudJobReceipt::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                val changeOrdersAsync = async {
                    fetchStep("$base/changeOrders") {
                        changeOrdersCol(companyId).get().await()
                            .toObjects(CloudChangeOrder::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                val jobPhotosAsync = async {
                    fetchStep("$base/jobPhotos") {
                        jobPhotosCol(companyId).get().await()
                            .toObjects(CloudJobPhoto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                val dailyRefreshAsync = async {
                    val rateLimitDocId = CloudDocIds.batchRefreshRateLimitDocId()
                    fetchStep("$base/rateLimits/$rateLimitDocId") {
                        val snap = rateLimitsCol(companyId).document(rateLimitDocId).get().await()
                        if (snap.exists()) {
                            (snap.getLong("batchRefreshCount") ?: 0L).toInt().coerceAtLeast(0)
                        } else 0
                    }
                }

                val (estimates, lineItemsMap) = estimatesWithItemsAsync.await()
                val (templates, templateItemsMap) = templatesWithItemsAsync.await()
                Result.success(
                    CloudCompanySnapshot(
                        company = companyAsync.await(),
                        members = membersAsync.await(),
                        estimates = estimates,
                        lineItemsByEstimateLocalId = lineItemsMap,
                        clients = clientsAsync.await(),
                        priceBook = priceBookAsync.await(),
                        templates = templates,
                        templateItemsByTemplateLocalId = templateItemsMap,
                        receipts = receiptsAsync.await(),
                        changeOrders = changeOrdersAsync.await(),
                        jobPhotos = jobPhotosAsync.await(),
                        dailyBatchRefreshUsed = dailyRefreshAsync.await()
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FetchStepFailure) {
            val cause = e.cause as? Exception ?: e
            handleFirestoreError(cause, OperationType.GET, e.path)
            Result.failure(cause)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "companies/$companyId")
            Result.failure(e)
        }
    }

    suspend fun fetchLineItemsForEstimate(
        userId: String,
        companyId: String,
        estimateLocalId: Long
    ): Result<List<CloudLineItem>> {
        val path = "companies/$companyId/estimates/${CloudDocIds.estimateDocId(estimateLocalId)}/lineItems"
        return try {
            requireUserId(userId)
            val items = lineItemsCol(companyId, estimateLocalId).get().await()
                .toObjects(CloudLineItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun fetchTemplateItems(
        userId: String,
        companyId: String,
        templateLocalId: Long
    ): Result<List<CloudTemplateItem>> {
        val path = "companies/$companyId/templates/${CloudDocIds.templateDocId(templateLocalId)}/items"
        return try {
            requireUserId(userId)
            val items = templateItemsCol(companyId, templateLocalId).get().await()
                .toObjects(CloudTemplateItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    // --- Crash-Safe Mutations (Preserve Immutable createdAt on Update) ---

    private suspend fun upsertPreservingCreatedAt(
        docRef: DocumentReference,
        createPayload: Map<String, Any>,
        updatePayload: Map<String, Any>
    ): Result<Unit> {
        return try {
            val exists = try {
                docRef.get().await().exists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isFirestoreUnavailable(e)) {
                    // Offline fallback: inspect local persistent cache to decide update vs create
                    runCatching { docRef.get(Source.CACHE).await().exists() }.getOrDefault(false)
                } else {
                    throw e
                }
            }

            if (exists) {
                try {
                    docRef.update(updatePayload).await()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (isFirestoreNotFound(e)) {
                        docRef.set(createPayload).await()
                    } else {
                        throw e
                    }
                }
            } else {
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateCompanySettings(
        userId: String,
        companyId: String,
        fallbackCompanyName: String,
        settings: GlobalSettings,
        isAdmin: Boolean = true
    ): Result<Unit> {
        val path = "companies/$companyId"
        return try {
            requireUserId(userId)
            val payload = if (isAdmin) {
                CloudCompanyWorkspace.updateSettingsMap(fallbackCompanyName, settings)
            } else {
                CloudCompanyWorkspace.updateOperationalSettingsMap(fallbackCompanyName, settings)
            }
            companyDoc(companyId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertCompanyFinancialRecord(
        userId: String,
        companyId: String,
        docId: String,
        record: CloudCompanyFinancialRecord
    ): Result<Unit> {
        val path = "companies/$companyId/financials/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = financialsCol(companyId).document(docId),
                createPayload = CloudCompanyFinancialRecord.createMap(companyId, uid, record),
                updatePayload = CloudCompanyFinancialRecord.updateMap(uid, record)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCompanyFinancialRecord(userId: String, companyId: String, docId: String): Result<Unit> {
        val path = "companies/$companyId/financials/$docId"
        return try {
            requireUserId(userId)
            financialsCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertPrivateAiConfig(
        userId: String,
        companyId: String,
        customApiKey: String,
        lastTestStatus: String = CloudCompanyPrivateAiConfig.TEST_STATUS_UNTESTED,
        lastTestMessage: String = "",
        lastTestedAtMs: Long? = null
    ): Result<Unit> {
        val path = "companies/$companyId/${CloudCompanyPrivateAiConfig.COLLECTION_NAME}/${CloudCompanyPrivateAiConfig.DOC_ID}"
        return try {
            val uid = requireUserId(userId)
            val cleanKey = validateCustomGeminiApiKey(customApiKey).getOrElse { return Result.failure(it) }
            upsertPreservingCreatedAt(
                docRef = privateAiConfigDoc(companyId),
                createPayload = CloudCompanyPrivateAiConfig.createMap(
                    companyId = companyId,
                    updatedByUid = uid,
                    customApiKey = cleanKey,
                    lastTestStatus = lastTestStatus,
                    lastTestMessage = lastTestMessage,
                    lastTestedAtMs = lastTestedAtMs
                ),
                updatePayload = CloudCompanyPrivateAiConfig.updateMap(
                    updatedByUid = uid,
                    customApiKey = cleanKey,
                    lastTestStatus = lastTestStatus,
                    lastTestMessage = lastTestMessage,
                    lastTestedAtMs = lastTestedAtMs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePrivateAiConfig(
        userId: String,
        companyId: String
    ): Result<Unit> {
        val path = "companies/$companyId/${CloudCompanyPrivateAiConfig.COLLECTION_NAME}/${CloudCompanyPrivateAiConfig.DOC_ID}"
        return try {
            requireUserId(userId)
            privateAiConfigDoc(companyId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertEstimate(userId: String, companyId: String, entity: EstimateEntity): Result<Unit> {
        val docId = CloudDocIds.estimateDocId(entity.id)
        val path = "companies/$companyId/estimates/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = estimatesCol(companyId).document(docId),
                createPayload = CloudEstimate.createMap(companyId, uid, entity),
                updatePayload = CloudEstimate.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteEstimate(userId: String, companyId: String, estimateLocalId: Long): Result<Unit> {
        val docId = CloudDocIds.estimateDocId(estimateLocalId)
        val path = "companies/$companyId/estimates/$docId"
        return try {
            requireUserId(userId)
            val childDocs = lineItemsCol(companyId, estimateLocalId).get().await().documents
            childDocs.forEach { it.reference.delete().await() }
            estimatesCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertLineItem(userId: String, companyId: String, entity: EstimateLineItemEntity): Result<Unit> {
        val docId = CloudDocIds.lineItemDocId(entity.id)
        val path = "companies/$companyId/estimates/${CloudDocIds.estimateDocId(entity.estimateId)}/lineItems/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = lineItemsCol(companyId, entity.estimateId).document(docId),
                createPayload = CloudLineItem.createMap(companyId, uid, entity),
                updatePayload = CloudLineItem.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLineItem(
        userId: String,
        companyId: String,
        estimateLocalId: Long,
        lineItemLocalId: Long
    ): Result<Unit> {
        val docId = CloudDocIds.lineItemDocId(lineItemLocalId)
        val path = "companies/$companyId/estimates/${CloudDocIds.estimateDocId(estimateLocalId)}/lineItems/$docId"
        return try {
            requireUserId(userId)
            lineItemsCol(companyId, estimateLocalId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertClient(userId: String, companyId: String, entity: ClientEntity): Result<Unit> {
        val docId = CloudDocIds.clientDocId(entity.id)
        val path = "companies/$companyId/clients/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = clientsCol(companyId).document(docId),
                createPayload = CloudClient.createMap(companyId, uid, entity),
                updatePayload = CloudClient.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteClient(userId: String, companyId: String, clientLocalId: Long): Result<Unit> {
        val docId = CloudDocIds.clientDocId(clientLocalId)
        val path = "companies/$companyId/clients/$docId"
        return try {
            requireUserId(userId)
            clientsCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertPriceBookItem(userId: String, companyId: String, entity: PriceBookItemEntity): Result<Unit> {
        val docId = CloudDocIds.priceBookDocId(entity.lowes_item_number)
        val path = "companies/$companyId/price_book/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = companyPriceBookCol(companyId).document(docId)
            val existing = runCatching { docRef.get().await() }.getOrNull()
            val includeCreatedAt = existing == null || !existing.exists() || !existing.contains("createdAt")
            val normalizedEntity = if (entity.lowes_item_number == docId) entity else entity.copy(lowes_item_number = docId)
            val payload = CloudCompanyPriceBookItem.mergeMap(
                companyId = companyId,
                updatedByUid = uid,
                entity = normalizedEntity,
                includeCreatedAt = includeCreatedAt
            )
            docRef.set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Batch-writes Price Book items directly to `companies/{companyId}/price_book/{lowes_item_number}`
     * with `SetOptions.merge()`, preserving leading zeros and existing `createdAt` timestamps.
     * Returns the exact count of documents written to Firestore.
     */
    suspend fun upsertPriceBookItemsBatch(
        userId: String,
        companyId: String,
        entities: List<PriceBookItemEntity>
    ): Result<Int> {
        if (entities.isEmpty()) return Result.success(0)
        val collectionPath = "companies/$companyId/price_book"
        return try {
            val uid = requireUserId(userId)
            val col = companyPriceBookCol(companyId)

            // Snapshot existing docs with `createdAt` in a single read so updates preserve createdAt
            val existingWithCreatedAt = runCatching {
                col.get().await().documents
                    .filter { it.contains("createdAt") }
                    .map { it.id }
                    .toSet()
            }.getOrDefault(emptySet())

            val dedupedByDocId = LinkedHashMap<String, PriceBookItemEntity>()
            entities.forEach { entity ->
                val docId = CloudDocIds.priceBookDocId(entity.lowes_item_number)
                val normalizedEntity = if (entity.lowes_item_number == docId) entity else entity.copy(lowes_item_number = docId)
                dedupedByDocId[docId] = normalizedEntity
            }

            var writtenCount = 0
            // Firestore batches support up to 500 writes; chunk at 400 for safety headroom
            dedupedByDocId.entries.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (docId, entity) ->
                    val includeCreatedAt = docId !in existingWithCreatedAt
                    val payload = CloudCompanyPriceBookItem.mergeMap(
                        companyId = companyId,
                        updatedByUid = uid,
                        entity = entity,
                        includeCreatedAt = includeCreatedAt
                    )
                    batch.set(col.document(docId), payload, SetOptions.merge())
                }
                batch.commit().await()
                writtenCount += chunk.size
            }
            Result.success(writtenCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, collectionPath)
            Result.failure(e)
        }
    }

    suspend fun deletePriceBookItem(userId: String, companyId: String, lowesItemNumber: String): Result<Unit> {
        val docId = CloudDocIds.priceBookDocId(lowesItemNumber)
        val path = "companies/$companyId/price_book/$docId"
        return try {
            requireUserId(userId)
            companyPriceBookCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically checks and increments the company's shared daily batch price refresh counter in Firestore
     * (capped at 15 refreshes per companyId per UTC day in both this transaction and firestore.rules).
     */
    suspend fun consumeCompanyBatchRefreshQuota(
        userId: String,
        companyId: String,
        maxPerDay: Int = DAILY_BATCH_REFRESH_LIMIT
    ): Result<BatchRefreshQuotaResult> {
        val dateKey = CloudDocIds.todayUtcDateKey()
        val docId = CloudDocIds.batchRefreshRateLimitDocId(dateKey)
        val path = "companies/$companyId/rateLimits/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = rateLimitsCol(companyId).document(docId)
            val outcome = db.runTransaction { transaction ->
                val snap = transaction.get(docRef)
                if (!snap.exists()) {
                    transaction.set(docRef, CloudCompanyRateLimit.createMap(companyId, uid, dateKey))
                    BatchRefreshQuotaResult.Allowed(usedToday = 1, dailyLimit = maxPerDay)
                } else {
                    val current = (snap.getLong("batchRefreshCount") ?: 0L).toInt().coerceAtLeast(0)
                    if (current >= maxPerDay) {
                        BatchRefreshQuotaResult.LimitReached(usedToday = current, dailyLimit = maxPerDay)
                    } else {
                        val nextCount = current + 1
                        transaction.update(docRef, CloudCompanyRateLimit.incrementMap(uid, nextCount))
                        BatchRefreshQuotaResult.Allowed(usedToday = nextCount, dailyLimit = maxPerDay)
                    }
                }
            }.await()
            Result.success(outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertTemplate(userId: String, companyId: String, entity: EstimateTemplateEntity): Result<Unit> {
        val docId = CloudDocIds.templateDocId(entity.id)
        val path = "companies/$companyId/templates/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = templatesCol(companyId).document(docId),
                createPayload = CloudTemplate.createMap(companyId, uid, entity),
                updatePayload = CloudTemplate.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertTemplateItem(userId: String, companyId: String, entity: EstimateTemplateItemEntity): Result<Unit> {
        val docId = CloudDocIds.templateItemDocId(entity.id)
        val path = "companies/$companyId/templates/${CloudDocIds.templateDocId(entity.templateId)}/items/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = templateItemsCol(companyId, entity.templateId).document(docId),
                createPayload = CloudTemplateItem.createMap(companyId, uid, entity),
                updatePayload = CloudTemplateItem.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTemplate(userId: String, companyId: String, templateLocalId: Long): Result<Unit> {
        val docId = CloudDocIds.templateDocId(templateLocalId)
        val path = "companies/$companyId/templates/$docId"
        return try {
            requireUserId(userId)
            val childDocs = templateItemsCol(companyId, templateLocalId).get().await().documents
            childDocs.forEach { it.reference.delete().await() }
            templatesCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTemplateItem(
        userId: String,
        companyId: String,
        templateLocalId: Long,
        itemLocalId: Long
    ): Result<Unit> {
        val docId = CloudDocIds.templateItemDocId(itemLocalId)
        val path = "companies/$companyId/templates/${CloudDocIds.templateDocId(templateLocalId)}/items/$docId"
        return try {
            requireUserId(userId)
            templateItemsCol(companyId, templateLocalId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertReceipt(userId: String, companyId: String, entity: JobReceiptEntity): Result<Unit> {
        val docId = CloudDocIds.receiptDocId(entity.id)
        val path = "companies/$companyId/receipts/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = receiptsCol(companyId).document(docId),
                createPayload = CloudJobReceipt.createMap(companyId, uid, entity),
                updatePayload = CloudJobReceipt.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeLaborEntries(userId: String, companyId: String): Flow<List<CloudLaborEntry>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/laborEntries"
        emitAll(
            laborEntriesCol(companyId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudLaborEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    /** The latest clock-in page records (admins only), newest first. Limited because every one read is billed. */
    fun observeClockPunches(companyId: String): Flow<List<CloudClockPunch>> =
        companyDoc(companyId).collection("clockPunches")
            .orderBy("atMs", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(CloudClockPunch.LIMIT.toLong())
            .snapshots()
            .map { it.toObjects(CloudClockPunch::class.java) }

    /** Every clock-in page record there is, for a backup. Null when they can't be reached. */
    suspend fun fetchAllClockPunches(companyId: String): List<CloudClockPunch>? = kotlinx.coroutines.withTimeoutOrNull(30_000L) {
        try {
            companyDoc(companyId).collection("clockPunches").get(Source.SERVER).await().toObjects(CloudClockPunch::class.java)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun upsertLaborEntry(userId: String, companyId: String, entity: LaborEntryEntity): Result<Unit> {
        val docId = CloudDocIds.laborEntryDocId(entity.id)
        val path = "companies/$companyId/laborEntries/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = laborEntriesCol(companyId).document(docId),
                createPayload = CloudLaborEntry.createMap(companyId, uid, entity),
                updatePayload = CloudLaborEntry.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLaborEntry(userId: String, companyId: String, localId: Long): Result<Unit> {
        val docId = CloudDocIds.laborEntryDocId(localId)
        val path = "companies/$companyId/laborEntries/$docId"
        return try {
            requireUserId(userId)
            laborEntriesCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Calendar events (all members) ---

    fun observeCalendarEvents(userId: String, companyId: String): Flow<List<CloudCalendarEvent>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/calendarEvents"
        emitAll(
            calendarEventsCol(companyId)
                .snapshots()
                .map { snap -> snap.toObjects(CloudCalendarEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun upsertCalendarEvent(userId: String, companyId: String, entity: CalendarEventEntity): Result<Unit> {
        val docId = CloudDocIds.calendarEventDocId(entity.id)
        val path = "companies/$companyId/calendarEvents/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = calendarEventsCol(companyId).document(docId),
                createPayload = CloudCalendarEvent.createMap(companyId, uid, entity),
                updatePayload = CloudCalendarEvent.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCalendarEvent(userId: String, companyId: String, localId: Long): Result<Unit> {
        val docId = CloudDocIds.calendarEventDocId(localId)
        val path = "companies/$companyId/calendarEvents/$docId"
        return try {
            requireUserId(userId)
            calendarEventsCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Invoices & billing (admin-only collections) ---

    fun observeInvoices(userId: String, companyId: String): Flow<List<CloudInvoice>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/invoices"
        emitAll(
            invoicesCol(companyId)
                .snapshots()
                .map { snap -> snap.toObjects(CloudInvoice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun upsertInvoice(userId: String, companyId: String, entity: InvoiceEntity): Result<Unit> {
        val docId = CloudDocIds.invoiceDocId(entity.id)
        val path = "companies/$companyId/invoices/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = invoicesCol(companyId).document(docId),
                createPayload = CloudInvoice.createMap(companyId, uid, entity),
                updatePayload = CloudInvoice.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteInvoice(userId: String, companyId: String, localId: Long): Result<Unit> {
        val docId = CloudDocIds.invoiceDocId(localId)
        val path = "companies/$companyId/invoices/$docId"
        return try {
            requireUserId(userId)
            invoicesCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeBilling(userId: String, companyId: String): Flow<List<CloudBilling>> = flow {
        val uid = requireUserId(userId)
        val path = "companies/$companyId/billing"
        emitAll(
            billingCol(companyId)
                .snapshots()
                .map { snap -> snap.toObjects(CloudBilling::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    private suspend fun upsertBillingDoc(companyId: String, docId: String, payload: Map<String, Any>): Result<Unit> {
        val path = "companies/$companyId/billing/$docId"
        return try {
            upsertPreservingCreatedAt(
                docRef = billingCol(companyId).document(docId),
                createPayload = payload + mapOf("createdAt" to FieldValue.serverTimestamp()),
                updatePayload = payload
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertJobBilling(userId: String, companyId: String, estimateId: Long, timeAndMaterials: Boolean, closedOut: Boolean, lockedRates: String, updatedAtMs: Long): Result<Unit> =
        runCatching { requireUserId(userId) }.fold(
            onSuccess = { uid ->
                val docId = CloudDocIds.jobBillingDocId(estimateId)
                val payload = CloudBilling.jobMap(companyId, uid, estimateId, timeAndMaterials, closedOut, lockedRates, updatedAtMs)
                val isNew = runCatching { !billingCol(companyId).document(docId).get().await().exists() }.getOrDefault(false)
                // The published rules only take lockedRates on an update, so a new doc is made without it first
                val created = if (isNew) upsertBillingDoc(companyId, docId, payload - "lockedRates") else Result.success(Unit)
                if (created.isSuccess) upsertBillingDoc(companyId, docId, payload) else created
            },
            onFailure = { Result.failure(it) }
        )

    suspend fun upsertBillingSettings(userId: String, companyId: String, crewCostPerHour: Double, updatedAtMs: Long): Result<Unit> =
        runCatching { requireUserId(userId) }.fold(
            onSuccess = { uid ->
                upsertBillingDoc(
                    companyId,
                    CloudDocIds.BILLING_SETTINGS_DOC_ID,
                    CloudBilling.settingsMap(companyId, uid, crewCostPerHour, updatedAtMs)
                )
            },
            onFailure = { Result.failure(it) }
        )

    suspend fun deleteReceipt(userId: String, companyId: String, receiptLocalId: Long): Result<Unit> {
        val docId = CloudDocIds.receiptDocId(receiptLocalId)
        val path = "companies/$companyId/receipts/$docId"
        return try {
            requireUserId(userId)
            receiptsCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertChangeOrder(
        userId: String,
        companyId: String,
        entity: ChangeOrderEntity
    ): Result<Unit> {
        val docId = CloudDocIds.changeOrderDocId(entity.id)
        val path = "companies/$companyId/changeOrders/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = changeOrdersCol(companyId).document(docId),
                createPayload = CloudChangeOrder.createMap(companyId, uid, entity),
                updatePayload = CloudChangeOrder.updateMap(uid, entity)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteChangeOrder(
        userId: String,
        companyId: String,
        changeOrderLocalId: Long
    ): Result<Unit> {
        val docId = CloudDocIds.changeOrderDocId(changeOrderLocalId)
        val path = "companies/$companyId/changeOrders/$docId"
        return try {
            requireUserId(userId)
            changeOrdersCol(companyId).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertJobPhoto(
        userId: String,
        companyId: String,
        entity: ProjectPhotoEntity
    ): Result<String> {
        val docId = CloudDocIds.jobPhotoDocId(entity.remotePhotoId, entity.id)
        val path = "companies/$companyId/jobPhotos/$docId"
        return try {
            val uid = requireUserId(userId)
            val res = upsertPreservingCreatedAt(
                docRef = jobPhotosCol(companyId).document(docId),
                createPayload = CloudJobPhoto.createMap(companyId, uid, docId, entity),
                updatePayload = CloudJobPhoto.updateMap(uid, entity)
            )
            if (res.isSuccess) Result.success(docId) else Result.failure(res.exceptionOrNull()!!)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteJobPhoto(
        userId: String,
        companyId: String,
        photoDocId: String
    ): Result<Unit> {
        val safeDocId = photoDocId.trim()
        if (safeDocId.isBlank()) return Result.success(Unit)
        val path = "companies/$companyId/jobPhotos/$safeDocId"
        return try {
            requireUserId(userId)
            jobPhotosCol(companyId).document(safeDocId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Publishes or updates an active field job under `/companies/{companyId}/jobs/{jobId}` with its
     * immutable `approved_scope` snapshot and Material Shopping List (including approved Change Order items).
     */
    suspend fun upsertActiveCompanyJob(
        userId: String,
        companyId: String,
        estimate: EstimateEntity,
        snapshot: ApprovedScopeSnapshot,
        currentLineItems: List<EstimateLineItemEntity> = emptyList(),
        priceBook: List<PriceBookItemEntity> = emptyList(),
        approvedChangeOrders: List<ChangeOrderEntity> = emptyList()
    ): Result<Unit> {
        val docId = CloudDocIds.activeJobDocId(estimate.id)
        val path = "companies/$companyId/jobs/$docId"
        return try {
            val uid = requireUserId(userId)
            upsertPreservingCreatedAt(
                docRef = jobsCol(companyId).document(docId),
                createPayload = CloudActiveJob.createMap(
                    companyId = companyId,
                    updatedByUid = uid,
                    entity = estimate,
                    snapshot = snapshot,
                    currentLineItems = currentLineItems,
                    priceBook = priceBook,
                    approvedChangeOrders = approvedChangeOrders
                ),
                updatePayload = CloudActiveJob.updateMap(
                    updatedByUid = uid,
                    entity = estimate,
                    snapshot = snapshot,
                    currentLineItems = currentLineItems,
                    priceBook = priceBook,
                    approvedChangeOrders = approvedChangeOrders
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
