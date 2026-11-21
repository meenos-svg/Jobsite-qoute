package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EstimateStatus
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class JobsFilterTab {
    ACTIVE,
    ARCHIVED
}

private enum class ArchiveCategoryFilter(val label: String) {
    ALL("All"),
    WON("Won / In Progress"),
    COMPLETED("Completed"),
    DENIED("Denied"),
    OPEN_QUOTES("Open Quotes")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateSwitcherSheet(
    activeSummaries: List<EstimateListSummary>,
    archivedSummaries: List<EstimateListSummary>,
    activeEstimateId: Long?,
    isAdmin: Boolean = true,
    pendingChangeOrderRequests: List<PendingChangeOrderRequestSummary> = emptyList(),
    onOpenPendingChangeOrder: (estimateId: Long, changeOrderId: Long) -> Unit = { _, _ -> },
    onSelect: (Long) -> Unit,
    onCreateNew: () -> Unit,
    onDuplicate: (Long) -> Unit,
    onArchive: (Long) -> Unit,
    onUnarchive: (Long) -> Unit,
    onUpdateStatus: (Long, EstimateStatus) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialTab = remember(activeEstimateId, archivedSummaries) {
        if (archivedSummaries.any { it.estimate.id == activeEstimateId }) {
            JobsFilterTab.ARCHIVED
        } else {
            JobsFilterTab.ACTIVE
        }
    }
    var selectedTab by remember { mutableStateOf(initialTab) }
    var archiveCategory by remember { mutableStateOf(ArchiveCategoryFilter.ALL) }
    var pendingDeleteSummary by remember { mutableStateOf<EstimateListSummary?>(null) }

    val wonInProgressActive = remember(activeSummaries) {
        activeSummaries.filter { it.estimate.estimateStatus() == EstimateStatus.WON_IN_PROGRESS }
    }
    val openQuotesActive = remember(activeSummaries) {
        activeSummaries.filter { it.estimate.estimateStatus().isOpenQuote }
    }
    val otherActive = remember(activeSummaries) {
        activeSummaries.filter {
            val st = it.estimate.estimateStatus()
            st != EstimateStatus.WON_IN_PROGRESS && !st.isOpenQuote
        }
    }

    val archivedWonCount = remember(archivedSummaries) {
        archivedSummaries.count { it.estimate.estimateStatus() == EstimateStatus.WON_IN_PROGRESS }
    }
    val archivedCompletedCount = remember(archivedSummaries) {
        archivedSummaries.count { it.estimate.estimateStatus() == EstimateStatus.COMPLETED }
    }
    val archivedDeniedCount = remember(archivedSummaries) {
        archivedSummaries.count { it.estimate.estimateStatus() == EstimateStatus.DENIED }
    }
    val archivedOpenCount = remember(archivedSummaries) {
        archivedSummaries.count { it.estimate.estimateStatus().isOpenQuote }
    }

    val filteredArchived = remember(archivedSummaries, archiveCategory) {
        when (archiveCategory) {
            ArchiveCategoryFilter.ALL -> archivedSummaries
            ArchiveCategoryFilter.WON -> archivedSummaries.filter {
                it.estimate.estimateStatus() == EstimateStatus.WON_IN_PROGRESS
            }
            ArchiveCategoryFilter.COMPLETED -> archivedSummaries.filter {
                it.estimate.estimateStatus() == EstimateStatus.COMPLETED
            }
            ArchiveCategoryFilter.DENIED -> archivedSummaries.filter {
                it.estimate.estimateStatus() == EstimateStatus.DENIED
            }
            ArchiveCategoryFilter.OPEN_QUOTES -> archivedSummaries.filter {
                it.estimate.estimateStatus().isOpenQuote
            }
        }
    }

    val adminPendingRequests = remember(isAdmin, pendingChangeOrderRequests) {
        if (isAdmin) pendingChangeOrderRequests else emptyList()
    }
    val displayedIsEmpty = if (selectedTab == JobsFilterTab.ACTIVE) {
        activeSummaries.isEmpty()
    } else {
        filteredArchived.isEmpty()
    }
    val darkTheme = isSystemInDarkTheme()
    val greenBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val greenFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.estimate_switcher_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = buildString {
                            append("${wonInProgressActive.size} in progress • ${openQuotesActive.size} open quotes • ${archivedSummaries.size} archived")
                            if (adminPendingRequests.isNotEmpty()) {
                                append(" • ${adminPendingRequests.size} CO req")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isAdmin) {
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onCreateNew()
                            onDismiss()
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("create_new_estimate_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.estimate_new_job))
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == JobsFilterTab.ACTIVE,
                    onClick = { selectedTab = JobsFilterTab.ACTIVE },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("jobs_tab_active")
                ) {
                    Text("Active (${activeSummaries.size})")
                }
                SegmentedButton(
                    selected = selectedTab == JobsFilterTab.ARCHIVED,
                    onClick = { selectedTab = JobsFilterTab.ARCHIVED },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("jobs_tab_archived")
                ) {
                    Text("Archived (${archivedSummaries.size})")
                }
            }

            if (selectedTab == JobsFilterTab.ARCHIVED) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(ArchiveCategoryFilter.entries) { cat ->
                            val count = when (cat) {
                                ArchiveCategoryFilter.ALL -> archivedSummaries.size
                                ArchiveCategoryFilter.WON -> archivedWonCount
                                ArchiveCategoryFilter.COMPLETED -> archivedCompletedCount
                                ArchiveCategoryFilter.DENIED -> archivedDeniedCount
                                ArchiveCategoryFilter.OPEN_QUOTES -> archivedOpenCount
                            }
                            FilterChip(
                                selected = archiveCategory == cat,
                                onClick = { archiveCategory = cat },
                                label = { Text("${cat.label} ($count)") },
                                leadingIcon = when (cat) {
                                    ArchiveCategoryFilter.WON -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Engineering,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    ArchiveCategoryFilter.COMPLETED -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.DoneAll,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    ArchiveCategoryFilter.DENIED -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Cancel,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    ArchiveCategoryFilter.OPEN_QUOTES -> {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.EditNote,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    ArchiveCategoryFilter.ALL -> null
                                },
                                modifier = Modifier.testTag("archive_cat_${cat.name.lowercase()}")
                            )
                        }
                    }
                    Text(
                        text = "Open quotes older than 30 days automatically move here as Denied.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (displayedIsEmpty && adminPendingRequests.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Archive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        val emptyTitle = when {
                            selectedTab == JobsFilterTab.ACTIVE -> "No Active Jobs or Quotes"
                            archiveCategory == ArchiveCategoryFilter.ALL -> "Project Archive is Empty"
                            else -> "No ${archiveCategory.label} Archived Projects"
                        }
                        val emptyBody = when {
                            selectedTab == JobsFilterTab.ACTIVE ->
                                "Tap New Estimate to start a fresh walkthrough, or restore a project from Archived."
                            archiveCategory == ArchiveCategoryFilter.ALL ->
                                "Archive completed jobs from your Active list to keep your workspace clean while preserving all historical data."
                            else ->
                                "Tap the status badge on any archived estimate to categorize it."
                        }
                        Text(
                            text = emptyTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = emptyBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (adminPendingRequests.isNotEmpty()) {
                        item(key = "section_pending_co_requests") {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pending_co_requests_section_header")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PendingActions,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${stringResource(R.string.change_orders_pending_requests_header)} (${adminPendingRequests.size})",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = stringResource(R.string.change_orders_pending_requests_subtitle),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                        items(
                            items = adminPendingRequests,
                            key = { "pending_co_${it.changeOrder.id}" }
                        ) { request ->
                            PendingChangeOrderRequestCard(
                                request = request,
                                onClick = {
                                    onOpenPendingChangeOrder(request.estimateId, request.changeOrder.id)
                                    onDismiss()
                                }
                            )
                        }
                    }

                    if (displayedIsEmpty) {
                        item(key = "empty_jobs_tab_notice") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (selectedTab == JobsFilterTab.ACTIVE) {
                                        "No active jobs or quotes in this view."
                                    } else {
                                        "No archived projects in this category."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else if (selectedTab == JobsFilterTab.ACTIVE) {
                        if (wonInProgressActive.isNotEmpty()) {
                            item(key = "section_won_in_progress") {
                                Surface(
                                    color = greenBg,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("active_jobs_pinned_header")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Engineering,
                                            contentDescription = null,
                                            tint = greenFg,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "${stringResource(R.string.active_jobs_section_header)} (${wonInProgressActive.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = greenFg
                                        )
                                    }
                                }
                            }
                            items(wonInProgressActive, key = { it.estimate.id }) { summary ->
                                EstimateSwitcherCard(
                                    summary = summary,
                                    isActive = summary.estimate.id == activeEstimateId,
                                    isAdmin = isAdmin,
                                    onSelect = onSelect,
                                    onDuplicate = onDuplicate,
                                    onArchive = onArchive,
                                    onUnarchive = onUnarchive,
                                    onUpdateStatus = onUpdateStatus,
                                    onRequestDelete = { pendingDeleteSummary = summary },
                                    onDismiss = onDismiss
                                )
                            }
                        }

                        if (openQuotesActive.isNotEmpty()) {
                            if (wonInProgressActive.isNotEmpty()) {
                                item(key = "section_open_quotes") {
                                    Text(
                                        text = "Open Quotes • Draft & Proposal Sent (${openQuotesActive.size})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                                    )
                                }
                            }
                            items(openQuotesActive, key = { it.estimate.id }) { summary ->
                                EstimateSwitcherCard(
                                    summary = summary,
                                    isActive = summary.estimate.id == activeEstimateId,
                                    isAdmin = isAdmin,
                                    onSelect = onSelect,
                                    onDuplicate = onDuplicate,
                                    onArchive = onArchive,
                                    onUnarchive = onUnarchive,
                                    onUpdateStatus = onUpdateStatus,
                                    onRequestDelete = { pendingDeleteSummary = summary },
                                    onDismiss = onDismiss
                                )
                            }
                        }

                        if (otherActive.isNotEmpty()) {
                            item(key = "section_completed_other") {
                                Text(
                                    text = "Completed & Closed (${otherActive.size})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                                )
                            }
                            items(otherActive, key = { it.estimate.id }) { summary ->
                                EstimateSwitcherCard(
                                    summary = summary,
                                    isActive = summary.estimate.id == activeEstimateId,
                                    isAdmin = isAdmin,
                                    onSelect = onSelect,
                                    onDuplicate = onDuplicate,
                                    onArchive = onArchive,
                                    onUnarchive = onUnarchive,
                                    onUpdateStatus = onUpdateStatus,
                                    onRequestDelete = { pendingDeleteSummary = summary },
                                    onDismiss = onDismiss
                                )
                            }
                        }
                    } else {
                        items(filteredArchived, key = { it.estimate.id }) { summary ->
                            EstimateSwitcherCard(
                                summary = summary,
                                isActive = summary.estimate.id == activeEstimateId,
                                isAdmin = isAdmin,
                                onSelect = onSelect,
                                onDuplicate = onDuplicate,
                                onArchive = onArchive,
                                onUnarchive = onUnarchive,
                                onUpdateStatus = onUpdateStatus,
                                onRequestDelete = { pendingDeleteSummary = summary },
                                onDismiss = onDismiss
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (isAdmin) {
        pendingDeleteSummary?.let { target ->
            val jobTitle = target.estimate.projectTitle.ifBlank { "Untitled Estimate #${target.estimate.id}" }
            DeleteConfirmationDialog(
                entityLabel = "Job",
                itemName = jobTitle,
                consequenceDetail = "This permanently removes the job, its line items, change orders, receipts, and proposal data from your company workspace.",
                testTagPrefix = "delete_job_${target.estimate.id}",
                onConfirm = {
                    onDelete(target.estimate.id)
                    pendingDeleteSummary = null
                },
                onDismiss = { pendingDeleteSummary = null }
            )
        }
    }
}

@Composable
private fun EstimateSwitcherCard(
    summary: EstimateListSummary,
    isActive: Boolean,
    isAdmin: Boolean,
    onSelect: (Long) -> Unit,
    onDuplicate: (Long) -> Unit,
    onArchive: (Long) -> Unit,
    onUnarchive: (Long) -> Unit,
    onUpdateStatus: (Long, EstimateStatus) -> Unit,
    onRequestDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val est = summary.estimate
    val currentStatus = est.estimateStatus()
    val timestamp = if (est.isArchived) (est.archivedAt ?: est.updatedAt) else est.updatedAt
    val dateStr = remember(timestamp, est.isArchived) {
        val formatted = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(timestamp))
        if (est.isArchived) "Archived $formatted" else formatted
    }
    val darkTheme = isSystemInDarkTheme()
    val greenBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val greenFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer

    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                isActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                currentStatus == EstimateStatus.WON_IN_PROGRESS -> greenBg.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        border = BorderStroke(
            width = if (isActive || currentStatus == EstimateStatus.WON_IN_PROGRESS) 1.4.dp else 1.dp,
            color = when {
                isActive -> MaterialTheme.colorScheme.primary
                currentStatus == EstimateStatus.WON_IN_PROGRESS -> greenFg.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onSelect(est.id)
                onDismiss()
            }
            .testTag("switcher_job_card_${est.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Open estimate",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = est.projectTitle.ifBlank { "Untitled Estimate #${est.id}" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = listOf(
                            est.clientName.ifBlank { "No client" },
                            "${summary.itemCount} item(s)",
                            dateStr
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatLastUpdatedAttribution(
                            updatedByName = est.lastUpdatedByName,
                            updatedAtMs = est.updatedAt
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (isAdmin) {
                        Text(
                            text = EstimateCalculator.formatCurrency(summary.grandTotal),
                            style = MonoNumberMedium
                        )
                    }
                    if (isAdmin && summary.pendingChangeOrderCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("switcher_job_pending_co_badge_${est.id}")
                        ) {
                            Text(
                                text = "${summary.pendingChangeOrderCount} CO Req",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (est.hasLockedApprovedScope) {
                        Surface(
                            color = greenBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Approved scope locked",
                                    tint = greenFg,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Locked",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = greenFg
                                )
                            }
                        }
                    }
                }
            }

            // Live Job Milestones & Inspection Checklist Progress Bar on Job Card
            val checklistProgress = remember(est.checklistJson) { est.checklistProgress() }
            JobChecklistProgressStrip(
                progress = checklistProgress,
                testTagPrefix = "switcher_job_${est.id}"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ScopeStatusBadge(
                        scopeStatus = est.scopeStatusEnum(),
                        modifier = Modifier.testTag("switcher_scope_badge_${est.id}")
                    )
                    if (isAdmin) {
                        EstimateStatusDropdownChip(
                            status = currentStatus,
                            onSelectStatus = { nextStatus ->
                                onUpdateStatus(est.id, nextStatus)
                            },
                            testTag = "switcher_status_chip_${est.id}"
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = currentStatus.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (isAdmin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (est.isArchived) {
                            IconButton(
                                onClick = { onUnarchive(est.id) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("unarchive_estimate_${est.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Unarchive,
                                    contentDescription = "Restore to active jobs",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { onArchive(est.id) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("archive_estimate_${est.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Archive,
                                    contentDescription = "Archive project",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                onDuplicate(est.id)
                                onDismiss()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = if (est.isArchived) "Duplicate as new active job" else "Duplicate estimate",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onRequestDelete,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_estimate_button_${est.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete job",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EstimateStatusDropdownChip(
    status: EstimateStatus,
    onSelectStatus: (EstimateStatus) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val darkTheme = isSystemInDarkTheme()

    val (containerColor, contentColor, icon) = when (status) {
        EstimateStatus.WON_IN_PROGRESS -> Triple(
            if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer,
            if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer,
            Icons.Default.Engineering
        )
        EstimateStatus.COMPLETED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Default.DoneAll
        )
        EstimateStatus.DENIED -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Default.Cancel
        )
        EstimateStatus.PROPOSAL_SENT -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.AutoMirrored.Filled.Send
        )
        EstimateStatus.DRAFT -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Default.EditNote
        )
    }

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            color = containerColor,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .heightIn(min = 36.dp)
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = status.label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "Change estimate status",
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            EstimateStatus.entries.forEach { option ->
                val optIcon = when (option) {
                    EstimateStatus.DRAFT -> Icons.Default.EditNote
                    EstimateStatus.PROPOSAL_SENT -> Icons.AutoMirrored.Filled.Send
                    EstimateStatus.WON_IN_PROGRESS -> Icons.Default.Engineering
                    EstimateStatus.COMPLETED -> Icons.Default.DoneAll
                    EstimateStatus.DENIED -> Icons.Default.Cancel
                }
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = optIcon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    text = {
                        Text(
                            text = option.label,
                            fontWeight = if (option == status) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        if (option != status) {
                            onSelectStatus(option)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PendingChangeOrderRequestCard(
    request: PendingChangeOrderRequestSummary,
    onClick: () -> Unit
) {
    val co = request.changeOrder
    val submittedWhen = remember(co.createdAt) {
        if (co.createdAt > 0L) {
            SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(co.createdAt))
        } else {
            "Just now"
        }
    }
    val submittedBy = co.createdBy.trim().ifBlank { "Crew Member" }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            width = 1.25.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("switcher_pending_co_${co.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top row: Job Name + CO-# pill + Review action cue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = co.coNumber,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            append(request.jobName)
                            if (request.clientName.isNotBlank()) {
                                append(" • ")
                                append(request.clientName)
                            }
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RateReview,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(R.string.change_orders_review_cta),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Request Title & Summary
            Text(
                text = co.title.ifBlank { "Change Order Request" },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (co.reasonNote.isNotBlank()) {
                Text(
                    text = co.reasonNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Attribution + Items/Photos metadata row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "By $submittedBy • $submittedWhen",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (request.itemCount == 0) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (request.itemCount == 0) {
                                "Needs pricing"
                            } else {
                                "${request.itemCount} item(s)"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = if (request.itemCount == 0) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (request.photoCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "${request.photoCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
