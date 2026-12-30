package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.ConstructionCategories
import com.example.data.GlobalSettings
import com.example.data.LaborEntryEntity
import com.example.data.PriceBookItemEntity
import com.example.data.ProjectPhotoEntity
import com.example.domain.ChangeOrderCalculation
import com.example.domain.ChangeOrderCalculator
import com.example.domain.ChangeOrderClock
import com.example.domain.EstimateCalculator
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.JobPhotoCompressor
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.math.BigDecimal

/**
 * Mid-Job Change Orders card displayed inside Won / In Progress active jobs (and read-only on
 * Completed jobs that have change orders).
 *
 * Role-based workflow:
 * - Crew Member (`!isAdmin`): submits Change Order Requests (title, field reason, optional site
 *   photos, optional unpriced material notes) in `Pending Approval` status; sees approved/pending
 *   scope without pricing, labor rates, P&L, approval toggles, or delete buttons.
 * - Admin (`isAdmin`): reviews crew requests, adjusts items/pricing/labor, approves & executes
 *   change orders into the Revised Contract Total, Material Shopping List, and P&L, and confirms
 *   deletions via `DeleteConfirmationDialog`.
 */
/** Everyone's punches, so a change order can show the hours clocked onto it. */
val LocalLaborEntries = compositionLocalOf<List<LaborEntryEntity>> { emptyList() }

