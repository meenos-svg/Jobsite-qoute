package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.data.CloudSyncStatus
import com.example.data.CloudSyncUiState
import com.example.data.JobReceiptEntity
import com.example.domain.EstimateCalculator
import com.example.domain.MaterialBalance
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.io.File
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reusable internal Job Receipts & Actual Spend tracker card.
 * Shown on Estimate and Proposal screens so crew members and admins can attach supply receipts
 * to a job without altering the client-facing Proposal or quoted totals.
 *
 * Role-based privacy:
 * - Crew Members (`isAdmin == false`): can scan, log, view, and delete receipts, seeing total actual spend only.
 * - Admins (`isAdmin == true`): also see the running material tab ([MaterialBalance]): what's left after each receipt.
 */
@Composable
fun JobReceiptsCard(
    estimateId: Long,
    receipts: List<JobReceiptEntity>,
    balance: MaterialBalance,
    isAdmin: Boolean,
    isOnline: Boolean,
    cloudSyncState: CloudSyncUiState = CloudSyncUiState(),
    onScanReceipt: () -> Unit,
    onAddManualReceipt: (vendorName: String, receiptDate: String, totalAmount: Double, notes: String) -> Unit,
    onDeleteReceipt: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val darkTheme = isSystemInDarkTheme()
    val profitContainer = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val profitOnContainer = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    var showManualDialog by remember { mutableStateOf(false) }
    var receiptPendingDelete by remember { mutableStateOf<JobReceiptEntity?>(null) }
    var previewPhotoPath by remember { mutableStateOf<String?>(null) }

    val totalActualSpend = remember(receipts) {
        receipts.fold(BigDecimal.ZERO) { acc, r -> acc + BigDecimal.valueOf(r.totalAmount.coerceAtLeast(0.0)) }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("job_receipts_card_$estimateId")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Internal Only Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.job_receipts_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.JobReceipts)
                        }
                        Text(
                            text = "Tracks actual material spend — never shown on client PDF or CSV",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Internal tracking only",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = stringResource(R.string.job_receipts_internal_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Summary Strip: Total Logged Receipts (+ Admin-Only Material Budget vs. Actual Bar)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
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
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (balance.hasBudget) "MATERIALS USED" else "MATERIALS BOUGHT SO FAR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = EstimateCalculator.formatCurrency(totalActualSpend),
                                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("job_receipts_total_spend")
                            )
                        }
                        val allSynced = receipts.isNotEmpty() && receipts.all { it.id in cloudSyncState.syncedReceiptIds }
                        val workspaceSyncBg = when {
                            !isOnline || cloudSyncState.status == CloudSyncStatus.OFFLINE -> MaterialTheme.colorScheme.secondaryContainer
                            allSynced || (receipts.isEmpty() && cloudSyncState.status == CloudSyncStatus.SYNCED) -> profitContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        }
                        val workspaceSyncFg = when {
                            !isOnline || cloudSyncState.status == CloudSyncStatus.OFFLINE -> MaterialTheme.colorScheme.onSecondaryContainer
                            allSynced || (receipts.isEmpty() && cloudSyncState.status == CloudSyncStatus.SYNCED) -> profitOnContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        val workspaceSyncIcon = when {
                            !isOnline || cloudSyncState.status == CloudSyncStatus.OFFLINE -> Icons.Default.CloudOff
                            allSynced || (receipts.isEmpty() && cloudSyncState.status == CloudSyncStatus.SYNCED) -> Icons.Default.CloudDone
                            else -> Icons.Default.Sync
                        }
                        val workspaceSyncText = when {
                            !isOnline || cloudSyncState.status == CloudSyncStatus.OFFLINE -> "Offline Cache"
                            allSynced -> "Workspace Synced"
                            receipts.isEmpty() && cloudSyncState.status == CloudSyncStatus.SYNCED -> "Workspace Ready"
                            else -> "Syncing…"
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (receipts.size == 1) "1 receipt" else "${receipts.size} receipts",
                                    style = MonoNumberSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (cloudSyncState.companyId.isNotBlank()) {
                                Surface(
                                    color = workspaceSyncBg,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.testTag("job_receipts_workspace_sync_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = workspaceSyncIcon,
                                            contentDescription = workspaceSyncText,
                                            tint = workspaceSyncFg,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = workspaceSyncText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = workspaceSyncFg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isAdmin) MaterialsLeft(balance, darkTheme)
                }
            }

            // Action Buttons: Scan Receipt + Add Manual
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanReceipt,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("job_receipts_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DocumentScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.job_receipts_scan),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { showManualDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("job_receipts_add_manual_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.job_receipts_add_manual),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!isOnline) {
                Text(
                    text = "Offline — manual receipts save locally and sync when back online. AI scan needs internet.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Logged Receipts List or Helpful Empty State
            if (receipts.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No supply receipts logged for this job yet. Scan a Lowe's, Home Depot, or lumberyard receipt to track actual material costs and update your shared Price Book.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    receipts.forEach { receipt ->
                        JobReceiptRowItem(
                            receipt = receipt,
                            isAdmin = isAdmin,
                            isSyncedToCloud = receipt.id in cloudSyncState.syncedReceiptIds,
                            isOnline = isOnline && cloudSyncState.status != CloudSyncStatus.OFFLINE,
                            hasCompanyWorkspace = cloudSyncState.companyId.isNotBlank(),
                            leftAfter = if (isAdmin) balance.leftAfter[receipt.id] else null,
                            onPreviewPhoto = { path -> previewPhotoPath = path },
                            onRequestDelete = { receiptPendingDelete = receipt }
                        )
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        AddManualJobReceiptDialog(
            onDismiss = { showManualDialog = false },
            onSave = { vendor, date, total, notes ->
                onAddManualReceipt(vendor, date, total, notes)
                showManualDialog = false
            }
        )
    }

    if (isAdmin) {
        receiptPendingDelete?.let { pending ->
            DeleteConfirmationDialog(
                entityLabel = "Job Receipt",
                itemName = "${pending.vendorName.ifBlank { "Supply Receipt" }} (${EstimateCalculator.formatCurrency(pending.totalAmount)})",
                consequenceDetail = "This removes the receipt from this job's tracked actual spend. It will not change the client proposal.",
                testTagPrefix = "delete_job_receipt_${pending.id}",
                onConfirm = {
                    onDeleteReceipt(pending.id)
                    receiptPendingDelete = null
                },
                onDismiss = { receiptPendingDelete = null }
            )
        }
    }

    previewPhotoPath?.let { photoPath ->
        ReceiptPhotoPreviewDialog(
            photoPath = photoPath,
            onDismiss = { previewPhotoPath = null }
        )
    }
}

/** Admin only: the estimate's material money minus the receipts, with a warning once it goes below zero. */
@Composable
private fun MaterialsLeft(balance: MaterialBalance, darkTheme: Boolean) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    if (!balance.hasBudget) {
        Text(
            text = if (balance.isTimeAndMaterials) {
                "Time & Materials job: there's no estimate to subtract from, so this just adds up."
            } else {
                "No material prices on this estimate yet, so there's nothing to subtract from."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("material_balance_none")
        )
        return
    }
    val color = when {
        balance.isOver -> MaterialTheme.colorScheme.error
        balance.isLow -> MaterialTheme.colorScheme.primary
        else -> if (darkTheme) ProfitGreenBright else ProfitGreen
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "MATERIALS LEFT",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = EstimateCalculator.formatCurrency(balance.left),
                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                color = color,
                modifier = Modifier.testTag("material_balance_left")
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "FROM THE ESTIMATE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = EstimateCalculator.formatCurrency(balance.budget),
                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
    LinearProgressIndicator(
        progress = { (balance.used.toDouble() / balance.budget.toDouble()).toFloat().coerceIn(0f, 1f) },
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
    )
    val overNote = balance.overNote()
    if (overNote != null) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("material_balance_over")
        ) {
            Text(
                text = "Over by ${EstimateCalculator.formatCurrency(balance.left.abs())}. $overNote",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    } else {
        Text(
            text = (if (balance.isLow) "Almost used up. " else "") +
                "Your cost on the estimate plus approved change orders" +
                (if (balance.markup.signum() > 0) ", before your ${EstimateCalculator.formatCurrency(balance.markup)} markup." else "."),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun JobReceiptRowItem(
    receipt: JobReceiptEntity,
    isAdmin: Boolean,
    isSyncedToCloud: Boolean,
    isOnline: Boolean,
    hasCompanyWorkspace: Boolean,
    leftAfter: BigDecimal?,
    onPreviewPhoto: (String) -> Unit,
    onRequestDelete: () -> Unit
) {
    val darkTheme = isSystemInDarkTheme()
    val profitContainer = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val profitOnContainer = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val hasLocalPhoto = remember(receipt.photoPath) {
        receipt.photoPath.isNotBlank() && File(receipt.photoPath).exists()
    }
    var expanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (receipt.itemsSummary.isNotBlank() || receipt.notes.isNotBlank()) {
                    expanded = !expanded
                }
            }
            .testTag("job_receipt_row_${receipt.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasLocalPhoto) {
                    AsyncImage(
                        model = File(receipt.photoPath),
                        contentDescription = "Receipt photo from ${receipt.vendorName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPreviewPhoto(receipt.photoPath) }
                            .testTag("job_receipt_thumb_${receipt.id}")
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = receipt.vendorName.ifBlank { "Supply Receipt" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        if (receipt.receiptDate.isNotBlank()) add(receipt.receiptDate)
                        if (receipt.itemCount > 0) add("${receipt.itemCount} item(s)")
                        if (receipt.loggedByName.isNotBlank()) add("by ${receipt.loggedByName}")
                    }
                    Text(
                        text = metaParts.joinToString(" • ").ifBlank { "Logged expense" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasCompanyWorkspace) {
                        val (chipBg, chipFg, chipIcon, chipLabel) = when {
                            isSyncedToCloud -> QuadReceiptBadge(
                                bg = profitContainer,
                                fg = profitOnContainer,
                                icon = Icons.Default.CloudDone,
                                label = "Cloud Synced • Cost Basis"
                            )
                            isOnline -> QuadReceiptBadge(
                                bg = MaterialTheme.colorScheme.primaryContainer,
                                fg = MaterialTheme.colorScheme.onPrimaryContainer,
                                icon = Icons.Default.CloudUpload,
                                label = "Uploading…"
                            )
                            else -> QuadReceiptBadge(
                                bg = MaterialTheme.colorScheme.secondaryContainer,
                                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                                icon = Icons.Default.CloudOff,
                                label = "Queued offline"
                            )
                        }
                        Surface(
                            color = chipBg,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("job_receipt_sync_badge_${receipt.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = chipIcon,
                                    contentDescription = chipLabel,
                                    tint = chipFg,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = chipFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = EstimateCalculator.formatCurrency(receipt.totalAmount),
                        style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (leftAfter != null) {
                        Text(
                            text = if (leftAfter.signum() < 0) {
                                "${EstimateCalculator.formatCurrency(leftAfter.abs())} over"
                            } else {
                                "${EstimateCalculator.formatCurrency(leftAfter)} left"
                            },
                            style = MonoNumberSmall,
                            color = if (leftAfter.signum() < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("job_receipt_left_after_${receipt.id}")
                        )
                    }
                }

                if (isAdmin) {
                    IconButton(
                        onClick = onRequestDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_job_receipt_${receipt.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete receipt from ${receipt.vendorName}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (receipt.notes.isNotBlank()) {
                Text(
                    text = "Note: ${receipt.notes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) 10 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (receipt.itemsSummary.isNotBlank()) {
                Text(
                    text = receipt.itemsSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) 20 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun AddManualJobReceiptDialog(
    title: String = "Add Manual Job Receipt",
    intro: String = "Record an actual supply purchase for this job. This tracks real job spend and never changes the client-facing Proposal.",
    onDismiss: () -> Unit,
    onSave: (vendorName: String, receiptDate: String, totalAmount: Double, notes: String) -> Unit
) {
    val defaultDate = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    var vendor by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(defaultDate) }
    var totalText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val parsedAmount = totalText.toDoubleOrNull()
    val canSave = vendor.trim().isNotEmpty() && parsedAmount != null && parsedAmount >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = intro,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = vendor,
                    onValueChange = { vendor = it },
                    label = { Text("Vendor / Supplier") },
                    placeholder = { Text("e.g. Lowe's, Home Depot, Local Lumber") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_receipt_vendor_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = totalText,
                        onValueChange = { next ->
                            if (next.isEmpty() || next.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                totalText = next
                            }
                        },
                        label = { Text("Total paid ($)") },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_receipt_amount_input")
                    )
                    OutlinedTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = { Text("Date") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_receipt_date_input")
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    placeholder = { Text("e.g. Extra joist hangers + deck screws") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_receipt_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = totalText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    onSave(vendor.trim(), date.trim(), amount, notes.trim())
                },
                enabled = canSave,
                modifier = Modifier.testTag("manual_receipt_save_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ReceiptPhotoPreviewDialog(
    photoPath: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = File(photoPath),
                    contentDescription = "Full-screen receipt photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .size(48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close receipt photo",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

private data class QuadReceiptBadge(
    val bg: androidx.compose.ui.graphics.Color,
    val fg: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String
)