@Composable
fun ChangeOrdersCard(
    estimateId: Long,
    summary: JobChangeOrdersSummary,
    settings: GlobalSettings,
    priceBook: List<PriceBookItemEntity>,
    isAdmin: Boolean,
    allowCreateAndEdit: Boolean,
    testTagPrefix: String,
    onCreateChangeOrder: (
        title: String,
        reasonNote: String,
        items: List<ChangeOrderItem>,
        status: ChangeOrderStatus,
        photoIds: List<String>
    ) -> Unit,
    onUpdateChangeOrder: (
        ChangeOrderEntity,
        title: String,
        reasonNote: String,
        items: List<ChangeOrderItem>,
        status: ChangeOrderStatus,
        photoIds: List<String>
    ) -> Unit,
    onToggleStatus: (ChangeOrderEntity, ChangeOrderStatus) -> Unit,
    onDeleteChangeOrder: (ChangeOrderEntity) -> Unit,
    jobPhotos: List<ProjectPhotoEntity> = emptyList(),
    currentUserId: String = "",
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)? = null,
    onRequestAddJobPhoto: (() -> Unit)? = null,
    focusedChangeOrderId: Long? = null,
    onFocusedChangeOrderHandled: () -> Unit = {},
    crewCostPerHour: Double = 0.0,
    modifier: Modifier = Modifier
) {
    val darkTheme = isSystemInDarkTheme()
    val approvedBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val approvedFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val approvedAccent = if (darkTheme) ProfitGreenBright else ProfitGreen

    val labor = LocalLaborEntries.current
    fun clockedHours(co: ChangeOrderEntity) = ChangeOrderClock.hours(co, labor, System.currentTimeMillis())
    fun itemsWithClockedLabor(co: ChangeOrderEntity) =
        if (co.isPendingApproval) ChangeOrderClock.withClockedLabor(co.parsedItems(), clockedHours(co)) else co.parsedItems()

    val photosById = remember(jobPhotos) { jobPhotos.associateBy { it.stablePhotoKey() } }

    var showCreateDialog by remember(estimateId) { mutableStateOf(false) }
    var editingChangeOrder by remember(estimateId) { mutableStateOf<ChangeOrderEntity?>(null) }
    var deletingChangeOrder by remember(estimateId) { mutableStateOf<ChangeOrderEntity?>(null) }

    LaunchedEffect(focusedChangeOrderId, summary.calculations, isAdmin) {
        if (isAdmin && focusedChangeOrderId != null) {
            val match = summary.calculations
                .firstOrNull { it.changeOrder.id == focusedChangeOrderId }
                ?.changeOrder
            if (match != null) {
                editingChangeOrder = match
                onFocusedChangeOrderHandled()
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (summary.hasApprovedChangeOrders) {
                approvedAccent.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_change_orders_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.PostAdd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isAdmin) {
                                stringResource(R.string.change_orders_title)
                            } else {
                                "Change Orders & Requests"
                            },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.ChangeOrders)
                        }
                        Text(
                            text = if (isAdmin) {
                                stringResource(R.string.change_orders_subtitle)
                            } else {
                                "Submit extra field work with notes & photos for admin review"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Status pills + Add / Request CTA button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (summary.approvedCount > 0) {
                        Surface(
                            color = approvedBg,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${summary.approvedCount} Approved",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = approvedFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (summary.pendingCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (isAdmin) {
                                    "${summary.pendingCount} Pending Review"
                                } else {
                                    "${summary.pendingCount} Pending"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (summary.totalCount == 0) {
                        Text(
                            text = if (isAdmin) "0 change orders" else "0 requests",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (allowCreateAndEdit) {
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { showCreateDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${testTagPrefix}_add_change_order_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isAdmin) {
                                stringResource(R.string.change_orders_add_cta)
                            } else {
                                "Request CO"
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Admin-Only Revised Contract Total Summary Banner (hidden from Crew Members)
            if (isAdmin && summary.hasChangeOrders) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_revised_contract_banner")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ContractSummaryLine(
                            label = stringResource(R.string.change_orders_original_bid),
                            value = EstimateCalculator.formatCurrency(summary.originalBidTotal),
                            valueColor = MaterialTheme.colorScheme.onSurface
                        )
                        ContractSummaryLine(
                            label = "${stringResource(R.string.change_orders_approved_label)} (${summary.approvedCount})",
                            value = "+${EstimateCalculator.formatCurrency(summary.approvedGrandTotalDelta)}",
                            valueColor = if (summary.hasApprovedChangeOrders) approvedAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.change_orders_revised_total),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = EstimateCalculator.formatCurrency(summary.revisedContractTotal),
                                style = MonoNumberLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (summary.pendingCount > 0) {
                            val pendingText = if (summary.pendingGrandTotalDelta > BigDecimal.ZERO) {
                                "${summary.pendingCount} pending request(s) totaling +${EstimateCalculator.formatCurrency(summary.pendingGrandTotalDelta)} — review & approve to roll into contract total & shopping list."
                            } else {
                                "${summary.pendingCount} pending crew request(s) awaiting admin pricing & approval."
                            }
                            Text(
                                text = pendingText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (summary.calculations.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isAdmin) {
                            stringResource(R.string.change_orders_empty)
                        } else {
                            "Need extra work approved mid-job? Tap Request CO to submit field details and site photos for admin review."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    summary.calculations.forEach { coCalc ->
                        val attachedPhotos = remember(coCalc.changeOrder.photoIdsJson, photosById) {
                            coCalc.changeOrder.photoIds().mapNotNull { photosById[it] }
                        }
                        val canCrewEditOwnPending = !isAdmin &&
                            allowCreateAndEdit &&
                            coCalc.changeOrder.isPendingApproval &&
                            (coCalc.changeOrder.createdByUid.isBlank() ||
                                coCalc.changeOrder.createdByUid == currentUserId)

                        ChangeOrderRowCard(
                            coCalc = coCalc,
                            clockedHours = clockedHours(coCalc.changeOrder),
                            crewCostPerHour = crewCostPerHour,
                            attachedPhotos = attachedPhotos,
                            isAdmin = isAdmin,
                            allowAdminEdit = isAdmin && allowCreateAndEdit,
                            allowCrewEdit = canCrewEditOwnPending,
                            approvedBg = approvedBg,
                            approvedFg = approvedFg,
                            approvedAccent = approvedAccent,
                            onOpenPhoto = onOpenPhoto,
                            onToggleStatus = { targetStatus ->
                                onToggleStatus(coCalc.changeOrder, targetStatus)
                            },
                            onEdit = { editingChangeOrder = coCalc.changeOrder },
                            onDelete = { deletingChangeOrder = coCalc.changeOrder }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        val nextNum = remember(summary.calculations) {
            ChangeOrderCalculator.nextCoNumber(summary.calculations.map { it.changeOrder })
        }
        if (isAdmin) {
            ChangeOrderEditorDialog(
                coNumber = nextNum,
                initialTitle = "",
                initialReasonNote = "",
                initialStatus = ChangeOrderStatus.PENDING_APPROVAL,
                initialItems = emptyList(),
                initialPhotoIds = emptyList(),
                isEditing = false,
                settings = settings,
                priceBook = priceBook,
                jobPhotos = jobPhotos,
                onOpenPhoto = onOpenPhoto,
                onRequestAddJobPhoto = onRequestAddJobPhoto,
                onDismiss = { showCreateDialog = false },
                onSave = { title, reason, items, status, photoIds ->
                    onCreateChangeOrder(title, reason, items, status, photoIds)
                    showCreateDialog = false
                }
            )
        } else {
            ChangeOrderRequestDialog(
                coNumber = nextNum,
                initialTitle = "",
                initialReasonNote = "",
                initialItems = emptyList(),
                initialPhotoIds = emptyList(),
                isEditing = false,
                jobPhotos = jobPhotos,
                onOpenPhoto = onOpenPhoto,
                onRequestAddJobPhoto = onRequestAddJobPhoto,
                onDismiss = { showCreateDialog = false },
                onSubmit = { title, reason, items, photoIds ->
                    onCreateChangeOrder(
                        title,
                        reason,
                        items,
                        ChangeOrderStatus.PENDING_APPROVAL,
                        photoIds
                    )
                    showCreateDialog = false
                }
            )
        }
    }

    editingChangeOrder?.let { target ->
        if (isAdmin) {
            ChangeOrderEditorDialog(
                coNumber = target.coNumber,
                initialTitle = target.title,
                initialReasonNote = target.reasonNote,
                initialStatus = target.statusEnum(),
                initialItems = itemsWithClockedLabor(target),
                initialPhotoIds = target.photoIds(),
                isEditing = true,
                submittedBy = target.createdBy,
                submittedAtMs = target.createdAt,
                settings = settings,
                priceBook = priceBook,
                jobPhotos = jobPhotos,
                onOpenPhoto = onOpenPhoto,
                onRequestAddJobPhoto = onRequestAddJobPhoto,
                onDismiss = { editingChangeOrder = null },
                onSave = { title, reason, items, status, photoIds ->
                    onUpdateChangeOrder(target, title, reason, items, status, photoIds)
                    editingChangeOrder = null
                }
            )
        } else {
            ChangeOrderRequestDialog(
                coNumber = target.coNumber,
                initialTitle = target.title,
                initialReasonNote = target.reasonNote,
                initialItems = itemsWithClockedLabor(target),
                initialPhotoIds = target.photoIds(),
                isEditing = true,
                jobPhotos = jobPhotos,
                onOpenPhoto = onOpenPhoto,
                onRequestAddJobPhoto = onRequestAddJobPhoto,
                onDismiss = { editingChangeOrder = null },
                onSubmit = { title, reason, items, photoIds ->
                    onUpdateChangeOrder(
                        target,
                        title,
                        reason,
                        items,
                        ChangeOrderStatus.PENDING_APPROVAL,
                        photoIds
                    )
                    editingChangeOrder = null
                }
            )
        }
    }

    // Admin-only explicit delete confirmation displaying exact CO number + title
    if (isAdmin) {
        deletingChangeOrder?.let { target ->
            DeleteConfirmationDialog(
                entityLabel = "Change Order",
                itemName = "${target.coNumber}: ${target.title}",
                consequenceDetail = "If approved, its items will also be removed from the Material Shopping List, Revised Contract Total, and P&L.",
                testTagPrefix = "delete_co_${target.id}",
                onConfirm = {
                    onDeleteChangeOrder(target)
                    deletingChangeOrder = null
                },
                onDismiss = { deletingChangeOrder = null }
            )
        }
    }
}

@Composable
private fun ContractSummaryLine(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
            color = valueColor
        )
    }
}

@Composable
private fun ChangeOrderRowCard(
    coCalc: ChangeOrderCalculation,
    clockedHours: Double,
    crewCostPerHour: Double,
    attachedPhotos: List<ProjectPhotoEntity>,
    isAdmin: Boolean,
    allowAdminEdit: Boolean,
    allowCrewEdit: Boolean,
    approvedBg: Color,
    approvedFg: Color,
    approvedAccent: Color,
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)?,
    onToggleStatus: (ChangeOrderStatus) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val co = coCalc.changeOrder
    val isApproved = coCalc.isApproved
    val createdTime = remember(co.createdAt) { formatFieldTimestamp(co.createdAt) }
    val creatorMeta = listOfNotNull(
        co.createdBy.trim().takeIf { it.isNotEmpty() }?.let { "Submitted by $it" },
        createdTime.takeIf { it.isNotEmpty() }
    ).joinToString(" • ")

    Surface(
        color = if (isApproved) approvedBg.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = if (isApproved) approvedAccent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("change_order_row_${co.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (isApproved) approvedBg else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = co.coNumber,
                            style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isApproved) approvedFg else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = co.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (creatorMeta.isNotBlank()) {
                            Text(
                                text = creatorMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (isAdmin) {
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        if (coCalc.itemCount > 0) {
                            Text(
                                text = "+${EstimateCalculator.formatCurrency(coCalc.grandTotal)}",
                                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isApproved) approvedAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${coCalc.itemCount} item(s) • ${EstimateCalculator.formatDecimal(coCalc.laborHours)} hrs",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "Needs Pricing",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (clockedHours > 0.0) {
                Text(
                    text = "${EstimateCalculator.formatDecimal(clockedHours)} hrs clocked on this change order",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.testTag("change_order_clocked_${co.id}")
                )
            }

            if (co.reasonNote.isNotBlank()) {
                Text(
                    text = co.reasonNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Attached Site Photos thumbnail strip (visible to both crew & admin)
            if (attachedPhotos.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(attachedPhotos, key = { it.stablePhotoKey() }) { photo ->
                        val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
                            JobPhotoCompressor.resolveImageModel(photo)
                        }
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                .then(
                                    if (onOpenPhoto != null) {
                                        Modifier.clickable { onOpenPhoto(photo) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("co_attached_photo_${co.id}_${photo.stablePhotoKey()}")
                        ) {
                            AsyncImage(
                                model = imageModel,
                                contentDescription = photo.caption.ifBlank { "Change order photo" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            // Compact itemized preview (no internal pricing/markup clutter)
            if (coCalc.items.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    coCalc.items.take(4).forEach { item ->
                        Text(
                            text = "• ${EstimateCalculator.formatDecimal(item.qty)} ${item.unit} ${item.itemName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (coCalc.items.size > 4) {
                        Text(
                            text = "+${coCalc.items.size - 4} more item(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Admin-only direct cost & profit preview (hidden from Crew Members)
            if (isAdmin && coCalc.calculation.subtotalBeforeTax > BigDecimal.ZERO) {
                val margin = com.example.domain.QuoteMargin.of(coCalc.calculation, crewCostPerHour)
                Text(
                    text = if (margin.knowsCost) "Only admins see this: price ${EstimateCalculator.formatCurrency(margin.price)} • cost ${EstimateCalculator.formatCurrency(margin.cost)} • profit ${EstimateCalculator.formatCurrency(margin.profit)} (${margin.pct}% margin)"
                    else "Only admins see this: price ${EstimateCalculator.formatCurrency(margin.price)}. Save what a worker costs you on the P&L tab to see the profit.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            if (isAdmin) {
                // Admin controls: Review & Approve (or toggle Approved <-> Pending) + Edit + Delete
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (co.isPendingApproval) {
                        // Pending request: direct "Review & Approve" CTA if unpriced or needing review,
                        // plus quick-approve when already priced.
                        FilledTonalButton(
                            onClick = {
                                if (coCalc.itemCount == 0) {
                                    onEdit()
                                } else {
                                    onToggleStatus(ChangeOrderStatus.APPROVED)
                                }
                            },
                            enabled = allowAdminEdit,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("co_status_toggle_${co.id}")
                        ) {
                            Icon(
                                imageVector = if (coCalc.itemCount == 0) Icons.Default.RateReview else Icons.Default.PendingActions,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (coCalc.itemCount == 0) {
                                    "Review & Price"
                                } else {
                                    "Pending • Tap to Approve"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { onToggleStatus(ChangeOrderStatus.PENDING_APPROVAL) },
                            enabled = allowAdminEdit,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (co.isDeclined) MaterialTheme.colorScheme.errorContainer else approvedBg,
                                contentColor = if (co.isDeclined) MaterialTheme.colorScheme.onErrorContainer else approvedFg
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("co_status_toggle_${co.id}")
                        ) {
                            Icon(
                                imageVector = if (co.isDeclined) Icons.Default.Close else Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (co.isDeclined) "Declined • Tap to Set Pending" else "Approved • Tap to Set Pending",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (allowAdminEdit) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("co_edit_button_${co.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Review & edit ${co.coNumber}",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("co_delete_button_${co.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete ${co.coNumber}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (co.isPendingApproval) {
                    OutlinedButton(
                        onClick = { onToggleStatus(ChangeOrderStatus.DECLINED) },
                        enabled = allowAdminEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("co_decline_${co.id}")
                    ) {
                        Text("Say no to this one")
                    }
                }
            } else {
                // Crew view: read-only status pill + optional Edit Request for their own pending submission
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isApproved) approvedBg else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("co_crew_status_pill_${co.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isApproved) Icons.Default.CheckCircle else if (co.isDeclined) Icons.Default.Close else Icons.Default.PendingActions,
                                contentDescription = null,
                                tint = if (isApproved) approvedFg else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (isApproved) "Approved • Active Scope" else if (co.isDeclined) "Office said no" else "Pending Admin Review",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isApproved) approvedFg else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    if (allowCrewEdit) {
                        TextButton(
                            onClick = onEdit,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("co_crew_edit_button_${co.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Edit Request")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Crew-focused Change Order Request modal (`role === 'member'`):
 * Captures title, field description/reason, optional attached site photos, and optional
 * unpriced material/scope notes. Strictly submits in `Pending Approval` status with no pricing,
 * labor rates, or approval toggles exposed.
 */
@Composable
fun ChangeOrderRequestDialog(
    coNumber: String,
    initialTitle: String,
    initialReasonNote: String,
    initialItems: List<ChangeOrderItem>,
    initialPhotoIds: List<String>,
    isEditing: Boolean,
    jobPhotos: List<ProjectPhotoEntity>,
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)?,
    onRequestAddJobPhoto: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSubmit: (title: String, reasonNote: String, items: List<ChangeOrderItem>, photoIds: List<String>) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var reasonNote by remember { mutableStateOf(initialReasonNote) }
    val selectedPhotoIds = remember { mutableStateListOf<String>().apply { addAll(initialPhotoIds) } }
    val suggestedItems = remember { mutableStateListOf<ChangeOrderItem>().apply { addAll(initialItems) } }
    var showAddScopeNoteItem by remember { mutableStateOf(false) }

    val canSubmit = title.trim().isNotBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = tallestDialog())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("change_order_request_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = coNumber,
                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = if (isEditing) "Edit CO Request" else "Request Change Order",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close dialog")
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PendingActions,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Submits as Pending Approval. Your Admin will review, price, and approve before it changes the contract.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Request Title *") },
                        placeholder = { Text("e.g., Replace rotted deck ledger board") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("co_request_title_input")
                    )

                    OutlinedTextField(
                        value = reasonNote,
                        onValueChange = { reasonNote = it },
                        label = { Text("Description / Field Reason") },
                        placeholder = { Text("Describe what was discovered onsite or what the homeowner requested…") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("co_request_reason_input")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Optional Site Photos attachment picker
                    ChangeOrderPhotoSelectorSection(
                        jobPhotos = jobPhotos,
                        selectedPhotoIds = selectedPhotoIds,
                        onTogglePhoto = { photoId ->
                            if (photoId in selectedPhotoIds) {
                                selectedPhotoIds.remove(photoId)
                            } else if (selectedPhotoIds.size < 12) {
                                selectedPhotoIds.add(photoId)
                            }
                        },
                        onOpenPhoto = onOpenPhoto,
                        onRequestAddJobPhoto = onRequestAddJobPhoto
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Optional Unpriced Materials / Scope Notes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Suggested Materials (Optional)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        OutlinedButton(
                            onClick = { showAddScopeNoteItem = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("co_request_add_material_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Material")
                        }
                    }

                    if (suggestedItems.isEmpty()) {
                        Text(
                            text = "Optional — list materials & quantities needed so your Admin can price faster.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            suggestedItems.forEachIndexed { idx, item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.itemName,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${EstimateCalculator.formatDecimal(item.qty)} ${item.unit} • ${item.category}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { suggestedItems.removeAt(idx) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Remove suggested material",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onSubmit(
                                title.trim(),
                                reasonNote.trim(),
                                suggestedItems.toList(),
                                selectedPhotoIds.toList()
                            )
                        },
                        enabled = canSubmit,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("co_request_submit_button")
                    ) {
                        Text(if (isEditing) "Update Request" else "Submit Request")
                    }
                }
            }
        }
    }

    if (showAddScopeNoteItem) {
        CrewSuggestedMaterialDialog(
            onDismiss = { showAddScopeNoteItem = false },
            onAdd = { item ->
                suggestedItems.add(item)
                showAddScopeNoteItem = false
            }
        )
    }
}

@Composable
private fun CrewSuggestedMaterialDialog(
    onDismiss: () -> Unit,
    onAdd: (ChangeOrderItem) -> Unit
) {
    var itemName by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("ea") }
    var category by remember { mutableStateOf(ConstructionCategories.ALL.firstOrNull() ?: "General") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Suggested Material") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("Material / Work Description *") },
                    placeholder = { Text("e.g., 2x10x12 Pressure Treated Ledger") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = itemName.trim()
                    if (clean.isNotBlank()) {
                        onAdd(
                            ChangeOrderItem(
                                category = category.trim().ifBlank { "General" },
                                itemName = clean,
                                qty = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01),
                                unit = unit.trim().ifBlank { "ea" },
                                wastePct = 0.0,
                                unitMaterialCost = 0.0,
                                laborHours = 0.0
                            )
                        )
                    }
                },
                enabled = itemName.trim().isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Full-featured Admin Change Order creation, review, pricing, and approval dialog.
 * Supports Price Book lookup, custom item entry, inline editing of existing items' qty/cost/labor,
 * viewing/attaching site photos, and direct "Approve & Execute" into contract totals & P&L.
 */
@Composable
fun ChangeOrderEditorDialog(
    coNumber: String,
    initialTitle: String,
    initialReasonNote: String,
    initialStatus: ChangeOrderStatus,
    initialItems: List<ChangeOrderItem>,
    initialPhotoIds: List<String>,
    isEditing: Boolean,
    settings: GlobalSettings,
    priceBook: List<PriceBookItemEntity>,
    jobPhotos: List<ProjectPhotoEntity>,
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)?,
    onRequestAddJobPhoto: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        reasonNote: String,
        items: List<ChangeOrderItem>,
        status: ChangeOrderStatus,
        photoIds: List<String>
    ) -> Unit,
    submittedBy: String = "",
    submittedAtMs: Long? = null
) {
    var title by remember { mutableStateOf(initialTitle) }
    var reasonNote by remember { mutableStateOf(initialReasonNote) }
    var status by remember { mutableStateOf(initialStatus) }
    val items = remember { mutableStateListOf<ChangeOrderItem>().apply { addAll(initialItems) } }
    val selectedPhotoIds = remember { mutableStateListOf<String>().apply { addAll(initialPhotoIds) } }

    var showPriceBookPicker by remember { mutableStateOf(false) }
    var showCustomItemDialog by remember { mutableStateOf(false) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }

    val liveCalc = remember(items.toList(), settings) {
        ChangeOrderCalculator.calculateItems(items.toList(), settings)
    }
    val canApprove = title.trim().isNotBlank() && items.isNotEmpty()
    val canSave = title.trim().isNotBlank() && (status != ChangeOrderStatus.APPROVED || items.isNotEmpty())

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = tallestDialog())
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("change_order_editor_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = coNumber,
                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = if (isEditing) "Review & Edit CO" else "New Change Order",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close dialog")
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isEditing && (submittedBy.isNotBlank() || submittedAtMs != null)) {
                        val submittedDateLabel = remember(submittedAtMs) {
                            submittedAtMs?.takeIf { it > 0L }?.let { ts ->
                                java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US).format(java.util.Date(ts))
                            }.orEmpty()
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("co_requester_attribution_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RateReview,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = buildString {
                                        append("Submitted by ")
                                        append(submittedBy.ifBlank { "Team Member" })
                                        if (submittedDateLabel.isNotBlank()) {
                                            append(" • ")
                                            append(submittedDateLabel)
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Change Order Title *") },
                        placeholder = { Text("e.g., Add recessed kitchen under-cabinet lighting") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("co_title_input")
                    )

                    OutlinedTextField(
                        value = reasonNote,
                        onValueChange = { reasonNote = it },
                        label = { Text("Reason / Field Note") },
                        placeholder = { Text("e.g., Client requested mid-job upgrade after framing inspection") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("co_reason_input")
                    )

                    // Attached Site Photos review & selector
                    ChangeOrderPhotoSelectorSection(
                        jobPhotos = jobPhotos,
                        selectedPhotoIds = selectedPhotoIds,
                        onTogglePhoto = { photoId ->
                            if (photoId in selectedPhotoIds) {
                                selectedPhotoIds.remove(photoId)
                            } else if (selectedPhotoIds.size < 12) {
                                selectedPhotoIds.add(photoId)
                            }
                        },
                        onOpenPhoto = onOpenPhoto,
                        onRequestAddJobPhoto = onRequestAddJobPhoto
                    )

                    // Status selector (Pending Approval vs. Approved)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Approval Status",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ChangeOrderStatus.entries.forEachIndexed { idx, opt ->
                                SegmentedButton(
                                    selected = status == opt,
                                    onClick = { status = opt },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = idx,
                                        count = ChangeOrderStatus.entries.size
                                    ),
                                    modifier = Modifier.testTag("co_dialog_status_${opt.wireValue}")
                                ) {
                                    Text(
                                        text = opt.shortLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (status == ChangeOrderStatus.APPROVED) {
                                "Approved: immediately adds items to Shopping List, Revised Contract Total & P&L."
                            } else if (status == ChangeOrderStatus.DECLINED) {
                                "Declined: stays on the job for the record and counts toward nothing."
                            } else {
                                "Pending Approval: visible as a proposed extra without altering the active job total."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Line Items header + Price Book / Custom Item buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Priced Items (${items.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = EstimateCalculator.formatCurrency(liveCalc.grandTotal),
                            style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { showPriceBookPicker = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("co_pick_pricebook_button")
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.change_orders_pick_price_book), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showCustomItemDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("co_add_custom_item_button")
                        ) {
                            Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.change_orders_add_custom_item), maxLines = 1)
                        }
                    }

                    if (items.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Add materials or labor from the shared Price Book or enter a custom item above. At least 1 priced item is required before approving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items.forEachIndexed { idx, item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.itemName,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${item.category} • ${EstimateCalculator.formatDecimal(item.qty)} ${item.unit} @ ${EstimateCalculator.formatCurrency(BigDecimal.valueOf(item.unitMaterialCost))} • ${EstimateCalculator.formatDecimal(item.laborHours)} hrs",
                                                style = MonoNumberSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { editingItemIndex = idx },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("co_edit_item_button_$idx")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Edit item pricing and labor",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(
                                                onClick = { items.removeAt(idx) },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove item",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (status == ChangeOrderStatus.PENDING_APPROVAL && items.isEmpty()) {
                        Text(
                            text = "Add at least one priced Price Book or custom item above to enable Approve & Execute.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (status == ChangeOrderStatus.PENDING_APPROVAL && canApprove) {
                        Button(
                            onClick = {
                                onSave(
                                    title.trim(),
                                    reasonNote.trim(),
                                    items.toList(),
                                    ChangeOrderStatus.APPROVED,
                                    selectedPhotoIds.toList()
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("co_approve_execute_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.change_orders_approve_and_execute))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.action_cancel))
                            }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(
                                onClick = {
                                    onSave(
                                        title.trim(),
                                        reasonNote.trim(),
                                        items.toList(),
                                        ChangeOrderStatus.PENDING_APPROVAL,
                                        selectedPhotoIds.toList()
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("co_save_pending_button")
                            ) {
                                Text("Save Pending")
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.action_cancel))
                            }
                            Spacer(Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    onSave(
                                        title.trim(),
                                        reasonNote.trim(),
                                        items.toList(),
                                        status,
                                        selectedPhotoIds.toList()
                                    )
                                },
                                enabled = canSave,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("co_save_button")
                            ) {
                                Text(
                                    when {
                                        status == ChangeOrderStatus.APPROVED -> stringResource(R.string.change_orders_approve_and_execute)
                                        isEditing -> "Save $coNumber"
                                        else -> "Create $coNumber"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPriceBookPicker) {
        PriceBookPickerForChangeOrderDialog(
            priceBook = priceBook,
            onDismiss = { showPriceBookPicker = false },
            onSelectItem = { pbItem, qty ->
                items.add(ChangeOrderItem.fromPriceBook(pbItem, qty = qty))
                showPriceBookPicker = false
            }
        )
    }

    if (showCustomItemDialog) {
        CustomChangeOrderItemDialog(
            initialItem = null,
            onDismiss = { showCustomItemDialog = false },
            onSave = { customItem ->
                items.add(customItem)
                showCustomItemDialog = false
            }
        )
    }

    editingItemIndex?.let { idx ->
        val existing = items.getOrNull(idx)
        if (existing != null) {
            CustomChangeOrderItemDialog(
                initialItem = existing,
                onDismiss = { editingItemIndex = null },
                onSave = { updated ->
                    items[idx] = updated
                    editingItemIndex = null
                }
            )
        } else {
            editingItemIndex = null
        }
    }
}

@Composable
private fun ChangeOrderPhotoSelectorSection(
    jobPhotos: List<ProjectPhotoEntity>,
    selectedPhotoIds: List<String>,
    onTogglePhoto: (String) -> Unit,
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)?,
    onRequestAddJobPhoto: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Site Photos (${selectedPhotoIds.size} attached)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
            if (onRequestAddJobPhoto != null) {
                TextButton(
                    onClick = onRequestAddJobPhoto,
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Photo")
                }
            }
        }

        if (jobPhotos.isEmpty()) {
            Text(
                text = "No job photos uploaded yet. Capture or upload a job photo first to attach visual context.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(jobPhotos, key = { it.stablePhotoKey() }) { photo ->
                    val photoKey = photo.stablePhotoKey()
                    val isSelected = photoKey in selectedPhotoIds
                    val imageModel = remember(photo.filePath, photo.downloadUrl, photo.thumbnailBase64) {
                        JobPhotoCompressor.resolveImageModel(photo)
                    }
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onTogglePhoto(photoKey) }
                            .testTag("co_photo_pick_$photoKey")
                    ) {
                        AsyncImage(
                            model = imageModel,
                            contentDescription = photo.caption.ifBlank { "Select job photo" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isSelected) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected photo",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (onOpenPhoto != null && selectedPhotoIds.isNotEmpty()) {
                Text(
                    text = "Tap a photo thumbnail to attach or detach it from this Change Order.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PriceBookPickerForChangeOrderDialog(
    priceBook: List<PriceBookItemEntity>,
    onDismiss: () -> Unit,
    onSelectItem: (PriceBookItemEntity, Double) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1") }
    val filtered = remember(priceBook, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) priceBook
        else priceBook.filter {
            it.itemName.lowercase().contains(q) ||
                it.category.lowercase().contains(q) ||
                it.lowes_item_number.lowercase().contains(q) ||
                it.displayBadge.lowercase().contains(q)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = tallestDialog())
                .padding(horizontal = 16.dp, vertical = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pick from Price Book",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close picker")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search Lowe's Item # or material…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(86.dp)
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.lowes_item_number }) { pb ->
                        Surface(
                            onClick = {
                                val parsedQty = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01)
                                onSelectItem(pb, parsedQty)
                            },
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pb.itemName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${pb.category} • ${pb.displayBadge} • ${EstimateCalculator.formatDecimal(pb.defaultLaborHrs)} hrs/${pb.unit}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${EstimateCalculator.formatCurrency(BigDecimal.valueOf(pb.unitCost))}/${pb.unit}",
                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomChangeOrderItemDialog(
    initialItem: ChangeOrderItem?,
    onDismiss: () -> Unit,
    onSave: (ChangeOrderItem) -> Unit
) {
    var itemName by remember(initialItem) { mutableStateOf(initialItem?.itemName ?: "") }
    var category by remember(initialItem) {
        mutableStateOf(initialItem?.category ?: (ConstructionCategories.ALL.firstOrNull() ?: "General"))
    }
    var qtyText by remember(initialItem) {
        mutableStateOf(initialItem?.let { EstimateCalculator.formatDecimal(it.qty) } ?: "1")
    }
    var unit by remember(initialItem) { mutableStateOf(initialItem?.unit ?: "ea") }
    var wasteText by remember(initialItem) {
        mutableStateOf(initialItem?.let { EstimateCalculator.formatDecimal(it.wastePct) } ?: "10")
    }
    var unitCostText by remember(initialItem) {
        mutableStateOf(initialItem?.let { EstimateCalculator.formatDecimal(it.unitMaterialCost) } ?: "0")
    }
    var laborHrsText by remember(initialItem) {
        mutableStateOf(initialItem?.let { EstimateCalculator.formatDecimal(it.laborHours) } ?: "1")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialItem == null) "Add Custom Change Order Item" else "Adjust Item Pricing & Labor")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("Item Description *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("co_custom_item_name_input")
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = wasteText,
                        onValueChange = { wasteText = it },
                        label = { Text("Waste %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = unitCostText,
                        onValueChange = { unitCostText = it },
                        label = { Text("Unit Mat. ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = laborHrsText,
                        onValueChange = { laborHrsText = it },
                        label = { Text("Labor Hrs") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = itemName.trim()
                    if (clean.isNotBlank()) {
                        onSave(
                            ChangeOrderItem(
                                matchedSkuCode = initialItem?.matchedSkuCode,
                                lowesItemNumber = initialItem?.lowesItemNumber.orEmpty(),
                                category = category.trim().ifBlank { "General" },
                                itemName = clean,
                                qty = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01),
                                unit = unit.trim().ifBlank { "ea" },
                                wastePct = (wasteText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0),
                                unitMaterialCost = (unitCostText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                                laborHours = (laborHrsText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                            )
                        )
                    }
                },
                enabled = itemName.trim().isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("co_custom_item_confirm_button")
            ) {
                Text(stringResource(if (initialItem == null) R.string.action_add else R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun ProjectPhotoEntity.stablePhotoKey(): String =
    remotePhotoId.trim().ifBlank { "local_${id}" }
